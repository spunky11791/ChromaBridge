package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Mod-specific DataComponent and legacy NBT formatters used by {@link DeepItemData}. */
final class ModComponentFormatters {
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

    private ModComponentFormatters() {
    }

    @SuppressWarnings("unchecked")
    static boolean tryFormatModComponent(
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
            if ("spell_container".equals(componentId)) {
                formatSpellEngineContainer(data, lines);
                return true;
            }
            if ("affix_data".equals(componentId)) {
                formatZenithAffixData(data, lines);
                return true;
            }
            if ("Tiered".equals(componentId)) {
                formatTierifyTiered(data, lines);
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

    static void appendFallbackLines(
        Map<String, Object> rootMap, boolean hasMekData, String itemId, List<List<TooltipText.Segment>> lines) {
        if (!hasMekData) {
            Double capacityFe = mekanismCapacityFe(itemId);
            if (capacityFe != null && lines.size() < DeepItemData.MAX_LINES) {
                addMekanismEnergyLines(0.0, capacityFe, lines);
            }
        }
        appendPowahEnergyLines(rootMap, itemId, lines);
    }

    private static boolean tryFormatSophisticatedScalar(
        String componentId, Object value, List<List<TooltipText.Segment>> lines) {
        if ("sophisticatedcore:number_of_inventory_slots".equals(componentId)
            || "inventorySlots".equals(componentId)) {
            int slots = intValue(value, 0);
            if (slots > 0 && lines.size() < DeepItemData.MAX_LINES) {
                lines.add(DeepItemData.line(0, "Inventory Slots: ", Integer.toString(slots)));
            }
            return true;
        }
        if ("sophisticatedcore:number_of_upgrade_slots".equals(componentId)
            || "upgradeSlots".equals(componentId)) {
            int slots = intValue(value, 0);
            if (slots > 0 && lines.size() < DeepItemData.MAX_LINES) {
                lines.add(DeepItemData.line(0, "Upgrade Slots: ", Integer.toString(slots)));
            }
            return true;
        }
        if ("sophisticatedstorage:wood_type".equals(componentId)
            || "sophisticatedstorage:simple_material".equals(componentId)) {
            String rendered = DeepItemData.scalar(componentId, value);
            if (rendered != null && lines.size() < DeepItemData.MAX_LINES) {
                String label = "sophisticatedstorage:wood_type".equals(componentId) ? "Wood Type: " : "Material: ";
                lines.add(DeepItemData.line(0, label, DeepItemData.humanize(rendered)));
            }
            return true;
        }
        if ("sophisticatedstorage:packed".equals(componentId)
            || "sophisticatedstorage:locked".equals(componentId)
            || "sophisticatedstorage:double_chest".equals(componentId)) {
            if (booleanValue(value) && lines.size() < DeepItemData.MAX_LINES) {
                lines.add(DeepItemData.line(0, DeepItemData.humanize(componentId) + ": ", "Yes"));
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
                String partLabel = DeepItemData.humanize(partId);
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
        if (!partRows.isEmpty() && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(DeepItemData.line(0, "Parts:", null));
            for (String[] row : partRows) {
                if (lines.size() >= DeepItemData.MAX_LINES) {
                    return;
                }
                lines.add(DeepItemData.line(1, row[0], row[1]));
            }
        }
        if (brokenCount > 0 && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(DeepItemData.line(0, "Broken Count: ", Integer.toString(brokenCount)));
        }
        if (repairedCount > 0 && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(DeepItemData.line(0, "Repaired Count: ", Integer.toString(repairedCount)));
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
                        names.add(DeepItemData.humanize(matId));
                    }
                }
            }
        } else if (components.get("silentgear:material") instanceof Map<?, ?> singleMat) {
            String matId = stringValue(singleMat.get("material"));
            if (!matId.isEmpty()) {
                names.add(DeepItemData.humanize(matId));
            }
        }
        String grade = stringValue(components.get("silentgear:grade")).strip();
        if (names.isEmpty()) {
            return "";
        }
        String joined = String.join(", ", names);
        return grade.isEmpty() ? joined : joined + " (Grade " + grade + ")";
    }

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
                            traits.add(level > 0
                                ? DeepItemData.humanize(traitId) + " " + level
                                : DeepItemData.humanize(traitId));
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
                statRows.add(new String[] {DeepItemData.humanize(propKey) + ": ", DeepItemData.number(propKey, numeric)});
            } else {
                String rendered = DeepItemData.scalar(propKey, propVal);
                if (rendered != null) {
                    statRows.add(new String[] {DeepItemData.humanize(propKey) + ": ", rendered});
                }
            }
        }
        if (traitsSummary != null && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(DeepItemData.line(0, "Traits: ", traitsSummary));
        }
        if (!statRows.isEmpty() && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(DeepItemData.line(0, "Stats:", null));
            for (String[] row : statRows) {
                if (lines.size() >= DeepItemData.MAX_LINES) {
                    return;
                }
                lines.add(DeepItemData.line(1, row[0], row[1]));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void formatZenithAffixData(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        int socketCount = data.get("sockets") instanceof Number sockets ? sockets.intValue() : 0;
        int gemCount = 0;
        if (data.get("gems") instanceof List<?> gems && !gems.isEmpty()) {
            List<String> names = new java.util.ArrayList<>();
            for (Object gem : gems) {
                if (gem instanceof Map<?, ?> gemMap && gemMap.get("gem") != null) {
                    names.add(DeepItemData.humanize(String.valueOf(gemMap.get("gem"))));
                } else if (gem != null && !String.valueOf(gem).isBlank()) {
                    names.add(DeepItemData.humanize(String.valueOf(gem)));
                }
            }
            gemCount = names.size();
            if (!names.isEmpty()) {
                lines.add(DeepItemData.line(0, "Gems: ", String.join(", ", names)));
            }
        }
        int emptySockets = Math.max(0, socketCount - gemCount);
        for (int i = 0; i < emptySockets; i++) {
            lines.add(List.of(new TooltipText.Segment("\u25CB Empty Socket", 0xAAAAAA)));
        }
        if (data.get("affixes") instanceof Map<?, ?> affixes && !affixes.isEmpty()) {
            List<String> names = new java.util.ArrayList<>();
            for (Object key : affixes.keySet()) {
                if (key != null && !String.valueOf(key).isBlank()) {
                    names.add(DeepItemData.humanize(String.valueOf(key)));
                }
            }
            if (!names.isEmpty()) {
                lines.add(DeepItemData.line(0, "Affixes: ", String.join(", ", names)));
            }
        }
    }

    private static void formatTierifyTiered(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        Object tier = data.get("Tier");
        if (tier != null && !String.valueOf(tier).isBlank()) {
            lines.add(DeepItemData.line(0, "Tier: ", DeepItemData.humanize(String.valueOf(tier))));
        }
    }

    private static void formatSpellEngineContainer(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        Object pool = data.get("pool");
        if (pool != null && !String.valueOf(pool).isBlank()) {
            lines.add(DeepItemData.line(0, "Spell Pool: ", DeepItemData.humanize(String.valueOf(pool))));
        }
        Object maxCount = data.get("max_spell_count");
        if (maxCount instanceof Number n && n.intValue() > 0) {
            lines.add(DeepItemData.line(0, "Spell Slots: ", String.valueOf(n.intValue())));
        }
        if (data.get("spell_ids") instanceof List<?> spellIds && !spellIds.isEmpty()) {
            List<String> names = new java.util.ArrayList<>();
            for (Object entry : spellIds) {
                if (entry != null && !String.valueOf(entry).isBlank()) {
                    names.add(DeepItemData.humanize(String.valueOf(entry)));
                }
            }
            if (!names.isEmpty()) {
                lines.add(DeepItemData.line(0, "Spells: ", String.join(", ", names)));
            }
        }
    }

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
            sorted.sort(Comparator.comparingInt(slot -> intValue(slot.get("index"), 0)));
            for (Map<String, Object> slot : sorted) {
                String spellId = stringValue(slot.get("id"));
                if (spellId.isEmpty() || "irons_spellbooks:none".equals(spellId)) {
                    continue;
                }
                String spellName = DeepItemData.humanize(spellId);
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
        lines.add(DeepItemData.line(0, header, null));
        for (String slotLine : slotLines) {
            if (lines.size() >= DeepItemData.MAX_LINES) {
                return;
            }
            int colon = slotLine.indexOf(": ");
            lines.add(DeepItemData.line(1, slotLine.substring(0, colon + 2), slotLine.substring(colon + 2)));
        }
    }

    @SuppressWarnings("unchecked")
    private static void formatArsSpellCaster(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        int maxSlots = intValue(data.get("max_slots"), -1);
        int currentSlot = intValue(data.get("current_slot"), -1);
        String flavorText = DeepItemData.text(stringValue(data.get("flavor_text")));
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
                            String glyph = DeepItemData.humanize(rawPart);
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
        lines.add(DeepItemData.line(0, header, null));
        if (maxSlots > 1 && currentSlot >= 0 && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(DeepItemData.line(1, "Active Slot: ", Integer.toString(currentSlot + 1)));
        }
        if (flavorText != null && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(DeepItemData.line(1, "Flavor: ", flavorText));
        }
        for (var slot : renderedSlots) {
            if (lines.size() >= DeepItemData.MAX_LINES) {
                return;
            }
            lines.add(DeepItemData.line(1, "Slot " + (slot.getKey() + 1) + ": ", slot.getValue()));
        }
    }

    private static void formatModularRouters(Map<String, Object> data, List<List<TooltipText.Segment>> lines) {
        List<String[]> rows = new ArrayList<>();
        String direction = stringValue(data.get("Direction")).strip();
        if (!direction.isEmpty() && !"NONE".equalsIgnoreCase(direction)) {
            rows.add(new String[] {"Direction: ", DeepItemData.humanize(direction)});
        }
        String redstone = stringValue(data.get("RedstoneMode")).strip();
        if (!redstone.isEmpty()) {
            rows.add(new String[] {"Redstone: ", DeepItemData.humanize(redstone)});
        }
        String termination = stringValue(data.get("Termination")).strip();
        if (!termination.isEmpty() && !"NONE".equalsIgnoreCase(termination)) {
            rows.add(new String[] {"Termination: ", DeepItemData.humanize(termination)});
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
        lines.add(DeepItemData.line(0, "Module Settings:", null));
        for (String[] row : rows) {
            if (lines.size() >= DeepItemData.MAX_LINES) {
                return;
            }
            lines.add(DeepItemData.line(1, row[0], row[1]));
        }
    }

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
        if (!nativeCoversEnergy && (totalJoules > 0.0 || capacityFe != null) && lines.size() < DeepItemData.MAX_LINES) {
            addMekanismEnergyLines(totalJoules / 2.5, capacityFe, lines);
        }
        if (!nativeCoversGas) {
            formatMekTanks(data.get("GasTanks"), "Gas", "gasName", "amount", lines);
        }
        formatMekTanks(data.get("InfusionTanks"), "Infusion", "infuseTypeName", "amount", lines);
        formatMekTanks(data.get("PigmentTanks"), "Pigment", "pigmentName", "amount", lines);
        formatMekTanks(data.get("SlurryTanks"), "Slurry", "slurryName", "amount", lines);
        formatMekTanks(data.get("FluidTanks"), "Fluid", "FluidName", "Amount", lines);
        if (data.get("modules") instanceof Map<?, ?> modules && !modules.isEmpty() && lines.size() < DeepItemData.MAX_LINES) {
            List<String> installed = new ArrayList<>();
            for (Map.Entry<?, ?> modEntry : modules.entrySet()) {
                String modName = DeepItemData.humanize(String.valueOf(modEntry.getKey()));
                if (modName.isEmpty()) {
                    continue;
                }
                int count = modEntry.getValue() instanceof Map<?, ?> modMap ? intValue(modMap.get("amount"), 1) : 1;
                installed.add(count > 1 ? modName + " x" + count : modName);
            }
            if (!installed.isEmpty()) {
                lines.add(DeepItemData.line(0, "Modules: ", String.join(", ", installed)));
            }
        }
        if (data.get("upgrades") instanceof List<?> upgrades && !upgrades.isEmpty() && lines.size() < DeepItemData.MAX_LINES) {
            List<String> parts = new ArrayList<>();
            for (Object item : upgrades) {
                if (item instanceof Map<?, ?> upg) {
                    String type = DeepItemData.humanize(stringValue(upg.get("type")));
                    int count = intValue(upg.get("amount"), 0);
                    if (!type.isEmpty() && count > 0) {
                        parts.add(type + " x" + count);
                    }
                }
            }
            if (!parts.isEmpty()) {
                lines.add(DeepItemData.line(0, "Upgrades: ", String.join(", ", parts)));
            }
        }
        String owner = stringValue(data.get("ownerName")).strip();
        if (!owner.isEmpty() && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(List.of(
                new TooltipText.Segment("Owner: ", DeepItemData.LABEL_RGB),
                new TooltipText.Segment(owner, 0x55FF55)
            ));
        }
        if (data.containsKey("securityMode") && lines.size() < DeepItemData.MAX_LINES) {
            int sec = intValue(data.get("securityMode"), -1);
            String secName = switch (sec) {
                case 0 -> "Public";
                case 1 -> "Private";
                case 2 -> "Trusted";
                default -> DeepItemData.humanize(stringValue(data.get("securityMode")));
            };
            int secRgb = switch (sec) {
                case 1 -> 0xFF5555;
                case 2 -> 0xFFAA00;
                default -> 0x55FF55;
            };
            if (!secName.isEmpty()) {
                lines.add(List.of(
                    new TooltipText.Segment("Security: ", DeepItemData.LABEL_RGB),
                    new TooltipText.Segment(secName, secRgb)
                ));
            }
        }
        if (hasMekanismInventory(data, itemId) && lines.size() < DeepItemData.MAX_LINES) {
            boolean hasItems = data.get("Items") instanceof List<?> items && !items.isEmpty();
            lines.add(List.of(
                new TooltipText.Segment("Inventory: ", 0x55AAFF),
                new TooltipText.Segment(hasItems ? "yes" : "no", DeepItemData.LABEL_RGB)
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
            if (lines.size() >= DeepItemData.MAX_LINES) {
                return;
            }
            if (item instanceof Map<?, ?> tank && tank.get("stored") instanceof Map<?, ?> stored) {
                String id = DeepItemData.humanize(stringValue(stored.get(idKey)));
                long amount = (long) numericDouble(stored.get(amountKey));
                if (!id.isEmpty() && amount > 0) {
                    lines.add(DeepItemData.line(
                        0, label + ": ", id + " (" + String.format(Locale.ROOT, "%,d", amount) + " mB)"));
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
                new TooltipText.Segment(storedText + "/" + capText, DeepItemData.LABEL_RGB)
            ));
            if (lines.size() < DeepItemData.MAX_LINES) {
                lines.add(List.of(
                    new TooltipText.Segment("Capacity: ", 0x55AAFF),
                    new TooltipText.Segment(capText, DeepItemData.LABEL_RGB)
                ));
            }
        } else {
            lines.add(List.of(
                new TooltipText.Segment("Stored energy: ", 0x55FF55),
                new TooltipText.Segment(formatMekanismEnergy(storedFe), DeepItemData.LABEL_RGB)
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

    @SuppressWarnings("unchecked")
    private static void appendPowahEnergyLines(
        Map<String, Object> root, String itemId, List<List<TooltipText.Segment>> lines) {
        if (itemId == null || !itemId.startsWith("powah:") || lines.size() >= DeepItemData.MAX_LINES) {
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
            lines.add(List.of(
                new TooltipText.Segment("Stored: ", DeepItemData.LABEL_RGB),
                new TooltipText.Segment("Infinite", 0x555555)
            ));
            return;
        }
        if ((capacity > 0L || stored > 0L) && lines.size() < DeepItemData.MAX_LINES) {
            String storedStr = String.format(Locale.ROOT, "%,d", stored);
            String capStr = powahNumFormat(capacity);
            lines.add(List.of(
                new TooltipText.Segment("Stored: ", DeepItemData.LABEL_RGB),
                new TooltipText.Segment(storedStr + "/" + capStr + " FE", 0x555555)
            ));
        }
        if (maxIo > 0L && lines.size() < DeepItemData.MAX_LINES) {
            lines.add(List.of(
                new TooltipText.Segment("Max I/O: ", DeepItemData.LABEL_RGB),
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
}
