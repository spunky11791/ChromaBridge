package com.spunky.chromabridge.forge;

import com.spunky.chromabridge.ItemRarity;
import com.spunky.chromabridge.TooltipMerge;
import com.spunky.chromabridge.TooltipText;
import java.util.ArrayList;
import java.util.List;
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
            boolean cardItem = vaultItem && VaultHunters.isCardItem(stack);
        boolean etchingItem = vaultItem && VaultHunters.isEtchingItem(stack);
        List<Component> etchingLines = etchingItem ? VaultHunters.etchingTooltip(stack) : List.of();
            List<Component> cardLines = cardItem ? VaultHunters.cardTooltip(stack) : List.of();
            List<Component> vaultLines = etchingItem || cardItem ? List.of() : VaultHunters.gearTooltip(stack, player);
            if (cardItem) {
                for (Component line : cardLines) {
                    lines.addAll(NativeChat.segments(line));
                }
                if (lines.isEmpty()) {
                    lines = NativeChat.segments(name);
                }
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
            lines = NativeChat.tooltip(stack, player);
        }
        boolean hasVisibleTooltipDetails = lines.stream()
            .anyMatch(line -> !TooltipText.plain(List.of(line)).isBlank());
        if (lines.isEmpty()) {
            lines = NativeChat.segments(name);
        }

        java.util.ArrayList<List<TooltipText.Segment>> extra = new java.util.ArrayList<>();
        if (vaultItem && !cardItem) {
            for (Component line : VaultHunters.pouchTooltip(stack)) {
                extra.addAll(NativeChat.segments(line));
            }
            if (!hasVisibleTooltipDetails) {
                for (Component line : VaultHunters.attributeTooltip(stack)) {
                    extra.addAll(NativeChat.segments(line));
                }
            }
            for (Component line : VaultHunters.specialTooltip(stack)) {
                extra.addAll(NativeChat.segments(line));
            }
            for (Component line : VaultHunters.companionTooltip(stack)) {
                extra.addAll(NativeChat.segments(line));
            }
            for (Component line : VaultHunters.charmPrefixTooltip(stack)) {
                extra.addAll(NativeChat.segments(line));
            }
        }
        lines = TooltipMerge.merge(lines, extra);
        if (!vaultItem) {
            lines = TooltipMerge.merge(lines, NativeChat.deepItemData(stack));
        }
        if (vaultItem && VaultHunters.isCardDeck(stack)) {
            lines = throughDurabilityReduction(lines);
        }
        lines = highlightZeroCraftingPotential(lines);

        Rarity vanilla = vanillaRarity(stack);
        int vanillaRgb = vanilla == null || vanilla.color.getColor() == null ? 0xFFFFFF : vanilla.color.getColor() & 0xFFFFFF;
        VaultHunters.Result vault = vaultItem ? VaultHunters.rarity(stack) : null;
        Integer customNameRgb = nameColor(name);
        ItemRarity.Result resolvedRarity = ItemRarity.resolve(vault == null ? null : vault.name(),
            vault == null || vault.rgb() < 0 ? null : vault.rgb(), nameColor(name, lines),
            vanilla == null ? "COMMON" : vanilla.name(), vanillaRgb, vaultItem);
        ItemRarity.Result rarity = customNameRgb == null ? resolvedRarity
            : new ItemRarity.Result(resolvedRarity.name(), customNameRgb);
        int rarityRgb = vault != null && vault.rgb() >= 0 ? vault.rgb() : resolvedRarity.rgb();
        if (!cardItem) {
            if (VaultHunters.isVaultCharm(stack)
                && lines.stream().noneMatch(line -> TooltipText.plain(List.of(line)).strip()
                    .toLowerCase(java.util.Locale.ROOT).startsWith("crafting potential"))) {
                lines = withRarityAtStart(lines, rarity.name(), rarityRgb);
            } else {
                lines = withRarityAfterCraftingPotential(lines, rarity.name(), rarityRgb);
            }
        }
        List<List<TooltipText.Segment>> enchantments = NativeChat.enchantments(stack);
        if (!enchantments.isEmpty()) {
            List<String> enchantmentText = enchantments.stream()
                .map(line -> TooltipText.plain(List.of(line))).toList();
            lines = new ArrayList<>(lines);
            lines.removeIf(line -> enchantmentText.contains(TooltipText.plain(List.of(line))));
            lines = TooltipMerge.merge(lines, enchantments);
        }
        return new Inspection(name, lines, rarity.name(), rarity.rgb());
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
                .toLowerCase(java.util.Locale.ROOT).startsWith("rarity:"))) {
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
            if (!text.toLowerCase(java.util.Locale.ROOT).startsWith("crafting potential")) {
                continue;
            }
            int rarityLine = index + 1;
            if (rarityLine < result.size()) {
                String next = TooltipText.plain(List.of(result.get(rarityLine))).strip();
                String normalized = next.toLowerCase(java.util.Locale.ROOT);
                if (normalized.startsWith("rarity:")) {
                    int colon = next.indexOf(':');
                    result.set(rarityLine, List.of(
                        new TooltipText.Segment(next.substring(0, colon + 1) + " ", 0xAAAAAA),
                        new TooltipText.Segment(rarityName, rarityRgb & 0xFFFFFF)));
                    return List.copyOf(result);
                }
                if (normalized.equals(rarityName.toLowerCase(java.util.Locale.ROOT))) {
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

    private static Component name(ItemStack stack) {
        try {
            return stack.getHoverName();
        } catch (RuntimeException | LinkageError exception) {
            NativeChat.warn("name", stack, exception);
            return new TextComponent("Unknown item");
        }
    }

    private static Rarity vanillaRarity(ItemStack stack) {
        try {
            return stack.getRarity();
        } catch (RuntimeException | LinkageError exception) {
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
            String text = TooltipText.plain(List.of(lines.get(index))).strip().toLowerCase(java.util.Locale.ROOT);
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
