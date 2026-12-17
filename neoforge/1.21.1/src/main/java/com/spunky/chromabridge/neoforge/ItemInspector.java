package com.spunky.chromabridge.neoforge;

import com.spunky.chromabridge.PerceptualAnsiColors;

import com.spunky.chromabridge.ItemRarity;
import com.spunky.chromabridge.TooltipMerge;
import com.spunky.chromabridge.TooltipText;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

/** Collects everything a dedicated server can know about a stack: tooltip, mod data, rarity and colour. */
final class ItemInspector {
    record Inspection(Component name, List<List<TooltipText.Segment>> lines, String rarityName, int rgb) { }

    private ItemInspector() {
    }

    static Inspection inspect(ItemStack stack, Player player) {
        Component name = NeoForgeAnsiColors.mapComponent(name(stack));
        List<List<TooltipText.Segment>> lines = NativeChat.tooltip(stack, player);
        if (lines.isEmpty()) {
            lines = NativeChat.segments(name);
        }
        List<List<TooltipText.Segment>> fallbacks = new ArrayList<>();
        fallbacks.addAll(NativeChat.enchantments(stack));
        fallbacks.addAll(NativeChat.loreLines(stack));
        fallbacks.addAll(NativeChat.aetherAbilityFallback(stack));
        fallbacks.addAll(NativeChat.advancedNetheriteFallback(stack));
        fallbacks.addAll(NativeChat.apotheosisAttributeLines(stack));
        fallbacks.addAll(NativeChat.unbreakableLines(stack));
        boolean hasStoredEnergyLine = TooltipText.plain(lines).toLowerCase(java.util.Locale.ROOT).contains("stored energy:");
        var energy = stack.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM);
        if (!hasStoredEnergyLine && energy != null && energy.getMaxEnergyStored() > 0) {
            fallbacks.add(List.of(
                new TooltipText.Segment("Stored energy: ", 0xAAAAAA),
                new TooltipText.Segment(energy.getEnergyStored() + " / " + energy.getMaxEnergyStored() + " FE", 0x55FF55)));
        }
        addAe2CellLines(stack, fallbacks);
        fallbacks.addAll(NativeChat.containerSummary(stack));
        fallbacks.addAll(NativeChat.deepItemData(stack));
        lines = TooltipMerge.merge(lines, fallbacks);
        lines = recolorCataclysmWarningLines(lines, stack);
        lines = PerceptualAnsiColors.mapSegments(lines);

        Rarity vanilla = vanillaRarity(stack);
        String vanillaName = vanilla == null ? null : vanilla.name();
        String apotheosisPath = NativeChat.apotheosisRarityPath(stack);
        ItemRarity.Result rarity;
        if (apotheosisPath != null && !apotheosisPath.isBlank()) {
            rarity = ItemRarity.resolveApotheosisFirst(apotheosisPath, vanillaName);
        } else {
            List<String> plainLines = TooltipText.plain(lines).lines().toList();
            ItemRarity.Result tooltipRarity = ItemRarity.fromTooltipLines(plainLines);
            Integer nameRgb = name.getStyle().getColor() != null ? name.getStyle().getColor().getValue() : null;
            if (nameRgb == null && !name.getSiblings().isEmpty() && name.getSiblings().get(0).getStyle().getColor() != null) {
                nameRgb = name.getSiblings().get(0).getStyle().getColor().getValue();
            }
            rarity = tooltipRarity != null ? tooltipRarity : ItemRarity.vanilla(vanillaName, nameRgb);
        }
        return new Inspection(name, lines, rarity.name(), rarity.rgb());
    }

    private static List<List<TooltipText.Segment>> recolorCataclysmWarningLines(
        List<List<TooltipText.Segment>> lines, ItemStack stack
    ) {
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"cataclysm".equals(id.getNamespace())) {
            return lines;
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>(lines.size());
        for (List<TooltipText.Segment> line : lines) {
            String plain = TooltipText.plain(List.of(line)).strip();
            if (plain.startsWith("WARNING:")) {
                out.add(List.of(new TooltipText.Segment(plain, 0xFFAA00)));
            } else {
                out.add(line);
            }
        }
        return out;
    }

    private static Component name(ItemStack stack) {
        try {
            return stack.getHoverName();
        } catch (RuntimeException | LinkageError exception) {
            NativeChat.warn("name", stack, exception);
            return Component.literal("Unknown item");
        }
    }

    private static void addAe2CellLines(ItemStack stack, List<List<TooltipText.Segment>> out) {
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> cellClass = Class.forName("appeng.items.storage.BasicStorageCell", false, loader);
            if (!cellClass.isInstance(stack.getItem())) {
                return;
            }
            int totalBytes = ((Number) cellClass.getMethod("getBytes", ItemStack.class)
                .invoke(stack.getItem(), stack)).intValue();
            int totalTypes = ((Number) cellClass.getMethod("getTotalTypes", ItemStack.class)
                .invoke(stack.getItem(), stack)).intValue();
            long usedBytes = 0L;
            long usedTypes = 0L;
            try {
                Class<?> cells = Class.forName("appeng.api.storage.StorageCells", false, loader);
                Object inv = cells.getMethod("getCellInventory", ItemStack.class,
                    Class.forName("appeng.api.storage.cells.ISaveProvider", false, loader))
                    .invoke(null, stack, null);
                if (inv != null) {
                    usedBytes = ((Number) inv.getClass().getMethod("getUsedBytes").invoke(inv)).longValue();
                    usedTypes = ((Number) inv.getClass().getMethod("getStoredItemTypes").invoke(inv)).longValue();
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
            out.add(List.of(
                new TooltipText.Segment(usedBytes + " ", 0x55FF55),
                new TooltipText.Segment("of ", 0xAAAAAA),
                new TooltipText.Segment(totalBytes + " ", 0x5555FF),
                new TooltipText.Segment("Bytes Used", 0xAAAAAA)));
            out.add(List.of(
                new TooltipText.Segment(usedTypes + " ", 0x55FF55),
                new TooltipText.Segment("of ", 0xAAAAAA),
                new TooltipText.Segment(totalTypes + " ", 0x5555FF),
                new TooltipText.Segment("Types", 0xAAAAAA)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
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
}
