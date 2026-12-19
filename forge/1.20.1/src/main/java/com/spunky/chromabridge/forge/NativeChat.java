package com.spunky.chromabridge.forge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import com.spunky.chromabridge.ItemCard;
import com.spunky.chromabridge.ItemLinkResolver;
import com.spunky.chromabridge.TooltipText;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Compiled (remapped) Minecraft access for chat item links; no reflection. */
final class NativeChat {
    record EquippedStack(ItemStack stack, String location) { }
    record TooltipCapture(List<List<TooltipText.Segment>> lines, boolean fallbackUsed) { }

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
        boolean dcActive = DeceasedCraft.isActive();
        for (EquippedStack equipped : candidateStacks(player)) {
            ItemStack stack = equipped.stack();
            List<String> tooltipLines = TooltipText.plain(tooltip(stack, player)).lines().toList();
            List<String> labels = new ArrayList<>(3);
            labels.add(stack.getHoverName().getString());
            labels.add(stack.getDisplayName().getString());
            if (dcActive) {
                Component resolved = DeceasedCraft.resolveHoverName(stack);
                if (resolved != null) {
                    String resolvedName = resolved.getString().strip();
                    if (!resolvedName.isEmpty()) {
                        labels.add(resolvedName);
                    }
                }
            }
            candidates.add(new ItemLinkResolver.Candidate(
                labels, tooltipLines,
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
        stacks.addAll(player.getInventory().armor);
        stacks.addAll(player.getInventory().items);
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
        if (player != null && net.minecraftforge.fml.ModList.get().isLoaded("curios")) {
            appendAccessories(equipped, seen, player);
        }
        return List.copyOf(equipped);
    }

    private static void appendAccessories(List<EquippedStack> equipped, java.util.Set<ItemStack> seen, Player player) {
        try {
            for (EquippedStack accessory : CuriosLinks.equipped(player)) {
                if (seen.add(accessory.stack())) {
                    equipped.add(accessory);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            if (WARNINGS.getAndIncrement() < 10) {
                LOGGER.log(System.Logger.Level.WARNING, "Curios item-link lookup unavailable", failure);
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
        if (location != null && !DeceasedCraft.isActive()) {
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
        return tooltipCapture(stack, player).lines();
    }

    static TooltipCapture tooltipCapture(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        boolean fallbackUsed = false;
        try {
            for (Component line : stack.getTooltipLines(player, TooltipFlag.Default.NORMAL)) {
                try {
                    lines.addAll(segments(line));
                } catch (Throwable exception) {
                    if (exception instanceof VirtualMachineError vme) {
                        throw vme;
                    }
                    warn("tooltip line", stack, exception);
                }
                if (lines.size() >= MAX_TOOLTIP_LINES) {
                    return new TooltipCapture(new ArrayList<>(lines.subList(0, MAX_TOOLTIP_LINES)), false);
                }
            }
        } catch (Throwable exception) {
            if (exception instanceof VirtualMachineError vme) {
                throw vme;
            }
            // Some mods hook ItemTooltipEvent with client-only classes; fall back to Item.appendHoverText directly.
            warn("tooltip", stack, exception);
            fallbackUsed = true;
            appendHoverTextFallback(stack, player, lines);
        }
        if (lines.size() <= 1) {
            fallbackUsed = true;
            appendHoverTextFallback(stack, player, lines);
        }
        return new TooltipCapture(lines, fallbackUsed);
    }

    private static void appendHoverTextFallback(ItemStack stack, Player player, List<List<TooltipText.Segment>> lines) {
        try {
            List<Component> raw = new ArrayList<>();
            stack.getItem().appendHoverText(stack, player == null ? null : player.level(), raw, TooltipFlag.Default.NORMAL);
            for (Component line : raw) {
                lines.addAll(segments(line));
                if (lines.size() >= MAX_TOOLTIP_LINES) {
                    return;
                }
            }
        } catch (Throwable inner) {
            if (inner instanceof VirtualMachineError vme) {
                throw vme;
            }
            warn("appendHoverText", stack, inner);
        }
    }

    static List<List<TooltipText.Segment>> advancedNetheriteFallback(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"advancednetherite".equals(id.getNamespace())) {
            return List.of();
        }
        String path = id.getPath();
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        String key = null;
        int color = 0x00AA00;
        if (path.endsWith("_sword")) {
            if (path.contains("iron")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.sword.additional_phantom_mob_drop").getString(), 0xAAAAAA)));
            } else if (path.contains("gold")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.sword.additional_piglin_mob_drop").getString(), 0xFFAA00)));
            } else if (path.contains("emerald")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.sword.additional_zombified_piglin_mob_drop").getString(), 0xFFAA00)));
            } else if (path.contains("diamond")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.sword.additional_piglin_mob_drop").getString(), 0xFFAA00)));
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.sword.additional_zombified_piglin_mob_drop").getString(), 0xFFAA00)));
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.sword.additional_enderman_mob_drop").getString(), 0x00AA00)));
            }
            return out;
        } else if (path.endsWith("_pickaxe")) {
            if (path.contains("iron")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.pickaxe.additional_iron_drop").getString(), 0xAAAAAA)));
            } else if (path.contains("gold")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.pickaxe.additional_gold_drop").getString(), 0xFFAA00)));
            } else if (path.contains("emerald")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.pickaxe.additional_emerald_drop").getString(), 0x00AA00)));
            } else if (path.contains("diamond")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.pickaxe.additional_diamond_drop").getString(), 0x55FFFF)));
            }
            return out;
        } else if (path.endsWith("_hoe")) {
            out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.hoe.additional_crop_drops").getString(), 0x00AA00)));
            return out;
        } else if (path.endsWith("_helmet") || path.endsWith("_chestplate") || path.endsWith("_leggings") || path.endsWith("_boots")) {
            if (path.contains("iron")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.armor.phantom_passive").getString(), 0xAAAAAA)));
            } else if (path.contains("gold")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.armor.piglin_passive").getString(), 0xFFAA00)));
            } else if (path.contains("emerald")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.armor.enderman_passive").getString(), 0x00AA00)));
            } else if (path.contains("diamond")) {
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.armor.enderman_passive").getString(), 0x00AA00)));
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.armor.piglin_passive").getString(), 0xFFAA00)));
                out.add(List.of(new TooltipText.Segment(Component.translatable("tooltip.advancednetherite.armor.phantom_passive").getString(), 0xAAAAAA)));
            }
            return out;
        }
        if (key != null) {
            out.add(List.of(new TooltipText.Segment(Component.translatable(key).getString(), color)));
        }
        return out;
    }

    static List<List<TooltipText.Segment>> enchantments(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        for (var entry : EnchantmentHelper.getEnchantments(stack).entrySet()) {
            Component display = entry.getKey().getFullname(entry.getValue());
            lines.add(List.of(new TooltipText.Segment(display.getString(), 0xAAAAAA)));
        }
        return lines;
    }

    static List<List<TooltipText.Segment>> standardDataFallback(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        try {
            lines.addAll(enchantments(stack));
        } catch (RuntimeException | LinkageError exception) {
            warn("enchantments", stack, exception);
        }

        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null) {
            return lines;
        }

        try {
            net.minecraft.nbt.CompoundTag display = tag.getCompound("display");
            net.minecraft.nbt.ListTag lore = display.getList("Lore", net.minecraft.nbt.Tag.TAG_STRING);
            for (int index = 0; index < lore.size(); index++) {
                String json = lore.getString(index);
                Component component = Component.Serializer.fromJson(json);
                lines.addAll(segments(component == null ? Component.literal(json) : component));
            }
        } catch (RuntimeException | LinkageError exception) {
            warn("lore", stack, exception);
        }

        try {
            net.minecraft.nbt.ListTag modifiers = tag.getList("AttributeModifiers", net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int index = 0; index < modifiers.size(); index++) {
                net.minecraft.nbt.CompoundTag modifier = modifiers.getCompound(index);
                String attribute = modifier.getString("AttributeName");
                if (attribute.isBlank()) {
                    attribute = modifier.getString("Attribute");
                }
                if (attribute.isBlank()) {
                    continue;
                }
                String attributeLabel = attribute.substring(attribute.lastIndexOf('.') + 1)
                    .replace('_', ' ');
                StringBuilder label = new StringBuilder();
                for (String word : attributeLabel.split("\\s+")) {
                    if (!word.isEmpty()) {
                        if (label.length() > 0) {
                            label.append(' ');
                        }
                        label.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
                    }
                }
                int operation = modifier.getInt("Operation");
                String operationName = switch (operation) {
                    case 1 -> "multiply base";
                    case 2 -> "multiply total";
                    default -> "add value";
                };
                String slot = modifier.getString("Slot");
                String amount = String.format(java.util.Locale.ROOT, "%.2f", modifier.getDouble("Amount"))
                    .replaceAll("0+$", "").replaceAll("\\.$", "");
                String suffix = slot.isBlank() ? operationName : operationName + ", " + slot;
                lines.add(List.of(new TooltipText.Segment(label + ": ", 0xAAAAAA),
                    new TooltipText.Segment(amount + " (" + suffix + ")", 0xFFFFFF)));
            }
        } catch (RuntimeException | LinkageError exception) {
            warn("attributes", stack, exception);
        }

        if (tag.getBoolean("Unbreakable")) {
            lines.add(List.of(new TooltipText.Segment("Unbreakable", 0x55FFFF)));
        }
        return lines;
    }

    private static final java.util.UUID BASE_ATTACK_DAMAGE_UUID =
        java.util.UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final java.util.UUID BASE_ATTACK_SPEED_UUID =
        java.util.UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");

    static List<List<TooltipText.Segment>> attributeLines(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        try {
            for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                var modifiers = stack.getAttributeModifiers(slot);
                if (modifiers.isEmpty()) {
                    modifiers = stack.getItem().getAttributeModifiers(slot, stack);
                }
                if (modifiers.isEmpty()) {
                    modifiers = stack.getItem().getDefaultAttributeModifiers(slot);
                }
                if (modifiers.isEmpty()) {
                    continue;
                }
                List<List<TooltipText.Segment>> slotLines = new ArrayList<>();
                for (var entry : modifiers.entries()) {
                    var attribute = entry.getKey();
                    var modifier = entry.getValue();
                    double amount = modifier.getAmount();
                    if (amount == 0.0) {
                        continue;
                    }
                    boolean isBase = false;
                    double displayed = amount;
                    if (modifier.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION) {
                        if (BASE_ATTACK_DAMAGE_UUID.equals(modifier.getId())) {
                            displayed += 1.0;
                            int sharpness = EnchantmentHelper.getItemEnchantmentLevel(
                                net.minecraft.world.item.enchantment.Enchantments.SHARPNESS, stack);
                            if (sharpness > 0) {
                                displayed += 0.5 * sharpness + 0.5;
                            }
                            isBase = true;
                        } else if (BASE_ATTACK_SPEED_UUID.equals(modifier.getId())) {
                            displayed += 4.0;
                            isBase = true;
                        }
                    }
                    String attrName = Component.translatable(attribute.getDescriptionId()).getString();
                    if (isBase) {
                        slotLines.add(List.of(new TooltipText.Segment(
                            " " + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(displayed) + " " + attrName, 0x00AA00)));
                    } else {
                        double scaled = modifier.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION
                            ? (attribute.getDescriptionId().equals("attribute.name.generic.knockback_resistance") ? displayed * 10.0 : displayed)
                            : displayed * 100.0;
                        String suffix = modifier.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION
                            && !attribute.getDescriptionId().equals("attribute.name.generic.knockback_resistance") ? "" : "%";
                        String sign = scaled > 0.0 ? "+" : "";
                        int color = scaled > 0.0 ? 0x5555FF : 0xFF5555;
                        slotLines.add(List.of(new TooltipText.Segment(
                            sign + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(scaled) + suffix + " " + attrName, color)));
                    }
                }
                slotLines.sort(java.util.Comparator.comparingInt(l -> { String t = TooltipText.plain(List.of(l)).toLowerCase(java.util.Locale.ROOT); return t.endsWith(" armor") ? 0 : t.endsWith(" armor toughness") ? 1 : t.endsWith(" knockback resistance") ? 2 : t.endsWith(" attack speed") ? 3 : t.endsWith(" attack damage") ? 4 : 5; }));
                if (!slotLines.isEmpty()) {
                    if (slot == net.minecraft.world.entity.EquipmentSlot.MAINHAND
                        && stack.getItem() instanceof net.minecraft.world.item.DiggerItem digger
                        && digger.getTier().getSpeed() > 0.0f) {
                        slotLines.add(List.of(new TooltipText.Segment(
                            " " + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(digger.getTier().getSpeed()) + " Mining Speed", 0x00AA00)));
                    }
                    lines.add(List.of(new TooltipText.Segment(slotHeader(slot), 0xAAAAAA)));
                    lines.addAll(slotLines);
                }
            }
        } catch (RuntimeException | LinkageError exception) {
            warn("attributes", stack, exception);
        }
        return lines;
    }

    static List<List<TooltipText.Segment>> shieldexpFallback(ItemStack stack) {
        if (!(stack.getItem() instanceof net.minecraft.world.item.ShieldItem)
            || !net.minecraftforge.fml.ModList.get().isLoaded("shieldexp")) {
            return List.of();
        }
        double cooldownSeconds = 1.5;
        double parrySeconds = 0.25;
        try {
            Class<?> shieldEvents = Class.forName("org.infernalstudios.shieldexp.events.ShieldEvents",
                false, stack.getItem().getClass().getClassLoader());
            var getShieldValue = shieldEvents.getMethod("getShieldValue", net.minecraft.world.item.Item.class, String.class);
            Object cd = getShieldValue.invoke(null, stack.getItem(), "cooldownTicks");
            if (cd instanceof Number n && n.doubleValue() > 0.0) {
                cooldownSeconds = n.doubleValue() / 20.0;
            }
            Object pw = getShieldValue.invoke(null, stack.getItem(), "parryTicks");
            if (pw instanceof Number n && n.doubleValue() > 0.0) {
                parrySeconds = n.doubleValue() / 20.0;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Fall back to standard shield defaults if ShieldEvents isn't accessible.
        }
        return List.of(
            List.of(new TooltipText.Segment("When used as Shield:", 0xAAAAAA)),
            List.of(new TooltipText.Segment(
                " " + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(cooldownSeconds) + " Cooldown", 0x00AA00)),
            List.of(new TooltipText.Segment(
                " " + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(parrySeconds) + " Parry Window", 0x00AA00))
        );
    }

    private static String slotHeader(net.minecraft.world.entity.EquipmentSlot slot) {
        return switch (slot) {
            case MAINHAND -> "When in Main Hand:";
            case OFFHAND -> "When in Off Hand:";
            case HEAD -> "When on Head:";
            case CHEST -> "When on Body:";
            case LEGS -> "When on Legs:";
            case FEET -> "When on Feet:";
        };
    }

    static List<List<TooltipText.Segment>> deepItemData(ItemStack stack) {
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        return tag == null ? List.of()
            : com.spunky.chromabridge.DeepItemData.lines(dataValue(tag, 0, new int[] {512}));
    }

    private static Object dataValue(net.minecraft.nbt.Tag tag, int depth, int[] budget) {
        if (tag == null || depth > 5 || budget[0]-- <= 0) {
            return com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
        }
        if (tag instanceof net.minecraft.nbt.CompoundTag compound) {
            java.util.Map<String, Object> values = new java.util.LinkedHashMap<>();
            boolean dcActive = DeceasedCraft.isActive();
            for (String key : compound.getAllKeys().stream().limit(128).toList()) {
                if (key.replaceAll("[^A-Za-z0-9]", "").equalsIgnoreCase("custommodeldata")) {
                    continue;
                }
                if (dcActive && DeceasedCraft.suppressesNbtKey(key)) {
                    continue;
                }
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

    static List<String> dumpRaw(ItemStack stack, net.minecraft.server.level.ServerPlayer player) {
        String itemId = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        String payload = (stack.getTag() == null ? "{}" : stack.getTag().toString());
        List<String> snapshot = dump(stack, player);
        String full = String.join("\n", snapshot) + "\n\n"
            + com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "nbt", payload);
        java.nio.file.Path gameDir = player.server.getServerDirectory().toPath();
        String saved;
        try {
            saved = com.spunky.chromabridge.ItemDumpFormatter.writeDumpFile(gameDir, itemId, full);
        } catch (java.io.IOException failure) {
            saved = "failed (" + failure.getMessage() + ")";
        }
        List<String> out = new ArrayList<>(snapshot);
        out.addAll(com.spunky.chromabridge.ItemDumpFormatter.formatRawLines(itemId, stack.getCount(), "nbt", payload, saved));
        return out;
    }

    static String dumpRawFull(ItemStack stack) {
        String itemId = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "nbt", (stack.getTag() == null ? "{}" : stack.getTag().toString()));
    }
}
