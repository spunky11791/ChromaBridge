package com.spunky.chromabridge.fabric;

import com.spunky.chromabridge.ItemRarity;
import com.spunky.chromabridge.PerceptualAnsiColors;
import com.spunky.chromabridge.TooltipMerge;
import com.spunky.chromabridge.TooltipText;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

final class ItemInspector {
    record Inspection(Component name, List<List<TooltipText.Segment>> lines, String rarityName, int rgb) { }

    private ItemInspector() {
    }

    static Inspection inspect(ItemStack stack, Player player) {
        Component name = FabricAnsiColors.mapComponent(name(stack));
        List<List<TooltipText.Segment>> lines = NativeChat.tooltip(stack, player);
        if (lines.isEmpty()) {
            lines = NativeChat.segments(name);
        }
        List<List<TooltipText.Segment>> fallbacks = new ArrayList<>();
        fallbacks.addAll(NativeChat.enchantments(stack));
        fallbacks.addAll(NativeChat.loreLines(stack));
        if (!TooltipText.plain(lines).contains("When ")) {
            fallbacks.addAll(NativeChat.apotheosisAttributeLines(stack));
        }
        if (!TooltipText.plain(lines).contains("Unbreakable")) {
            fallbacks.addAll(NativeChat.unbreakableLines(stack));
        }
        if (!TooltipText.plain(lines).contains(" x ")) {
            fallbacks.addAll(NativeChat.containerSummary(stack));
        }
        fallbacks.addAll(NativeChat.deepItemData(stack));
        lines = TooltipMerge.merge(lines, fallbacks);
        lines = PerceptualAnsiColors.mapSegments(lines);

        Rarity vanilla = vanillaRarity(stack);
        String vanillaName = vanilla == null ? null : vanilla.name();
        List<String> plainLines = TooltipText.plain(lines).lines().toList();
        ItemRarity.Result tooltipRarity = ItemRarity.fromTooltipLines(plainLines);
        Integer nameRgb = name.getStyle().getColor() != null ? name.getStyle().getColor().getValue() : null;
        if (nameRgb == null && !name.getSiblings().isEmpty() && name.getSiblings().get(0).getStyle().getColor() != null) {
            nameRgb = name.getSiblings().get(0).getStyle().getColor().getValue();
        }
        ItemRarity.Result rarity = tooltipRarity != null ? tooltipRarity : ItemRarity.vanilla(vanillaName, nameRgb);
        return new Inspection(name, lines, rarity.name(), rarity.rgb());
    }

    private static Component name(ItemStack stack) {
        try {
            return stack.getHoverName();
        } catch (RuntimeException | LinkageError exception) {
            NativeChat.warn("name", stack, exception);
            return Component.literal("Unknown item");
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
