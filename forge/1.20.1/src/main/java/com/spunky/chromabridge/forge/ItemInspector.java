package com.spunky.chromabridge.forge;

import java.util.List;

import com.spunky.chromabridge.ItemRarity;
import com.spunky.chromabridge.PerceptualAnsiColors;
import com.spunky.chromabridge.TooltipMerge;
import com.spunky.chromabridge.TooltipText;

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
        Component name = name(stack);
        Rarity vanilla = vanillaRarity(stack);
        Component displayName = styledName(name, vanilla);
        List<List<TooltipText.Segment>> lines = NativeChat.tooltip(stack, player);
        if (lines.isEmpty()) {
            lines = NativeChat.segments(displayName);
        } else {
            String firstPlain = TooltipText.plain(List.of(lines.get(0))).strip();
            String expectedName = displayName.getString().strip();
            if (!firstPlain.equals(expectedName)) {
                List<List<TooltipText.Segment>> withHeader = new java.util.ArrayList<>(NativeChat.segments(displayName));
                withHeader.addAll(lines);
                lines = withHeader;
            }
        }
        lines = TooltipMerge.merge(lines, NativeChat.standardDataFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.attributeLines(stack));
        lines = TooltipMerge.merge(lines, NativeChat.advancedNetheriteFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.deepItemData(stack));
        lines = TooltipMerge.merge(lines, List.of());
        lines = recolorWarningLines(lines);
        lines = PerceptualAnsiColors.mapSegments(lines);

        int vanillaRgb = vanilla == null || vanilla.color.getColor() == null ? 0xFFFFFF : vanilla.color.getColor() & 0xFFFFFF;
        ItemRarity.Result rarity = ItemRarity.resolve(null, null, nameColor(displayName, lines),
            vanilla == null ? "COMMON" : vanilla.name(), vanillaRgb, false);
        return new Inspection(displayName, lines, rarity.name(), rarity.rgb());
    }

    private static Component name(ItemStack stack) {
        try {
            return stack.getHoverName();
        } catch (RuntimeException | LinkageError exception) {
            NativeChat.warn("name", stack, exception);
            return Component.literal("Unknown item");
        }
    }

    private static List<List<TooltipText.Segment>> recolorWarningLines(List<List<TooltipText.Segment>> lines) {
        List<List<TooltipText.Segment>> out = new java.util.ArrayList<>(lines.size());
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

    private static Component styledName(Component name, Rarity vanilla) {
        if (name.getStyle().getColor() != null || vanilla == null || vanilla.color == null) {
            return name;
        }
        return name.copy().withStyle(vanilla.color);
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
        Integer direct = NativeChat.segments(name).stream().flatMap(List::stream)
            .map(TooltipText.Segment::rgb).filter(rgb -> rgb >= 0).findFirst().orElse(null);
        if (direct != null) {
            return direct;
        }
        return !lines.isEmpty() && !lines.get(0).isEmpty() && lines.get(0).get(0).rgb() >= 0
            ? lines.get(0).get(0).rgb() : null;
    }

}
