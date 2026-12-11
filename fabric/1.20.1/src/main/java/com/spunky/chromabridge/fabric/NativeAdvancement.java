package com.spunky.chromabridge.fabric;

import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Reads vanilla "chat.type.advancement.*" broadcasts through compiled (remapped) Minecraft access. */
final class NativeAdvancement {
    record Announcement(UUID playerId, String playerName, String title) { }

    private NativeAdvancement() {
    }

    static Announcement parse(Component message) {
        if (message == null || !(message.getContents() instanceof TranslatableContents contents)
            || !contents.getKey().startsWith("chat.type.advancement.")) {
            return null;
        }
        Object[] arguments = contents.getArgs();
        if (arguments.length < 2) {
            return null;
        }
        String playerName = text(arguments[0]);
        String title = text(arguments[1]);
        if (title.length() > 2 && title.startsWith("[") && title.endsWith("]")) {
            title = title.substring(1, title.length() - 1);
        }
        if (playerName.isBlank() || title.isBlank()) {
            return null;
        }
        return new Announcement(playerId(arguments[0]), playerName, title.strip());
    }

    private static UUID playerId(Object argument) {
        if (argument instanceof Component component) {
            HoverEvent hover = component.getStyle().getHoverEvent();
            if (hover != null && hover.getAction() == HoverEvent.Action.SHOW_ENTITY) {
                HoverEvent.EntityTooltipInfo info = hover.getValue(HoverEvent.Action.SHOW_ENTITY);
                return info == null ? null : info.id;
            }
        }
        return null;
    }

    private static String text(Object argument) {
        return argument instanceof Component component ? component.getString().strip() : String.valueOf(argument);
    }
}
