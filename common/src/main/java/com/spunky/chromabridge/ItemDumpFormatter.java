package com.spunky.chromabridge;

import java.util.List;

public final class ItemDumpFormatter {
    public static final int MAX_RAW_CHARS = 16_000;
    public static final int MAX_CHAT_LINE_CHARS = 240;

    private ItemDumpFormatter() {
    }

    public static List<String> formatRawLines(String itemId, int count, String payloadLabel, String payload) {
        String body = payload == null || payload.isEmpty() ? "{}" : payload;
        if (body.length() > MAX_RAW_CHARS) {
            body = body.substring(0, MAX_RAW_CHARS) + "... [truncated]";
        }
        String preview = body.length() > MAX_CHAT_LINE_CHARS
            ? body.substring(0, MAX_CHAT_LINE_CHARS) + "..."
            : body;
        return List.of(
            "Raw item: " + itemId + " x" + count,
            payloadLabel + ": " + preview
        );
    }

    public static String fullPayload(String itemId, int count, String payloadLabel, String payload) {
        String body = payload == null || payload.isEmpty() ? "{}" : payload;
        if (body.length() > MAX_RAW_CHARS) {
            body = body.substring(0, MAX_RAW_CHARS) + "... [truncated]";
        }
        return itemId + " x" + count + " " + payloadLabel + "=" + body;
    }
}
