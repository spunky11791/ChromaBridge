package com.spunky.chromabridge.fabric;

import com.spunky.chromabridge.PerceptualAnsiColors;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

final class FabricAnsiColors {
    private FabricAnsiColors() {
    }

    static Component mapComponent(Component component) {
        MutableComponent mapped = Component.empty();
        component.visitUnbounded((style, text) -> {
            Style mappedStyle = style;
            TextColor color = style.getColor();
            if (color != null) {
                mappedStyle = style.withColor(TextColor.fromRgb(
                    PerceptualAnsiColors.nearestVisibleRgb(color.getValue())));
            }
            if (!text.isEmpty()) {
                mapped.append(Component.literal(text).withStyle(mappedStyle));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return mapped;
    }
}
