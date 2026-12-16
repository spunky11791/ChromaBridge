package com.spunky.chromabridge.fabric;

import com.spunky.chromabridge.ItemRarity;
import com.spunky.chromabridge.PerceptualAnsiColors;
import com.spunky.chromabridge.TooltipMerge;
import com.spunky.chromabridge.TooltipText;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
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
        List<List<TooltipText.Segment>> lines = NativeChat.tooltip(stack, player);
        if (lines.isEmpty()) {
            lines = NativeChat.segments(name);
        }
        if (!TooltipText.plain(lines).contains("When ")) {
            lines = TooltipMerge.merge(lines, NativeChat.apotheosisAttributeLines(stack));
        }
        lines = TooltipMerge.merge(lines, NativeChat.enchantments(stack));
        lines = TooltipMerge.merge(lines, NativeChat.containerSummary(stack));
        lines = TooltipMerge.merge(lines, NativeChat.deepItemData(stack));
        lines = TooltipMerge.merge(lines, List.of());
        lines = PerceptualAnsiColors.mapSegments(lines);

        Rarity vanilla = vanillaRarity(stack);
        int vanillaRgb = vanilla == null || vanilla.color().getColor() == null ? 0xFFFFFF : vanilla.color().getColor() & 0xFFFFFF;
        ItemRarity.Result rarity = ItemRarity.resolve(null, null, nameColor(name, lines),
            vanilla == null ? "COMMON" : vanilla.name(), vanillaRgb, false);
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

    private static Integer nameColor(Component name, List<List<TooltipText.Segment>> lines) {
        TextColor color = name.getStyle().getColor();
        if (color != null) {
            return color.getValue() & 0xFFFFFF;
        }
        if (!lines.isEmpty() && !lines.get(0).isEmpty() && lines.get(0).get(0).rgb() >= 0) {
            return lines.get(0).get(0).rgb();
        }
        return null;
    }

}
