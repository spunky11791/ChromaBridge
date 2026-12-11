package com.spunky.chromabridge;

import java.util.List;

public record ItemCard(String title, String itemId, int count, String rarityName, int rarityRgb,
                       List<String> attributes, String details, String ansiDetails) {
    public ItemCard {
        title = title == null || title.isBlank() ? "Unknown item" : title;
        itemId = itemId == null || itemId.isBlank() ? "minecraft:air" : itemId;
        count = Math.max(1, count);
        rarityName = rarityName == null || rarityName.isBlank() ? rarityName(rarityRgb) : rarityName;
        rarityRgb &= 0xFFFFFF;
        attributes = List.copyOf(attributes == null ? List.of() : attributes);
        details = details == null ? "" : details;
        ansiDetails = ansiDetails == null ? "" : ansiDetails;
    }

    public ItemCard(String title, String itemId, int count, String rarityName, int rarityRgb,
                    List<String> attributes, String details) {
        this(title, itemId, count, rarityName, rarityRgb, attributes, details, "");
    }

    public ItemCard(String title, String itemId, int count, int rarityRgb,
                    List<String> attributes, String details) {
        this(title, itemId, count, rarityName(rarityRgb), rarityRgb, attributes, details, "");
    }

    /** Colour-to-name fallback; vanilla rarities are named by the loader module when known. */
    private static String rarityName(int rarityRgb) {
        return switch (rarityRgb & 0xFFFFFF) {
            case 0xFFFF55 -> "Uncommon";
            case 0x55FFFF -> "Rare";
            case 0xFF55FF -> "Epic";
            default -> "Common";
        };
    }

    public String inlineText() {
        StringBuilder text = new StringBuilder("[").append(title).append(" ×").append(count)
            .append(" · ").append(rarityName).append(']');
        if (!attributes.isEmpty()) {
            text.append("\n").append(String.join("\n", attributes));
        }
        return text.toString();
    }
}
