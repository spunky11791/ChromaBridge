package com.spunky.chromabridge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

public final class ItemDumpFormatter {
    public static final int MAX_RAW_CHARS = 16_000;
    public static final int MAX_CHAT_LINE_CHARS = 160;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);

    private ItemDumpFormatter() {
    }

    public static List<String> formatRawLines(String itemId, int count, String payloadLabel, String payload, String savedRelativePath) {
        String body = payload == null || payload.isEmpty() ? "{}" : payload;
        String preview = body.length() > MAX_CHAT_LINE_CHARS
            ? body.substring(0, MAX_CHAT_LINE_CHARS) + "..."
            : body;
        return List.of(
            "Raw item: " + itemId + " x" + count,
            "Saved to: " + savedRelativePath,
            payloadLabel + ": " + preview
        );
    }

    public static String fullPayload(String itemId, int count, String payloadLabel, String payload) {
        String body = payload == null || payload.isEmpty() ? "{}" : payload;
        return itemId + " x" + count + "\n" + payloadLabel + "=" + body + "\n";
    }

    public static String writeDumpFile(Path gameDir, String itemId, String fullContent) throws IOException {
        Path logsDir = gameDir.resolve("logs");
        Files.createDirectories(logsDir);
        String safeName = (itemId == null ? "item" : itemId)
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9._-]+", "_")
            .replaceAll("^_+|_+$", "");
        if (safeName.isEmpty()) {
            safeName = "item";
        }
        String fileName = "chromabridge-itemdump-" + safeName + "-" + LocalDateTime.now().format(STAMP) + ".txt";
        Path target = logsDir.resolve(fileName);
        Files.writeString(target, fullContent, StandardCharsets.UTF_8);
        return "logs/" + fileName;
    }
}
