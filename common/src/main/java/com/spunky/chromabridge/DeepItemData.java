package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns an item's custom data (already converted to maps, lists, numbers and strings by the loader module)
 * into readable lines, dropping the usual noise such as UUIDs and numeric array blobs.
 */
public final class DeepItemData {
    /** Placeholder for byte, int and long arrays, which are never shown. */
    public enum Blob { INSTANCE }

    static final int LABEL_RGB = 0xAAAAAA;
    static final int MAX_LINES = 40;
    private static final int VALUE_RGB = 0xFFFFFF;
    private static final int MAX_DEPTH = 4;
    private static final int MAX_LIST_ITEMS = 8;
    private static final int MAX_TEXT = 120;
    private static final Pattern UUID_TEXT = Pattern.compile(
        "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern RESOURCE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern TRANSLATION_KEY = Pattern.compile("[a-z0-9_-]+(?:\\.[a-z0-9_-]+)+");
    private static final Pattern JSON_TEXT = Pattern.compile("\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Set<String> NOISE_KEYS = Set.of(
        "id", "uuid", "count", "slot", "damage", "repaircost", "display", "enchantments", "storedenchantments",
        "attributemodifiers", "unbreakable", "hideflags", "tag", "forgecaps", "parent", "customname", "lore",
        "name", "uniqueid", "identifier", "version", "dataversion", "timestamp", "gametimeadded");

    private DeepItemData() {
    }

    public static List<List<TooltipText.Segment>> lines(Object root) {
        return lines(root, "");
    }

    @SuppressWarnings("unchecked")
    public static List<List<TooltipText.Segment>> lines(Object root, String itemId) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        boolean hasMekData = false;
        Map<String, Object> rootMap = null;
        String safeItemId = itemId == null ? "" : itemId;
        if (root instanceof Map<?, ?> map) {
            rootMap = (Map<String, Object>) map;
            hasMekData = rootMap.containsKey("mekData");
            walk(rootMap, 0, safeItemId, lines);
        }
        ModComponentFormatters.appendFallbackLines(rootMap, hasMekData, safeItemId, lines);
        return lines;
    }

    @SuppressWarnings("unchecked")
    private static void walk(Map<String, Object> map, int depth, String itemId, List<List<TooltipText.Segment>> lines) {
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (lines.size() >= MAX_LINES) {
                return;
            }
            String key = entry.getKey();
            if (isNoise(key)) {
                continue;
            }
            Object value = entry.getValue();
            if (depth == 0 && ModComponentFormatters.tryFormatModComponent(key, value, itemId, lines)) {
                continue;
            }
            String label = humanize(key);
            if (value instanceof Map<?, ?> nested) {
                if (depth >= MAX_DEPTH || nested.isEmpty()) {
                    continue;
                }
                int before = lines.size();
                lines.add(line(depth, label + ":", null));
                walk((Map<String, Object>) nested, depth + 1, "", lines);
                if (lines.size() == before + 1) {
                    lines.remove(before);
                }
            } else if (value instanceof List<?> list) {
                addList(label, list, depth, lines);
            } else {
                String rendered = scalar(key, value);
                if (rendered != null) {
                    lines.add(line(depth, label + ": ", rendered));
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void addList(String label, List<?> list, int depth, List<List<TooltipText.Segment>> lines) {
        if (list.isEmpty() || depth >= MAX_DEPTH) {
            return;
        }
        List<String> scalars = new ArrayList<>();
        boolean allScalar = true;
        for (Object element : list) {
            if (element instanceof Map<?, ?> || element instanceof List<?>) {
                allScalar = false;
                break;
            }
            String rendered = scalar("", element);
            if (rendered != null) {
                scalars.add(rendered);
            }
            if (scalars.size() >= MAX_LIST_ITEMS) {
                break;
            }
        }
        if (allScalar) {
            if (!scalars.isEmpty()) {
                lines.add(line(depth, label + ": ", String.join(", ", scalars)));
            }
            return;
        }
        int before = lines.size();
        lines.add(line(depth, label + ":", null));
        int shown = 0;
        for (Object element : list) {
            if (shown++ >= MAX_LIST_ITEMS || lines.size() >= MAX_LINES) {
                break;
            }
            if (element instanceof Map<?, ?> nested) {
                int mark = lines.size();
                walk((Map<String, Object>) nested, depth + 1, "", lines);
                if (lines.size() == mark) {
                    continue;
                }
            } else {
                String rendered = scalar("", element);
                if (rendered != null) {
                    lines.add(line(depth + 1, "", rendered));
                }
            }
        }
        if (lines.size() == before + 1) {
            lines.remove(before);
        }
    }

    static String scalar(String key, Object value) {
        if (value == null || value == Blob.INSTANCE) {
            return null;
        }
        if (value instanceof Boolean flag) {
            return flag ? "Yes" : "No";
        }
        if (value instanceof Number number) {
            return number(key, number);
        }
        if (value instanceof String text) {
            return text(text);
        }
        return null;
    }

    static String number(String key, Number number) {
        double value = number.doubleValue();
        String lowered = key.toLowerCase(Locale.ROOT);
        boolean percentKey = lowered.contains("percent") || lowered.contains("chance") || lowered.contains("rate");
        if (percentKey && value != 0 && Math.abs(value) <= 1 && !(number instanceof Integer || number instanceof Long)) {
            return trim(value * 100) + "%";
        }
        if (number instanceof Float || number instanceof Double) {
            return trim(value);
        }
        return Long.toString(number.longValue());
    }

    private static String trim(double value) {
        String text = String.format(Locale.ROOT, "%.2f", value);
        return text.contains(".") ? text.replaceAll("0+$", "").replaceAll("\\.$", "") : text;
    }

    static String text(String raw) {
        String text = raw.strip();
        if (text.isEmpty() || text.length() > 400 || UUID_TEXT.matcher(text).matches()) {
            return null;
        }
        if (text.startsWith("{") && text.contains("\"text\"")) {
            StringBuilder joined = new StringBuilder();
            var matcher = JSON_TEXT.matcher(text);
            while (matcher.find()) {
                joined.append(matcher.group(1));
            }
            text = joined.toString().strip();
        }
        if (RESOURCE.matcher(text).matches() || TRANSLATION_KEY.matcher(text).matches()) {
            text = humanize(text);
        }
        text = text.replaceAll("\u00a7[0-9A-FK-ORa-fk-or]", "").replaceAll("\\s+", " ");
        if (text.isEmpty()) {
            return null;
        }
        return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT) + "...";
    }

    static boolean isNoise(String key) {
        String normalized = key.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
        return normalized.isEmpty() || NOISE_KEYS.contains(normalized) || normalized.endsWith("uuid")
            || normalized.contains("geardata");
    }

    static String humanize(String key) {
        String name = key.contains(":") ? key.substring(key.lastIndexOf(':') + 1) : key;
        name = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        if (name.contains(".")) {
            name = String.join(".", name.split("\\.")).replaceFirst("^[^.]+\\.", "");
        }
        String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2")
            .replace('_', ' ').replace('-', ' ').replace('.', ' ').strip();
        StringBuilder words = new StringBuilder();
        String previousWord = "";
        for (String word : spaced.split("\\s+")) {
            if (word.isEmpty() || word.equalsIgnoreCase(previousWord)) {
                continue;
            }
            if (words.length() > 0) {
                words.append(' ');
            }
            words.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            previousWord = word;
        }
        return words.toString();
    }

    static List<TooltipText.Segment> line(int depth, String label, String value) {
        List<TooltipText.Segment> segments = new ArrayList<>();
        String indent = "  ".repeat(depth);
        segments.add(new TooltipText.Segment(indent + label, LABEL_RGB));
        if (value != null) {
            segments.add(new TooltipText.Segment(value, VALUE_RGB));
        }
        return segments;
    }
}
