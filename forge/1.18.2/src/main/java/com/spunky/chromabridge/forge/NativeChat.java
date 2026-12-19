package com.spunky.chromabridge.forge;

import com.spunky.chromabridge.ItemCard;
import com.spunky.chromabridge.ItemLinkResolver;
import com.spunky.chromabridge.TooltipText;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Compiled (remapped) Minecraft access for chat item links; no reflection. */
final class NativeChat {
    private static final int MAX_NODES = 4096;
    private static final int MAX_TOOLTIP_LINES = com.spunky.chromabridge.TooltipMerge.MAX_LINES;
    private static final int BASE_GREEN = 0x55FF55;
    private static final int MERGED_GOLD = 0xFFFF55;
    private static final int POSITIVE_BLUE = 0x5555FF;
    private static final int NEGATIVE_RED = 0xFF5555;
    private static final int HEADER_GRAY = 0xAAAAAA;
    private static final UUID BASE_ATTACK_DAMAGE_UUID = UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final UUID BASE_ATTACK_SPEED_UUID = UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");
    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private static final java.util.concurrent.atomic.AtomicInteger WARNINGS = new java.util.concurrent.atomic.AtomicInteger();
    private static final List<String> VANILLA_ENCHANTMENT_ORDER = List.of(
        "minecraft:sharpness",
        "minecraft:smite",
        "minecraft:bane_of_arthropods",
        "minecraft:sweeping",
        "minecraft:fire_aspect",
        "minecraft:knockback",
        "minecraft:looting",
        "minecraft:efficiency",
        "minecraft:silk_touch",
        "minecraft:fortune",
        "minecraft:power",
        "minecraft:punch",
        "minecraft:flame",
        "minecraft:infinity",
        "minecraft:protection",
        "minecraft:fire_protection",
        "minecraft:feather_falling",
        "minecraft:blast_protection",
        "minecraft:projectile_protection",
        "minecraft:respiration",
        "minecraft:aqua_affinity",
        "minecraft:thorns",
        "minecraft:depth_strider",
        "minecraft:frost_walker",
        "minecraft:soul_speed",
        "minecraft:luck_of_the_sea",
        "minecraft:lure",
        "minecraft:loyalty",
        "minecraft:impaling",
        "minecraft:riptide",
        "minecraft:channeling",
        "minecraft:multishot",
        "minecraft:quick_charge",
        "minecraft:piercing",
        "minecraft:unbreaking",
        "minecraft:mending",
        "minecraft:binding_curse",
        "minecraft:vanishing_curse"
    );

    private record ModifierEntry(
        String descriptionId,
        String attributeName,
        AttributeModifier modifier
    ) { }

    private record SubRow(String text, int color) { }

    private NativeChat() {
    }

    static List<ItemCard> cards(Component chat, String rawText, Player player) {
        Component body = messageBody(chat, rawText);
        if (!hasLabel(body, rawText)) {
            return List.of();
        }
        List<ItemCard> linked = new ArrayList<>();
        List<ItemCard> textCards = new ArrayList<>();
        walk(body, player, linked, textCards);
        return ItemLinkResolver.resolve(linked, texts(body, rawText), candidates(player), textCards);
    }

    private static Component messageBody(Component chat, String rawText) {
        if (chat instanceof net.minecraft.network.chat.TranslatableComponent tc
            && tc.getKey().startsWith("chat.type.")
            && tc.getArgs().length >= 2
            && tc.getArgs()[1] instanceof Component bodyComponent) {
            return bodyComponent;
        }
        if (chat != null && rawText != null && !rawText.isEmpty() && !chat.getSiblings().isEmpty()) {
            String full = chat.getString();
            int bodyStart = full.lastIndexOf(rawText);
            if (bodyStart > 0) {
                net.minecraft.network.chat.TextComponent bodyOnly = new net.minecraft.network.chat.TextComponent("");
                int cursor = chat.getContents().length();
                for (Component sibling : chat.getSiblings()) {
                    String sibText = sibling.getString();
                    if (cursor + sibText.length() > bodyStart) {
                        bodyOnly.append(sibling);
                    }
                    cursor += sibText.length();
                }
                if (!bodyOnly.getSiblings().isEmpty()) {
                    return bodyOnly;
                }
            }
        }
        return chat;
    }

    static String locale(net.minecraft.server.level.ServerPlayer player, String fallback) {
        return com.spunky.chromabridge.BridgeTranslations.selectLocale(player.getLanguage(), fallback);
    }

    static String announcedTitle(net.minecraft.advancements.DisplayInfo display) {
        return display != null && display.shouldAnnounceChat() ? display.getTitle().getString().strip() : "";
    }

    static String displayName(net.minecraft.server.level.ServerPlayer player) {
        return com.spunky.chromabridge.PlayerNames.display(player.getDisplayName().getString(),
            player.getGameProfile().getName());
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
                hovers.add(String.valueOf(hover.getAction()));
            }
            pending.addAll(children(component));
        }
        List<String> names = new ArrayList<>();
        for (ItemStack stack : inventory(player)) {
            names.add(stack.getHoverName().getString());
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
            if (hover != null) {
                if (hover.getAction() == HoverEvent.Action.SHOW_ITEM) {
                    HoverEvent.ItemStackInfo info = hover.getValue(HoverEvent.Action.SHOW_ITEM);
                    ItemStack stack = info == null ? ItemStack.EMPTY : info.getItemStack();
                    if (!stack.isEmpty()) {
                        ItemCard card = card(stack, player);
                        if (card != null) {
                            linked.add(card);
                        }
                    }
                } else if (hover.getAction() == HoverEvent.Action.SHOW_TEXT) {
                    Component tip = hover.getValue(HoverEvent.Action.SHOW_TEXT);
                    if (tip != null) {
                        String label = component.getString().strip();
                        if (label.length() > 2 && label.startsWith("[") && label.endsWith("]")) {
                            textCards.add(textCard(label, tip));
                        }
                        pending.addFirst(tip);
                    }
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
        if (component instanceof TranslatableComponent translatable) {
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
        for (ItemStack stack : inventory(player)) {
            List<String> tooltipLines = TooltipText.plain(tooltip(stack, player)).lines().toList();
            candidates.add(new ItemLinkResolver.Candidate(
                List.of(stack.getHoverName().getString(), stack.getDisplayName().getString()), tooltipLines,
                () -> card(stack, player)));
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
        stacks.addAll(player.getInventory().armor);
        stacks.addAll(player.getInventory().items);
        CuriosItems.equipped(player).stream().map(CuriosItems.Equipped::stack).forEach(stacks::add);
        for (int slot = 0; slot < player.getEnderChestInventory().getContainerSize(); slot++) {
            stacks.add(player.getEnderChestInventory().getItem(slot));
        }
        player.containerMenu.slots.forEach(slot -> stacks.add(slot.getItem()));
        stacks.removeIf(ItemStack::isEmpty);
        return stacks;
    }

    static ItemCard card(ItemStack stack, Player player) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        try {
            ItemInspector.Inspection inspection = ItemInspector.inspect(stack, player);
            List<List<TooltipText.Segment>> lines = new ArrayList<>(inspection.lines());
            CuriosItems.Equipped equipped = null;
            try {
                equipped = CuriosItems.findEquipped(player, stack);
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError vme) {
                    throw vme;
                }
            }
            if (equipped != null && (VaultHunters.isVaultItem(stack) || !DawnCraft.isActive())) {
                String label = equipped.cosmetic() ? "Curios Cosmetic Slot: " : "Curios Slot: ";
                lines.add(List.of(new TooltipText.Segment(label, HEADER_GRAY),
                    new TooltipText.Segment(equipped.slot(), 0xFFFFFF),
                    new TooltipText.Segment(" #" + (equipped.index() + 1), HEADER_GRAY)));
            }
            return new ItemCard(inspection.name().getString().strip(), String.valueOf(Registry.ITEM.getKey(stack.getItem())),
                stack.getCount(), inspection.rarityName(), inspection.rgb(), List.of(),
                TooltipText.plain(lines), TooltipText.ansi(lines));
        } catch (Throwable exception) {
            if (exception instanceof VirtualMachineError vme) {
                throw vme;
            }
            LOGGER.log(System.Logger.Level.WARNING,
                "Failed to build full item card for " + stack.getItem() + "; falling back to minimal card", exception);
            String fallbackTitle;
            try {
                fallbackTitle = stack.getHoverName().getString().strip();
            } catch (Throwable ignored) {
                fallbackTitle = String.valueOf(Registry.ITEM.getKey(stack.getItem()));
            }
            List<List<TooltipText.Segment>> fallbackLines = List.of(
                List.of(new TooltipText.Segment(fallbackTitle, 0xFFFFFF)));
            return new ItemCard(fallbackTitle, String.valueOf(Registry.ITEM.getKey(stack.getItem())),
                stack.getCount(), "Common", 0xFFFFFF, List.of(),
                TooltipText.plain(fallbackLines), TooltipText.ansi(fallbackLines));
        }
    }

    private static ItemCard textCard(String label, Component tip) {
        List<List<TooltipText.Segment>> lines = segments(tip);
        int rgb = lines.isEmpty() || lines.get(0).isEmpty() ? 0xFFFFFF : Math.max(0, lines.get(0).get(0).rgb());
        return new ItemCard(label.substring(1, label.length() - 1).strip(), "chat:hover", 1, "", rgb,
            List.of(), TooltipText.plain(lines), TooltipText.ansi(lines));
    }

    record TooltipCapture(List<List<TooltipText.Segment>> lines, boolean fallbackUsed) { }

    static List<List<TooltipText.Segment>> tooltip(ItemStack stack, Player player) {
        return tooltipCapture(stack, player).lines();
    }

    static TooltipCapture tooltipCapture(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        try {
            for (Component line : stack.getTooltipLines(player, TooltipFlag.Default.NORMAL)) {
                lines.addAll(segments(line));
                if (lines.size() >= MAX_TOOLTIP_LINES) {
                    return new TooltipCapture(new ArrayList<>(lines.subList(0, MAX_TOOLTIP_LINES)), false);
                }
            }
            return new TooltipCapture(lines, false);
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
            LOGGER.log(System.Logger.Level.DEBUG,
                "Tooltip unavailable for " + stack.getItem() + "; falling back to appendHoverText and item data");
            if (!VaultHunters.isVaultItem(stack)) {
                lines.addAll(segments(styledHoverName(stack)));
            }
            appendHoverTextFallback(stack, player, lines);
            return new TooltipCapture(lines, true);
        }
    }

    static Component styledHoverName(ItemStack stack) {
        net.minecraft.network.chat.MutableComponent title =
            new net.minecraft.network.chat.TextComponent("").append(stack.getHoverName());
        try {
            if (stack.hasCustomHoverName()) {
                title = title.withStyle(net.minecraft.ChatFormatting.ITALIC);
            }
            Rarity rarity = stack.getRarity();
            if (rarity != null) {
                title = title.withStyle(rarity.getStyleModifier());
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return title;
    }

    private static void appendHoverTextFallback(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        List<Component> raw = new ArrayList<>();
        try {
            stack.getItem().appendHoverText(stack, player == null ? null : player.level, raw, TooltipFlag.Default.NORMAL);
        } catch (Throwable inner) {
            if (inner instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        for (Component line : raw) {
            if (line == null) {
                continue;
            }
            lines.addAll(segments(line));
            if (lines.size() >= MAX_TOOLTIP_LINES) {
                return;
            }
        }
    }

    static List<List<TooltipText.Segment>> attributeLines(ItemStack stack) {
        return attributeLines(stack, null);
    }

    static List<List<TooltipText.Segment>> attributeLines(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        boolean vaultItem = VaultHunters.isVaultItem(stack);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            com.google.common.collect.Multimap<Attribute, AttributeModifier> modifiers = null;
            try {
                modifiers = stack.getAttributeModifiers(slot);
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError vme) {
                    throw vme;
                }
            }
            if (modifiers == null || modifiers.isEmpty()) {
                try {
                    modifiers = stack.getItem().getAttributeModifiers(slot, stack);
                } catch (Throwable failure) {
                    if (failure instanceof VirtualMachineError vme) {
                        throw vme;
                    }
                }
            }
            if (modifiers == null || modifiers.isEmpty()) {
                try {
                    modifiers = stack.getItem().getDefaultAttributeModifiers(slot);
                } catch (Throwable failure) {
                    if (failure instanceof VirtualMachineError vme) {
                        throw vme;
                    }
                }
            }
            List<List<TooltipText.Segment>> slotLines = new ArrayList<>();
            if (modifiers != null && !modifiers.isEmpty()) {
                List<ModifierEntry> slotEntries = new ArrayList<>();
                java.util.Set<String> seen = new java.util.LinkedHashSet<>();
                for (var entry : modifiers.entries()) {
                    Attribute attribute = entry.getKey();
                    AttributeModifier modifier = entry.getValue();
                    if (modifier.getAmount() == 0.0) {
                        continue;
                    }
                    String descriptionId = attribute.getDescriptionId();
                    String identity = slot.getName() + "|" + descriptionId + "|" + modifier.getId()
                        + "|" + modifier.getAmount() + "|" + modifier.getOperation();
                    if (!seen.add(identity)) {
                        continue;
                    }
                    String name = cleanAttributeName(descriptionId, new TranslatableComponent(descriptionId).getString());
                    slotEntries.add(new ModifierEntry(descriptionId, name, modifier));
                }
                slotLines.addAll(renderSlotAttributes(slotEntries, player, vaultItem));
            }
            if (!slotLines.isEmpty()) {
                lines.add(List.of(new TooltipText.Segment(slotHeader(slot.getName()), HEADER_GRAY)));
                lines.addAll(slotLines);
            }
        }
        return List.copyOf(lines);
    }

    private static String cleanAttributeName(String descriptionId, String translated) {
        String raw = (translated == null || translated.isBlank() || translated.equals(descriptionId))
            ? descriptionId
            : translated;
        if (raw.contains(".")) {
            String key = raw;
            for (String prefix : new String[]{"attribute.name.generic.", "attribute.name.", "attribute."}) {
                if (key.startsWith(prefix)) {
                    key = key.substring(prefix.length());
                    break;
                }
            }
            if (key.contains(".")) {
                key = key.substring(key.lastIndexOf('.') + 1);
            }
            if ("healing_max".equals(key)) {
                return "Healing Max";
            }
            String[] words = key.replace('_', ' ').split("\\s+");
            StringBuilder out = new StringBuilder();
            for (String word : words) {
                if (word.isEmpty()) {
                    continue;
                }
                if (out.length() > 0) {
                    out.append(' ');
                }
                out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
            return out.isEmpty() ? raw : out.toString();
        }
        return "Name Generic Healing Max".equals(raw) ? "Healing Max"
            : raw.startsWith("Name Generic ") ? raw.substring("Name Generic ".length())
            : raw;
    }

    private static List<List<TooltipText.Segment>> renderSlotAttributes(
        List<ModifierEntry> entries, Player player, boolean vaultItem
    ) {
        java.util.Map<String, List<ModifierEntry>> byAttribute = new java.util.LinkedHashMap<>();
        for (ModifierEntry entry : entries) {
            byAttribute.computeIfAbsent(entry.descriptionId(), key -> new ArrayList<>()).add(entry);
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        for (List<ModifierEntry> attrEntries : byAttribute.values()) {
            String descriptionId = attrEntries.get(0).descriptionId();
            String attributeName = attrEntries.get(0).attributeName();
            boolean isKnockbackResistance = descriptionId.equals("attribute.name.generic.knockback_resistance");
            double baseOffset = basePlayerOffset(attrEntries, player, vaultItem);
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
                AttributeModifier mod = entry.modifier();
                double amount = mod.getAmount();
                AttributeModifier.Operation op = mod.getOperation();
                boolean isBaseEntry = hasBase && op == AttributeModifier.Operation.ADDITION
                    && (BASE_ATTACK_DAMAGE_UUID.equals(mod.getId())
                        || BASE_ATTACK_SPEED_UUID.equals(mod.getId()));
                if (op == AttributeModifier.Operation.ADDITION) {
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
                } else if (op == AttributeModifier.Operation.MULTIPLY_BASE) {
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
                for (SubRow sub : subRows) {
                    lines.add(List.of(
                        new TooltipText.Segment(" \u22ee ", HEADER_GRAY),
                        new TooltipText.Segment(sub.text(), sub.color())
                    ));
                }
            }
        }
        return lines;
    }

    private static double basePlayerOffset(List<ModifierEntry> entries, Player player, boolean vaultItem) {
        for (ModifierEntry entry : entries) {
            AttributeModifier mod = entry.modifier();
            if (mod.getOperation() == AttributeModifier.Operation.ADDITION) {
                if (BASE_ATTACK_DAMAGE_UUID.equals(mod.getId())) {
                    if (!vaultItem && player != null) {
                        try {
                            return player.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
                        } catch (Throwable ignored) {
                        }
                    }
                    return 1.0;
                }
                if (BASE_ATTACK_SPEED_UUID.equals(mod.getId())) {
                    if (!vaultItem && player != null) {
                        try {
                            return player.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED);
                        } catch (Throwable ignored) {
                        }
                    }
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
            default -> "When Equipped:";
        };
    }

    static List<List<TooltipText.Segment>> unbreakableLines(ItemStack stack) {
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null || !tag.getBoolean("Unbreakable")) {
            return List.of();
        }
        return List.of(List.of(new TooltipText.Segment(
            new TranslatableComponent("item.unbreakable").getString(), POSITIVE_BLUE)));
    }

    static List<List<TooltipText.Segment>> enchantments(ItemStack stack) {
        List<java.util.Map.Entry<Enchantment, Integer>> sorted =
            new ArrayList<>(EnchantmentHelper.getEnchantments(stack).entrySet());
        sorted.sort(java.util.Comparator
            .comparingInt((java.util.Map.Entry<Enchantment, Integer> entry) ->
                enchantmentOrderIndex(entry.getKey()))
            .thenComparing(entry -> String.valueOf(Registry.ENCHANTMENT.getKey(entry.getKey()))));
        List<List<TooltipText.Segment>> lines = new ArrayList<>(sorted.size());
        for (var entry : sorted) {
            Component display = entry.getKey().getFullname(entry.getValue());
            lines.add(List.of(new TooltipText.Segment(display.getString(), HEADER_GRAY)));
        }
        return lines;
    }

    private static int enchantmentOrderIndex(Enchantment enchantment) {
        String id = String.valueOf(Registry.ENCHANTMENT.getKey(enchantment));
        int vanillaIndex = VANILLA_ENCHANTMENT_ORDER.indexOf(id);
        return vanillaIndex >= 0 ? vanillaIndex : VANILLA_ENCHANTMENT_ORDER.size();
    }

    static List<List<TooltipText.Segment>> deepItemData(ItemStack stack) {
        return deepItemData(stack, null);
    }

    static List<List<TooltipText.Segment>> deepItemData(ItemStack stack, Player player) {
        String itemId = String.valueOf(Registry.ITEM.getKey(stack.getItem()));
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag != null && !VaultHunters.isVaultItem(stack)) {
            net.minecraft.nbt.CompoundTag filtered = tag.copy();
            for (String key : new ArrayList<>(filtered.getAllKeys())) {
                if (DawnCraft.suppressesNbtKey(key)) {
                    filtered.remove(key);
                }
            }
            tag = filtered.isEmpty() ? null : filtered;
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>(com.spunky.chromabridge.DeepItemData.lines(
            tag == null ? null : dataValue(tag, 0, new int[] {512}), itemId));
        appendRefinedStorageDiskLines(stack, itemId, player, lines);
        return lines;
    }

    private static void appendRefinedStorageDiskLines(
        ItemStack stack, String itemId, Player player, List<List<TooltipText.Segment>> lines) {
        if (!itemId.startsWith("refinedstorage:")
            || (!itemId.endsWith("_storage_disk") && !itemId.endsWith("_fluid_storage_disk"))) {
            return;
        }
        if (!(player != null && player.level instanceof net.minecraft.server.level.ServerLevel serverLevel)) {
            return;
        }
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null || !tag.hasUUID("Id")) {
            return;
        }
        try {
            Class<?> apiClass = Class.forName("com.refinedmods.refinedstorage.apiimpl.API");
            Object api = apiClass.getMethod("instance").invoke(null);
            Object manager = api.getClass()
                .getMethod("getStorageDiskManager", net.minecraft.server.level.ServerLevel.class)
                .invoke(api, serverLevel);
            if (manager == null) {
                return;
            }
            Object disk = manager.getClass().getMethod("get", UUID.class).invoke(manager, tag.getUUID("Id"));
            if (disk == null) {
                return;
            }
            int stored = ((Number) disk.getClass().getMethod("getStored").invoke(disk)).intValue();
            int capacity = ((Number) disk.getClass().getMethod("getCapacity").invoke(disk)).intValue();
            String value = capacity < 0
                ? String.format(java.util.Locale.ROOT, "%,d", stored)
                : String.format(java.util.Locale.ROOT, "%,d / %,d", stored, capacity);
            lines.add(List.of(
                new TooltipText.Segment("Stored: ", HEADER_GRAY),
                new TooltipText.Segment(value, 0xFFFFFF)
            ));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
    }

    private static Object dataValue(net.minecraft.nbt.Tag tag, int depth, int[] budget) {
        if (tag == null || depth > 5 || budget[0]-- <= 0) {
            return com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
        }
        if (tag instanceof net.minecraft.nbt.CompoundTag compound) {
            java.util.Map<String, Object> values = new java.util.LinkedHashMap<>();
            for (String key : compound.getAllKeys().stream().limit(128).toList()) {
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
            return number.getAsNumber();
        }
        if (tag.getId() == 7 || tag.getId() == 11 || tag.getId() == 12) {
            return com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
        }
        return tag.getAsString();
    }

    private static int rgb(Style nameStyle, List<List<TooltipText.Segment>> lines, Rarity rarity) {
        TextColor color = nameStyle.getColor();
        if (color != null) {
            return color.getValue() & 0xFFFFFF;
        }
        if (!lines.isEmpty() && !lines.get(0).isEmpty() && lines.get(0).get(0).rgb() >= 0) {
            return lines.get(0).get(0).rgb();
        }
        Integer vanilla = rarity.color.getColor();
        return vanilla == null ? 0xFFFFFF : vanilla & 0xFFFFFF;
    }

    static void warn(String part, ItemStack stack, Throwable failure) {
        if (WARNINGS.getAndIncrement() < 10) {
            LOGGER.log(System.Logger.Level.WARNING,
                "Item card " + part + " unavailable for " + stack.getItem() + "; continuing with what could be read", failure);
        }
    }

    static List<List<TooltipText.Segment>> segments(Component component) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        List<TooltipText.Segment> current = new ArrayList<>();
        lines.add(current);
        component.visit((style, text) -> {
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

    private static String capitalized(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    static List<String> dumpRaw(ItemStack stack, net.minecraft.server.level.ServerPlayer player) {
        String itemId = String.valueOf(net.minecraft.core.Registry.ITEM.getKey(stack.getItem()));
        String payload = (stack.getTag() == null ? "{}" : stack.getTag().toString());
        String full = com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "nbt", payload);
        java.nio.file.Path gameDir = player.server.getServerDirectory().toPath();
        String saved;
        try {
            saved = com.spunky.chromabridge.ItemDumpFormatter.writeDumpFile(gameDir, itemId, full);
        } catch (java.io.IOException failure) {
            saved = "failed (" + failure.getMessage() + ")";
        }
        return com.spunky.chromabridge.ItemDumpFormatter.formatRawLines(itemId, stack.getCount(), "nbt", payload, saved);
    }

    static String dumpRawFull(ItemStack stack) {
        String itemId = String.valueOf(net.minecraft.core.Registry.ITEM.getKey(stack.getItem()));
        return com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "nbt", (stack.getTag() == null ? "{}" : stack.getTag().toString()));
    }
}
