package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Merges tooltip line sources without duplicates and within Discord-friendly size limits. */
public final class TooltipMerge {
    public static final int MAX_LINES = 80;
    public static final int MAX_CHARS = 6000;

    private TooltipMerge() {
    }

    public static List<List<TooltipText.Segment>> merge(List<List<TooltipText.Segment>> primary,
                                                        List<List<TooltipText.Segment>> extra) {
        List<List<TooltipText.Segment>> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int chars = 0;
        for (List<List<TooltipText.Segment>> source : List.of(primary, extra)) {
            for (List<TooltipText.Segment> line : source) {
                String plain = TooltipText.plain(List.of(line));
                String key = plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                boolean blank = plain.isBlank();
                boolean breakdown = plain.stripLeading().startsWith("\u22ee");
                if ((!blank && !breakdown && !seen.add(key)) || (blank && (result.isEmpty() || lastIsBlank(result)))) {
                    continue;
                }
                if (result.size() >= MAX_LINES || chars + plain.length() > MAX_CHARS) {
                    return trimTrailingBlank(result);
                }
                result.add(line);
                chars += plain.length();
            }
        }
        return trimTrailingBlank(result);
    }

    public static List<List<TooltipText.Segment>> mergeWithPreferredDuplicates(
        List<List<TooltipText.Segment>> primary, List<List<TooltipText.Segment>> preferred
    ) {
        List<List<TooltipText.Segment>> merged = merge(primary, preferred);
        java.util.Map<String, List<TooltipText.Segment>> replacements = new java.util.HashMap<>();
        for (List<TooltipText.Segment> line : preferred) {
            replacements.putIfAbsent(key(TooltipText.plain(List.of(line))), line);
        }
        return merged.stream().map(line -> replacements.getOrDefault(
            key(TooltipText.plain(List.of(line))), line)).toList();
    }

    public static boolean hasLineStarting(List<List<TooltipText.Segment>> lines, String prefix) {
        String wanted = prefix.toLowerCase(Locale.ROOT);
        return lines.stream().anyMatch(line -> TooltipText.plain(List.of(line)).strip()
            .toLowerCase(Locale.ROOT).startsWith(wanted));
    }

    private static boolean lastIsBlank(List<List<TooltipText.Segment>> lines) {
        return TooltipText.plain(List.of(lines.get(lines.size() - 1))).isBlank();
    }

    private static String key(String plain) {
        return plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static List<List<TooltipText.Segment>> trimTrailingBlank(List<List<TooltipText.Segment>> lines) {
        List<List<TooltipText.Segment>> copy = new ArrayList<>(lines);
        while (!copy.isEmpty() && lastIsBlank(copy)) {
            copy.remove(copy.size() - 1);
        }
        return copy;
    }
}
