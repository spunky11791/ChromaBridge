package com.spunky.chromabridge;

import java.util.Locale;

/** Picks the rarity label and sidebar colour: mod rarity, then item name colour, then vanilla. */
public final class ItemRarity {
    public record Result(String name, int rgb) { }

    private ItemRarity() {
    }

    /** Vault Hunters rarity names by their tooltip colour; used only for the_vault items without API data. */
    public static String vaultNameForColor(int rgb) {
        return switch (rgb & 0xFFFFFF) {
            case 0xAAAAAA -> "Scrappy";
            case 0x55FFFF -> "Common";
            case 0xFFFF55 -> "Rare";
            case 0xFF55FF -> "Epic";
            case 0x55FF55 -> "Omega";
            case 0xED7B24 -> "Unique";
            case 0xF48FB1 -> "Special";
            case 0x9B51FF -> "Chaotic";
            case 0xF5901D -> "Legendary";
            default -> null;
        };
    }

    public static Result resolve(String modName, Integer modRgb, Integer nameRgb,
                                 String vanillaName, int vanillaRgb, boolean vaultItem) {
        if (modName != null && !modName.isBlank()) {
            int rgb = modRgb != null ? modRgb : nameRgb != null ? nameRgb : vanillaRgb;
            return new Result(title(modName), rgb & 0xFFFFFF);
        }
        if (nameRgb != null) {
            String vault = vaultItem ? vaultNameForColor(nameRgb) : null;
            return new Result(vault != null ? vault : title(vanillaName), nameRgb & 0xFFFFFF);
        }
        return new Result(title(vanillaName), vanillaRgb & 0xFFFFFF);
    }

    static String title(String value) {
        if (value == null || value.isBlank()) {
            return "Common";
        }
        String lower = value.strip().replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
