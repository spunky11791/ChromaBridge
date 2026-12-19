package com.spunky.chromabridge.forge;

import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.spunky.chromabridge.TooltipText;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraftforge.fml.ModList;

/**
 * Isolated, dedicated-server-safe tooltip, Shift-expanded lore, and rarity pipeline for DawnCraft (Forge 1.18.2).
 * Strictly inactive whenever {@code the_vault} is loaded and only invoked for non-Vault items.
 */
final class DawnCraft {
    record RarityResult(String name, int rgb) { }

    private static final int WHITE = 0xFFFFFF;
    private static final int DARK_GRAY = 0x555555;
    private static final int GRAY = 0xAAAAAA;
    private static final int DARK_GREEN = 0x00AA00;
    private static final int GREEN = 0x55FF55;
    private static final int DARK_AQUA = 0x00AAAA;
    private static final int DARK_RED = 0xAA0000;
    private static final int DARK_PURPLE = 0xAA00AA;
    private static final int LIGHT_PURPLE = 0xFF55FF;
    private static final int AQUA = 0x55FFFF;
    private static final int BLUE = 0x5555FF;
    private static final int RED = 0xFF5555;
    private static final int GOLD = 0xFFAA00;
    private static final int YELLOW = 0xFFFF55;
    private static final int IRONS_UNIQUE_RGB = 0xE04124; // 14697252 in SpellBook.m_7373_
    private static final int APOTH_MERGED_POS = 0x7A7AF9; // 8026873 in AdventureModuleClient.applyTextFor
    private static final int APOTH_MERGED_NEG = 0xF93131; // 16331057 in AdventureModuleClient.applyTextFor
    private static final int HEXEREI_GRAY = 0x999999;     // 10066329 in Hexerei shift tooltips
    private static final UUID BASE_ATTACK_DAMAGE_UUID = UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final UUID BASE_ATTACK_SPEED_UUID = UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");
    private static final String APOTH_START = "APOTH_REMOVE_MARKER";
    private static final String APOTH_END = "APOTH_REMOVE_MARKER_2";
    private static final List<TooltipText.Segment> BLANK_LINE = List.of();

    private DawnCraft() {
    }

    private static boolean loaded(String modId) {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(modId);
    }

    /**
     * Returns true only when DawnCraft-ecosystem mods are present and Vault Hunters ({@code the_vault}) is absent,
     * guaranteeing Vault Hunters 3 stays 100% untouched even on non-Vault items.
     */
    static boolean isActive() {
        if (loaded("the_vault")) {
            return false;
        }
        return loaded("epicfight") || loaded("apotheosis") || loaded("irons_spellbooks")
            || loaded("enchantlimiter") || loaded("blue_skies") || loaded("obscure_api")
            || loaded("ob_core") || loaded("bloodandmadness") || loaded("darksouls")
            || loaded("goblinsanddungeons") || loaded("dawncraft") || loaded("mlib")
            || loaded("hexerei") || loaded("wom");
    }

    static RarityResult rarity(ItemStack stack) {
        if (stack == null || stack.isEmpty() || loaded("the_vault")) {
            return null;
        }
        try {
            RarityResult apoth = apotheosisRarity(stack);
            if (apoth != null) {
                return apoth;
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        try {
            return ironsSpellbookRarity(stack);
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return null;
        }
    }

    static boolean suppressesNbtKey(String key) {
        if (key == null) {
            return false;
        }
        return switch (key) {
            case "affix_data", "ISB_spellbook", "ISB_spell", "ISB_Spells",
                 "CustomModelData", "DSLevel", "ObscurePerks" -> true;
            default -> false;
        };
    }

    /**
     * Reconstructs the exact in-game DawnCraft tooltip (including Shift-expanded sections) in-place on a dedicated
     * server, preserving Line 0's hover-name styling and omitting non-in-game artifacts.
     */
    static List<List<TooltipText.Segment>> applyClientTooltipPipeline(
        ItemStack stack,
        Player player,
        List<List<TooltipText.Segment>> baseLines,
        boolean fallbackUsed
    ) {
        if (stack == null || stack.isEmpty()) {
            return baseLines == null ? List.of() : List.copyOf(baseLines);
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        if (baseLines != null) {
            lines.addAll(baseLines);
        }
        if (lines.isEmpty()) {
            lines.addAll(NativeChat.segments(NativeChat.styledHoverName(stack)));
        }

        // Stage 0: Missing appendHoverText / Shift-expanded lore (inserted before attributes/markers)
        runIsolated("irons_spellbooks", () -> stage0IronsSpellBookAndScroll(stack, player, lines));
        runIsolated("epicfight", () -> stage0EpicFightAddonLore(stack, lines));
        runIsolated("bloodandmadness", () -> insertBeforeAttributes(lines, bloodAndMadnessTooltip(stack)));
        runIsolated("darksouls", () -> insertBeforeAttributes(lines, darkerSoulsTooltip(stack)));
        runIsolated("ob_core", () -> insertBeforeAttributes(lines, obscuriaEssentialsTooltip(stack)));
        runIsolated("goblinsanddungeons", () -> insertBeforeAttributes(lines, goblinsAndDungeonsTooltip(stack)));
        runIsolated("hexerei", () -> insertBeforeAttributes(lines, hexereiTooltip(stack)));
        runIsolated("create", () -> insertBeforeAttributes(lines, createTooltip(stack)));
        if (fallbackUsed) {
            runIsolatedAny(() -> stage0FallbackEnchantmentsAndUnbreakable(stack, lines));
        }

        // Stage 1: In-place Apotheosis attributes (+ Shift breakdown sub-rows), affixes, sockets/gems, and mlib slot extras
        if (loaded("apotheosis")) {
            runIsolated("apotheosis", () -> stage1ApotheosisInPlace(stack, player, lines, fallbackUsed));
        } else if (fallbackUsed) {
            runIsolatedAny(() -> stage1FallbackVanillaAttributes(stack, player, lines));
        }
        runIsolated("mlib", () -> ensureMlibAttributeExtras(stack, lines));

        // Stage 2: In-place Blue Skies (When Thrown: directly above When in Main Hand:, plus Falsite uses)
        runIsolated("blue_skies", () -> stage2BlueSkiesInPlace(stack, lines));

        // Stage 3: In-place Epic Fight (TwoHanded at index 1, playerPatch Attack Damage & white %.2f Speed,
        //          white Impact -> Hit X Enemies -> Armor Negation right after Attack Speed; no Innate Skill)
        runIsolated("epicfight", () -> stage3EpicFightInPlace(stack, player, lines));

        // Stage 4: In-place Obscure API Shift + Curios + DawnCraft Masks
        runIsolated("obscure_api", () -> stage4ObscureApiShift(stack, player, lines));
        runIsolated("curios", () -> stage4CuriosInPlace(stack, player, lines));
        runIsolated("dawncraft", () -> appendDeduped(lines, dawnCraftMaskTooltip(stack)));

        // Stage 5: EnchantLimiter (Enchantment Points + EnchantedBookItem Shift cost breakdown rows)
        runIsolated("enchantlimiter", () -> stage5EnchantLimiter(stack, lines));

        // Stage 5b: Majrusz Library Item Sets & Set Bonuses (after Enchantment Points, preserving blank separators)
        runIsolated("mlib", () -> stage5bMajruszItemSets(stack, player, lines));

        // Stage 6: Iron's Spellbooks Imbued Spell at the very end (after Enchantment Points)
        runIsolated("irons_spellbooks", () -> stage6IronsImbuedSpell(stack, player, lines));

        // Stage 7: Final cleanup (defensive marker strip, Shift prompt strip, PUA glyph strip, collapse duplicate blanks)
        return cleanupLines(lines);
    }

    /** Retained for backward-compatible unit/GameTest inspection when DawnCraft mods are absent. */
    static List<List<TooltipText.Segment>> tooltipLines(ItemStack stack, Player player) {
        if (stack == null || stack.isEmpty() || !isActive()) {
            return List.of();
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        collectIsolated(lines, "bloodandmadness", () -> bloodAndMadnessTooltip(stack));
        collectIsolated(lines, "darksouls", () -> darkerSoulsTooltip(stack));
        collectIsolated(lines, "ob_core", () -> obscuriaEssentialsTooltip(stack));
        collectIsolated(lines, "goblinsanddungeons", () -> goblinsAndDungeonsTooltip(stack));
        collectIsolated(lines, "hexerei", () -> hexereiTooltip(stack));
        collectIsolated(lines, "dawncraft", () -> dawnCraftMaskTooltip(stack));
        collectIsolated(lines, "mlib", () -> majruszItemSetTooltip(stack, player));
        collectIsolated(lines, "create", () -> createTooltip(stack));
        return lines;
    }

    // -------------------------------------------------------------------------
    // Rarity extractors
    // -------------------------------------------------------------------------

    static RarityResult apotheosisRarity(ItemStack stack) {
        if (!loaded("apotheosis")) {
            return null;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("affix_data")) {
            return null;
        }
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> affixHelper = Class.forName("shadows.apotheosis.adventure.affix.AffixHelper", false, cl);
            Object lootRarity = affixHelper.getMethod("getRarity", ItemStack.class).invoke(null, stack);
            if (lootRarity == null) {
                return null;
            }
            String id = String.valueOf(lootRarity.getClass().getMethod("id").invoke(lootRarity));
            Object colorObj = lootRarity.getClass().getMethod("color").invoke(lootRarity);
            int rgb = colorObj instanceof TextColor tc ? (tc.getValue() & 0xFFFFFF) : apotheosisColorFallback(id);
            return new RarityResult(titleCase(id), rgb);
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return null;
        }
    }

    static int apotheosisColorFallback(String id) {
        if (id == null) {
            return WHITE;
        }
        return switch (id.toLowerCase(Locale.ROOT)) {
            case "common" -> 0x808080;   // 8421504
            case "uncommon" -> 0x33FF33; // 3407667
            case "rare" -> 0x5555FF;     // 5592575
            case "epic" -> 0xBB00BB;     // 12255419
            case "mythic" -> 0xED7014;
            case "ancient" -> 0xFF55FF;
            default -> WHITE;
        };
    }

    private static RarityResult ironsSpellbookRarity(ItemStack stack) {
        if (!loaded("irons_spellbooks")) {
            return null;
        }
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> spellBookClass = Class.forName("io.redspace.ironsspellbooks.item.SpellBook", false, cl);
            if (spellBookClass.isInstance(stack.getItem())) {
                Object unique = spellBookClass.getMethod("isUnique").invoke(stack.getItem());
                if (Boolean.TRUE.equals(unique)) {
                    return new RarityResult("Unique", IRONS_UNIQUE_RGB);
                }
                Object spellRarity = spellBookClass.getMethod("getRarity").invoke(stack.getItem());
                return spellRarityResult(spellRarity);
            }
            Class<?> scrollClass = Class.forName("io.redspace.ironsspellbooks.item.Scroll", false, cl);
            if (scrollClass.isInstance(stack.getItem())) {
                Class<?> spellDataClass = Class.forName(
                    "io.redspace.ironsspellbooks.capabilities.spell.SpellData", false, cl);
                Object spellData = spellDataClass.getMethod("getSpellData", ItemStack.class).invoke(null, stack);
                if (spellData != null) {
                    Object spell = spellDataClass.getMethod("getSpell").invoke(spellData);
                    if (spell != null && ironsSpellId(spell) > 0) {
                        Object spellRarity = spell.getClass().getMethod("getRarity").invoke(spell);
                        return spellRarityResult(spellRarity);
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    private static RarityResult spellRarityResult(Object spellRarity) {
        if (spellRarity == null) {
            return null;
        }
        try {
            String enumName = String.valueOf(spellRarity);
            String label = titleCase(enumName);
            int rgb = spellRarityColorFallback(enumName);
            Object display = spellRarity.getClass().getMethod("getDisplayName").invoke(spellRarity);
            if (display instanceof Component comp) {
                String text = comp.getString().strip();
                if (!text.isBlank()) {
                    label = text;
                }
                TextColor tc = comp.getStyle().getColor();
                if (tc != null) {
                    rgb = tc.getValue() & 0xFFFFFF;
                }
            }
            return new RarityResult(label, rgb);
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return null;
        }
    }

    private static int spellRarityColorFallback(String enumName) {
        if (enumName == null) {
            return GRAY;
        }
        return switch (enumName.toUpperCase(Locale.ROOT)) {
            case "COMMON" -> GRAY;
            case "UNCOMMON" -> GREEN;
            case "RARE" -> AQUA;
            case "EPIC" -> LIGHT_PURPLE;
            case "LEGENDARY" -> GOLD;
            default -> GRAY;
        };
    }

    // -------------------------------------------------------------------------
    // Stage 0: Iron's Spellbooks (SpellBook/Scroll), Epic Fight 14 addon lore,
    //          Shift-expanded mod lore, and fallback enchantments/Unbreakable
    // -------------------------------------------------------------------------

    private static void stage0IronsSpellBookAndScroll(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> spellBookClass = Class.forName("io.redspace.ironsspellbooks.item.SpellBook", false, cl);
            if (spellBookClass.isInstance(stack.getItem())) {
                List<List<TooltipText.Segment>> missingHeader = new ArrayList<>();
                boolean hasBookRarityLine = containsPlainIgnoreCase(lines, "spell book");
                boolean hasSlotCountLine = containsPlainIgnoreCase(lines, "spell slots");
                if (!hasBookRarityLine) {
                    boolean unique = Boolean.TRUE.equals(spellBookClass.getMethod("isUnique").invoke(stack.getItem()));
                    Component rarityComp;
                    if (unique) {
                        rarityComp = new TranslatableComponent("tooltip.irons_spellbooks.spellbook_unique")
                            .withStyle(style -> style.withColor(TextColor.fromRgb(IRONS_UNIQUE_RGB)));
                    } else {
                        Object sr = spellBookClass.getMethod("getRarity").invoke(stack.getItem());
                        rarityComp = (Component) sr.getClass().getMethod("getDisplayName").invoke(sr);
                    }
                    Component header = new TranslatableComponent(
                        "tooltip.irons_spellbooks.spellbook_rarity", rarityComp).withStyle(ChatFormatting.GRAY);
                    missingHeader.addAll(NativeChat.segments(header));
                }
                if (!hasSlotCountLine) {
                    int slots = ((Number) spellBookClass.getMethod("getSpellSlots").invoke(stack.getItem())).intValue();
                    Component count = new TranslatableComponent(
                        "tooltip.irons_spellbooks.spellbook_spell_count", slots).withStyle(ChatFormatting.GRAY);
                    missingHeader.addAll(NativeChat.segments(count));
                }
                if (!missingHeader.isEmpty()) {
                    insertBeforeAttributes(lines, missingHeader);
                }

                Class<?> bookDataClass = Class.forName(
                    "io.redspace.ironsspellbooks.capabilities.spellbook.SpellBookData", false, cl);
                Object bookData = bookDataClass.getMethod("getSpellBookData", ItemStack.class).invoke(null, stack);
                if (bookData != null) {
                    Object activeSpell = bookDataClass.getMethod("getActiveSpell").invoke(bookData);
                    if (activeSpell != null && ironsSpellId(activeSpell) > 0) {
                        List<List<TooltipText.Segment>> activeLines =
                            buildIronsActiveSpellTooltip(activeSpell, player, "SPELLBOOK");
                        if (!activeLines.isEmpty()
                            && !containsPlainIgnoreCase(lines, "Mana Cost")
                            && !containsPlainIgnoreCase(lines, "Mana/s")
                            && !containsPlainIgnoreCase(lines, "Cooldown")) {
                            insertBeforeAttributes(lines, activeLines);
                        }
                    }
                }
                return;
            }

            Class<?> scrollClass = Class.forName("io.redspace.ironsspellbooks.item.Scroll", false, cl);
            if (scrollClass.isInstance(stack.getItem())) {
                Class<?> spellDataClass = Class.forName(
                    "io.redspace.ironsspellbooks.capabilities.spell.SpellData", false, cl);
                Object spellData = spellDataClass.getMethod("getSpellData", ItemStack.class).invoke(null, stack);
                if (spellData != null) {
                    Object spell = spellDataClass.getMethod("getSpell").invoke(spellData);
                    if (spell != null && ironsSpellId(spell) > 0 && !containsPlainIgnoreCase(lines, "When in Spell Book:")) {
                        List<List<TooltipText.Segment>> scrollLines = buildIronsScrollTooltip(spell, player);
                        if (!scrollLines.isEmpty()) {
                            insertBeforeAttributes(lines, scrollLines);
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static List<List<TooltipText.Segment>> buildIronsActiveSpellTooltip(
        Object spell, Player player, String castSourceName
    ) throws Throwable {
        ClassLoader cl = DawnCraft.class.getClassLoader();
        Class<?> castSourceClass = Class.forName("io.redspace.ironsspellbooks.spells.CastSource", false, cl);
        Class<?> spellTypeClass = Class.forName("io.redspace.ironsspellbooks.spells.SpellType", false, cl);
        Class<?> magicManager = Class.forName("io.redspace.ironsspellbooks.capabilities.magic.MagicManager", false, cl);

        Object spellType = spell.getClass().getMethod("getSpellType").invoke(spell);
        int level = ((Number) spell.getClass().getMethod("getLevel", LivingEntity.class).invoke(spell, (Object) null)).intValue();
        Component spellDisplayName = (Component) spellTypeClass.getMethod("getDisplayName").invoke(spellType);
        Object school = spellTypeClass.getMethod("getSchoolType").invoke(spellType);
        Component schoolDisplay = (Component) school.getClass().getMethod("getDisplayName").invoke(school);
        Component title = new TranslatableComponent(
            "tooltip.irons_spellbooks.selected_spell",
            spellDisplayName,
            new TextComponent(Integer.toString(level))
        ).withStyle(schoolDisplay.getStyle());

        List<MutableComponent> uniqueInfo = invokeIronsUniqueInfo(spell, player);
        Object castType = spell.getClass().getMethod("getCastType").invoke(spell);
        int manaCost = ((Number) spell.getClass().getMethod("getManaCost").invoke(spell)).intValue();
        MutableComponent manaComp = ironsManaCostComponent(castType, manaCost);

        int cdTicks = computeIronsCooldownTicks(magicManager, spellTypeClass, castSourceClass, spell, spellType, player, castSourceName);
        String cdFormatted = ironsTimeFromTicks((float) cdTicks, 1);
        MutableComponent cdComp = new TranslatableComponent(
            "tooltip.irons_spellbooks.cooldown_length_seconds", cdFormatted).withStyle(ChatFormatting.BLUE);

        List<List<TooltipText.Segment>> out = new ArrayList<>();
        out.add(BLANK_LINE);
        out.addAll(NativeChat.segments(title));
        for (MutableComponent info : uniqueInfo) {
            if (info != null) {
                out.addAll(NativeChat.segments(
                    new TextComponent(" ").append(info.copy().withStyle(ChatFormatting.DARK_GREEN))));
            }
        }
        if (!"INSTANT".equals(String.valueOf(castType))) {
            int castTicks = ((Number) spell.getClass()
                .getMethod("getEffectiveCastTime", LivingEntity.class).invoke(spell, player)).intValue();
            String castFormatted = ironsTimeFromTicks((float) castTicks, 1);
            MutableComponent castComp = ironsCastTimeComponent(castType, castFormatted);
            out.addAll(NativeChat.segments(new TextComponent(" ").append(castComp)));
        }
        boolean includeMana = true;
        if ("SWORD".equals(castSourceName)) {
            includeMana = ironsSwordsConsumeMana();
        }
        if (includeMana) {
            out.addAll(NativeChat.segments(manaComp));
        }
        out.addAll(NativeChat.segments(cdComp));
        return out;
    }

    private static List<List<TooltipText.Segment>> buildIronsScrollTooltip(
        Object spell, Player player
    ) throws Throwable {
        ClassLoader cl = DawnCraft.class.getClassLoader();
        Class<?> castSourceClass = Class.forName("io.redspace.ironsspellbooks.spells.CastSource", false, cl);
        Class<?> spellTypeClass = Class.forName("io.redspace.ironsspellbooks.spells.SpellType", false, cl);
        Class<?> magicManager = Class.forName("io.redspace.ironsspellbooks.capabilities.magic.MagicManager", false, cl);

        Object spellType = spell.getClass().getMethod("getSpellType").invoke(spell);
        if ("NONE_SPELL".equals(String.valueOf(spellType))) {
            return List.of();
        }
        int level = ((Number) spell.getClass().getMethod("getLevel", LivingEntity.class).invoke(spell, (Object) null)).intValue();
        Object spellRarity = spell.getClass().getMethod("getRarity").invoke(spell);
        MutableComponent rarityDisplay = (MutableComponent) spellRarity.getClass().getMethod("getDisplayName").invoke(spellRarity);
        MutableComponent levelLine = new TextComponent(" ").append(
            new TranslatableComponent("tooltip.irons_spellbooks.level", level)
                .append(" ")
                .append(new TranslatableComponent("tooltip.irons_spellbooks.rarity", rarityDisplay.getString()))
                .withStyle(rarityDisplay.getStyle())
        );

        List<MutableComponent> uniqueInfo = invokeIronsUniqueInfo(spell, player);
        Object castType = spell.getClass().getMethod("getCastType").invoke(spell);
        int manaCost = ((Number) spell.getClass().getMethod("getManaCost").invoke(spell)).intValue();
        MutableComponent manaComp = ironsManaCostComponent(castType, manaCost);

        int cdTicks = computeIronsCooldownTicks(magicManager, spellTypeClass, castSourceClass, spell, spellType, player, "SCROLL");
        String cdFormatted = ironsTimeFromTicks((float) cdTicks, 1);
        MutableComponent cdComp = new TranslatableComponent(
            "tooltip.irons_spellbooks.cooldown_length_seconds", cdFormatted).withStyle(ChatFormatting.BLUE);
        MutableComponent headerComp = new TranslatableComponent("tooltip.irons_spellbooks.scroll_tooltip")
            .withStyle(ChatFormatting.GRAY);
        Object school = spell.getClass().getMethod("getSchoolType").invoke(spell);
        Component schoolDisplay = ((Component) school.getClass().getMethod("getDisplayName").invoke(school)).copy();

        List<List<TooltipText.Segment>> out = new ArrayList<>();
        out.addAll(NativeChat.segments(levelLine));
        for (MutableComponent info : uniqueInfo) {
            if (info != null) {
                out.addAll(NativeChat.segments(
                    new TextComponent(" ").append(info.copy().withStyle(ChatFormatting.DARK_GREEN))));
            }
        }
        if (!"INSTANT".equals(String.valueOf(castType))) {
            int castTicks = ((Number) spell.getClass()
                .getMethod("getEffectiveCastTime", LivingEntity.class).invoke(spell, player)).intValue();
            String castFormatted = ironsTimeFromTicks((float) castTicks, 1);
            MutableComponent castComp = ironsCastTimeComponent(castType, castFormatted);
            out.addAll(NativeChat.segments(new TextComponent(" ").append(castComp)));
        }
        out.add(BLANK_LINE);
        out.addAll(NativeChat.segments(headerComp));
        out.addAll(NativeChat.segments(manaComp));
        out.addAll(NativeChat.segments(cdComp));
        out.addAll(NativeChat.segments(schoolDisplay));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<MutableComponent> invokeIronsUniqueInfo(Object spell, Player player) {
        try {
            Object raw = spell.getClass().getMethod("getUniqueInfo", LivingEntity.class).invoke(spell, player);
            if (raw instanceof List<?> list) {
                return (List<MutableComponent>) list;
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return List.of();
    }

    private static int computeIronsCooldownTicks(
        Class<?> magicManager,
        Class<?> spellTypeClass,
        Class<?> castSourceClass,
        Object spell,
        Object spellType,
        Player player,
        String castSourceName
    ) {
        try {
            @SuppressWarnings({"rawtypes", "unchecked"})
            Object castSource = Enum.valueOf((Class<? extends Enum>) castSourceClass, castSourceName);
            return ((Number) magicManager
                .getMethod("getEffectiveSpellCooldown", spellTypeClass, Player.class, castSourceClass)
                .invoke(null, spellType, player, castSource)).intValue();
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        try {
            int base = ((Number) spell.getClass().getMethod("getSpellCooldown").invoke(spell)).intValue();
            return "SWORD".equals(castSourceName) ? base * 2 : base;
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return 0;
        }
    }

    private static MutableComponent ironsCastTimeComponent(Object castType, String formattedTime) {
        String name = String.valueOf(castType);
        return switch (name) {
            case "CONTINUOUS" -> new TranslatableComponent("tooltip.irons_spellbooks.cast_continuous", formattedTime)
                .withStyle(ChatFormatting.BLUE);
            case "LONG" -> new TranslatableComponent("tooltip.irons_spellbooks.cast_long", formattedTime)
                .withStyle(ChatFormatting.BLUE);
            case "CHARGE" -> new TranslatableComponent("tooltip.irons_spellbooks.cast_charge", formattedTime)
                .withStyle(ChatFormatting.BLUE);
            default -> new TranslatableComponent("ui.irons_spellbooks.cast_instant")
                .withStyle(ChatFormatting.BLUE);
        };
    }

    private static MutableComponent ironsManaCostComponent(Object castType, int manaCost) {
        if ("CONTINUOUS".equals(String.valueOf(castType))) {
            return new TranslatableComponent("tooltip.irons_spellbooks.mana_cost_per_second", manaCost * 2)
                .withStyle(ChatFormatting.BLUE);
        }
        return new TranslatableComponent("tooltip.irons_spellbooks.mana_cost", manaCost)
            .withStyle(ChatFormatting.BLUE);
    }

    static String ironsTimeFromTicks(float ticks, int decimalPlaces) {
        String unit = "s";
        float value = ticks / 20.0f;
        if (value > 60.0f) {
            value /= 60.0f;
            unit = "m";
        }
        double asDouble = value;
        int places = (asDouble % 1.0 == 0.0) ? 0 : decimalPlaces;
        return String.format(Locale.ROOT, "%." + places + "f", asDouble) + unit;
    }

    private static boolean ironsSwordsConsumeMana() {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> cfg = Class.forName("io.redspace.ironsspellbooks.config.ServerConfigs", false, cl);
            Object valObj = cfg.getField("SWORDS_CONSUME_MANA").get(null);
            Object boolVal = valObj.getClass().getMethod("get").invoke(valObj);
            return Boolean.TRUE.equals(boolVal);
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return true;
        }
    }

    private static int ironsSpellId(Object spell) {
        try {
            return ((Number) spell.getClass().getMethod("getID").invoke(spell)).intValue();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void stage0EpicFightAddonLore(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        ResourceLocation id = Registry.ITEM.getKey(stack.getItem());
        if (id == null) {
            return;
        }
        String ns = id.getNamespace();
        String path = id.getPath();
        String key = null;
        if ("epicfight".equals(ns) && "uchigatana".equals(path)) {
            key = "item.epicfight.uchigatana.tooltip";
        } else if ("wom".equals(ns)) {
            String candidate = "item.wom." + path + ".tooltip";
            if (Language.getInstance().has(candidate)) {
                key = candidate;
            }
        } else if (path.contains("infernal_gainer") || "infernalgainer".equals(ns) || "infernal".equals(ns)) {
            if (Language.getInstance().has("item.epicfight.infernal.tooltip")) {
                key = "item.epicfight.infernal.tooltip";
            } else if (Language.getInstance().has("item.epicfight.infernal_gainer.tooltip")) {
                key = "item.epicfight.infernal_gainer.tooltip";
            }
        } else if (path.contains("sanji") || "epicsanji".equals(ns)) {
            if (Language.getInstance().has("item.epicfight.sanji.tooltip")) {
                key = "item.epicfight.sanji.tooltip";
            }
        }
        if (key == null || !Language.getInstance().has(key)) {
            return;
        }
        Component comp = new TranslatableComponent(key);
        String text = comp.getString().strip();
        if (text.isBlank() || containsPlainIgnoreCase(lines, text)) {
            return;
        }
        List<List<TooltipText.Segment>> lore = new ArrayList<>();
        lore.addAll(NativeChat.segments(comp));
        insertBeforeAttributes(lines, lore);
    }

    private static void stage0FallbackEnchantmentsAndUnbreakable(
        ItemStack stack, List<List<TooltipText.Segment>> lines
    ) {
        int hideFlags = getHideFlags(stack);
        if ((hideFlags & ItemStack.TooltipPart.ENCHANTMENTS.getMask()) == 0) {
            List<List<TooltipText.Segment>> enchants = NativeChat.enchantments(stack);
            if (!enchants.isEmpty()) {
                List<List<TooltipText.Segment>> missing = new ArrayList<>();
                for (List<TooltipText.Segment> line : enchants) {
                    String plain = linePlain(line);
                    if (!plain.isBlank() && !containsPlainIgnoreCase(lines, plain)) {
                        missing.add(line);
                    }
                }
                if (!missing.isEmpty()) {
                    insertBeforeAttributes(lines, missing);
                }
            }
        }
        if ((hideFlags & ItemStack.TooltipPart.UNBREAKABLE.getMask()) == 0) {
            List<List<TooltipText.Segment>> unbreakable = NativeChat.unbreakableLines(stack);
            if (!unbreakable.isEmpty() && !containsPlainIgnoreCase(lines, linePlain(unbreakable.get(0)))) {
                appendDeduped(lines, unbreakable);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Stage 1: In-place Apotheosis attributes (+ Shift ┇ breakdowns), affixes,
    //          sockets/gems, and mlib slot extras
    // -------------------------------------------------------------------------

    private static void stage1ApotheosisInPlace(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines, boolean fallbackUsed
    ) {
        int startIdx = indexOfExact(lines, APOTH_START);
        int endIdx = indexOfExact(lines, APOTH_END);
        int insertAt;
        if (startIdx >= 0 && endIdx >= startIdx) {
            lines.subList(startIdx, endIdx + 1).clear();
            insertAt = startIdx;
        } else {
            if (startIdx >= 0) {
                lines.remove(startIdx);
            }
            if (endIdx >= 0) {
                int adjusted = indexOfExact(lines, APOTH_END);
                if (adjusted >= 0) {
                    lines.remove(adjusted);
                }
            }
            // If vanilla attributes were never generated because getTooltipLines threw, append at end.
            insertAt = fallbackUsed ? lines.size() : -1;
        }

        int afterAttrsIdx = insertAt >= 0 ? insertAt : lines.size();
        if (insertAt >= 0) {
            int hideFlags = getHideFlags(stack);
            if ((hideFlags & ItemStack.TooltipPart.MODIFIERS.getMask()) == 0) {
                List<List<TooltipText.Segment>> attrLines = buildApotheosisAttributeLines(stack, player);
                if (!attrLines.isEmpty()) {
                    lines.addAll(insertAt, attrLines);
                    afterAttrsIdx = insertAt + attrLines.size();
                }
            }
        }

        // Affixes at index 1 (matching AdventureModuleClient.affixTooltips)
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.contains("affix_data")) {
            List<List<TooltipText.Segment>> affixLines = buildApotheosisAffixLines(stack);
            List<List<TooltipText.Segment>> missingAffixes = new ArrayList<>();
            for (List<TooltipText.Segment> line : affixLines) {
                String plain = linePlain(line);
                if (!plain.isBlank() && !containsPlainIgnoreCase(lines, plain)) {
                    missingAffixes.add(line);
                }
            }
            if (!missingAffixes.isEmpty()) {
                int at = Math.min(1, lines.size());
                lines.addAll(at, missingAffixes);
                afterAttrsIdx += missingAffixes.size();
            }

            // Sockets & Gems directly after attribute block (matching AdventureModuleClient.comps)
            List<List<TooltipText.Segment>> socketLines = buildApotheosisSocketLines(stack);
            if (!socketLines.isEmpty()) {
                List<List<TooltipText.Segment>> missingSockets = new ArrayList<>();
                for (List<TooltipText.Segment> line : socketLines) {
                    String plain = linePlain(line);
                    if (!plain.isBlank() && !containsPlainIgnoreCase(lines, plain)) {
                        missingSockets.add(line);
                    }
                }
                if (!missingSockets.isEmpty()) {
                    int pos = Math.min(afterAttrsIdx, lines.size());
                    lines.addAll(pos, missingSockets);
                }
            }
        }

        // Apotheosis single-enchant book description when enchdesc is not loaded
        if (stack.getItem() == Items.ENCHANTED_BOOK && !loaded("enchdesc")) {
            Map<Enchantment, Integer> enchs = EnchantmentHelper.getEnchantments(stack);
            if (enchs.size() == 1) {
                Enchantment ench = enchs.keySet().iterator().next();
                ResourceLocation key = Registry.ENCHANTMENT.getKey(ench);
                if (key != null && "apotheosis".equals(key.getNamespace())) {
                    String descKey = ench.getDescriptionId() + ".desc";
                    if (Language.getInstance().has(descKey)) {
                        String text = new TranslatableComponent(descKey).getString();
                        if (!text.isBlank() && !containsPlainIgnoreCase(lines, text)) {
                            lines.add(List.of(new TooltipText.Segment(text, DARK_GRAY)));
                        }
                    }
                }
            }
        }
    }

    private static List<List<TooltipText.Segment>> buildApotheosisAttributeLines(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            Multimap<Attribute, AttributeModifier> mainhand = sortedModifiersCopy(stack, EquipmentSlot.MAINHAND);
            Multimap<Attribute, AttributeModifier> offhand = sortedModifiersCopy(stack, EquipmentSlot.OFFHAND);
            Multimap<Attribute, AttributeModifier> bothHands = LinkedHashMultimap.create();

            for (Attribute attr : new ArrayList<>(mainhand.keySet())) {
                Collection<AttributeModifier> mainMods = mainhand.get(attr);
                Collection<AttributeModifier> offMods = offhand.get(attr);
                for (AttributeModifier mod : mainMods) {
                    if (offMods.contains(mod)) {
                        bothHands.put(attr, mod);
                    }
                }
            }
            for (Map.Entry<Attribute, AttributeModifier> shared : bothHands.entries()) {
                mainhand.remove(shared.getKey(), shared.getValue());
                offhand.remove(shared.getKey(), shared.getValue());
            }

            Set<UUID> gemUuids = collectApotheosisGemUuids(stack);

            appendApotheosisSlotBlock(player, stack, out, bothHands, "both_hands", gemUuids);
            appendApotheosisSlotBlock(player, stack, out, mainhand, EquipmentSlot.MAINHAND.getName(), gemUuids);
            appendApotheosisSlotBlock(player, stack, out, offhand, EquipmentSlot.OFFHAND.getName(), gemUuids);
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot.ordinal() < 2) {
                    continue;
                }
                Multimap<Attribute, AttributeModifier> slotMods = sortedModifiersCopy(stack, slot);
                appendApotheosisSlotBlock(player, stack, out, slotMods, slot.getName(), gemUuids);
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static Multimap<Attribute, AttributeModifier> sortedModifiersCopy(ItemStack stack, EquipmentSlot slot) {
        Multimap<Attribute, AttributeModifier> copy = LinkedHashMultimap.create();
        Multimap<Attribute, AttributeModifier> raw = stack.getAttributeModifiers(slot);
        if (raw == null || raw.isEmpty()) {
            return copy;
        }
        List<Map.Entry<Attribute, AttributeModifier>> entries = new ArrayList<>();
        for (Map.Entry<Attribute, AttributeModifier> entry : raw.entries()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                entries.add(entry);
            }
        }
        entries.sort(Comparator
            .comparing(
                (Map.Entry<Attribute, AttributeModifier> e) -> Registry.ATTRIBUTE.getKey(e.getKey()),
                DawnCraft::compareAttributeKeys)
            .thenComparingInt(e -> e.getValue().getOperation().ordinal())
            .thenComparing((a, b) -> Double.compare(b.getValue().getAmount(), a.getValue().getAmount()))
            .thenComparing(e -> e.getValue().getId()));
        for (Map.Entry<Attribute, AttributeModifier> entry : entries) {
            copy.put(entry.getKey(), entry.getValue());
        }
        return copy;
    }

    static int compareAttributeKeys(ResourceLocation a, ResourceLocation b) {
        if (a == b) {
            return 0;
        }
        if (a == null) {
            return 1;
        }
        if (b == null) {
            return -1;
        }
        return a.compareTo(b);
    }

    private static Set<UUID> collectApotheosisGemUuids(ItemStack stack) {
        Set<UUID> uuids = new HashSet<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> socketHelper = Class.forName("shadows.apotheosis.adventure.affix.socket.SocketHelper", false, cl);
            int sockets = ((Number) socketHelper.getMethod("getSockets", ItemStack.class).invoke(null, stack)).intValue();
            if (sockets <= 0) {
                return uuids;
            }
            Class<?> gemItem = Class.forName("shadows.apotheosis.adventure.affix.socket.GemItem", false, cl);
            Object gemsObj = socketHelper.getMethod("getGems", ItemStack.class, int.class).invoke(null, stack, sockets);
            if (gemsObj instanceof List<?> gems) {
                for (Object g : gems) {
                    if (g instanceof ItemStack gemStack && !gemStack.isEmpty()) {
                        Object pair = gemItem.getMethod("getStoredBonus", ItemStack.class).invoke(null, gemStack);
                        if (pair != null) {
                            Object val = pair.getClass().getMethod("getValue").invoke(pair);
                            if (val instanceof AttributeModifier mod) {
                                uuids.add(mod.getId());
                            }
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return uuids;
    }

    private static void appendApotheosisSlotBlock(
        Player player,
        ItemStack stack,
        List<List<TooltipText.Segment>> out,
        Multimap<Attribute, AttributeModifier> map,
        String slotName,
        Set<UUID> gemUuids
    ) {
        if (map.isEmpty()) {
            return;
        }
        map.values().removeIf(mod -> gemUuids.contains(mod.getId()));
        out.add(BLANK_LINE);
        String headerKey = "item.modifiers." + slotName;
        String headerText = Language.getInstance().has(headerKey)
            ? new TranslatableComponent(headerKey).getString()
            : fallbackSlotHeader(slotName);
        out.add(List.of(new TooltipText.Segment(headerText, GRAY)));
        if (map.isEmpty()) {
            return;
        }

        AttributeModifier baseAD = null;
        AttributeModifier baseAS = null;
        List<AttributeModifier> extraAD = new ArrayList<>();
        List<AttributeModifier> extraAS = new ArrayList<>();

        for (AttributeModifier mod : map.get(Attributes.ATTACK_DAMAGE)) {
            if (BASE_ATTACK_DAMAGE_UUID.equals(mod.getId())) {
                baseAD = mod;
            } else if (mod.getAmount() != 0.0) {
                extraAD.add(mod);
            }
        }
        for (AttributeModifier mod : map.get(Attributes.ATTACK_SPEED)) {
            if (BASE_ATTACK_SPEED_UUID.equals(mod.getId())) {
                baseAS = mod;
            } else if (mod.getAmount() != 0.0) {
                extraAS.add(mod);
            }
        }

        if (baseAD != null) {
            double base = baseAD.getAmount()
                + (player == null ? 1.0 : player.getAttributeBaseValue(Attributes.ATTACK_DAMAGE));
            double runningBase = base;
            double total = base;
            for (AttributeModifier mod : extraAD) {
                if (mod.getOperation() == AttributeModifier.Operation.ADDITION) {
                    total += mod.getAmount();
                    runningBase = total;
                } else if (mod.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) {
                    total += mod.getAmount() * runningBase;
                } else {
                    total *= (1.0 + mod.getAmount());
                }
            }
            float enchBonus = EnchantmentHelper.getDamageBonus(stack, MobType.UNDEFINED);
            total += enchBonus;
            Component mainComp = new TextComponent(" ").append(new TranslatableComponent(
                "attribute.modifier.equals.0",
                formatNumber(total),
                new TranslatableComponent(Attributes.ATTACK_DAMAGE.getDescriptionId())
            )).withStyle(extraAD.isEmpty() ? ChatFormatting.DARK_GREEN : ChatFormatting.GOLD);
            out.addAll(NativeChat.segments(mainComp));

            // Shift-expanded ┇ breakdown when multiple modifiers merge on Attack Damage
            if (!extraAD.isEmpty()) {
                out.add(apothBreakdownRow(new TranslatableComponent(
                    "attribute.modifier.equals.0",
                    formatNumber(base),
                    new TranslatableComponent(Attributes.ATTACK_DAMAGE.getDescriptionId())
                ).withStyle(ChatFormatting.DARK_GREEN)));
                for (AttributeModifier mod : extraAD) {
                    out.add(apothBreakdownRow(apotheosisModifierComponent(Attributes.ATTACK_DAMAGE, mod)));
                }
                if (enchBonus > 0.0f) {
                    out.add(apothBreakdownRow(new TranslatableComponent(
                        "attribute.modifier.plus.0",
                        formatNumber(enchBonus),
                        new TranslatableComponent(Attributes.ATTACK_DAMAGE.getDescriptionId())
                    ).withStyle(ChatFormatting.BLUE)));
                }
            }
        }

        if (baseAS != null) {
            double base = baseAS.getAmount()
                + (player == null ? 4.0 : player.getAttributeBaseValue(Attributes.ATTACK_SPEED));
            double runningBase = base;
            double total = base;
            for (AttributeModifier mod : extraAS) {
                if (mod.getOperation() == AttributeModifier.Operation.ADDITION) {
                    total += mod.getAmount();
                    runningBase = total;
                } else if (mod.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) {
                    total += mod.getAmount() * runningBase;
                } else {
                    total *= (1.0 + mod.getAmount());
                }
            }
            Component mainComp = new TextComponent(" ").append(new TranslatableComponent(
                "attribute.modifier.equals.0",
                formatNumber(total),
                new TranslatableComponent(Attributes.ATTACK_SPEED.getDescriptionId())
            )).withStyle(extraAS.isEmpty() ? ChatFormatting.DARK_GREEN : ChatFormatting.GOLD);
            out.addAll(NativeChat.segments(mainComp));

            if (!extraAS.isEmpty()) {
                out.add(apothBreakdownRow(new TranslatableComponent(
                    "attribute.modifier.equals.0",
                    formatNumber(base),
                    new TranslatableComponent(Attributes.ATTACK_SPEED.getDescriptionId())
                ).withStyle(ChatFormatting.DARK_GREEN)));
                for (AttributeModifier mod : extraAS) {
                    out.add(apothBreakdownRow(apotheosisModifierComponent(Attributes.ATTACK_SPEED, mod)));
                }
            }
        }

        for (Attribute attr : map.keySet()) {
            if (baseAD != null && attr == Attributes.ATTACK_DAMAGE) {
                continue;
            }
            if (baseAS != null && attr == Attributes.ATTACK_SPEED) {
                continue;
            }
            List<AttributeModifier> nonZero = new ArrayList<>();
            for (AttributeModifier mod : map.get(attr)) {
                if (mod.getAmount() != 0.0) {
                    nonZero.add(mod);
                }
            }
            if (nonZero.isEmpty()) {
                continue;
            }
            if (nonZero.size() == 1) {
                out.addAll(NativeChat.segments(apotheosisModifierComponent(attr, nonZero.get(0))));
                continue;
            }
            Map<AttributeModifier.Operation, List<AttributeModifier>> byOp = new LinkedHashMap<>();
            for (AttributeModifier mod : nonZero) {
                byOp.computeIfAbsent(mod.getOperation(), k -> new ArrayList<>()).add(mod);
            }
            for (AttributeModifier.Operation op : AttributeModifier.Operation.values()) {
                List<AttributeModifier> opMods = byOp.get(op);
                if (opMods == null || opMods.isEmpty()) {
                    continue;
                }
                double sum = 0.0;
                for (AttributeModifier m : opMods) {
                    sum += m.getAmount();
                }
                if (sum == 0.0) {
                    continue;
                }
                boolean merged = opMods.size() > 1;
                Component comp = apotheosisModifierComponent(attr, new AttributeModifier("merged", sum, op));
                if (merged) {
                    int color = sum < 0.0 ? APOTH_MERGED_NEG : APOTH_MERGED_POS;
                    out.add(List.of(new TooltipText.Segment(comp.getString(), color)));
                    for (AttributeModifier m : opMods) {
                        out.add(apothBreakdownRow(apotheosisModifierComponent(attr, m)));
                    }
                } else {
                    out.addAll(NativeChat.segments(comp));
                }
            }
        }
    }

    private static List<TooltipText.Segment> apothBreakdownRow(Component inner) {
        List<TooltipText.Segment> row = new ArrayList<>();
        row.add(new TooltipText.Segment(" \u2507 ", GRAY));
        for (List<TooltipText.Segment> segLine : NativeChat.segments(inner)) {
            row.addAll(segLine);
        }
        return row;
    }

    private static Component apotheosisModifierComponent(Attribute attr, AttributeModifier mod) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> gemItem = Class.forName("shadows.apotheosis.adventure.affix.socket.GemItem", false, cl);
            Object comp = gemItem.getMethod("toComponent", Attribute.class, AttributeModifier.class)
                .invoke(null, attr, mod);
            if (comp instanceof Component c) {
                return c;
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        double val = mod.getAmount();
        AttributeModifier.Operation op = mod.getOperation();
        if (op == AttributeModifier.Operation.ADDITION) {
            if (attr == Attributes.KNOCKBACK_RESISTANCE) {
                val *= 10.0;
            }
        } else {
            val *= 100.0;
        }
        String prefix = op == AttributeModifier.Operation.ADDITION
            ? "attribute.modifier."
            : "attribute.modifier.apotheosis.";
        String sign = val > 0.0 ? "plus." : "take.";
        ChatFormatting fmt = val > 0.0 ? ChatFormatting.BLUE : ChatFormatting.RED;
        return new TranslatableComponent(
            prefix + sign + op.ordinal(),
            formatNumber(Math.abs(val)),
            new TranslatableComponent(attr.getDescriptionId())
        ).withStyle(fmt);
    }

    private static List<List<TooltipText.Segment>> buildApotheosisAffixLines(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> affixHelper = Class.forName("shadows.apotheosis.adventure.affix.AffixHelper", false, cl);
            Object affixesObj = affixHelper.getMethod("getAffixes", ItemStack.class).invoke(null, stack);
            if (affixesObj instanceof Map<?, ?> affixes && !affixes.isEmpty()) {
                List<Object> sorted = new ArrayList<>(affixes.values());
                sorted.sort(Comparator.comparingInt(DawnCraft::apotheosisAffixTypeOrdinal));
                List<Component> raw = new ArrayList<>();
                Consumer<Component> collector = raw::add;
                for (Object inst : sorted) {
                    if (inst != null) {
                        inst.getClass().getMethod("addInformation", Consumer.class).invoke(inst, collector);
                    }
                }
                for (Component comp : raw) {
                    if (comp != null && !comp.getString().isBlank()) {
                        out.addAll(NativeChat.segments(comp));
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static int apotheosisAffixTypeOrdinal(Object affixInstance) {
        if (affixInstance == null) {
            return Integer.MAX_VALUE;
        }
        try {
            Object affix = affixInstance.getClass().getMethod("affix").invoke(affixInstance);
            if (affix != null) {
                Object type = affix.getClass().getMethod("getType").invoke(affix);
                if (type instanceof Enum<?> e) {
                    return e.ordinal();
                }
            }
        } catch (Throwable ignored) {
        }
        return Integer.MAX_VALUE;
    }

    private static List<List<TooltipText.Segment>> buildApotheosisSocketLines(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> socketHelper = Class.forName("shadows.apotheosis.adventure.affix.socket.SocketHelper", false, cl);
            int sockets = ((Number) socketHelper.getMethod("getSockets", ItemStack.class).invoke(null, stack)).intValue();
            if (sockets <= 0) {
                return out;
            }
            Class<?> gemItem = Class.forName("shadows.apotheosis.adventure.affix.socket.GemItem", false, cl);
            Object gemsObj = socketHelper.getMethod("getGems", ItemStack.class, int.class).invoke(null, stack, sockets);
            int filled = 0;
            if (gemsObj instanceof List<?> gems) {
                for (Object g : gems) {
                    if (g instanceof ItemStack gemStack && !gemStack.isEmpty()) {
                        Object pair = gemItem.getMethod("getStoredBonus", ItemStack.class).invoke(null, gemStack);
                        if (pair != null) {
                            Object left = pair.getClass().getMethod("getLeft").invoke(pair);
                            Object right = pair.getClass().getMethod("getRight").invoke(pair);
                            if (left instanceof Attribute attr && right instanceof AttributeModifier mod) {
                                Object comp = gemItem.getMethod("toComponent", Attribute.class, AttributeModifier.class)
                                    .invoke(null, attr, mod);
                                if (comp instanceof Component c && !c.getString().isBlank()) {
                                    out.addAll(NativeChat.segments(c));
                                    filled++;
                                }
                            }
                        }
                    }
                }
            }
            String emptyText = Language.getInstance().has("socket.apotheosis.empty")
                ? new TranslatableComponent("socket.apotheosis.empty").getString()
                : "Empty Socket";
            for (int i = filled; i < sockets; i++) {
                out.add(List.of(new TooltipText.Segment("\u25CB " + emptyText, GRAY)));
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static void stage1FallbackVanillaAttributes(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        int hideFlags = getHideFlags(stack);
        if ((hideFlags & ItemStack.TooltipPart.MODIFIERS.getMask()) != 0) {
            return;
        }
        List<List<TooltipText.Segment>> attrs = NativeChat.attributeLines(stack, player);
        if (!attrs.isEmpty() && findAttributeSectionStart(lines) >= lines.size()) {
            lines.add(BLANK_LINE);
            lines.addAll(attrs);
        }
    }

    private static void ensureMlibAttributeExtras(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> onAttrClass = Class.forName("com.mlib.contexts.OnItemAttributeTooltip", false, cl);
            Object data = onAttrClass.getMethod("dispatch", ItemStack.class).invoke(null, stack);
            if (data == null) {
                return;
            }
            Field compField = data.getClass().getField("components");
            Object compObj = compField.get(data);
            if (!(compObj instanceof Map<?, ?> compMap) || compMap.isEmpty()) {
                return;
            }
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                Object slotListObj = compMap.get(slot);
                if (!(slotListObj instanceof List<?> slotComps) || slotComps.isEmpty()) {
                    continue;
                }
                List<List<TooltipText.Segment>> missing = new ArrayList<>();
                for (Object item : slotComps) {
                    if (item instanceof Component c && !c.getString().isBlank()) {
                        if (!containsPlainIgnoreCase(lines, c.getString().strip())) {
                            missing.addAll(NativeChat.segments(c));
                        }
                    }
                }
                if (missing.isEmpty()) {
                    continue;
                }
                String header = slotHeaderFor(slot);
                int slotIdx = indexOfExact(lines, header);
                if (slotIdx >= 0) {
                    int slotEnd = findSlotBlockEnd(lines, slotIdx);
                    lines.addAll(slotEnd, missing);
                } else {
                    lines.add(BLANK_LINE);
                    lines.add(List.of(new TooltipText.Segment(header, GRAY)));
                    lines.addAll(missing);
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Stage 2: In-place Blue Skies (When Thrown: above When in Main Hand:)
    // -------------------------------------------------------------------------

    private static void stage2BlueSkiesInPlace(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> spearClass = Class.forName("com.legacy.blue_skies.items.tools.weapons.SpearItem", false, cl);
            if (spearClass.isInstance(stack.getItem())) {
                String whenThrown = new TranslatableComponent("gui.blue_skies.item.spear.when_thrown").getString();
                if (!containsPlainIgnoreCase(lines, whenThrown)) {
                    Object stick = spearClass.getMethod("getStick").invoke(stack.getItem());
                    Class<?> toolUtils = Class.forName("com.legacy.blue_skies.items.util.ToolUtils", false, cl);
                    float dmg = ((Number) toolUtils.getMethod("getProjectileDamage", float.class, Item.class)
                        .invoke(null, 8.0f, stick)).floatValue();
                    List<List<TooltipText.Segment>> block = new ArrayList<>();
                    block.add(BLANK_LINE);
                    block.add(List.of(new TooltipText.Segment(whenThrown, GRAY)));
                    block.add(List.of(new TooltipText.Segment(
                        new TranslatableComponent("gui.blue_skies.item.spear.thrown_damage",
                            formatNumber(dmg)).getString(), DARK_GREEN)));

                    int mainHandIdx = indexOfMainHandHeader(lines);
                    if (mainHandIdx > 0) {
                        int insertPos = isBlankLine(lines.get(mainHandIdx - 1)) ? mainHandIdx - 1 : mainHandIdx;
                        lines.addAll(insertPos, block);
                    } else {
                        lines.addAll(block);
                    }
                }
            }
            Class<?> falsiteClass = Class.forName("com.legacy.blue_skies.items.util.IFalsiteItem", false, cl);
            if (falsiteClass.isInstance(stack.getItem())
                && Boolean.TRUE.equals(falsiteClass.getMethod("isFalsiteCompatible", ItemStack.class)
                    .invoke(stack.getItem(), stack))
                && Boolean.TRUE.equals(falsiteClass.getMethod("hasUses", ItemStack.class).invoke(null, stack))) {
                int uses = ((Number) falsiteClass.getMethod("getUses", ItemStack.class).invoke(null, stack)).intValue();
                String text = new TranslatableComponent("gui.blue_skies.item.falsite_uses", uses).getString();
                if (!containsPlainIgnoreCase(lines, text)) {
                    lines.add(List.of(new TooltipText.Segment(text, GRAY)));
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Stage 3: In-place Epic Fight (TwoHanded at index 1, playerPatch AD/AS,
    //          white Impact -> Hit X Enemies -> Armor Negation after Speed)
    // -------------------------------------------------------------------------

    private static void stage3EpicFightInPlace(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        try {
            Object cap = epicFightCapability(stack);
            if (cap == null) {
                return;
            }
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> armorCapClass = Class.forName(
                "yesman.epicfight.world.capabilities.item.ArmorCapability", false, cl);
            if (armorCapClass.isInstance(cap)) {
                return;
            }
            Class<?> styleClass = Class.forName("yesman.epicfight.world.capabilities.item.Style", false, cl);
            Object patch = epicFightPlayerPatch(player);
            Object style = epicFightStyle(cap, patch);

            // 1. TwoHanded at index 1 (0x555555 DARK_GRAY, leading space matching CapabilityItem.modifyItemTooltip)
            if (style != null && Boolean.FALSE.equals(styleClass.getMethod("canUseOffhand").invoke(style))) {
                String twoHandedText = new TranslatableComponent("attribute.name.epicfight.twohanded").getString();
                if (!twoHandedText.isBlank() && !containsPlainIgnoreCase(lines, twoHandedText)) {
                    lines.add(Math.min(1, lines.size()),
                        List.of(new TooltipText.Segment(" " + twoHandedText, DARK_GRAY)));
                }
            }

            // 2. Rewrite Attack Damage (green) and Attack Speed (white %.2f) strictly inside When in Main Hand:
            int mainStart = indexOfMainHandHeader(lines);
            int attackSpeedIdx = -1;
            if (mainStart >= 0) {
                int mainEnd = findSlotBlockEnd(lines, mainStart);
                String adLabel = new TranslatableComponent(Attributes.ATTACK_DAMAGE.getDescriptionId()).getString();
                String asLabel = new TranslatableComponent(Attributes.ATTACK_SPEED.getDescriptionId()).getString();

                // Use MethodHandles.publicLookup().findVirtual on PlayerPatch instead of Class.getMethod(...)
                // because PlayerPatch/LivingEntityPatch declare client-typed methods (ClientAnimator/LocalPlayerPatch)
                // that blow up Class.getDeclaredMethods0 on dedicated servers.
                MethodHandle getModBaseDmg = null;
                MethodHandle getModAtkSpd = null;
                if (patch != null) {
                    try {
                        Class<?> playerPatchClass = Class.forName(
                            "yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch", false, cl);
                        Class<?> capItemClass = Class.forName(
                            "yesman.epicfight.world.capabilities.item.CapabilityItem", false, cl);
                        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                        getModBaseDmg = lookup.findVirtual(
                            playerPatchClass, "getModifiedBaseDamage",
                            MethodType.methodType(float.class, float.class));
                        getModAtkSpd = lookup.findVirtual(
                            playerPatchClass, "getModifiedAttackSpeed",
                            MethodType.methodType(float.class, capItemClass, float.class));
                    } catch (Throwable failure) {
                        rethrowVmError(failure);
                    }
                }

                for (int i = mainStart + 1; i < mainEnd; i++) {
                    String raw = linePlain(lines.get(i));
                    String stripped = raw.strip();
                    if (stripped.startsWith("\u2507") || stripped.startsWith("\u22ee")) {
                        continue;
                    }
                    if (endsWithAttributeLabel(stripped, adLabel)) {
                        try {
                            float rawDmg = (float) computeEpicFightWeaponAttribute(
                                player, stack, cap, patch, Attributes.ATTACK_DAMAGE);
                            float modDmg = (patch != null && getModBaseDmg != null)
                                ? (float) getModBaseDmg.invoke(patch, rawDmg)
                                : rawDmg;
                            float enchDmg = EnchantmentHelper.getDamageBonus(stack, MobType.UNDEFINED);
                            String formatted = formatNumber(modDmg + enchDmg);
                            lines.set(i, List.of(new TooltipText.Segment(" " + formatted + " " + adLabel, DARK_GREEN)));
                        } catch (Throwable failure) {
                            rethrowVmError(failure);
                        }
                    } else if (endsWithAttributeLabel(stripped, asLabel)) {
                        try {
                            float rawSpd = (float) computeEpicFightWeaponAttribute(
                                player, stack, cap, patch, Attributes.ATTACK_SPEED);
                            float modSpd = (patch != null && getModAtkSpd != null)
                                ? (float) getModAtkSpd.invoke(patch, cap, rawSpd)
                                : rawSpd;
                            String formatted = String.format(Locale.ROOT, " %.2f ", modSpd) + asLabel;
                            lines.set(i, List.of(new TooltipText.Segment(formatted, WHITE)));
                        } catch (Throwable failure) {
                            rethrowVmError(failure);
                        }
                        attackSpeedIdx = i;
                        while (attackSpeedIdx + 1 < mainEnd
                            && (linePlain(lines.get(attackSpeedIdx + 1)).strip().startsWith("\u2507")
                                || linePlain(lines.get(attackSpeedIdx + 1)).strip().startsWith("\u22ee"))) {
                            attackSpeedIdx++;
                        }
                    }
                }
            }

            // 3. Insert Impact -> Hit X Enemies per Swing -> Armor Negation in WHITE right after Attack Speed
            Map<?, ?> dmgAttrs = epicFightDamageAttributes(cap, style);
            if (dmgAttrs != null && !dmgAttrs.isEmpty()) {
                Class<?> efAttrs = Class.forName(
                    "yesman.epicfight.world.entity.ai.attribute.EpicFightAttributes", false, cl);
                Attribute impact = resolveRegistryAttribute(efAttrs, "IMPACT");
                Attribute maxStrikes = resolveRegistryAttribute(efAttrs, "MAX_STRIKES");
                Attribute armorNeg = resolveRegistryAttribute(efAttrs, "ARMOR_NEGATION");

                List<List<TooltipText.Segment>> efStats = new ArrayList<>();
                if (impact != null && dmgAttrs.get(impact) instanceof AttributeModifier mod) {
                    double val = mod.getAmount() + attributeBaseValue(player, impact);
                    if (val > 0.0) {
                        int kb = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.KNOCKBACK, stack);
                        val *= (1.0 + 0.12 * kb);
                        String text = " " + new TranslatableComponent(
                            impact.getDescriptionId(), formatNumber(val)).getString();
                        if (!containsPlainIgnoreCase(lines, text.strip())) {
                            efStats.add(List.of(new TooltipText.Segment(text, WHITE)));
                        }
                    }
                }
                if (maxStrikes != null) {
                    double val;
                    if (dmgAttrs.get(maxStrikes) instanceof AttributeModifier mod) {
                        val = mod.getAmount() + attributeBaseValue(player, maxStrikes);
                    } else {
                        val = maxStrikes.getDefaultValue();
                    }
                    if (val > 0.0) {
                        String text = " " + new TranslatableComponent(
                            maxStrikes.getDescriptionId(), formatNumber(val)).getString();
                        if (!containsPlainIgnoreCase(lines, text.strip())) {
                            efStats.add(List.of(new TooltipText.Segment(text, WHITE)));
                        }
                    }
                }
                if (armorNeg != null && dmgAttrs.get(armorNeg) instanceof AttributeModifier mod) {
                    double val = mod.getAmount() + attributeBaseValue(player, armorNeg);
                    if (val > 0.0) {
                        String text = " " + new TranslatableComponent(
                            armorNeg.getDescriptionId(), formatNumber(val)).getString();
                        if (!containsPlainIgnoreCase(lines, text.strip())) {
                            efStats.add(List.of(new TooltipText.Segment(text, WHITE)));
                        }
                    }
                }
                if (!efStats.isEmpty()) {
                    if (attackSpeedIdx >= 0) {
                        lines.addAll(attackSpeedIdx + 1, efStats);
                    } else {
                        lines.add(BLANK_LINE);
                        String hdr = Language.getInstance().has("epicfight.gui.attribute")
                            ? new TranslatableComponent("epicfight.gui.attribute").getString()
                            : "Epic Fight Attributes:";
                        lines.add(List.of(new TooltipText.Segment(hdr, GRAY)));
                        lines.addAll(efStats);
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Stage 4: Obscure API Shift + Curios + Masks + Majrusz Item Sets
    // -------------------------------------------------------------------------

    private static void stage4ObscureApiShift(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> modules = Class.forName(
                "com.obscuria.obscureapi.world.classes.TooltipHandler$Modules", false, cl);
            Class<?> itemHelper = Class.forName("com.obscuria.obscureapi.utils.ItemHelper", false, cl);
            Class<?> abilityItemClass = Class.forName(
                "com.obscuria.obscureapi.world.classes.IAbilityItem", false, cl);
            Class<?> bonusItemClass = Class.forName(
                "com.obscuria.obscureapi.world.classes.IBonusItem", false, cl);

            List<Component> temp = new ArrayList<>();
            temp.add(new TextComponent("DUMMY"));

            boolean hasPerks = Boolean.TRUE.equals(
                itemHelper.getMethod("hasPerks", ItemStack.class).invoke(null, stack));
            Item item = stack.getItem();
            boolean isAbility = abilityItemClass.isInstance(item);
            boolean isBonus = bonusItemClass.isInstance(item);

            if (hasPerks) {
                Method extendPerks = modules.getDeclaredMethod("extendPerks", ItemStack.class, List.class);
                extendPerks.setAccessible(true);
                extendPerks.invoke(null, stack, temp);
            }
            if (isAbility) {
                Method extendAbilities = modules.getDeclaredMethod(
                    "extendAbilities", abilityItemClass, Player.class, List.class);
                extendAbilities.setAccessible(true);
                extendAbilities.invoke(null, item, player, temp);
            }
            if (isBonus) {
                Method extendBonuses = modules.getDeclaredMethod("extendBonuses", bonusItemClass, List.class);
                extendBonuses.setAccessible(true);
                extendBonuses.invoke(null, item, temp);
            }
            modules.getMethod("lore", ItemStack.class, List.class).invoke(null, stack, temp);
            modules.getMethod("itemClass", ItemStack.class, List.class).invoke(null, stack, temp);

            if (temp.size() <= 1) {
                return;
            }
            List<List<TooltipText.Segment>> extracted = new ArrayList<>();
            for (int i = 1; i < temp.size(); i++) {
                Component comp = temp.get(i);
                if (comp == null) {
                    continue;
                }
                for (List<TooltipText.Segment> segLine : NativeChat.segments(comp)) {
                    List<TooltipText.Segment> cleaned = cleanSegmentsPua(segLine);
                    String plain = linePlain(cleaned).strip();
                    if (!plain.isEmpty() && !isClientShiftPrompt(plain) && !containsPlainIgnoreCase(lines, plain)) {
                        extracted.add(cleaned);
                    }
                }
            }
            if (!extracted.isEmpty()) {
                int insertAt = Math.min(1, lines.size());
                if (insertAt < lines.size()) {
                    String line1 = linePlain(lines.get(insertAt)).strip();
                    String twoHanded = new TranslatableComponent("attribute.name.epicfight.twohanded").getString().strip();
                    if (line1.equalsIgnoreCase(twoHanded)) {
                        insertAt++;
                    }
                }
                lines.addAll(insertAt, extracted);
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void stage4CuriosInPlace(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi", false, cl);
            Object helper = curiosApi.getMethod("getCuriosHelper").invoke(null);
            Object tagsObj = helper.getClass().getMethod("getCurioTags", Item.class).invoke(helper, stack.getItem());
            if (!(tagsObj instanceof Set<?> rawTags) || rawTags.isEmpty()) {
                return;
            }
            List<String> tags = new ArrayList<>();
            for (Object t : rawTags) {
                if (t instanceof String s && !s.isBlank()) {
                    tags.add(s);
                }
            }
            if (tags.isEmpty()) {
                return;
            }

            // 1. Slot: <Slot1>, <Slot2> at index 1 (respecting ICurio.getSlotsTooltip)
            if (!hasLineStartingWithIgnoreCase(lines, "Slot:")) {
                MutableComponent slotComp = new TranslatableComponent("curios.slot")
                    .append(": ").withStyle(ChatFormatting.GOLD);
                for (int i = 0; i < tags.size(); i++) {
                    String slotId = tags.get(i);
                    String key = "curios.identifier." + slotId;
                    MutableComponent name = Language.getInstance().has(key)
                        ? new TranslatableComponent(key)
                        : new TextComponent(titleCase(slotId));
                    if (i < tags.size() - 1) {
                        name = name.append(", ");
                    }
                    slotComp.append(name.withStyle(ChatFormatting.YELLOW));
                }
                List<Component> slotTooltip = new ArrayList<>();
                slotTooltip.add(slotComp);
                try {
                    Object lazyOpt = helper.getClass().getMethod("getCurio", ItemStack.class).invoke(helper, stack);
                    if (lazyOpt != null && Boolean.TRUE.equals(lazyOpt.getClass().getMethod("isPresent").invoke(lazyOpt))) {
                        List<Component> modified = new ArrayList<>();
                        Class<?> nonNullConsumer = Class.forName(
                            "net.minecraftforge.common.util.NonNullConsumer", false, cl);
                        Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                            cl, new Class<?>[]{nonNullConsumer},
                            (p, m, args) -> {
                                if ("accept".equals(m.getName()) && args != null && args.length == 1 && args[0] != null) {
                                    Object res = args[0].getClass()
                                        .getMethod("getSlotsTooltip", List.class)
                                        .invoke(args[0], new ArrayList<>(slotTooltip));
                                    if (res instanceof List<?> list) {
                                        for (Object o : list) {
                                            if (o instanceof Component c) {
                                                modified.add(c);
                                            }
                                        }
                                    }
                                }
                                return null;
                            });
                        lazyOpt.getClass().getMethod("ifPresent", nonNullConsumer).invoke(lazyOpt, proxy);
                        slotTooltip.clear();
                        slotTooltip.addAll(modified);
                    }
                } catch (Throwable ignored) {
                }
                if (!slotTooltip.isEmpty()) {
                    List<List<TooltipText.Segment>> slotLines = new ArrayList<>();
                    for (Component c : slotTooltip) {
                        if (c != null && !c.getString().isBlank()) {
                            slotLines.addAll(NativeChat.segments(c));
                        }
                    }
                    if (!slotLines.isEmpty()) {
                        lines.addAll(Math.min(1, lines.size()), slotLines);
                    }
                }
            }

            // 2. When worn as <slot>: attribute modifiers at bottom (matching ClientEventHandler.onTooltip)
            int hideFlags = getHideFlags(stack);
            if ((hideFlags & 2) != 0 || hasLineStartingWithIgnoreCase(lines, "When worn as")) {
                return;
            }
            Class<?> slotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext", false, cl);
            Constructor<?> slotCtor = slotContextClass.getConstructor(
                String.class, LivingEntity.class, int.class, boolean.class, boolean.class);
            Method getAttrs = helper.getClass().getMethod(
                "getAttributeModifiers", slotContextClass, UUID.class, ItemStack.class);
            Class<?> slotAttrWrapperClass = null;
            try {
                slotAttrWrapperClass = Class.forName(
                    "top.theillusivec4.curios.common.CuriosHelper$SlotAttributeWrapper", false, cl);
            } catch (Throwable ignored) {
            }

            for (String slotId : tags) {
                Object ctx = slotCtor.newInstance(slotId, player, 0, false, true);
                Object modsObj = getAttrs.invoke(helper, ctx, UUID.randomUUID(), stack);
                if (!(modsObj instanceof Multimap<?, ?> mods) || mods.isEmpty()) {
                    continue;
                }
                boolean headerAdded = false;
                for (Map.Entry<?, ?> entry : mods.entries()) {
                    if (entry.getKey() == null || !(entry.getValue() instanceof AttributeModifier mod)) {
                        continue;
                    }
                    if (!headerAdded) {
                        lines.add(BLANK_LINE);
                        String modKey = "curios.modifiers." + slotId;
                        String modHeader = Language.getInstance().has(modKey)
                            ? new TranslatableComponent(modKey).getString()
                            : "When worn as " + titleCase(slotId) + ":";
                        lines.add(List.of(new TooltipText.Segment(modHeader, GOLD)));
                        headerAdded = true;
                    }
                    double rawAmount = mod.getAmount();
                    boolean isBase = false;
                    if (player != null) {
                        if (BASE_ATTACK_DAMAGE_UUID.equals(mod.getId())) {
                            var inst = player.getAttribute(Attributes.ATTACK_DAMAGE);
                            if (inst != null) {
                                rawAmount += inst.getBaseValue();
                            }
                            rawAmount += EnchantmentHelper.getDamageBonus(stack, MobType.UNDEFINED);
                            isBase = true;
                        } else if (BASE_ATTACK_SPEED_UUID.equals(mod.getId())) {
                            var inst = player.getAttribute(Attributes.ATTACK_SPEED);
                            if (inst != null) {
                                rawAmount += inst.getBaseValue();
                            }
                            isBase = true;
                        }
                    }
                    AttributeModifier.Operation op = mod.getOperation();
                    double displayAmount;
                    if (op == AttributeModifier.Operation.MULTIPLY_BASE
                        || op == AttributeModifier.Operation.MULTIPLY_TOTAL) {
                        displayAmount = rawAmount * 100.0;
                    } else if (Attributes.KNOCKBACK_RESISTANCE.equals(entry.getKey())) {
                        displayAmount = rawAmount * 10.0;
                    } else {
                        displayAmount = rawAmount;
                    }
                    if (slotAttrWrapperClass != null && slotAttrWrapperClass.isInstance(entry.getKey())) {
                        Field idField = slotAttrWrapperClass.getField("identifier");
                        String wrappedSlot = String.valueOf(idField.get(entry.getKey()));
                        String slotNameKey = "curios.identifier." + wrappedSlot;
                        Component slotNameComp = Language.getInstance().has(slotNameKey)
                            ? new TranslatableComponent(slotNameKey)
                            : new TextComponent(titleCase(wrappedSlot));
                        String key = (rawAmount > 0.0 ? "curios.modifiers.slots.plus." : "curios.modifiers.slots.take.")
                            + op.toValue();
                        Component c = new TranslatableComponent(
                            key, formatNumber(Math.abs(displayAmount)), slotNameComp)
                            .withStyle(rawAmount > 0.0 ? ChatFormatting.BLUE : ChatFormatting.RED);
                        lines.addAll(NativeChat.segments(c));
                    } else if (entry.getKey() instanceof Attribute attr) {
                        Component attrComp = new TranslatableComponent(attr.getDescriptionId());
                        Component c;
                        if (isBase) {
                            c = new TextComponent(" ").append(new TranslatableComponent(
                                "attribute.modifier.equals." + op.toValue(),
                                formatNumber(displayAmount), attrComp))
                                .withStyle(ChatFormatting.DARK_GREEN);
                        } else if (rawAmount > 0.0) {
                            c = new TranslatableComponent(
                                "attribute.modifier.plus." + op.toValue(),
                                formatNumber(displayAmount), attrComp)
                                .withStyle(ChatFormatting.BLUE);
                        } else if (rawAmount < 0.0) {
                            c = new TranslatableComponent(
                                "attribute.modifier.take." + op.toValue(),
                                formatNumber(-displayAmount), attrComp)
                                .withStyle(ChatFormatting.RED);
                        } else {
                            continue;
                        }
                        lines.addAll(NativeChat.segments(c));
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Stage 5: EnchantLimiter (Points + EnchantedBookItem Shift cost breakdown)
    // -------------------------------------------------------------------------

    private static void stage5EnchantLimiter(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        try {
            boolean isBook = stack.getItem() instanceof EnchantedBookItem;
            if (!stack.isEnchantable() && !stack.isEnchanted() && !isBook) {
                return;
            }
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> limiter = Class.forName("jackiecrazy.enchantlimiter.EnchantLimiter", false, cl);

            if (!hasLineStartingWithIgnoreCase(lines, "Enchantment Points:")) {
                double used = ((Number) limiter.getMethod("getUsedEnchantPoints", ItemStack.class)
                    .invoke(null, stack)).doubleValue();
                double total = ((Number) limiter.getMethod("getTotalEnchantPoints", ItemStack.class)
                    .invoke(null, stack)).doubleValue();
                String prefix = "Enchantment Points: ";
                if (used > total) {
                    lines.add(List.of(
                        new TooltipText.Segment(prefix, WHITE),
                        new TooltipText.Segment(Double.toString(used), RED),
                        new TooltipText.Segment("/" + total, WHITE)
                    ));
                } else {
                    lines.add(List.of(new TooltipText.Segment(prefix + used + "/" + total, WHITE)));
                }
            }

            // Shift-expanded EnchantedBookItem individual enchantment cost breakdown
            if (isBook) {
                Class<?> configClass = Class.forName("jackiecrazy.enchantlimiter.LimiterConfig", false, cl);
                @SuppressWarnings("unchecked")
                Map<Enchantment, Object> map = (Map<Enchantment, Object>) configClass.getField("map").get(null);
                Object defaultInfo = configClass.getField("DEFAULT").get(null);
                Method getRequired = limiter.getMethod("getRequiredEnchantPoints", Enchantment.class, int.class);

                Map<Enchantment, Integer> enchs = EnchantmentHelper.getEnchantments(stack);
                int remaining = enchs.size();
                for (Map.Entry<Enchantment, Integer> entry : enchs.entrySet()) {
                    remaining--;
                    Enchantment ench = entry.getKey();
                    int level = entry.getValue();
                    Object info = map == null ? defaultInfo : map.getOrDefault(ench, defaultInfo);
                    if (info == null) {
                        continue;
                    }
                    double base = ((Number) info.getClass().getMethod("getBase").invoke(info)).doubleValue();
                    double inc = ((Number) info.getClass().getMethod("getIncrement").invoke(info)).doubleValue();
                    double req = ((Number) getRequired.invoke(null, ench, level)).doubleValue();
                    Component tip = new TranslatableComponent("enchantlimiter.tip", base, inc, level, req);
                    String tipPlain = tip.getString().strip();
                    if (tipPlain.isBlank() || containsPlainIgnoreCase(lines, tipPlain)) {
                        continue;
                    }
                    String enchName = ench.getFullname(level).getString().strip();
                    int enchIdx = indexOfExactIgnoreCase(lines, enchName);
                    if (enchIdx >= 0) {
                        lines.add(enchIdx + 1, List.of(new TooltipText.Segment(tipPlain, WHITE)));
                        if (remaining > 0) {
                            lines.add(enchIdx + 2, BLANK_LINE);
                        }
                    } else {
                        lines.add(List.of(new TooltipText.Segment(tipPlain, WHITE)));
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Stage 6: Iron's Spellbooks Imbued Spell (at very end after Enchantment Points)
    // -------------------------------------------------------------------------

    private static void stage6IronsImbuedSpell(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> spellDataClass = Class.forName(
                "io.redspace.ironsspellbooks.capabilities.spell.SpellData", false, cl);
            if (!Boolean.TRUE.equals(spellDataClass.getMethod("hasSpellData", ItemStack.class).invoke(null, stack))) {
                return;
            }
            Class<?> scrollClass = Class.forName("io.redspace.ironsspellbooks.item.Scroll", false, cl);
            Class<?> spellBookClass = Class.forName("io.redspace.ironsspellbooks.item.SpellBook", false, cl);
            if (scrollClass.isInstance(stack.getItem()) || spellBookClass.isInstance(stack.getItem())) {
                return;
            }
            Object spellData = spellDataClass.getMethod("getSpellData", ItemStack.class).invoke(null, stack);
            if (spellData == null) {
                return;
            }
            Object spell = spellDataClass.getMethod("getSpell").invoke(spellData);
            if (spell == null || ironsSpellId(spell) <= 0) {
                return;
            }

            // Remove any bare "Imbued Spell:" placeholder if present earlier
            String imbuedHeader = Language.getInstance().has("tooltip.irons_spellbooks.imbued_tooltip")
                ? new TranslatableComponent("tooltip.irons_spellbooks.imbued_tooltip").getString()
                : "Imbued Spell:";
            lines.removeIf(line -> linePlain(line).strip().equalsIgnoreCase(imbuedHeader.strip()));

            List<List<TooltipText.Segment>> active = buildIronsActiveSpellTooltip(spell, player, "SWORD");
            if (active.size() >= 2) {
                // Mirror ClientPlayerEvents.imbuedWeaponTooltips:
                // index 0: blank, index 1: "Imbued Spell:" (GRAY), index 2: " " + [Spell Lvl]
                active.add(1, List.of(new TooltipText.Segment(imbuedHeader, GRAY)));
                List<TooltipText.Segment> spellTitleRow = new ArrayList<>();
                spellTitleRow.add(new TooltipText.Segment(" ", WHITE));
                spellTitleRow.addAll(active.get(2));
                active.set(2, spellTitleRow);
                lines.addAll(active);
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Individual mod Shift-expanded lore extractors
    // -------------------------------------------------------------------------

    private static List<List<TooltipText.Segment>> bloodAndMadnessTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> weaponClass = Class.forName(
                "com.nitespring.bloodborne.common.items.weapons.parent.BloodborneWeapon", false, cl);
            Item item = stack.getItem();
            if (!weaponClass.isInstance(item)) {
                return out;
            }
            if (readBooleanField(weaponClass, item, "isSerrated")) {
                out.add(List.of(new TooltipText.Segment("Serrated", GRAY)));
            }
            if (readBooleanField(weaponClass, item, "isRighteous")) {
                out.add(List.of(new TooltipText.Segment("Righteous", GRAY)));
            }
            Class<?> calcClass = Class.forName(
                "com.nitespring.bloodborne.core.helpers.AttackDamageCalculators", false, cl);
            float scale = ((Number) calcClass.getMethod("calculateDisplayDamageValues", ItemStack.class)
                .invoke(null, stack)).floatValue();
            addScaledDamageLine(out, readFloatField(weaponClass, item, "physicalDamage") * scale, " Physical Damage", GRAY);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "fireDamage") * scale, " Fire Damage", GOLD);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "boltDamage") * scale, " Bolt Damage", AQUA);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "arcaneDamage") * scale, " Arcane Damage", DARK_AQUA);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "bloodDamage") * scale, " Blood Damage", DARK_RED);
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> darkerSoulsTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> weaponClass = Class.forName(
                "com.nitespring.darksouls.common.items.weapons.parent.DarkSoulsCustomWeapon", false, cl);
            Item item = stack.getItem();
            if (!weaponClass.isInstance(item)) {
                return out;
            }
            CompoundTag tag = stack.getTag();
            if (tag == null || !tag.contains("DSLevel")) {
                return out;
            }
            int level = tag.getInt("DSLevel");
            if (level > 0) {
                out.add(List.of(new TooltipText.Segment("+" + level, GRAY)));
            }
            float dmgVar = readFloatField(weaponClass, item, "dmgVar");
            double scale = 1.0 + dmgVar * level;
            addScaledDamageLine(out, readFloatField(weaponClass, item, "physicalDamage") * scale, " Physical Damage", GRAY);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "fireDamage") * scale, " Fire Damage", DARK_RED);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "magicDamage") * scale, " Magic Damage", AQUA);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "lightningDamage") * scale, " Lightning Damage", YELLOW);
            addScaledDamageLine(out, readFloatField(weaponClass, item, "darkDamage") * scale, " Dark Damage", DARK_PURPLE);
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static void addScaledDamageLine(
        List<List<TooltipText.Segment>> out, double value, String label, int rgb
    ) {
        double rounded = Math.round(value * 100.0) / 100.0;
        if (rounded > 0.0) {
            out.add(List.of(new TooltipText.Segment(Double.toString(rounded) + label, rgb)));
        }
    }

    private static List<List<TooltipText.Segment>> obscuriaEssentialsTooltip(ItemStack stack) {
        ResourceLocation id = Registry.ITEM.getKey(stack.getItem());
        if (id == null || !"ob_core".equals(id.getNamespace())) {
            return List.of();
        }
        String path = id.getPath();
        String keyBase = "lance_of_northern_star".equals(path) ? "northern_star" : path;
        Language lang = Language.getInstance();
        List<List<TooltipText.Segment>> out = new ArrayList<>();

        String[] activeKeys = {
            "ability." + keyBase + "_active",
            "ability." + keyBase + "_active_line1",
            "ability." + keyBase + "_active_line2",
            "ability." + keyBase + "_active_line3"
        };
        String[] passiveKeys = {
            "ability." + keyBase + "_passive",
            "ability." + keyBase + "_passive_line1",
            "ability." + keyBase + "_passive_line2",
            "ability." + keyBase + "_passive_line3"
        };
        String[] generalKeys = {
            "ability." + keyBase + "_line1",
            "ability." + keyBase + "_line2",
            "ability." + keyBase + "_line3",
            "ability." + keyBase + "_line4"
        };

        boolean hasActive = false;
        for (String k : activeKeys) {
            if (lang.has(k)) {
                hasActive = true;
                break;
            }
        }
        boolean hasPassive = false;
        for (String k : passiveKeys) {
            if (lang.has(k)) {
                hasPassive = true;
                break;
            }
        }
        boolean hasGeneral = false;
        for (String k : generalKeys) {
            if (lang.has(k)) {
                hasGeneral = true;
                break;
            }
        }

        if (hasActive && !lang.has("ability." + keyBase + "_active") && lang.has("ability.active")) {
            out.addAll(NativeChat.segments(new TextComponent(new TranslatableComponent("ability.active").getString())));
        }
        for (String key : activeKeys) {
            if (lang.has(key)) {
                out.addAll(NativeChat.segments(new TextComponent(new TranslatableComponent(key).getString())));
            }
        }
        if (hasPassive && !lang.has("ability." + keyBase + "_passive") && lang.has("ability.passive")) {
            out.addAll(NativeChat.segments(new TextComponent(new TranslatableComponent("ability.passive").getString())));
        }
        for (String key : passiveKeys) {
            if (lang.has(key)) {
                out.addAll(NativeChat.segments(new TextComponent(new TranslatableComponent(key).getString())));
            }
        }
        if (hasGeneral && !hasActive && !hasPassive && lang.has("ability.attack")) {
            out.addAll(NativeChat.segments(new TextComponent(new TranslatableComponent("ability.attack").getString())));
        }
        for (String key : generalKeys) {
            if (lang.has(key)) {
                out.addAll(NativeChat.segments(new TextComponent(new TranslatableComponent(key).getString())));
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> goblinsAndDungeonsTooltip(ItemStack stack) {
        ResourceLocation id = Registry.ITEM.getKey(stack.getItem());
        if (id == null || !"goblinsanddungeons".equals(id.getNamespace())) {
            return List.of();
        }
        String langKey = switch (id.getPath()) {
            case "goblin_crown" -> "goblin_crown";
            case "ring_of_health" -> "health_ring";
            case "ring_of_stealth" -> "stealth_ring";
            case "ring_of_glory" -> "glory_ring";
            case "ring_of_experience" -> "experience_ring";
            default -> null;
        };
        if (langKey != null && Language.getInstance().has(langKey)) {
            return List.of(List.of(new TooltipText.Segment(new TranslatableComponent(langKey).getString(), GRAY)));
        }
        return List.of();
    }

    private static List<List<TooltipText.Segment>> hexereiTooltip(ItemStack stack) {
        ResourceLocation id = Registry.ITEM.getKey(stack.getItem());
        if (id == null || !"hexerei".equals(id.getNamespace())) {
            return List.of();
        }
        Language lang = Language.getInstance();
        String path = id.getPath();
        String base = "tooltip.hexerei." + path + "_shift_";
        if (!lang.has(base + "1") && path.contains("broom")) {
            base = "tooltip.hexerei.broom_shift_";
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            String key = base + i;
            if (lang.has(key)) {
                String text = new TranslatableComponent(key).getString();
                if (!text.isBlank()) {
                    out.add(List.of(new TooltipText.Segment(text, HEXEREI_GRAY)));
                }
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> dawnCraftMaskTooltip(ItemStack stack) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> tagsClass = Class.forName("com.afunproject.dawncraft.DCItemTags", false, cl);
            Object masksTagObj = tagsClass.getField("MASKS").get(null);
            if (!(masksTagObj instanceof net.minecraft.tags.TagKey<?> rawTag)) {
                return List.of();
            }
            @SuppressWarnings("unchecked")
            net.minecraft.tags.TagKey<Item> masksTag = (net.minecraft.tags.TagKey<Item>) rawTag;
            if (!stack.is(masksTag)) {
                return List.of();
            }
            ResourceLocation id = Registry.ITEM.getKey(stack.getItem());
            if (id != null && "mask_of_athora".equals(id.getPath())) {
                return List.of();
            }
            if (Language.getInstance().has("tooltip.dawncraft.mask")) {
                return List.of(List.of(new TooltipText.Segment(
                    new TranslatableComponent("tooltip.dawncraft.mask").getString(), DARK_PURPLE)));
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return List.of();
    }

    private static void stage5bMajruszItemSets(
        ItemStack stack, Player player, List<List<TooltipText.Segment>> lines
    ) {
        List<List<TooltipText.Segment>> setLines = majruszItemSetTooltip(stack, player);
        if (setLines.isEmpty()) {
            return;
        }
        // Only skip if the set's own title header is already present (never dedupe piece names against Line 0)
        for (List<TooltipText.Segment> line : setLines) {
            String plain = linePlain(line).strip();
            if (!plain.isEmpty()) {
                if (containsPlainIgnoreCase(lines, plain)) {
                    return;
                }
                break;
            }
        }
        lines.addAll(setLines);
    }

    private static List<List<TooltipText.Segment>> majruszItemSetTooltip(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> itemSetClass = Class.forName("com.mlib.itemsets.ItemSet", false, cl);
            Class<?> itemDataClass = Class.forName("com.mlib.itemsets.ItemData", false, cl);
            Class<?> bonusDataClass = Class.forName("com.mlib.itemsets.BonusData", false, cl);
            Object setsObj = itemSetClass.getField("ITEM_SETS").get(null);
            if (!(setsObj instanceof List<?> sets) || sets.isEmpty()) {
                return out;
            }
            Method isPartOfSet = itemSetClass.getMethod("isPartOfSet", ItemStack.class);
            Method getTranslatedName = itemSetClass.getMethod("getTranslatedName");
            Method countEquippedItems = itemSetClass.getMethod("countEquippedItems", LivingEntity.class);
            Method getTotalItemsCount = itemSetClass.getMethod("getTotalItemsCount");
            Method getChatFormatting = itemSetClass.getMethod("getChatFormatting");
            Method getItems = itemSetClass.getMethod("getItems");
            Method getBonuses = itemSetClass.getMethod("getBonuses");

            Method itemIsEquipped = itemDataClass.getMethod("isEquipped", LivingEntity.class);
            Method itemTranslatedName = itemDataClass.getMethod("getTranslatedName");

            Method bonusConditionMet = bonusDataClass.getMethod("isConditionMet", itemSetClass, LivingEntity.class);
            Method bonusRequirements = bonusDataClass.getMethod("buildTranslatedRequirements", itemSetClass, boolean.class);
            Method bonusName = bonusDataClass.getMethod("buildTranslatedName", itemSetClass, boolean.class);

            for (Object set : sets) {
                if (set == null || !Boolean.TRUE.equals(isPartOfSet.invoke(set, stack))) {
                    continue;
                }
                Component setName = (Component) getTranslatedName.invoke(set);
                int equipped = player != null
                    ? ((Number) countEquippedItems.invoke(set, player)).intValue()
                    : 0;
                int total = ((Number) getTotalItemsCount.invoke(set)).intValue();
                Object fmtObj = getChatFormatting.invoke(set);
                ChatFormatting activeFormat = fmtObj instanceof ChatFormatting cf ? cf : ChatFormatting.GOLD;

                out.add(BLANK_LINE);
                Component itemTitle = new TranslatableComponent(
                    "mlib.item_sets.item_title", setName, equipped, total).withStyle(ChatFormatting.GRAY);
                out.addAll(NativeChat.segments(itemTitle));

                Object itemStreamObj = getItems.invoke(set);
                if (itemStreamObj instanceof java.util.stream.Stream<?> stream) {
                    for (Object itemData : stream.toList()) {
                        if (itemData == null) {
                            continue;
                        }
                        boolean isEq = player != null && Boolean.TRUE.equals(itemIsEquipped.invoke(itemData, player));
                        Component itemName = (Component) itemTranslatedName.invoke(itemData);
                        Component row = new TranslatableComponent("mlib.item_sets.item", itemName)
                            .withStyle(isEq ? activeFormat : ChatFormatting.DARK_GRAY);
                        out.addAll(NativeChat.segments(row));
                    }
                }

                out.add(BLANK_LINE);
                Component bonusTitle = new TranslatableComponent("mlib.item_sets.bonus_title", setName)
                    .withStyle(ChatFormatting.GRAY);
                out.addAll(NativeChat.segments(bonusTitle));

                Object bonusStreamObj = getBonuses.invoke(set);
                if (bonusStreamObj instanceof java.util.stream.Stream<?> stream) {
                    for (Object bonusData : stream.toList()) {
                        if (bonusData == null) {
                            continue;
                        }
                        boolean met = player != null && Boolean.TRUE.equals(bonusConditionMet.invoke(bonusData, set, player));
                        Component reqComp = (Component) bonusRequirements.invoke(bonusData, set, met);
                        Component nameComp = (Component) bonusName.invoke(bonusData, set, met);
                        Component row = new TranslatableComponent("mlib.item_sets.bonus", reqComp, nameComp)
                            .withStyle(met ? activeFormat : ChatFormatting.DARK_GRAY);
                        out.addAll(NativeChat.segments(row));
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> createTooltip(ItemStack stack) {
        ResourceLocation id = Registry.ITEM.getKey(stack.getItem());
        if (id == null || !"create".equals(id.getNamespace())) {
            return List.of();
        }
        Language lang = Language.getInstance();
        String base = "item." + id.getNamespace() + "." + id.getPath() + ".tooltip";
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        if (lang.has(base + ".summary")) {
            out.add(List.of(new TooltipText.Segment(
                new TranslatableComponent(base + ".summary").getString().replace("_", ""), GRAY)));
        }
        for (int i = 1; i <= 4; i++) {
            if (lang.has(base + ".condition" + i)) {
                out.add(List.of(new TooltipText.Segment(
                    new TranslatableComponent(base + ".condition" + i).getString().replace("_", ""), GRAY)));
            }
            if (lang.has(base + ".behaviour" + i)) {
                out.add(List.of(new TooltipText.Segment(
                    " " + new TranslatableComponent(base + ".behaviour" + i).getString().replace("_", ""), GOLD)));
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Stage 7: Cleanup helpers (defensive marker strip, Shift prompt strip, PUA)
    // -------------------------------------------------------------------------

    static List<List<TooltipText.Segment>> cleanupLines(List<List<TooltipText.Segment>> lines) {
        List<List<TooltipText.Segment>> cleaned = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            List<TooltipText.Segment> line = lines.get(i);
            String rawPlain = linePlain(line);
            String trimmed = rawPlain.strip();
            if (i > 0 && (trimmed.equals(APOTH_START) || trimmed.equals(APOTH_END))) {
                continue;
            }
            List<TooltipText.Segment> puaCleaned = cleanSegmentsPua(line);
            String plain = linePlain(puaCleaned).strip();
            if (i > 0 && isClientShiftPrompt(plain)) {
                continue;
            }
            if (plain.isEmpty()) {
                // Keep a single blank separator between sections, never before title or adjacent duplicates
                if (cleaned.isEmpty() || isBlankLine(cleaned.get(cleaned.size() - 1))) {
                    continue;
                }
                cleaned.add(BLANK_LINE);
            } else {
                cleaned.add(puaCleaned);
            }
        }
        while (cleaned.size() > 1 && isBlankLine(cleaned.get(cleaned.size() - 1))) {
            cleaned.remove(cleaned.size() - 1);
        }
        return List.copyOf(cleaned);
    }

    static String stripPrivateUseGlyphs(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        boolean found = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isPrivateUseGlyph(c)) {
                found = true;
                break;
            }
        }
        if (!found) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        boolean removedAtStart = false;
        boolean seenVisible = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isPrivateUseGlyph(c)) {
                if (!seenVisible) {
                    removedAtStart = true;
                }
                continue;
            }
            if (c == '\u00a7' && i + 1 < text.length()) {
                sb.append(c).append(text.charAt(i + 1));
                i++;
                continue;
            }
            if (removedAtStart && !seenVisible && c == ' ') {
                removedAtStart = false;
                continue;
            }
            if (c != ' ') {
                seenVisible = true;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static boolean isPrivateUseGlyph(char c) {
        return (c >= '\uE000' && c <= '\uF8FF') || c == '\u18D2';
    }

    private static List<TooltipText.Segment> cleanSegmentsPua(List<TooltipText.Segment> line) {
        boolean needsClean = false;
        for (TooltipText.Segment seg : line) {
            String t = seg.text();
            for (int i = 0; i < t.length(); i++) {
                if (isPrivateUseGlyph(t.charAt(i))) {
                    needsClean = true;
                    break;
                }
            }
            if (needsClean) {
                break;
            }
        }
        if (!needsClean) {
            return line;
        }
        List<TooltipText.Segment> out = new ArrayList<>(line.size());
        for (TooltipText.Segment seg : line) {
            String cleaned = stripPrivateUseGlyphs(seg.text());
            if (!cleaned.isEmpty()) {
                out.add(new TooltipText.Segment(cleaned, seg.rgb()));
            }
        }
        return out;
    }

    static boolean isClientShiftPrompt(String strippedPlain) {
        if (strippedPlain == null || strippedPlain.isEmpty()) {
            return false;
        }
        String lower = strippedPlain.toLowerCase(Locale.ROOT);
        return lower.equals("press shift for more information")
            || lower.equals("hold [shift] for more information")
            || lower.equals("hold [shift] for summary")
            || lower.equals("hold shift for individual costs...")
            || lower.equals("hold shift for more info")
            || lower.equals("hold [shift] for more info")
            || lower.equals("hold shift for more information")
            || lower.equals("hold [shift] to view")
            || lower.contains("hold shift to expand")
            || lower.contains("hold [shift] to expand")
            || lower.contains("hold shift to collapse")
            || lower.contains("hold [shift] to collapse")
            || lower.equals("[-]")
            || lower.equals("[+]");
    }

    // -------------------------------------------------------------------------
    // Epic Fight reflection helpers
    // -------------------------------------------------------------------------

    private static double computeEpicFightWeaponAttribute(
        Player player, ItemStack stack, Object cap, Object patch, Attribute attribute
    ) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance instance =
            new net.minecraft.world.entity.ai.attributes.AttributeInstance(attribute, ignored -> { });
        Collection<AttributeModifier> itemMods = stack.getAttributeModifiers(EquipmentSlot.MAINHAND).get(attribute);
        double baseVal;
        if (player != null && player.getAttribute(attribute) != null) {
            baseVal = player.getAttribute(attribute).getBaseValue();
        } else {
            baseVal = attribute.getDefaultValue();
        }
        instance.setBaseValue(baseVal);

        // Include player's active non-mainhand-weapon modifiers (armor, curios, effects, passives),
        // excluding any modifiers from the currently-held main-hand weapon so /showitems never bleeds
        // the held weapon's stats onto a different shared weapon.
        if (player != null && player.getAttribute(attribute) != null) {
            Set<UUID> heldMainHandUuids = new HashSet<>();
            ItemStack held = player.getMainHandItem();
            if (!held.isEmpty()) {
                for (AttributeModifier heldMod : held.getAttributeModifiers(EquipmentSlot.MAINHAND).get(attribute)) {
                    heldMainHandUuids.add(heldMod.getId());
                }
            }
            for (AttributeModifier mod : player.getAttribute(attribute).getModifiers()) {
                if (!heldMainHandUuids.contains(mod.getId()) && !itemMods.contains(mod) && !instance.hasModifier(mod)) {
                    instance.addTransientModifier(mod);
                }
            }
        }
        for (AttributeModifier mod : itemMods) {
            if (!instance.hasModifier(mod)) {
                instance.addTransientModifier(mod);
            }
        }
        if (cap != null && patch != null) {
            try {
                ClassLoader cl = DawnCraft.class.getClassLoader();
                Class<?> capItemClass = Class.forName(
                    "yesman.epicfight.world.capabilities.item.CapabilityItem", false, cl);
                Class<?> livingPatchClass = Class.forName(
                    "yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch", false, cl);
                Object capModsObj = capItemClass
                    .getMethod("getAttributeModifiers", EquipmentSlot.class, livingPatchClass)
                    .invoke(cap, EquipmentSlot.MAINHAND, patch);
                if (capModsObj instanceof Multimap<?, ?> capMods) {
                    for (Map.Entry<?, ?> entry : capMods.entries()) {
                        if (attribute.equals(entry.getKey())
                            && entry.getValue() instanceof AttributeModifier mod
                            && !instance.hasModifier(mod)) {
                            instance.addTransientModifier(mod);
                        }
                    }
                }
            } catch (Throwable failure) {
                rethrowVmError(failure);
            }
        }
        return instance.getValue();
    }

    private static Object epicFightCapability(ItemStack stack) throws Throwable {
        ClassLoader cl = DawnCraft.class.getClassLoader();
        Class<?> capsClass = Class.forName("yesman.epicfight.world.capabilities.EpicFightCapabilities", false, cl);
        Class<?> capItemClass = Class.forName("yesman.epicfight.world.capabilities.item.CapabilityItem", false, cl);
        Object cap = capsClass.getMethod("getItemStackCapabilityOr", ItemStack.class, capItemClass)
            .invoke(null, stack, null);
        if (cap == null || Boolean.TRUE.equals(capItemClass.getMethod("isEmpty").invoke(cap))) {
            return null;
        }
        return cap;
    }

    private static Object epicFightPlayerPatch(Player player) {
        if (player == null) {
            return null;
        }
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> capsClass = Class.forName("yesman.epicfight.world.capabilities.EpicFightCapabilities", false, cl);
            Class<?> serverPatchClass = Class.forName(
                "yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch", false, cl);
            return capsClass.getMethod("getEntityPatch", Entity.class, Class.class)
                .invoke(null, player, serverPatchClass);
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return null;
        }
    }

    private static Object epicFightStyle(Object cap, Object patch) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> capItemClass = Class.forName("yesman.epicfight.world.capabilities.item.CapabilityItem", false, cl);
            Class<?> livingPatchClass = Class.forName(
                "yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch", false, cl);
            try {
                Object style = capItemClass.getMethod("getStyle", livingPatchClass).invoke(cap, patch);
                if (style != null) {
                    return style;
                }
            } catch (Throwable ignored) {
            }
            Field attrMapField = capItemClass.getDeclaredField("attributeMap");
            attrMapField.setAccessible(true);
            Object mapObj = attrMapField.get(cap);
            if (mapObj instanceof Map<?, ?> map && !map.isEmpty()) {
                return map.keySet().iterator().next();
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    private static Map<?, ?> epicFightDamageAttributes(Object cap, Object style) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> capItemClass = Class.forName("yesman.epicfight.world.capabilities.item.CapabilityItem", false, cl);
            if (style != null) {
                Class<?> styleClass = Class.forName("yesman.epicfight.world.capabilities.item.Style", false, cl);
                Object dmgAttrsObj = capItemClass.getMethod("getDamageAttributesInCondition", styleClass)
                    .invoke(cap, style);
                if (dmgAttrsObj instanceof Map<?, ?> map && !map.isEmpty()) {
                    return map;
                }
            }
            Field attrMapField = capItemClass.getDeclaredField("attributeMap");
            attrMapField.setAccessible(true);
            Object mapObj = attrMapField.get(cap);
            if (mapObj instanceof Map<?, ?> outer) {
                for (Object value : outer.values()) {
                    if (value instanceof Map<?, ?> inner && !inner.isEmpty()) {
                        return inner;
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    private static Attribute resolveRegistryAttribute(Class<?> efAttrs, String fieldName) {
        try {
            Object regObj = efAttrs.getField(fieldName).get(null);
            if (regObj != null) {
                Object val = regObj.getClass().getMethod("get").invoke(regObj);
                if (val instanceof Attribute attr) {
                    return attr;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static double attributeBaseValue(Player player, Attribute attr) {
        if (player != null) {
            var inst = player.getAttribute(attr);
            if (inst != null) {
                return inst.getBaseValue();
            }
        }
        return attr.getDefaultValue();
    }

    // -------------------------------------------------------------------------
    // Generic list/reflection utilities
    // -------------------------------------------------------------------------

    private static void runIsolated(String modId, Runnable action) {
        if (!loaded(modId)) {
            return;
        }
        runIsolatedAny(action);
    }

    private static void runIsolatedAny(Runnable action) {
        try {
            action.run();
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void collectIsolated(
        List<List<TooltipText.Segment>> target,
        String modId,
        java.util.function.Supplier<List<List<TooltipText.Segment>>> supplier
    ) {
        try {
            if (loaded(modId)) {
                List<List<TooltipText.Segment>> result = supplier.get();
                if (result != null && !result.isEmpty()) {
                    target.addAll(result);
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void rethrowVmError(Throwable failure) {
        if (failure instanceof VirtualMachineError vme) {
            throw vme;
        }
    }

    private static int getHideFlags(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.contains("HideFlags", 99)) {
            return tag.getInt("HideFlags");
        }
        try {
            return stack.getItem().getDefaultTooltipHideFlags(stack);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int findAttributeSectionStart(List<List<TooltipText.Segment>> lines) {
        for (int i = 1; i < lines.size(); i++) {
            String plain = linePlain(lines.get(i)).strip();
            if (plain.equals(APOTH_START) || isSlotHeader(plain)) {
                return (i > 1 && isBlankLine(lines.get(i - 1))) ? i - 1 : i;
            }
        }
        return lines.size();
    }

    private static void insertBeforeAttributes(
        List<List<TooltipText.Segment>> lines, List<List<TooltipText.Segment>> additions
    ) {
        if (additions == null || additions.isEmpty()) {
            return;
        }
        List<List<TooltipText.Segment>> filtered = new ArrayList<>();
        for (List<TooltipText.Segment> line : additions) {
            String plain = linePlain(line).strip();
            if (plain.isEmpty() || !containsPlainIgnoreCase(lines, plain)) {
                filtered.add(line);
            }
        }
        if (filtered.isEmpty()) {
            return;
        }
        int pos = findAttributeSectionStart(lines);
        lines.addAll(pos, filtered);
    }

    private static void appendDeduped(
        List<List<TooltipText.Segment>> lines, List<List<TooltipText.Segment>> additions
    ) {
        if (additions == null || additions.isEmpty()) {
            return;
        }
        for (List<TooltipText.Segment> line : additions) {
            String plain = linePlain(line).strip();
            if (!plain.isEmpty() && !containsPlainIgnoreCase(lines, plain)) {
                lines.add(line);
            }
        }
    }

    private static boolean isSlotHeader(String plain) {
        if (plain == null || plain.isEmpty()) {
            return false;
        }
        return plain.equals("When in Main Hand:")
            || plain.equals("When in Off Hand:")
            || plain.equals("When in Either Hand:")
            || plain.equals("When on Head:")
            || plain.equals("When on Body:")
            || plain.equals("When on Legs:")
            || plain.equals("When on Feet:")
            || plain.equals("When Thrown:")
            || plain.startsWith("When worn as ");
    }

    private static int indexOfMainHandHeader(List<List<TooltipText.Segment>> lines) {
        String mainKey = new TranslatableComponent("item.modifiers.mainhand").getString();
        String bothKey = Language.getInstance().has("item.modifiers.both_hands")
            ? new TranslatableComponent("item.modifiers.both_hands").getString()
            : "When in Either Hand:";
        for (int i = 0; i < lines.size(); i++) {
            String plain = linePlain(lines.get(i)).strip();
            if (plain.equals(mainKey) || plain.equals("When in Main Hand:") || plain.equals(bothKey)) {
                return i;
            }
        }
        return -1;
    }

    private static int findSlotBlockEnd(List<List<TooltipText.Segment>> lines, int slotHeaderIdx) {
        int i = slotHeaderIdx + 1;
        while (i < lines.size()) {
            String plain = linePlain(lines.get(i)).strip();
            if (plain.isEmpty() || isSlotHeader(plain) || plain.equals(APOTH_END)
                || plain.startsWith("Enchantment Points:") || plain.equals("Imbued Spell:")) {
                break;
            }
            i++;
        }
        return i;
    }

    private static boolean endsWithAttributeLabel(String stripped, String label) {
        if (stripped.isEmpty() || label == null || label.isEmpty()) {
            return false;
        }
        if (!stripped.endsWith(" " + label)) {
            return false;
        }
        String prefix = stripped.substring(0, stripped.length() - label.length() - 1).strip();
        if (prefix.isEmpty()) {
            return false;
        }
        char first = prefix.charAt(0);
        return Character.isDigit(first);
    }

    private static int indexOfExact(List<List<TooltipText.Segment>> lines, String target) {
        for (int i = 0; i < lines.size(); i++) {
            if (linePlain(lines.get(i)).strip().equals(target)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfExactIgnoreCase(List<List<TooltipText.Segment>> lines, String target) {
        for (int i = 0; i < lines.size(); i++) {
            if (linePlain(lines.get(i)).strip().equalsIgnoreCase(target)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean containsPlainIgnoreCase(List<List<TooltipText.Segment>> lines, String needle) {
        if (needle == null || needle.isBlank()) {
            return false;
        }
        String low = needle.strip().toLowerCase(Locale.ROOT);
        for (List<TooltipText.Segment> line : lines) {
            if (linePlain(line).strip().toLowerCase(Locale.ROOT).contains(low)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasLineStartingWithIgnoreCase(List<List<TooltipText.Segment>> lines, String prefix) {
        String low = prefix.toLowerCase(Locale.ROOT);
        for (List<TooltipText.Segment> line : lines) {
            if (linePlain(line).strip().toLowerCase(Locale.ROOT).startsWith(low)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBlankLine(List<TooltipText.Segment> line) {
        return line == null || line.isEmpty() || linePlain(line).isBlank();
    }

    private static String linePlain(List<TooltipText.Segment> line) {
        if (line == null || line.isEmpty()) {
            return "";
        }
        return TooltipText.plain(List.of(line));
    }

    private static String slotHeaderFor(EquipmentSlot slot) {
        String key = "item.modifiers." + slot.getName();
        if (Language.getInstance().has(key)) {
            return new TranslatableComponent(key).getString();
        }
        return fallbackSlotHeader(slot.getName());
    }

    private static String fallbackSlotHeader(String slot) {
        return switch (slot) {
            case "both_hands" -> "When in Either Hand:";
            case "mainhand" -> "When in Main Hand:";
            case "offhand" -> "When in Off Hand:";
            case "head" -> "When on Head:";
            case "chest" -> "When on Body:";
            case "legs" -> "When on Legs:";
            case "feet" -> "When on Feet:";
            default -> "When Equipped:";
        };
    }

    private static boolean readBooleanField(Class<?> owner, Object instance, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.getBoolean(instance);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static float readFloatField(Class<?> owner, Object instance, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.getFloat(instance);
        } catch (Throwable ignored) {
            return 0.0f;
        }
    }

    static String titleCase(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String[] words = raw.replace('_', ' ').replace(':', ' ').split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    private static String formatNumber(double value) {
        return ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(value);
    }

    static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> Integer.toString(level);
        };
    }
}
