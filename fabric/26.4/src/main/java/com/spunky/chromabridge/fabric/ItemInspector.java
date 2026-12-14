package com.spunky.chromabridge.fabric;

import com.spunky.chromabridge.ItemRarity;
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
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("apotheosis")) {
            lines = TooltipMerge.merge(lines, NativeChat.apotheosisAttributeLines(stack));
        }
        lines = TooltipMerge.merge(lines, NativeChat.enchantments(stack));
        lines = TooltipMerge.merge(lines, NativeChat.containerSummary(stack));
        lines = TooltipMerge.merge(lines, NativeChat.deepItemData(stack));
        lines = TooltipMerge.merge(lines, List.of());

        Rarity vanilla = vanillaRarity(stack);
        TextColor vanillaColor = vanilla == null ? null : TextColor.fromLegacyFormat(vanilla.color());
        int vanillaRgb = vanillaColor == null ? 0xFFFFFF : vanillaColor.getValue() & 0xFFFFFF;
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
