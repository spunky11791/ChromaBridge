package com.spunky.chromabridge.fabric;

import com.spunky.chromabridge.ItemCard;
import com.spunky.chromabridge.ItemLinkResolver;
import com.spunky.chromabridge.TooltipText;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Compiled (remapped) Minecraft access for chat item links; no reflection. */
final class NativeChat {
    record AdvancementAnnouncement(String playerName, String title) { }
    record EquippedStack(ItemStack stack, String location) { }

    private static final int MAX_NODES = 4096;
    private static final int MAX_TOOLTIP_LINES = com.spunky.chromabridge.TooltipMerge.MAX_LINES;
    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private static final java.util.concurrent.atomic.AtomicInteger WARNINGS = new java.util.concurrent.atomic.AtomicInteger();

    private NativeChat() {
    }

    static List<ItemCard> cards(Component chat, String rawText, Player player) {
        List<ItemCard> linked = new ArrayList<>();
        List<ItemCard> textCards = new ArrayList<>();
        try {
            walk(chat, player, linked, textCards);
            return ItemLinkResolver.resolve(linked, texts(chat, rawText), candidates(player), textCards);
        } catch (RuntimeException | LinkageError exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Item-card extraction failed; relaying the message without a card", exception);
            return List.of();
        }
    }

    static String locale(net.minecraft.server.level.ServerPlayer player, String fallback) {
        return com.spunky.chromabridge.BridgeTranslations.selectLocale(player.clientInformation().language(), fallback);
    }

    static String announcedTitle(net.minecraft.advancements.DisplayInfo display) {
        return display != null && display.announceToChat() ? display.title().getString().strip() : "";
    }

    static AdvancementAnnouncement advancementAnnouncement(Component message) {
        if (message == null || !(message.getContents() instanceof TranslatableContents translated)
            || !translated.getKey().startsWith("chat.type.advancement.")) {
            return null;
        }
        Object[] arguments = translated.getArgs();
        if (arguments.length < 2) {
            return null;
        }
        String playerName = arguments[0] instanceof Component component ? component.getString().strip() : "";
        String title = arguments[1] instanceof Component component ? component.getString().strip() : "";
        return playerName.isBlank() || title.isBlank() ? null : new AdvancementAnnouncement(playerName, title);
    }

    static String displayName(net.minecraft.server.level.ServerPlayer player) {
        return com.spunky.chromabridge.PlayerNames.display(player.getDisplayName().getString(),
            player.nameAndId().name());
    }

    static List<String> dump(ItemStack stack, Player player) {
        ItemCard card = card(stack, player);
        List<String> out = new ArrayList<>();
        out.add(card.title() + " [" + card.itemId() + "] x" + card.count());
        out.add("Rarity: " + card.rarityName() + String.format(" #%06X", card.rarityRgb()));
        out.addAll(java.util.Arrays.asList(card.details().split("\n")));
        return out;
    }

    static boolean hasLabel(Component chat, String rawText) {
        return ItemLinkResolver.hasLabel(texts(chat, rawText));
    }

    static String describe(Component chat, String rawText, Player player) {
        List<String> hovers = new ArrayList<>();
        Deque<Component> pending = new ArrayDeque<>();
        if (chat != null) {
            pending.add(chat);
        }
        int visited = 0;
        while (!pending.isEmpty() && visited++ < MAX_NODES) {
            Component component = pending.poll();
            HoverEvent hover = component.getStyle().getHoverEvent();
            if (hover != null) {
                hovers.add(String.valueOf(hover.action()));
            }
            pending.addAll(children(component));
        }
        List<String> names = new ArrayList<>();
        for (EquippedStack equipped : candidateStacks(player)) {
            names.add((equipped.location() == null ? "" : equipped.location() + "=")
                + equipped.stack().getHoverName().getString());
        }
        return "component=" + (chat == null ? "null" : chat.getClass().getName()) + ", text=\""
            + (chat == null ? "" : chat.getString()) + "\", raw=\"" + rawText + "\", hovers=" + hovers
            + ", inventory=" + names;
    }

    private static List<String> texts(Component chat, String rawText) {
        List<String> texts = new ArrayList<>();
        if (chat != null) {
            texts.add(chat.getString());
        }
        if (rawText != null) {
            texts.add(rawText);
        }
        return texts;
    }

    private static void walk(Component root, Player player, List<ItemCard> linked, List<ItemCard> textCards) {
        if (root == null) {
            return;
        }
        Deque<Component> pending = new ArrayDeque<>();
        pending.add(root);
        int visited = 0;
        while (!pending.isEmpty() && visited++ < MAX_NODES) {
            Component component = pending.pollFirst();
            HoverEvent hover = component.getStyle().getHoverEvent();
            if (hover instanceof HoverEvent.ShowItem showItem) {
                ItemStack stack = showItem.item().create();
                if (!stack.isEmpty()) {
                    ItemCard card = card(stack, player);
                    if (card != null) {
                        linked.add(card);
                    }
                }
            } else if (hover instanceof HoverEvent.ShowText showText) {
                Component tip = showText.value();
                if (tip != null) {
                    String label = component.getString().strip();
                    if (label.length() > 2 && label.startsWith("[") && label.endsWith("]")) {
                        textCards.add(textCard(label, tip));
                    }
                    pending.addFirst(tip);
                }
            }
            List<Component> children = children(component);
            for (int index = children.size() - 1; index >= 0; index--) {
                pending.addFirst(children.get(index));
            }
        }
    }

    private static List<Component> children(Component component) {
        List<Component> children = new ArrayList<>();
        if (component.getContents() instanceof TranslatableContents translatable) {
            for (Object argument : translatable.getArgs()) {
                if (argument instanceof Component child) {
                    children.add(child);
                }
            }
        }
        children.addAll(component.getSiblings());
        return children;
    }

    private static List<ItemLinkResolver.Candidate> candidates(Player player) {
        List<ItemLinkResolver.Candidate> candidates = new ArrayList<>();
        for (EquippedStack equipped : candidateStacks(player)) {
            ItemStack stack = equipped.stack();
            List<String> tooltipLines = TooltipText.plain(tooltip(stack, player)).lines().toList();
            candidates.add(new ItemLinkResolver.Candidate(
                List.of(stack.getHoverName().getString(), stack.getDisplayName().getString()), tooltipLines,
                () -> card(stack, player, equipped.location())));
        }
        return candidates;
    }

    // Hand and armor slots come first so a held item wins over a same-named stack elsewhere.
    private static List<ItemStack> inventory(Player player) {
        List<ItemStack> stacks = new ArrayList<>();
        if (player == null) {
            return stacks;
        }
        stacks.add(player.getMainHandItem());
        stacks.add(player.getOffhandItem());
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            stacks.add(player.getInventory().getItem(slot));
        }
        for (int slot = 0; slot < player.getEnderChestInventory().getContainerSize(); slot++) {
            stacks.add(player.getEnderChestInventory().getItem(slot));
        }
        player.containerMenu.slots.forEach(slot -> stacks.add(slot.getItem()));
        stacks.removeIf(ItemStack::isEmpty);
        return stacks;
    }

    static List<EquippedStack> candidateStacks(Player player) {
        List<EquippedStack> equipped = new ArrayList<>();
        java.util.Set<ItemStack> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (ItemStack stack : inventory(player)) {
            if (seen.add(stack)) {
                equipped.add(new EquippedStack(stack, null));
            }
        }
        if (player != null && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("trinkets")) {
            appendAccessories(equipped, seen, player);
        }
        return List.copyOf(equipped);
    }

    private static void appendAccessories(List<EquippedStack> equipped, java.util.Set<ItemStack> seen, Player player) {
        try {
            for (EquippedStack accessory : TrinketLinks.equipped(player)) {
                if (seen.add(accessory.stack())) {
                    equipped.add(accessory);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            if (WARNINGS.getAndIncrement() < 10) {
                LOGGER.log(System.Logger.Level.WARNING, "Trinkets item-link lookup unavailable", failure);
            }
        }
    }

    static ItemCard card(ItemStack stack, Player player) {
        return card(stack, player, null);
    }

    private static ItemCard card(ItemStack stack, Player player, String location) {
        ItemInspector.Inspection inspection = ItemInspector.inspect(stack, player);
        String id = "unknown:item";
        try {
            id = String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        } catch (Throwable exception) {
            warn("id", stack, exception);
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>(inspection.lines());
        if (location != null) {
            lines.add(List.of(new TooltipText.Segment(location, 0xAAAAAA)));
        }
        return new ItemCard(inspection.name().getString().strip(), id, stack.getCount(), inspection.rarityName(),
            inspection.rgb(), List.of(), TooltipText.plain(lines), TooltipText.ansi(lines));
    }

    static void warn(String part, ItemStack stack, Throwable failure) {
        if (WARNINGS.getAndIncrement() < 10) {
            LOGGER.log(System.Logger.Level.WARNING,
                "Item card " + part + " unavailable for " + stack.getItem() + "; continuing with what could be read", failure);
        }
    }

    private static ItemCard textCard(String label, Component tip) {
        List<List<TooltipText.Segment>> lines = segments(tip);
        int rgb = lines.isEmpty() || lines.get(0).isEmpty() ? 0xFFFFFF : Math.max(0, lines.get(0).get(0).rgb());
        return new ItemCard(label.substring(1, label.length() - 1).strip(), "chat:hover", 1, "", rgb,
            List.of(), TooltipText.plain(lines), TooltipText.ansi(lines));
    }

    static List<List<TooltipText.Segment>> tooltip(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        try {
            for (Component line : stack.getTooltipLines(Item.TooltipContext.of(player.level()), player, TooltipFlag.Default.NORMAL)) {
                lines.addAll(segments(line));
                if (lines.size() >= MAX_TOOLTIP_LINES) {
                    return new ArrayList<>(lines.subList(0, MAX_TOOLTIP_LINES));
                }
            }
        } catch (RuntimeException | LinkageError exception) {
            // Some mods build tooltips with client-only state; the card falls back to the item name.
            warn("tooltip", stack, exception);
        }
        return lines;
    }

    private static final int HEADER_GRAY = 0xAAAAAA;
    private static final int BASE_GREEN = 0x00AA00;
    private static final int POSITIVE_BLUE = 0x5555FF;
    private static final int NEGATIVE_RED = 0xFF5555;
    private static final int MERGED_GOLD = 0xFFAA00;

    private record ModifierEntry(
        String descriptionId,
        String attributeName,
        net.minecraft.world.entity.ai.attributes.AttributeModifier modifier
    ) { }

    private record SubRow(String text, int color) { }

    static List<List<TooltipText.Segment>> apotheosisAttributeLines(ItemStack stack) {
        var modifiers = stack.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS);
        java.util.Map<String, List<ModifierEntry>> bySlot = new java.util.LinkedHashMap<>();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        java.util.Map<String, Integer> sourceCounts = new java.util.HashMap<>();
        if (modifiers != null) {
            for (var entry : modifiers.modifiers()) {
                collectModifier(bySlot, seen, sourceCounts, "component",
                    entry.attribute(), entry.modifier(), entry.slot().getSerializedName());
            }
        }
        sourceCounts.clear();
        for (net.minecraft.world.entity.EquipmentSlotGroup slotGroup : net.minecraft.world.entity.EquipmentSlotGroup.values()) {
            stack.forEachModifier(slotGroup, (attribute, modifier, display) -> collectModifier(
                bySlot, seen, sourceCounts, "effective",
                attribute, modifier, slotGroup.getSerializedName()));
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        for (var slotEntry : bySlot.entrySet()) {
            List<List<TooltipText.Segment>> slotLines = renderSlotAttributes(slotEntry.getValue());
            if (!slotLines.isEmpty()) {
                lines.add(List.of(new TooltipText.Segment(slotHeader(slotEntry.getKey()), HEADER_GRAY)));
                lines.addAll(slotLines);
            }
        }
        return List.copyOf(lines);
    }

    private static void collectModifier(java.util.Map<String, List<ModifierEntry>> bySlot,
                                        java.util.Set<String> seen,
                                        java.util.Map<String, Integer> sourceCounts,
                                        String source,
                                        net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
                                        net.minecraft.world.entity.ai.attributes.AttributeModifier modifier,
                                        String slot) {
        if (modifier.amount() == 0.0) {
            return;
        }
        String descriptionId = attribute.value().getDescriptionId();
        String baseIdentity = slot + "|" + descriptionId + "|" + modifier.id() + "|"
            + modifier.amount() + "|" + modifier.operation();
        int occurrence = sourceCounts.merge(baseIdentity, 1, Integer::sum);
        if (!seen.add(baseIdentity + "#" + occurrence)) {
            return;
        }
        String name = descriptionId.equals("attribute.name.generic.sweeping_damage_ratio")
            ? "Sweeping Damage Ratio" : Component.translatable(descriptionId).getString();
        bySlot.computeIfAbsent(slot, key -> new ArrayList<>())
            .add(new ModifierEntry(descriptionId, name, modifier));
    }

    private static List<List<TooltipText.Segment>> renderSlotAttributes(List<ModifierEntry> entries) {
        java.util.Map<String, List<ModifierEntry>> byAttribute = new java.util.LinkedHashMap<>();
        for (ModifierEntry entry : entries) {
            byAttribute.computeIfAbsent(entry.descriptionId(), key -> new ArrayList<>()).add(entry);
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        for (List<ModifierEntry> attrEntries : byAttribute.values()) {
            String descriptionId = attrEntries.get(0).descriptionId();
            String attributeName = attrEntries.get(0).attributeName();
            boolean isKnockbackResistance = descriptionId.equals("attribute.name.generic.knockback_resistance");
            double baseOffset = basePlayerOffset(descriptionId, attrEntries);
            boolean hasBase = baseOffset > 0.0;

            double addValueSum = 0.0;
            double addMultBaseSum = 0.0;
            double addMultTotalFactor = 1.0;
            boolean hasAddValue = false;
            boolean hasAddMultBase = false;
            boolean hasAddMultTotal = false;

            List<SubRow> subRows = new ArrayList<>();
            if (hasBase) {
                subRows.add(new SubRow(" " + formatNumber(baseOffset) + " " + attributeName, BASE_GREEN));
            }

            for (ModifierEntry entry : attrEntries) {
                var mod = entry.modifier();
                double amount = mod.amount();
                var op = mod.operation();
                boolean isBaseEntry = hasBase && op == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE
                    && (mod.is(Item.BASE_ATTACK_DAMAGE_ID)
                        || mod.is(Item.BASE_ATTACK_SPEED_ID)
                        || mod.id().toString().equals("minecraft:base_entity_interaction_range"));
                if (op == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE) {
                    addValueSum += amount;
                    hasAddValue = true;
                    if (isBaseEntry) {
                        double displayedBase = baseOffset + amount;
                        subRows.set(0, new SubRow(" " + formatNumber(displayedBase) + " " + attributeName, BASE_GREEN));
                    } else if (isKnockbackResistance) {
                        double scaled = amount * 100.0;
                        subRows.add(new SubRow(formatSigned(scaled) + "% " + attributeName,
                            amount > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED));
                    } else {
                        subRows.add(new SubRow(formatSigned(amount) + " " + attributeName,
                            amount > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED));
                    }
                } else if (op == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_BASE) {
                    addMultBaseSum += amount;
                    hasAddMultBase = true;
                    double scaled = amount * 100.0;
                    subRows.add(new SubRow(formatSigned(scaled) + "% " + attributeName,
                        amount > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED));
                } else {
                    addMultTotalFactor *= (1.0 + amount);
                    hasAddMultTotal = true;
                    double scaled = amount * 100.0;
                    subRows.add(new SubRow(formatSigned(scaled) + "% " + attributeName,
                        amount > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED));
                }
            }

            boolean merged = subRows.size() > 1;
            if (hasBase || hasAddValue) {
                double total = (baseOffset + addValueSum) * (1.0 + addMultBaseSum) * addMultTotalFactor;
                if (hasBase) {
                    lines.add(List.of(new TooltipText.Segment(
                        " " + formatNumber(total) + " " + attributeName,
                        merged ? MERGED_GOLD : BASE_GREEN)));
                } else if (isKnockbackResistance) {
                    double scaled = total * 100.0;
                    int color = merged ? MERGED_GOLD : (total > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED);
                    lines.add(List.of(new TooltipText.Segment(
                        formatSigned(scaled) + "% " + attributeName, color)));
                } else {
                    int color = merged ? MERGED_GOLD : (total > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED);
                    lines.add(List.of(new TooltipText.Segment(
                        formatSigned(total) + " " + attributeName, color)));
                }
            } else if (hasAddMultBase) {
                double scaled = addMultBaseSum * 100.0;
                int color = merged ? MERGED_GOLD : (addMultBaseSum > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED);
                lines.add(List.of(new TooltipText.Segment(
                    formatSigned(scaled) + "% " + attributeName, color)));
            } else if (hasAddMultTotal) {
                double totalPct = (addMultTotalFactor - 1.0) * 100.0;
                int color = merged ? MERGED_GOLD : (totalPct > 0.0 ? POSITIVE_BLUE : NEGATIVE_RED);
                lines.add(List.of(new TooltipText.Segment(
                    formatSigned(totalPct) + "% " + attributeName, color)));
            }

            if (merged) {
                java.util.Set<String> seenSubRows = new java.util.HashSet<>();
                for (SubRow sub : subRows) {
                    String rowText = sub.text();
                    while (!seenSubRows.add(rowText)) {
                        rowText = rowText + "\u200B";
                    }
                    lines.add(List.of(
                        new TooltipText.Segment(" \u22ee ", HEADER_GRAY),
                        new TooltipText.Segment(rowText, sub.color())
                    ));
                }
            }
        }
        return lines;
    }

    private static double basePlayerOffset(String descriptionId, List<ModifierEntry> entries) {
        if (descriptionId.equals("attribute.name.player.entity_interaction_range")) {
            return 3.0;
        }
        for (ModifierEntry entry : entries) {
            var mod = entry.modifier();
            if (mod.operation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE) {
                if (mod.is(Item.BASE_ATTACK_DAMAGE_ID)) {
                    return 1.0;
                }
                if (mod.is(Item.BASE_ATTACK_SPEED_ID)) {
                    return 4.0;
                }
            }
        }
        return 0.0;
    }

    private static String formatNumber(double value) {
        String formatted = String.format(Locale.ROOT, "%.2f", value);
        while (formatted.contains(".") && (formatted.endsWith("0") || formatted.endsWith("."))) {
            formatted = formatted.substring(0, formatted.length() - 1);
        }
        return formatted.equals("-0") ? "0" : formatted;
    }

    private static String formatSigned(double value) {
        String abs = formatNumber(Math.abs(value));
        return (value >= 0.0 ? "+" : "-") + abs;
    }

    private static String slotHeader(String slot) {
        return switch (slot) {
            case "mainhand" -> "When in Main Hand:";
            case "offhand" -> "When in Off Hand:";
            case "head" -> "When on Head:";
            case "chest" -> "When on Body:";
            case "legs" -> "When on Legs:";
            case "feet" -> "When on Feet:";
            case "body" -> "When on Body:";
            case "armor" -> "When Worn:";
            default -> "When Equipped:";
        };
    }

    static List<List<TooltipText.Segment>> loreLines(ItemStack stack) {
        net.minecraft.world.item.component.ItemLore lore = stack.get(net.minecraft.core.component.DataComponents.LORE);
        if (lore == null || lore.styledLines().isEmpty()) {
            return List.of();
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        for (Component line : lore.styledLines()) {
            lines.addAll(segments(line));
        }
        return List.copyOf(lines);
    }

    static List<List<TooltipText.Segment>> unbreakableLines(ItemStack stack) {
        if (!stack.has(net.minecraft.core.component.DataComponents.UNBREAKABLE)) {
            return List.of();
        }
        return List.of(List.of(new TooltipText.Segment(
            Component.translatable("item.unbreakable").getString(), POSITIVE_BLUE)));
    }

    static List<List<TooltipText.Segment>> containerSummary(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        var container = stack.get(net.minecraft.core.component.DataComponents.CONTAINER);
        if (container != null) {
            appendContainerSummary(lines, "Container Contents",
                () -> java.util.stream.StreamSupport.stream(container.nonEmptyItems().spliterator(), false)
                    .map(net.minecraft.world.item.ItemStackTemplate::create).iterator());
        }
        var bundle = stack.get(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            appendContainerSummary(lines, "Bundle Contents",
                () -> bundle.items().stream().map(net.minecraft.world.item.ItemStackTemplate::create).iterator());
        }
        return List.copyOf(lines);
    }

    private static void appendContainerSummary(List<List<TooltipText.Segment>> lines, String label,
                                               Iterable<ItemStack> contents) {
        java.util.Map<String, String> names = new java.util.LinkedHashMap<>();
        java.util.Map<String, Long> counts = new java.util.LinkedHashMap<>();
        int scanned = 0;
        for (ItemStack contained : contents) {
            if (scanned++ >= 64) {
                break;
            }
            if (contained.isEmpty()) {
                continue;
            }
            String id = String.valueOf(BuiltInRegistries.ITEM.getKey(contained.getItem()));
            String itemName = TooltipText.plain(List.of(List.of(
                new TooltipText.Segment(contained.getHoverName().getString(), -1)))).strip();
            if (itemName.isBlank()) {
                itemName = id;
            }
            names.putIfAbsent(id, itemName.length() > 48 ? itemName.substring(0, 48) : itemName);
            counts.merge(id, (long) contained.getCount(), Long::sum);
        }
        if (counts.isEmpty()) {
            return;
        }
        StringBuilder summary = new StringBuilder();
        int displayed = 0;
        for (var entry : counts.entrySet()) {
            if (displayed >= 6) {
                summary.append(", …");
                break;
            }
            String part = entry.getValue() + " × " + names.get(entry.getKey());
            if (summary.length() + part.length() + (summary.isEmpty() ? 0 : 2) > 440) {
                summary.append(", …");
                break;
            }
            if (!summary.isEmpty()) {
                summary.append(", ");
            }
            summary.append(part);
            displayed++;
        }
        lines.add(List.of(new TooltipText.Segment(label + ": ", 0xAAAAAA),
            new TooltipText.Segment(summary.toString(), 0xFFFFFF)));
    }

    static List<List<TooltipText.Segment>> enchantments(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        for (var entry : EnchantmentHelper.getEnchantmentsForCrafting(stack).entrySet()) {
            Component display = Enchantment.getFullname(entry.getKey(), entry.getIntValue());
            lines.add(List.of(new TooltipText.Segment(display.getString(), 0xAAAAAA)));
        }
        return lines;
    }

    static List<List<TooltipText.Segment>> deepItemData(ItemStack stack) {
        java.util.Map<String, Object> merged = new java.util.LinkedHashMap<>();
        int[] budget = new int[] {512};
        net.minecraft.world.item.component.CustomData data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (data != null) {
            Object parsed = dataValue(data.copyTag(), 0, budget);
            if (parsed instanceof java.util.Map<?, ?> map) {
                for (var entry : map.entrySet()) {
                    merged.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
        }
        try {
            for (var entry : stack.getComponentsPatch().split().added()) {
                if (budget[0] <= 0) {
                    break;
                }
                net.minecraft.core.component.DataComponentType<?> type = entry.type();
                net.minecraft.resources.Identifier id = net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
                if (id == null || "minecraft".equals(id.getNamespace()) || "apotheosis".equals(id.getNamespace())) {
                    continue;
                }
                Object value = encodeComponentValue(type, entry.value(), budget);
                if (value != null && value != com.spunky.chromabridge.DeepItemData.Blob.INSTANCE) {
                    merged.put(id.toString(), value);
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return merged.isEmpty() ? List.of() : com.spunky.chromabridge.DeepItemData.lines(merged);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object encodeComponentValue(net.minecraft.core.component.DataComponentType type, Object value, int[] budget) {
        try {
            com.mojang.serialization.Codec codec = type.codec();
            if (codec != null) {
                var encoded = codec.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, value);
                if (encoded.result().isPresent()) {
                    return dataValue((net.minecraft.nbt.Tag) encoded.result().get(), 0, budget);
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        String text = String.valueOf(value);
        return text.length() <= 240 ? text : com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
    }

    private static Object dataValue(net.minecraft.nbt.Tag tag, int depth, int[] budget) {
        if (tag == null || depth > 5 || budget[0]-- <= 0) {
            return com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
        }
        if (tag instanceof net.minecraft.nbt.CompoundTag compound) {
            java.util.Map<String, Object> values = new java.util.LinkedHashMap<>();
            for (String key : compound.keySet().stream().limit(128).toList()) {
                values.put(key, dataValue(compound.get(key), depth + 1, budget));
            }
            return values;
        }
        if (tag instanceof net.minecraft.nbt.ListTag list) {
            List<Object> values = new ArrayList<>();
            for (int index = 0; index < Math.min(list.size(), 32); index++) {
                values.add(dataValue(list.get(index), depth + 1, budget));
            }
            return values;
        }
        if (tag instanceof net.minecraft.nbt.NumericTag number) {
            return number.box();
        }
        if (tag.getId() == 7 || tag.getId() == 11 || tag.getId() == 12) {
            return com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
        }
        return tag.asString().orElse("");
    }

    static List<List<TooltipText.Segment>> segments(Component component) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        List<TooltipText.Segment> current = new ArrayList<>();
        lines.add(current);
        component.visitUnbounded((style, text) -> {
            TextColor color = style.getColor();
            int rgb = color == null ? -1 : color.getValue() & 0xFFFFFF;
            String[] parts = text.split("\n", -1);
            for (int index = 0; index < parts.length; index++) {
                if (index > 0) {
                    lines.add(new ArrayList<>());
                }
                if (!parts[index].isEmpty()) {
                    lines.get(lines.size() - 1).add(new TooltipText.Segment(parts[index], rgb));
                }
            }
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return lines;
    }

    static List<String> dumpRaw(ItemStack stack, net.minecraft.server.level.ServerPlayer player) {
        String itemId = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        String payload = String.valueOf(stack.getComponents());
        String full = com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "components", payload);
        java.nio.file.Path gameDir = player.level().getServer().getServerDirectory();
        String saved;
        try {
            saved = com.spunky.chromabridge.ItemDumpFormatter.writeDumpFile(gameDir, itemId, full);
        } catch (java.io.IOException failure) {
            saved = "failed (" + failure.getMessage() + ")";
        }
        return com.spunky.chromabridge.ItemDumpFormatter.formatRawLines(itemId, stack.getCount(), "components", payload, saved);
    }

    static String dumpRawFull(ItemStack stack) {
        String itemId = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "components", String.valueOf(stack.getComponents()));
    }
}
