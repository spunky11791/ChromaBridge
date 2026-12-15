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

    public static List<List<TooltipText.Segment>> lines(Object root) {
        return lines(root, "");
    }

    @SuppressWarnings("unchecked")
    public static List<List<TooltipText.Segment>> lines(Object root, String itemId) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        boolean hasMekData = false;
        Map<String, Object> rootMap = null;
        if (root instanceof Map<?, ?> map) {
            rootMap = (Map<String, Object>) map;
            hasMekData = rootMap.containsKey("mekData");
            walk(rootMap, 0, itemId == null ? "" : itemId, lines);
        }
        if (!hasMekData) {
            Double capacityFe = mekanismCapacityFe(itemId);
            if (capacityFe != null && lines.size() < MAX_LINES) {
                addMekanismEnergyLines(0.0, capacityFe, lines);
            }
        }
        appendPowahEnergyLines(rootMap, itemId == null ? "" : itemId, lines);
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
            if (depth == 0 && tryFormatModComponent(key, value, itemId, lines)) {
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

    private static final Set<String> SUPPRESSED_MOD_COMPONENTS = Set.of(
        "silentgear:model_key",
        "silentgear:model_index",
        "silentgear:is_example",
        "silentgear:selected_slot",
        "silentgear:contained_items",
        "sophisticatedcore:main_color",
        "sophisticatedcore:accent_color",
        "sophisticatedcore:open_tab_id",
        "sophisticatedcore:sort_by",
        "sophisticatedcore:render_info_tag",
        "sophisticatedcore:shift_click_into_storage",
        "sophisticatedcore:refill_crafting_grid",
        "sophisticatedcore:refill_input",
        "sophisticatedcore:cooking_inventory",
        "sophisticatedcore:lenient_container",
        "sophisticatedbackpacks:columns_taken",
        "sophisticatedbackpacks:tier_upgrade_source_columns",
        "sophisticatedbackpacks:tier_upgrade_source_inventory_slots",
        "sophisticatedbackpacks:tier_upgrade_source_upgrade_slots",
        "sophisticatedbackpacks:tier_upgrade_operation_id",
        "sophisticatedstorage:tank_containers",
        "sophisticatedstorage:tank_upgrades",
        "sophisticatedstorage:slot_colors",
        "sophisticatedstorage:first_inventory_slot",
        "sophisticatedstorage:shows_tier",
        "sophisticatedstorage:lock_visible",
        "sophisticatedstorage:upgrades_visible",
        "sophisticatedstorage:counts_visible",
        "sophisticatedstorage:fill_levels_visible",
        "sophisticatedstorage:flat_top",
        "sophisticatedstorage:remaining_parts",
        "clothColor",
        "borderColor",
        "openTabId",
        "sortBy",
        "contentsUuid",
        "columnsTaken",
        "renderInfo",
        "lootTableName",
        "lootPercentage",
        "powah_tile_data",
        "energy_stored_main_energy",
        "energy_capacity_main_energy",
        "energy_max_extract_main_energy",
        "energy_max_receive_main_energy"
    );

    @SuppressWarnings("unchecked")
    private static boolean tryFormatModComponent(
        String componentId, Object value, String itemId, List<List<TooltipText.Segment>> lines) {
        if (SUPPRESSED_MOD_COMPONENTS.contains(componentId)) {
            return true;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> data = (Map<String, Object>) map;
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
            if ("silentgear:construction".equals(componentId)) {
                formatSilentGearConstruction(data, lines);
                return true;
            }
            if ("silentgear:properties".equals(componentId)) {
                formatSilentGearProperties(data, lines);
                return true;
            }
            if ("mekData".equals(componentId)) {
                formatMekData(data, itemId, lines);
                return true;
            }
            if ("modularrouters".equals(componentId)) {
                formatModularRouters(data, lines);
                return true;
            }
        }
        if (("Energy".equals(componentId) || "energy".equals(componentId))
            && (itemId.startsWith("refinedstorage:") || itemId.startsWith("powah:"))) {
            return true;
        }
        return tryFormatSophisticatedScalar(componentId, value, lines);
    }

    private static boolean tryFormatSophisticatedScalar(
        String componentId, Object value, List<List<TooltipText.Segment>> lines) {
        if ("sophisticatedcore:number_of_inventory_slots".equals(componentId)
            || "inventorySlots".equals(componentId)) {
            int slots = intValue(value, 0);
            if (slots > 0 && lines.size() < MAX_LINES) {
                lines.add(line(0, "Inventory Slots: ", Integer.toString(slots)));
            }
            return true;
        }
        if ("sophisticatedcore:number_of_upgrade_slots".equals(componentId)
            || "upgradeSlots".equals(componentId)) {
            int slots = intValue(value, 0);
            if (slots > 0 && lines.size() < MAX_LINES) {
                lines.add(line(0, "Upgrade Slots: ", Integer.toString(slots)));
            }
            return true;
        }
        if ("sophisticatedstorage:wood_type".equals(componentId)
            || "sophisticatedstorage:simple_material".equals(componentId)) {
            String rendered = scalar(componentId, value);
            if (rendered != null && lines.size() < MAX_LINES) {
                String label = "sophisticatedstorage:wood_type".equals(componentId) ? "Wood Type: " : "Material: ";
                lines.add(line(0, label, humanize(rendered)));
            }
            return true;
        }
        if ("sophisticatedstorage:packed".equals(componentId)
            || "sophisticatedstorage:locked".equals(componentId)
            || "sophisticatedstorage:double_chest".equals(componentId)) {
            if (booleanValue(value) && lines.size() < MAX_LINES) {
                lines.add(line(0, humanize(componentId) + ": ", "Yes"));
            }
            return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static void formatSilentGearConstruction(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        List<String[]> partRows = new ArrayList<>();
        if (data.get("parts") instanceof List<?> parts) {
            for (Object entry : parts) {
                if (!(entry instanceof Map<?, ?> partMap)) {
                    continue;
                }
                String partId = stringValue(partMap.get("part"));
                if (partId.isEmpty()) {
                    continue;
                }
                String partLabel = humanize(partId);
                String materials = extractSilentGearMaterials((Map<String, Object>) partMap);
                if (!materials.isEmpty()) {
                    partRows.add(new String[] {partLabel + ": ", materials});
                } else {
                    partRows.add(new String[] {partLabel, null});
                }
            }
        }
        int brokenCount = intValue(data.get("broken_count"), 0);
        int repairedCount = intValue(data.get("repairedCount"), 0);
        if (partRows.isEmpty() && brokenCount <= 0 && repairedCount <= 0) {
            return;
        }
        if (!partRows.isEmpty() && lines.size() < MAX_LINES) {
            lines.add(line(0, "Parts:", null));
            for (String[] row : partRows) {
                if (lines.size() >= MAX_LINES) {
                    return;
                }
                lines.add(line(1, row[0], row[1]));
            }
        }
        if (brokenCount > 0 && lines.size() < MAX_LINES) {
            lines.add(line(0, "Broken Count: ", Integer.toString(brokenCount)));
        }
        if (repairedCount > 0 && lines.size() < MAX_LINES) {
            lines.add(line(0, "Repaired Count: ", Integer.toString(repairedCount)));
        }
    }

    @SuppressWarnings("unchecked")
    private static String extractSilentGearMaterials(Map<String, Object> partMap) {
        if (!(partMap.get("item") instanceof Map<?, ?> itemMap)) {
            return "";
        }
        if (!(itemMap.get("components") instanceof Map<?, ?> components)) {
            return "";
        }
        List<String> names = new ArrayList<>();
        if (components.get("silentgear:material_list") instanceof List<?> list) {
            for (Object matEntry : list) {
                if (matEntry instanceof Map<?, ?> matMap) {
                    String matId = stringValue(matMap.get("material"));
                    if (!matId.isEmpty()) {
                        names.add(humanize(matId));
                    }
                }
            }
        } else if (components.get("silentgear:material") instanceof Map<?, ?> singleMat) {
            String matId = stringValue(singleMat.get("material"));
            if (!matId.isEmpty()) {
                names.add(humanize(matId));
            }
        }
        String grade = stringValue(components.get("silentgear:grade")).strip();
        if (names.isEmpty()) {
            return "";
        }
        String joined = String.join(", ", names);
        return grade.isEmpty() ? joined : joined + " (Grade " + grade + ")";
    }

    @SuppressWarnings("unchecked")
    private static void formatSilentGearProperties(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        String traitsSummary = null;
        List<String[]> statRows = new ArrayList<>();
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            String propKey = entry.getKey();
            Object propVal = entry.getValue();
            if ("silentgear:traits".equals(propKey) && propVal instanceof List<?> traitList) {
                List<String> traits = new ArrayList<>();
                for (Object item : traitList) {
                    if (item instanceof Map<?, ?> traitMap) {
                        String traitId = stringValue(traitMap.get("trait"));
                        if (!traitId.isEmpty()) {
                            int level = intValue(traitMap.get("level"), 0);
                            traits.add(level > 0 ? humanize(traitId) + " " + level : humanize(traitId));
                        }
                    }
                }
                if (!traits.isEmpty()) {
                    traitsSummary = String.join(", ", traits);
                }
                continue;
            }
            Number numeric = null;
            if (propVal instanceof Number number) {
                numeric = number;
            } else if (propVal instanceof Map<?, ?> valMap && valMap.get("value") instanceof Number number) {
                numeric = number;
            }
            if (numeric != null) {
                statRows.add(new String[] {humanize(propKey) + ": ", number(propKey, numeric)});
            } else {
                String rendered = scalar(propKey, propVal);
                if (rendered != null) {
                    statRows.add(new String[] {humanize(propKey) + ": ", rendered});
                }
            }
        }
        if (traitsSummary != null && lines.size() < MAX_LINES) {
            lines.add(line(0, "Traits: ", traitsSummary));
        }
        if (!statRows.isEmpty() && lines.size() < MAX_LINES) {
            lines.add(line(0, "Stats:", null));
            for (String[] row : statRows) {
                if (lines.size() >= MAX_LINES) {
                    return;
                }
                lines.add(line(1, row[0], row[1]));
            }
        }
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

    @SuppressWarnings("unchecked")
    private static void formatModularRouters(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        List<String[]> rows = new ArrayList<>();
        String direction = stringValue(data.get("Direction")).strip();
        if (!direction.isEmpty() && !"NONE".equalsIgnoreCase(direction)) {
            rows.add(new String[] {"Direction: ", humanize(direction)});
        }
        String redstone = stringValue(data.get("RedstoneMode")).strip();
        if (!redstone.isEmpty()) {
            rows.add(new String[] {"Redstone: ", humanize(redstone)});
        }
        String termination = stringValue(data.get("Termination")).strip();
        if (!termination.isEmpty() && !"NONE".equalsIgnoreCase(termination)) {
            rows.add(new String[] {"Termination: ", humanize(termination)});
        }
        int regulator = intValue(data.get("RegulatorAmount"), 0);
        if (regulator > 0) {
            rows.add(new String[] {"Regulator: ", Integer.toString(regulator)});
        }
        if (booleanValue(data.get("MatchAll"))) {
            rows.add(new String[] {"Match All: ", "Yes"});
        }
        if (data.get("Augments") instanceof List<?> augments && !augments.isEmpty()) {
            rows.add(new String[] {"Augments: ", Integer.toString(augments.size())});
        }
        if (data.get("ModuleFilter") instanceof Map<?, ?> filter
            && filter.get("Items") instanceof List<?> items && !items.isEmpty()) {
            rows.add(new String[] {"Filter Items: ", Integer.toString(items.size())});
        }
        if (rows.isEmpty()) {
            return;
        }
        lines.add(line(0, "Module Settings:", null));
        for (String[] row : rows) {
            if (lines.size() >= MAX_LINES) {
                return;
            }
            lines.add(line(1, row[0], row[1]));
        }
    }

    @SuppressWarnings("unchecked")
    private static void formatMekData(Map<String, Object> data, String itemId, List<List<TooltipText.Segment>> lines) {
        boolean nativeCoversEnergy = hasServerSafeMekanismEnergyTooltip(itemId);
        boolean nativeCoversGas = hasServerSafeMekanismGasTooltip(itemId);
        double totalJoules = 0.0;
        if (data.get("EnergyContainers") instanceof List<?> containers) {
            for (Object item : containers) {
                if (item instanceof Map<?, ?> container) {
                    totalJoules += numericDouble(container.get("stored"));
                }
            }
        }
        Double capacityFe = mekanismCapacityFe(itemId);
        if (!nativeCoversEnergy && (totalJoules > 0.0 || capacityFe != null) && lines.size() < MAX_LINES) {
            addMekanismEnergyLines(totalJoules / 2.5, capacityFe, lines);
        }
        if (!nativeCoversGas) {
            formatMekTanks(data.get("GasTanks"), "Gas", "gasName", "amount", lines);
        }
        formatMekTanks(data.get("InfusionTanks"), "Infusion", "infuseTypeName", "amount", lines);
        formatMekTanks(data.get("PigmentTanks"), "Pigment", "pigmentName", "amount", lines);
        formatMekTanks(data.get("SlurryTanks"), "Slurry", "slurryName", "amount", lines);
        formatMekTanks(data.get("FluidTanks"), "Fluid", "FluidName", "Amount", lines);
        if (data.get("modules") instanceof Map<?, ?> modules && !modules.isEmpty() && lines.size() < MAX_LINES) {
            List<String> installed = new ArrayList<>();
            for (Map.Entry<?, ?> modEntry : modules.entrySet()) {
                String modName = humanize(String.valueOf(modEntry.getKey()));
                if (modName.isEmpty()) {
                    continue;
                }
                int count = modEntry.getValue() instanceof Map<?, ?> modMap ? intValue(modMap.get("amount"), 1) : 1;
                installed.add(count > 1 ? modName + " x" + count : modName);
            }
            if (!installed.isEmpty()) {
                lines.add(line(0, "Modules: ", String.join(", ", installed)));
            }
        }
        if (data.get("upgrades") instanceof List<?> upgrades && !upgrades.isEmpty() && lines.size() < MAX_LINES) {
            List<String> parts = new ArrayList<>();
            for (Object item : upgrades) {
                if (item instanceof Map<?, ?> upg) {
                    String type = humanize(stringValue(upg.get("type")));
                    int count = intValue(upg.get("amount"), 0);
                    if (!type.isEmpty() && count > 0) {
                        parts.add(type + " x" + count);
                    }
                }
            }
            if (!parts.isEmpty()) {
                lines.add(line(0, "Upgrades: ", String.join(", ", parts)));
            }
        }
        String owner = stringValue(data.get("ownerName")).strip();
        if (!owner.isEmpty() && lines.size() < MAX_LINES) {
            lines.add(List.of(
                new TooltipText.Segment("Owner: ", LABEL_RGB),
                new TooltipText.Segment(owner, 0x55FF55)
            ));
        }
        if (data.containsKey("securityMode") && lines.size() < MAX_LINES) {
            int sec = intValue(data.get("securityMode"), -1);
            String secName = switch (sec) {
                case 0 -> "Public";
                case 1 -> "Private";
                case 2 -> "Trusted";
                default -> humanize(stringValue(data.get("securityMode")));
            };
            int secRgb = switch (sec) {
                case 1 -> 0xFF5555;
                case 2 -> 0xFFAA00;
                default -> 0x55FF55;
            };
            if (!secName.isEmpty()) {
                lines.add(List.of(
                    new TooltipText.Segment("Security: ", LABEL_RGB),
                    new TooltipText.Segment(secName, secRgb)
                ));
            }
        }
        if (hasMekanismInventory(data, itemId) && lines.size() < MAX_LINES) {
            boolean hasItems = data.get("Items") instanceof List<?> items && !items.isEmpty();
            lines.add(List.of(
                new TooltipText.Segment("Inventory: ", 0x55AAFF),
                new TooltipText.Segment(hasItems ? "yes" : "no", LABEL_RGB)
            ));
        }
    }

    private static boolean hasServerSafeMekanismEnergyTooltip(String itemId) {
        return "mekanism:atomic_disassembler".equals(itemId)
            || "mekanism:electric_bow".equals(itemId)
            || "mekanism:flamethrower".equals(itemId);
    }

    private static boolean hasServerSafeMekanismGasTooltip(String itemId) {
        return "mekanism:jetpack".equals(itemId)
            || "mekanism:jetpack_armored".equals(itemId)
            || "mekanism:scuba_tank".equals(itemId)
            || "mekanism:flamethrower".equals(itemId);
    }

    private static boolean hasMekanismInventory(Map<String, Object> data, String itemId) {
        if (data.containsKey("Items")) {
            return true;
        }
        return itemId != null && (itemId.endsWith("_energy_cube")
            || itemId.endsWith("_fluid_tank")
            || itemId.endsWith("_chemical_tank")
            || "mekanism:robit".equals(itemId)
            || "mekanism:personal_chest".equals(itemId)
            || "mekanism:personal_barrel".equals(itemId));
    }

    private static void formatMekTanks(
        Object rawTanks, String label, String idKey, String amountKey, List<List<TooltipText.Segment>> lines) {
        if (!(rawTanks instanceof List<?> tanks)) {
            return;
        }
        for (Object item : tanks) {
            if (lines.size() >= MAX_LINES) {
                return;
            }
            if (item instanceof Map<?, ?> tank && tank.get("stored") instanceof Map<?, ?> stored) {
                String id = humanize(stringValue(stored.get(idKey)));
                long amount = (long) numericDouble(stored.get(amountKey));
                if (!id.isEmpty() && amount > 0) {
                    lines.add(line(0, label + ": ", id + " (" + String.format(Locale.ROOT, "%,d", amount) + " mB)"));
                }
            }
        }
    }

    private static void addMekanismEnergyLines(
        double storedFe, Double capacityFe, List<List<TooltipText.Segment>> lines) {
        if (capacityFe != null) {
            String capText = Double.isInfinite(capacityFe) ? "Infinite" : formatMekanismEnergy(capacityFe);
            String storedText = Double.isInfinite(capacityFe) ? "Infinite" : formatMekanismEnergy(storedFe);
            lines.add(List.of(
                new TooltipText.Segment("Stored energy: ", 0x55FF55),
                new TooltipText.Segment(storedText + "/" + capText, LABEL_RGB)
            ));
            if (lines.size() < MAX_LINES) {
                lines.add(List.of(
                    new TooltipText.Segment("Capacity: ", 0x55AAFF),
                    new TooltipText.Segment(capText, LABEL_RGB)
                ));
            }
        } else {
            lines.add(List.of(
                new TooltipText.Segment("Stored energy: ", 0x55FF55),
                new TooltipText.Segment(formatMekanismEnergy(storedFe), LABEL_RGB)
            ));
        }
    }

    private static Double mekanismCapacityFe(String itemId) {
        if (itemId == null || !itemId.startsWith("mekanism:")) {
            return null;
        }
        return switch (itemId) {
            case "mekanism:basic_energy_cube" -> 1_600_000.0;
            case "mekanism:advanced_energy_cube" -> 6_400_000.0;
            case "mekanism:elite_energy_cube" -> 25_600_000.0;
            case "mekanism:ultimate_energy_cube" -> 102_400_000.0;
            case "mekanism:creative_energy_cube" -> Double.POSITIVE_INFINITY;
            default -> null;
        };
    }

    private static String formatMekanismEnergy(double fe) {
        if (fe >= 1_000_000_000.0) {
            return String.format(Locale.ROOT, "%.2f GFE", fe / 1_000_000_000.0);
        }
        if (fe >= 1_000_000.0) {
            return String.format(Locale.ROOT, "%.2f MFE", fe / 1_000_000.0);
        }
        if (fe >= 1_000.0) {
            return String.format(Locale.ROOT, "%.2f kFE", fe / 1_000.0);
        }
        return String.format(Locale.ROOT, "%.0f FE", fe);
    }

    private static double numericDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.parseDouble(text.strip());
            } catch (NumberFormatException ignored) {
                return 0.0;
            }
        }
        return 0.0;
    }

    private static String stringValue(Object value) {
        return value instanceof String text ? text : "";
    }

    @SuppressWarnings("unchecked")
    private static void appendPowahEnergyLines(
        Map<String, Object> root, String itemId, List<List<TooltipText.Segment>> lines) {
        if (itemId == null || !itemId.startsWith("powah:") || lines.size() >= MAX_LINES) {
            return;
        }
        Map<String, Object> energySource = root;
        if (root != null && root.get("powah_tile_data") instanceof Map<?, ?> tileData) {
            energySource = (Map<String, Object>) tileData;
        }
        long[] spec = powahSpec(itemId);
        long stored = energySource != null ? (long) numericDouble(energySource.get("energy_stored_main_energy")) : 0L;
        long nbtCap = energySource != null ? (long) numericDouble(energySource.get("energy_capacity_main_energy")) : 0L;
        long nbtMaxIo = energySource != null ? (long) numericDouble(energySource.get("energy_max_extract_main_energy")) : 0L;
        long capacity = nbtCap > 0L ? nbtCap : (spec != null ? spec[0] : 0L);
        long maxIo = nbtMaxIo > 0L ? nbtMaxIo : (spec != null ? spec[1] : 0L);

        if (capacity < 0L) {
            // Creative energy cell
            lines.add(List.of(
                new TooltipText.Segment("Stored: ", LABEL_RGB),
                new TooltipText.Segment("Infinite", 0x555555)
            ));
            return;
        }
        if ((capacity > 0L || stored > 0L) && lines.size() < MAX_LINES) {
            String storedStr = String.format(Locale.ROOT, "%,d", stored);
            String capStr = powahNumFormat(capacity);
            lines.add(List.of(
                new TooltipText.Segment("Stored: ", LABEL_RGB),
                new TooltipText.Segment(storedStr + "/" + capStr + " FE", 0x555555)
            ));
        }
        if (maxIo > 0L && lines.size() < MAX_LINES) {
            lines.add(List.of(
                new TooltipText.Segment("Max I/O: ", LABEL_RGB),
                new TooltipText.Segment(powahNumFormat(maxIo) + " FE/t", 0x555555)
            ));
        }
    }

    private static long[] powahSpec(String itemId) {
        String path = itemId.substring("powah:".length());
        if ("energy_cell_creative".equals(path)) {
            return new long[] {-1L, 0L};
        }
        int tierIdx = powahTierIndex(path);
        if (tierIdx < 0) {
            return null;
        }
        long[] prod = {250L, 1_000L, 2_500L, 10_000L, 25_000L, 100_000L, 500_000L};
        long p = prod[tierIdx];
        if (path.startsWith("battery_") || path.startsWith("energy_cell_") || path.startsWith("player_transmitter_")) {
            return new long[] {p * 4_000L, p * 4L};
        }
        if (path.startsWith("ender_cell_")) {
            return new long[] {0L, p * 4L};
        }
        if (path.startsWith("ender_gate_")) {
            return new long[] {0L, p * 2L};
        }
        if (path.startsWith("reactor_")) {
            return new long[] {p * 1_000L, p * 4L};
        }
        return null;
    }

    private static int powahTierIndex(String path) {
        if (path.endsWith("_starter")) return 0;
        if (path.endsWith("_basic")) return 1;
        if (path.endsWith("_hardened")) return 2;
        if (path.endsWith("_blazing")) return 3;
        if (path.endsWith("_niotic")) return 4;
        if (path.endsWith("_spirited")) return 5;
        if (path.endsWith("_nitro")) return 6;
        return -1;
    }

    private static String powahNumFormat(long value) {
        if (value < 1_000L) {
            return Long.toString(value);
        }
        long[] thresholds = {1_000_000_000_000L, 1_000_000_000L, 1_000_000L, 1_000L};
        String[] suffixes = {"T", "B", "M", "k"};
        for (int i = 0; i < thresholds.length; i++) {
            if (value >= thresholds[i]) {
                long scaled = value / (thresholds[i] / 10L);
                if (scaled < 100L && scaled % 10L != 0L) {
                    return String.format(Locale.ROOT, "%.1f%s", scaled / 10.0, suffixes[i]);
                }
                return (scaled / 10L) + suffixes[i];
            }
        }
        return Long.toString(value);
    }
}
