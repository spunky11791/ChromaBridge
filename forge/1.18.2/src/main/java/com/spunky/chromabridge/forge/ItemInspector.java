package com.spunky.chromabridge.forge;

import com.spunky.chromabridge.ItemRarity;
import com.spunky.chromabridge.TooltipMerge;
import com.spunky.chromabridge.TooltipText;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

/** Collects everything a dedicated server can know about a stack: tooltip, mod data, rarity and colour. */
final class ItemInspector {
    record Inspection(Component name, List<List<TooltipText.Segment>> lines, String rarityName, int rgb) { }

    private ItemInspector() {
    }

    static Inspection inspect(ItemStack stack, Player player) {
        Component name = name(stack);
        boolean vaultItem = VaultHunters.isVaultItem(stack);

        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        boolean tooltipFallbackUsed = false;
        boolean cardItem = vaultItem && VaultHunters.isCardItem(stack);
        boolean cardDeckItem = vaultItem && VaultHunters.isCardDeck(stack);
        boolean deckSocketItem = vaultItem && VaultHunters.isDeckSocketItem(stack);
        boolean companionRelicItem = vaultItem && VaultHunters.isCompanionRelic(stack);
        boolean crystalItem = vaultItem && VaultHunters.isVaultCrystal(stack);
        boolean etchingItem = vaultItem && VaultHunters.isEtchingItem(stack);
        boolean specializedVaultItem = cardItem || cardDeckItem || deckSocketItem || companionRelicItem || crystalItem;
        List<Component> etchingLines = etchingItem ? VaultHunters.etchingTooltip(stack) : List.of();
        List<Component> vaultLines = (specializedVaultItem || etchingItem) ? List.of() : VaultHunters.gearTooltip(stack, player);
        if (cardItem) {
            appendSpecializedTooltip(lines, stack, VaultHunters.cardTooltip(stack, player));
        } else if (cardDeckItem) {
            appendSpecializedTooltip(lines, stack, VaultHunters.cardDeckTooltip(stack, player));
        } else if (deckSocketItem) {
            appendSpecializedTooltip(lines, stack, VaultHunters.deckSocketTooltip(stack));
        } else if (companionRelicItem) {
            appendSpecializedTooltip(lines, stack, VaultHunters.companionRelicTooltip(stack));
        } else if (crystalItem) {
            appendSpecializedTooltip(lines, stack, VaultHunters.crystalTooltip(stack, player));
        } else if (etchingItem) {
            for (Component line : etchingLines) {
                lines.addAll(NativeChat.segments(line));
            }
            if (lines.isEmpty()) {
                lines = NativeChat.segments(name);
            }
        } else if (vaultLines != null && !vaultLines.isEmpty()) {
            for (Component line : vaultLines) {
                lines.addAll(NativeChat.segments(line));
            }
        } else {
            NativeChat.TooltipCapture capture = NativeChat.tooltipCapture(stack, player);
            lines = new ArrayList<>(capture.lines());
            tooltipFallbackUsed = capture.fallbackUsed();
        }
        boolean hasVisibleTooltipDetails = lines.stream()
            .anyMatch(line -> !TooltipText.plain(List.of(line)).isBlank());
        if (lines.isEmpty()) {
            lines = NativeChat.segments(name);
        }

        boolean dawnCraftActive = !vaultItem && DawnCraft.isActive();
        boolean specialized = specializedVaultItem || etchingItem;
        ArrayList<List<TooltipText.Segment>> extra = new ArrayList<>();
        if (vaultItem && !specialized) {
            for (Component line : VaultHunters.pouchTooltip(stack)) {
                extra.addAll(NativeChat.segments(line));
            }
            if (!hasVisibleTooltipDetails) {
                for (Component line : VaultHunters.attributeTooltip(stack)) {
                    extra.addAll(NativeChat.segments(line));
                }
            }
            for (Component line : VaultHunters.specialTooltip(stack, player)) {
                extra.addAll(NativeChat.segments(line));
            }
            for (Component line : VaultHunters.companionTooltip(stack)) {
                extra.addAll(NativeChat.segments(line));
            }
            for (Component line : VaultHunters.charmPrefixTooltip(stack)) {
                extra.addAll(NativeChat.segments(line));
            }
        }
        if (!dawnCraftActive && !specialized) {
            lines = TooltipMerge.merge(lines, extra);
        }
        if (vaultItem) {
            lines = styleCompanionLines(lines);
        } else if (dawnCraftActive) {
            try {
                lines = DawnCraft.applyClientTooltipPipeline(stack, player, lines, tooltipFallbackUsed);
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError vme) {
                    throw vme;
                }
            }
        } else {
            try {
                lines = TooltipMerge.merge(lines, NativeChat.deepItemData(stack, player));
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError vme) {
                    throw vme;
                }
            }
        }
        lines = highlightZeroCraftingPotential(lines);

        Rarity vanilla = vanillaRarity(stack);
        int vanillaRgb = resolveVanillaRarityRgb(vanilla);
        VaultHunters.Result vault = vaultItem ? VaultHunters.rarity(stack) : null;
        DawnCraft.RarityResult dcRarity = null;
        if (!vaultItem) {
            try {
                dcRarity = DawnCraft.rarity(stack);
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError vme) {
                    throw vme;
                }
            }
        }
        Integer customNameRgb = nameColor(name);
        String modRarityName = vault != null ? vault.name() : (dcRarity == null ? null : dcRarity.name());
        Integer modRarityRgb = null;
        if (vault != null && vault.rgb() >= 0) {
            modRarityRgb = Integer.valueOf(vault.rgb());
        } else if (dcRarity != null) {
            modRarityRgb = Integer.valueOf(dcRarity.rgb());
        }
        ItemRarity.Result resolvedRarity = ItemRarity.resolve(modRarityName,
            modRarityRgb, nameColor(name, lines),
            vanilla == null ? "COMMON" : vanilla.name(), vanillaRgb, vaultItem);
        ItemRarity.Result rarity = (!vaultItem && modRarityRgb != null)
            ? resolvedRarity
            : (customNameRgb == null ? resolvedRarity
                : new ItemRarity.Result(resolvedRarity.name(), customNameRgb));
        int rarityRgb = modRarityRgb != null ? modRarityRgb : resolvedRarity.rgb();
        if (!specializedVaultItem && !dawnCraftActive) {
            if (VaultHunters.isVaultCharm(stack)
                && lines.stream().noneMatch(line -> TooltipText.plain(List.of(line)).strip()
                    .toLowerCase(Locale.ROOT).startsWith("crafting potential"))) {
                lines = withRarityAtStart(lines, rarity.name(), rarityRgb);
            } else {
                lines = withRarityAfterCraftingPotential(lines, rarity.name(), rarityRgb);
            }
        }
        if (!dawnCraftActive) {
            List<List<TooltipText.Segment>> enchantments = List.of();
            try {
                enchantments = NativeChat.enchantments(stack);
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError vme) {
                    throw vme;
                }
            }
            if (!enchantments.isEmpty()) {
                if (vaultItem) {
                    List<String> enchantmentText = enchantments.stream()
                        .map(line -> TooltipText.plain(List.of(line))).toList();
                    lines = new ArrayList<>(lines);
                    lines.removeIf(line -> enchantmentText.contains(TooltipText.plain(List.of(line))));
                    lines = TooltipMerge.merge(lines, enchantments);
                } else {
                    lines = TooltipMerge.merge(lines, enchantments);
                }
            }
            if (!specializedVaultItem && !etchingItem) {
                List<List<TooltipText.Segment>> attributes = List.of();
                try {
                    attributes = NativeChat.attributeLines(stack, player);
                } catch (Throwable failure) {
                    if (failure instanceof VirtualMachineError vme) {
                        throw vme;
                    }
                }
                if (!attributes.isEmpty()) {
                    lines = TooltipMerge.merge(lines, attributes);
                }
                if (!vaultItem) {
                    try {
                        List<List<TooltipText.Segment>> unbreakable = NativeChat.unbreakableLines(stack);
                        if (!unbreakable.isEmpty()) {
                            lines = TooltipMerge.merge(lines, unbreakable);
                        }
                    } catch (Throwable failure) {
                        if (failure instanceof VirtualMachineError vme) {
                            throw vme;
                        }
                    }
                    lines = stripClientShiftPrompts(lines);
                }
            }
        }
        return new Inspection(name, lines, rarity.name(), rarity.rgb());
    }

    static List<List<TooltipText.Segment>> styleCompanionLines(
        List<List<TooltipText.Segment>> lines
    ) {
        List<List<TooltipText.Segment>> result = new ArrayList<>(lines.size() + 1);
        boolean nextIsModifierValue = false;
        for (List<TooltipText.Segment> line : lines) {
            String raw = TooltipText.plain(List.of(line));
            String stripped = raw.strip();
            String lower = stripped.toLowerCase(Locale.ROOT);
            if (lower.startsWith("series:")) {
                nextIsModifierValue = false;
                String value = stripped.substring("series:".length()).strip();
                List<TooltipText.Segment> styled = new ArrayList<>();
                styled.add(new TooltipText.Segment("Series: ", 0xFFFFFF));
                if (!value.isEmpty()) {
                    int rgb = line.stream()
                        .filter(segment -> !segment.text().strip().equalsIgnoreCase("series:"))
                        .mapToInt(TooltipText.Segment::rgb)
                        .filter(color -> color >= 0)
                        .findFirst().orElse(0xB0C0FA);
                    styled.add(new TooltipText.Segment(value, rgb));
                }
                result.add(List.copyOf(styled));
                continue;
            }
            if (lower.startsWith("temporal modifier:")) {
                nextIsModifierValue = false;
                String value = stripped.substring("temporal modifier:".length()).strip();
                result.add(List.of(new TooltipText.Segment("Temporal Modifier", 0x55FFFF)));
                if (!value.isEmpty()) {
                    int rgb = line.stream()
                        .filter(segment -> !segment.text().strip().equalsIgnoreCase("temporal modifier:"))
                        .mapToInt(TooltipText.Segment::rgb)
                        .filter(color -> color >= 0)
                        .findFirst().orElse(0xFF55FF);
                    result.add(List.of(new TooltipText.Segment(" " + value, rgb)));
                }
                continue;
            }
            if (lower.equals("temporal modifier")) {
                nextIsModifierValue = true;
                result.add(List.of(new TooltipText.Segment("Temporal Modifier", 0x55FFFF)));
                continue;
            }
            if (nextIsModifierValue && !stripped.isEmpty()) {
                nextIsModifierValue = false;
                int rgb = line.stream().mapToInt(TooltipText.Segment::rgb)
                    .filter(color -> color >= 0).findFirst().orElse(0xFF55FF);
                result.add(List.of(new TooltipText.Segment(" " + stripped, rgb)));
                continue;
            }
            result.add(line);
        }
        return List.copyOf(result);
    }

    static List<List<TooltipText.Segment>> highlightZeroCraftingPotential(
        List<List<TooltipText.Segment>> lines
    ) {
        List<List<TooltipText.Segment>> result = new ArrayList<>(lines.size());
        for (List<TooltipText.Segment> line : lines) {
            String text = TooltipText.plain(List.of(line)).strip();
            if (!text.matches("(?i)^crafting potential\\s*:\\s*0+(?:\\.0+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)?$")) {
                result.add(line);
                continue;
            }
            result.add(line.stream().map(segment -> segment.rgb() == 0xAA0000
                ? new TooltipText.Segment(segment.text(), 0xFF5555) : segment).toList());
        }
        return List.copyOf(result);
    }

    static List<List<TooltipText.Segment>> withRarityAtStart(
        List<List<TooltipText.Segment>> lines, String rarityName, int rarityRgb
    ) {
        if (rarityName == null || rarityName.isBlank()
            || lines.stream().anyMatch(line -> TooltipText.plain(List.of(line)).strip()
                .toLowerCase(Locale.ROOT).startsWith("rarity:"))) {
            return lines;
        }
        List<List<TooltipText.Segment>> result = new ArrayList<>(lines.size() + 1);
        result.add(List.of(new TooltipText.Segment("Rarity: ", 0xAAAAAA),
            new TooltipText.Segment(rarityName, rarityRgb & 0xFFFFFF)));
        result.addAll(lines);
        return List.copyOf(result);
    }

    static List<List<TooltipText.Segment>> withRarityAfterCraftingPotential(
        List<List<TooltipText.Segment>> lines, String rarityName, int rarityRgb
    ) {
        if (rarityName == null || rarityName.isBlank()) {
            return lines;
        }
        List<List<TooltipText.Segment>> result = new ArrayList<>(lines);
        for (int index = 0; index < result.size(); index++) {
            String text = TooltipText.plain(List.of(result.get(index))).strip();
            if (!text.toLowerCase(Locale.ROOT).startsWith("crafting potential")) {
                continue;
            }
            int rarityLine = index + 1;
            if (rarityLine < result.size()) {
                String next = TooltipText.plain(List.of(result.get(rarityLine))).strip();
                String normalized = next.toLowerCase(Locale.ROOT);
                if (normalized.startsWith("rarity:")) {
                    int colon = next.indexOf(':');
                    result.set(rarityLine, List.of(
                        new TooltipText.Segment(next.substring(0, colon + 1) + " ", 0xAAAAAA),
                        new TooltipText.Segment(rarityName, rarityRgb & 0xFFFFFF)));
                    return List.copyOf(result);
                }
                if (normalized.equals(rarityName.toLowerCase(Locale.ROOT))) {
                    result.set(rarityLine, List.of(new TooltipText.Segment(rarityName, rarityRgb & 0xFFFFFF)));
                    return List.copyOf(result);
                }
            }
            result.add(rarityLine, List.of(
                new TooltipText.Segment("Rarity: ", 0xAAAAAA),
                new TooltipText.Segment(rarityName, rarityRgb & 0xFFFFFF)));
            return List.copyOf(result);
        }
        return lines;
    }

    private static void appendSpecializedTooltip(
        List<List<TooltipText.Segment>> target, ItemStack stack, List<Component> body
    ) {
        target.addAll(NativeChat.segments(NativeChat.styledHoverName(stack)));
        for (Component line : body) {
            if (line != null) {
                target.addAll(NativeChat.segments(line));
            }
        }
        if (target.isEmpty()) {
            target.addAll(NativeChat.segments(name(stack)));
        }
    }

    private static List<List<TooltipText.Segment>> stripClientShiftPrompts(
        List<List<TooltipText.Segment>> lines
    ) {
        List<List<TooltipText.Segment>> filtered = new ArrayList<>(lines.size());
        for (List<TooltipText.Segment> line : lines) {
            String plain = TooltipText.plain(List.of(line)).strip().toLowerCase(Locale.ROOT);
            if (plain.equals("press shift for more information")
                || plain.equals("hold [shift] for more information")
                || plain.equals("hold [shift] for summary")
                || plain.equals("hold shift for individual costs...")
                || plain.contains("hold shift to expand")) {
                continue;
            }
            filtered.add(line);
        }
        return List.copyOf(filtered);
    }

    private static int resolveVanillaRarityRgb(Rarity vanilla) {
        if (vanilla == null) {
            return 0xFFFFFF;
        }
        try {
            if (vanilla.color != null && vanilla.color.getColor() != null) {
                return vanilla.color.getColor() & 0xFFFFFF;
            }
            var style = vanilla.getStyleModifier().apply(net.minecraft.network.chat.Style.EMPTY);
            if (style != null && style.getColor() != null) {
                return style.getColor().getValue() & 0xFFFFFF;
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return 0xFFFFFF;
    }

    private static Component name(ItemStack stack) {
        try {
            return stack.getHoverName();
        } catch (Throwable exception) {
            if (exception instanceof VirtualMachineError vme) {
                throw vme;
            }
            NativeChat.warn("name", stack, exception);
            return new TextComponent("Unknown item");
        }
    }

    private static Rarity vanillaRarity(ItemStack stack) {
        try {
            return stack.getRarity();
        } catch (Throwable exception) {
            if (exception instanceof VirtualMachineError vme) {
                throw vme;
            }
            NativeChat.warn("rarity", stack, exception);
            return null;
        }
    }

    private static Integer nameColor(Component name, List<List<TooltipText.Segment>> lines) {
        return nameColor(name);
    }

    private static Integer nameColor(Component name) {
        return NativeChat.segments(name).stream().flatMap(List::stream)
            .map(TooltipText.Segment::rgb).filter(rgb -> rgb >= 0).findFirst().orElse(null);
    }

    static List<List<TooltipText.Segment>> throughDurabilityReduction(
        List<List<TooltipText.Segment>> lines
    ) {
        for (int index = 0; index < lines.size(); index++) {
            String text = TooltipText.plain(List.of(lines.get(index))).strip().toLowerCase(Locale.ROOT);
            if (text.contains("durability damage reduction") || text.contains("durability wear reduction")) {
                return List.copyOf(lines.subList(0, index + 1));
            }
        }
        return List.copyOf(lines);
    }

    static String namespace(ItemStack stack) {
        return String.valueOf(Registry.ITEM.getKey(stack.getItem())).split(":", 2)[0];
    }
}
