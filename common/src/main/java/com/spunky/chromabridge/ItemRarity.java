package com.spunky.chromabridge;

import java.util.List;
import java.util.Locale;

/** Picks the rarity label and sidebar colour: mod rarity, then item name colour, then vanilla. */
public final class ItemRarity {
    public record Result(String name, int rgb) { }
    public record Split(Result modded, Result vanilla) { }

    private ItemRarity() {
    }

    public static Result resolveApotheosisFirst(String apotheosisPath, String vanillaName) {
        Result apotheosis = apotheosis(apotheosisPath);
        return apotheosis != null ? apotheosis : vanilla(vanillaName);
    }

    public static Result apotheosis(String registryPath) {
        if (registryPath == null || registryPath.isBlank()) {
            return null;
        }
        String path = registryPath.substring(registryPath.lastIndexOf(':') + 1)
            .replace('-', '_').toLowerCase(Locale.ROOT);
        return switch (path) {
            case "common" -> new Result("Common", 0xAAAAAA);
            case "uncommon" -> new Result("Uncommon", 0x55FF55);
            case "rare" -> new Result("Rare", 0x5555FF);
            case "epic" -> new Result("Epic", 0xBB55FF);
            case "mythic" -> new Result("Mythic", 0xFF8C1A);
            case "ancient" -> new Result("Ancient", 0xFF55FF);
            default -> null;
        };
    }

    public static Result vanilla(String rarityName) {
        return vanilla(rarityName, null);
    }

    public static Result vanilla(String rarityName, Integer nameRgb) {
        String normalized = rarityName == null ? "" : rarityName.strip().toLowerCase(Locale.ROOT);
        if ((normalized.isEmpty() || "common".equals(normalized)) && nameRgb != null) {
            int rgb = nameRgb & 0xFFFFFF;
            if (rgb != 0xFFFFFF && rgb != 0xAAAAAA && rgb != 0x555555 && rgb != 0x000000) {
                return switch (rgb) {
                    case 0xFFFF55 -> new Result("Uncommon", rgb);
                    case 0x55FFFF -> new Result("Rare", rgb);
                    case 0xFF55FF -> new Result("Epic", rgb);
                    default -> new Result("Common", rgb);
                };
            }
        }
        if (normalized.isEmpty()) {
            return new Result("Common", 0xAAAAAA);
        }
        return switch (normalized) {
            case "common" -> new Result("Common", 0xAAAAAA);
            case "uncommon" -> new Result("Uncommon", 0xFFFF55);
            case "rare" -> new Result("Rare", 0x5555FF);
            case "epic" -> new Result("Epic", 0xBB55FF);
            case "aether.loot", "aether:loot", "aether_loot" -> new Result("Aether Loot", 0x55FF55);
            case "artifact" -> new Result("Artifact", 0xE8391F);
            case "cataclysm:maledictus", "cataclysm:malgis" -> new Result(
                "cataclysm:maledictus".equals(normalized) ? "Maledictus" : "Malgis", 0x55FFFF);
            case "cataclysm:ignitium" -> new Result("Ignitium", 0xFFAA00);
            default -> new Result(title(rarityName), 0xAAAAAA);
        };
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

    /** Reads an explicit "Rarity: <Tier>" tooltip line for mods without a dedicated API adapter. */
    public static Result fromTooltipLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String stripped = line.strip();
            if (!stripped.toLowerCase(Locale.ROOT).startsWith("rarity:")) {
                continue;
            }
            String tier = stripped.substring("rarity:".length()).strip();
            if (tier.isEmpty() || !tier.chars().anyMatch(Character::isLetter)) {
                continue;
            }
            Result known = apotheosis(tier);
            if (known != null) {
                return known;
            }
            return new Result(title(tier), vanilla(tier).rgb());
        }
        return null;
    }

    public static Split split(String modName, Integer modRgb, Integer nameRgb,
                              String vanillaName, int vanillaRgb, boolean vaultItem) {
        Result vanillaResult = new Result(title(vanillaName), vanillaRgb & 0xFFFFFF);
        if (modName != null && !modName.isBlank()) {
            int rgb = modRgb != null ? modRgb : nameRgb != null ? nameRgb : vanillaRgb;
            return new Split(new Result(title(modName), rgb & 0xFFFFFF), vanillaResult);
        }
        if (nameRgb != null && vaultItem) {
            String vault = vaultNameForColor(nameRgb);
            if (vault != null) {
                return new Split(new Result(vault, nameRgb & 0xFFFFFF), vanillaResult);
            }
        }
        return new Split(null, nameRgb != null ? new Result(title(vanillaName), nameRgb & 0xFFFFFF) : vanillaResult);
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
        String trimmed = value.strip();
        if ("aether.loot".equalsIgnoreCase(trimmed) || "aether:loot".equalsIgnoreCase(trimmed)
            || "aether_loot".equalsIgnoreCase(trimmed)) {
            return "Aether Loot";
        }
        if ("cataclysm:maledictus".equalsIgnoreCase(trimmed)) {
            return "Maledictus";
        }
        if ("cataclysm:ignitium".equalsIgnoreCase(trimmed)) {
            return "Ignitium";
        }
        if ("cataclysm:malgis".equalsIgnoreCase(trimmed)) {
            return "Malgis";
        }
        String lower = trimmed.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
