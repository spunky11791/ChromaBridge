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

    private static final int LABEL_RGB = 0xAAAAAA;
    private static final int VALUE_RGB = 0xFFFFFF;
    private static final int MAX_DEPTH = 4;
    private static final int MAX_LINES = 40;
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

    @SuppressWarnings("unchecked")
    public static List<List<TooltipText.Segment>> lines(Object root) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        if (root instanceof Map<?, ?> map) {
            walk((Map<String, Object>) map, 0, lines);
        }
        return lines;
    }

    @SuppressWarnings("unchecked")
    private static void walk(Map<String, Object> map, int depth, List<List<TooltipText.Segment>> lines) {
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (lines.size() >= MAX_LINES) {
                return;
            }
            String key = entry.getKey();
            if (isNoise(key)) {
                continue;
            }
            Object value = entry.getValue();
            if (depth == 0 && value instanceof Map<?, ?> nested && tryFormatModComponent(key, (Map<String, Object>) nested, lines)) {
                continue;
            }
            String label = humanize(key);
            if (value instanceof Map<?, ?> nested) {
                if (depth >= MAX_DEPTH || nested.isEmpty()) {
                    continue;
                }
                int before = lines.size();
                lines.add(line(depth, label + ":", null));
                walk((Map<String, Object>) nested, depth + 1, lines);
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
                walk((Map<String, Object>) nested, depth + 1, lines);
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

    private static String scalar(String key, Object value) {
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

    private static String number(String key, Number number) {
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

    private static String text(String raw) {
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

    private static List<TooltipText.Segment> line(int depth, String label, String value) {
        List<TooltipText.Segment> segments = new ArrayList<>();
        String indent = "  ".repeat(depth);
        segments.add(new TooltipText.Segment(indent + label, LABEL_RGB));
        if (value != null) {
            segments.add(new TooltipText.Segment(value, VALUE_RGB));
        }
        return segments;
    }

    @SuppressWarnings("unchecked")
    private static boolean tryFormatModComponent(
        String componentId, Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        if ("irons_spellbooks:spell_container".equals(componentId)) {
            formatIronsSpellContainer(data, lines);
            return true;
        }
        if ("ars_nouveau:spell_caster".equals(componentId)
            || "ars_nouveau:scry_caster".equals(componentId)
            || "ars_nouveau:tome_caster".equals(componentId)
            || "ars_nouveau:reactive_caster".equals(componentId)) {
            formatArsSpellCaster(data, lines);
            return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static void formatIronsSpellContainer(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        int maxSpells = intValue(data.get("maxSpells"), -1);
        List<String> slotLines = new ArrayList<>();
        Object rawList = data.get("data");
        if (rawList instanceof List<?> entries) {
            List<Map<String, Object>> sorted = new ArrayList<>();
            for (Object entry : entries) {
                if (entry instanceof Map<?, ?> map) {
                    sorted.add((Map<String, Object>) map);
                }
            }
            sorted.sort(java.util.Comparator.comparingInt(slot -> intValue(slot.get("index"), 0)));
            for (Map<String, Object> slot : sorted) {
                String spellId = stringValue(slot.get("id"));
                if (spellId.isEmpty() || "irons_spellbooks:none".equals(spellId)) {
                    continue;
                }
                String spellName = humanize(spellId);
                int index = intValue(slot.get("index"), -1);
                int level = intValue(slot.get("level"), 0);
                boolean locked = booleanValue(slot.get("locked"));
                StringBuilder detail = new StringBuilder(spellName);
                if (level > 0 || locked) {
                    detail.append(" (");
                    if (level > 0) {
                        detail.append("Level ").append(level);
                    }
                    if (locked) {
                        if (level > 0) {
                            detail.append(", ");
                        }
                        detail.append("Locked");
                    }
                    detail.append(')');
                }
                String prefix = index >= 0 ? "Slot " + (index + 1) + ": " : "Spell: ";
                slotLines.add(prefix + detail);
            }
        }
        if (slotLines.isEmpty() && maxSpells <= 0) {
            return;
        }
        String header = maxSpells > 0 ? "Spells (" + slotLines.size() + "/" + maxSpells + "):" : "Spells:";
        lines.add(line(0, header, null));
        for (String slotLine : slotLines) {
            if (lines.size() >= MAX_LINES) {
                return;
            }
            int colon = slotLine.indexOf(": ");
            lines.add(line(1, slotLine.substring(0, colon + 2), slotLine.substring(colon + 2)));
        }
    }

    @SuppressWarnings("unchecked")
    private static void formatArsSpellCaster(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        int maxSlots = intValue(data.get("max_slots"), -1);
        int currentSlot = intValue(data.get("current_slot"), -1);
        String flavorText = text(stringValue(data.get("flavor_text")));
        List<Map.Entry<Integer, String>> renderedSlots = new ArrayList<>();
        Object rawSpells = data.get("spells");
        if (rawSpells instanceof Map<?, ?> spellMap) {
            List<Map.Entry<Integer, Map<String, Object>>> sorted = new ArrayList<>();
            for (Map.Entry<?, ?> entry : spellMap.entrySet()) {
                if (entry.getValue() instanceof Map<?, ?> spellData) {
                    int slotIndex = parseSlotIndex(String.valueOf(entry.getKey()));
                    if (slotIndex >= 0) {
                        sorted.add(Map.entry(slotIndex, (Map<String, Object>) spellData));
                    }
                }
            }
            sorted.sort(Map.Entry.comparingByKey());
            for (var entry : sorted) {
                Map<String, Object> spell = entry.getValue();
                String name = stringValue(spell.get("name")).strip();
                List<String> glyphs = new ArrayList<>();
                if (spell.get("recipe") instanceof List<?> recipe) {
                    for (Object part : recipe) {
                        String rawPart = stringValue(part);
                        if (!rawPart.isEmpty()) {
                            String glyph = humanize(rawPart);
                            if (glyph.startsWith("Glyph ")) {
                                glyph = glyph.substring("Glyph ".length());
                            }
                            if (!glyph.isEmpty()) {
                                glyphs.add(glyph);
                            }
                        }
                    }
                }
                if (name.isEmpty() && glyphs.isEmpty()) {
                    continue;
                }
                StringBuilder summary = new StringBuilder();
                if (!name.isEmpty()) {
                    summary.append(name);
                    if (!glyphs.isEmpty()) {
                        summary.append(" (").append(String.join(", ", glyphs)).append(')');
                    }
                } else {
                    summary.append(String.join(", ", glyphs));
                }
                renderedSlots.add(Map.entry(entry.getKey(), summary.toString()));
            }
        }
        if (renderedSlots.isEmpty() && maxSlots <= 0 && flavorText == null) {
            return;
        }
        String header = maxSlots > 0 ? "Spells (" + renderedSlots.size() + "/" + maxSlots + "):" : "Spells:";
        lines.add(line(0, header, null));
        if (maxSlots > 1 && currentSlot >= 0 && lines.size() < MAX_LINES) {
            lines.add(line(1, "Active Slot: ", Integer.toString(currentSlot + 1)));
        }
        if (flavorText != null && lines.size() < MAX_LINES) {
            lines.add(line(1, "Flavor: ", flavorText));
        }
        for (var slot : renderedSlots) {
            if (lines.size() >= MAX_LINES) {
                return;
            }
            lines.add(line(1, "Slot " + (slot.getKey() + 1) + ": ", slot.getValue()));
        }
    }

    private static int parseSlotIndex(String raw) {
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static int intValue(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static boolean booleanValue(Object value) {
        return value instanceof Boolean flag && flag;
    }

    private static String stringValue(Object value) {
        return value instanceof String text ? text : "";
    }
}
