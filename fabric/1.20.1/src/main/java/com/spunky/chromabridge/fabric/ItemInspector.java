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
        lines = TooltipMerge.merge(lines, NativeChat.artifactsFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.createTooltipFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.ae2Fallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.spellBookFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.spellEngineContainerFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.betterCombatFallback(stack));
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("trinkets")) {
            lines = TooltipMerge.merge(lines, TrinketLinks.tooltipLines(stack, player));
        }
        lines = TooltipMerge.merge(lines, NativeChat.enchantments(stack));
        var zenithLines = NativeChat.zenithFallback(stack);
        lines = TooltipMerge.merge(lines, zenithLines);
        lines = TooltipMerge.merge(lines, NativeChat.advancedNetheriteFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.prominentArmorSetFallback(stack));
        lines = TooltipMerge.merge(lines, NativeChat.attributeLines(stack));
        if (!hasContainerItemLines(lines)) {
            lines = TooltipMerge.merge(lines, NativeChat.containerSummary(stack));
        }
        lines = TooltipMerge.merge(lines, NativeChat.deepItemData(stack, !zenithLines.isEmpty()));
        lines = TooltipMerge.merge(lines, List.of());
        lines = PerceptualAnsiColors.mapSegments(lines);

        String vanillaName = vanilla == null ? "COMMON" : vanilla.name();
        String zenithPath = NativeChat.zenithRarityPath(stack);
        ItemRarity.Result rarity;
        if (zenithPath != null) {
            rarity = ItemRarity.resolveApotheosisFirst(zenithPath, vanillaName);
        } else {
            Integer nameRgb = nameColor(displayName, lines);
            String simplyRarity = simplySwordsRarity(stack, nameRgb);
            if (simplyRarity != null) {
                rarity = new ItemRarity.Result(simplyRarity, nameRgb);
            } else if ("COMMON".equalsIgnoreCase(vanillaName) && nameRgb != null) {
                rarity = ItemRarity.vanilla(vanillaName, nameRgb);
            } else {
                int vanillaRgb = vanilla == null || vanilla.color.getColor() == null ? 0xFFFFFF : vanilla.color.getColor() & 0xFFFFFF;
                rarity = ItemRarity.resolve(null, null, nameRgb, vanillaName, vanillaRgb, false);
            }
        }
        return new Inspection(displayName, lines, rarity.name(), rarity.rgb());
    }

    private static String simplySwordsRarity(ItemStack stack, Integer nameRgb) {
        if (nameRgb == null) {
            return null;
        }
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"simplyswords".equals(id.getNamespace())) {
            return null;
        }
        return switch (nameRgb & 0xFFFFFF) {
            case 0xE2A834 -> "Unique";
            case 0xE26234 -> "Legendary";
            case 0x9D62CA -> "Runic";
            default -> null;
        };
    }

    private static boolean hasContainerItemLines(List<List<TooltipText.Segment>> lines) {
        String plain = TooltipText.plain(lines);
        return plain.contains(" x ") || java.util.regex.Pattern.compile(" x\\d+").matcher(plain).find();
    }

    private static Component name(ItemStack stack) {
        try {
            return stack.getHoverName();
        } catch (RuntimeException | LinkageError exception) {
            NativeChat.warn("name", stack, exception);
            return Component.literal("Unknown item");
        }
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
