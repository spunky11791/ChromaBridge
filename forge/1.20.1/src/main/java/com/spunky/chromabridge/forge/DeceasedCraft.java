package com.spunky.chromabridge.forge;

import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.spunky.chromabridge.TooltipText;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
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
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Server-safe tooltip, Shift-expanded stat, and rarity extractors for DeceasedCraft (Forge 1.20.1).
 *
 * <p>Only runs when {@link #isActive()} is true and guards each mod lookup behind {@code ModList.isLoaded} with
 * {@link Throwable} isolation (rethrowing {@link VirtualMachineError}) so standard Forge 1.20.1 and BMC4 servers
 * stay unaffected.
 */
final class DeceasedCraft {
    record RarityResult(String name, int rgb) { }

    private static final int WHITE = 0xFFFFFF;
    private static final int GRAY = 0xAAAAAA;
    private static final int DARK_GRAY = 0x555555;
    private static final int TACZ_MUTED = 0x777777;
    private static final int DARK_GREEN = 0x00AA00;
    private static final int GREEN = 0x55FF55;
    private static final int DARK_AQUA = 0x00AAAA;
    private static final int AQUA = 0x55FFFF;
    private static final int BLUE = 0x5555FF;
    private static final int RED = 0xFF5555;
    private static final int GOLD = 0xFFAA00;
    private static final int YELLOW = 0xFFFF55;
    private static final int DARK_PURPLE = 0xAA00AA;
    private static final int LIGHT_PURPLE = 0xFF55FF;
    private static final int APOTH_MERGED_POS = 0x7A7AF9; // 8026873 in AttributesLibClient.applyTextFor
    private static final int APOTH_MERGED_NEG = 0xF93131; // 16331057 in AttributesLibClient.applyTextFor
    private static final int LSO_HEAT_RGB = 0xFF6B35;
    private static final int LSO_COLD_RGB = 0x55CCFF;
    private static final int LSO_THERMAL_RGB = 0xCC77FF;

    private static final UUID BASE_ATTACK_DAMAGE_UUID = UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final UUID BASE_ATTACK_SPEED_UUID = UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");
    private static final UUID FAKE_MERGED_UUID = UUID.fromString("a6b0ac71-e435-416e-a991-7623eaa129a4");
    private static final String APOTH_START = "APOTH_REMOVE_MARKER";
    private static final String APOTH_END = "APOTH_REMOVE_MARKER_2";
    private static final List<TooltipText.Segment> BLANK_LINE = List.of();

    private static final DecimalFormatSymbols ROOT_SYMBOLS = DecimalFormatSymbols.getInstance(Locale.ROOT);
    private static final DecimalFormat TACZ_PCT_2 = new DecimalFormat("#.##%", ROOT_SYMBOLS);
    private static final DecimalFormat TACZ_PCT_1 = new DecimalFormat("#.#%", ROOT_SYMBOLS);
    private static final DecimalFormat TACZ_DMG = new DecimalFormat("#.##", ROOT_SYMBOLS);

    private static final Object PACK_CACHE_LOCK = new Object();
    private static volatile Map<String, String> packTranslations;
    private static volatile Map<String, String> packNames;

    private DeceasedCraft() {
    }

    private static boolean loaded(String modId) {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(modId);
    }

    /**
     * Returns true only when DeceasedCraft mods are loaded so BMC4 and standard Forge 1.20.1 servers use their
     * default inspection pipeline unchanged.
     */
    static boolean isActive() {
        return loaded("tacz") || loaded("attributeslib") || loaded("spacecatasb")
            || loaded("legendarysurvivaloverhaul") || loaded("clean_tooltips") || loaded("durabilitytooltip")
            || loaded("lrtactical") || loaded("nameless_trinkets") || loaded("spore")
            || loaded("protection_pixel") || loaded("hordes") || loaded("item_scrapper")
            || loaded("hazardous") || loaded("dcsharp") || loaded("gundb") || loaded("tacz_eo")
            || loaded("apocalypsenow") || loaded("apoc_patches");
    }

    static boolean suppressesNbtKey(String key) {
        if (key == null) {
            return false;
        }
        return switch (key) {
            case "GunId", "GunFireMode", "HasBulletInBarrel", "GunCurrentAmmoCount",
                 "AttachmentSCOPE", "AttachmentMUZZLE", "AttachmentSTOCK", "AttachmentGRIP",
                 "AttachmentEXTENDED_MAG", "AttachmentLASER",
                 "GunLevelExp", "DummyAmmo", "MaxDummyAmmo", "AttachmentLock", "GunDisplayId",
                 "LaserColor", "HeatAmount", "OverHeated",
                 "AttachmentId", "Skin", "ZoomNumber",
                 "AmmoId", "AmmoCount", "Creative", "AllTypeCreative", "Level",
                 "MeleeWeaponId", "ThrowableId", "ConsumableId", "DisplayId",
                 "platearmor", "platetoughness", "chestarmor", "legarmor", "ppbreakspeed", "CreateFireImmune",
                 "ArmorCoat", "HydrationPurity", "HydrationCapacity",
                 "CustomModelData" -> true;
            default -> false;
        };
    }

    static boolean isPackCustomItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return false;
        }
        String ns = id.getNamespace();
        return "tacz".equals(ns) || "lrtactical".equals(ns);
    }

    // -------------------------------------------------------------------------
    // Server-side hover name & rarity resolution
    // -------------------------------------------------------------------------

    static Component resolveHoverName(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.hasCustomHoverName()) {
            return null;
        }
        try {
            if (loaded("tacz")) {
                Component taczName = resolveTaczHoverName(stack);
                if (taczName != null) {
                    return taczName;
                }
            }
            if (loaded("lrtactical")) {
                Component lrtName = resolveLrTacticalHoverName(stack);
                if (lrtName != null) {
                    return lrtName;
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    private static Component resolveTaczHoverName(ItemStack stack) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Item item = stack.getItem();
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI", false, cl);

            Class<?> iGun = Class.forName("com.tacz.guns.api.item.IGun", false, cl);
            if (iGun.isInstance(item)) {
                ResourceLocation gunId = (ResourceLocation) iGun.getMethod("getGunId", ItemStack.class).invoke(item, stack);
                if (gunId != null) {
                    Optional<?> opt = (Optional<?>) api.getMethod("getCommonGunIndex", ResourceLocation.class).invoke(null, gunId);
                    if (opt != null && opt.isPresent()) {
                        Object pojo = opt.get().getClass().getMethod("getPojo").invoke(opt.get());
                        String key = (String) pojo.getClass().getMethod("getName").invoke(pojo);
                        if (key != null && !key.isBlank()) {
                            return styledComponentFromLegacy(translateKey(key));
                        }
                    }
                }
                return null;
            }

            Class<?> iAtt = Class.forName("com.tacz.guns.api.item.IAttachment", false, cl);
            if (iAtt.isInstance(item)) {
                ResourceLocation attId = (ResourceLocation) iAtt.getMethod("getAttachmentId", ItemStack.class).invoke(item, stack);
                if (attId != null) {
                    Optional<?> opt = (Optional<?>) api.getMethod("getCommonAttachmentIndex", ResourceLocation.class).invoke(null, attId);
                    if (opt != null && opt.isPresent()) {
                        Object pojo = opt.get().getClass().getMethod("getPojo").invoke(opt.get());
                        String key = (String) pojo.getClass().getMethod("getName").invoke(pojo);
                        if (key != null && !key.isBlank()) {
                            return styledComponentFromLegacy(translateKey(key));
                        }
                    }
                }
                return null;
            }

            Class<?> iAmmo = Class.forName("com.tacz.guns.api.item.IAmmo", false, cl);
            if (iAmmo.isInstance(item)) {
                ResourceLocation ammoId = (ResourceLocation) iAmmo.getMethod("getAmmoId", ItemStack.class).invoke(item, stack);
                if (ammoId != null) {
                    Optional<?> opt = (Optional<?>) api.getMethod("getCommonAmmoIndex", ResourceLocation.class).invoke(null, ammoId);
                    if (opt != null && opt.isPresent()) {
                        Object pojo = opt.get().getClass().getMethod("getPojo").invoke(opt.get());
                        String key = (String) pojo.getClass().getMethod("getName").invoke(pojo);
                        if (key != null && !key.isBlank()) {
                            return styledComponentFromLegacy(translateKey(key));
                        }
                    }
                }
                return null;
            }

            Class<?> blockAcc = Class.forName("com.tacz.guns.api.item.nbt.BlockItemDataAccessor", false, cl);
            if (blockAcc.isInstance(item)) {
                ResourceLocation blockId = (ResourceLocation) blockAcc.getMethod("getBlockId", ItemStack.class).invoke(item, stack);
                if (blockId != null) {
                    Optional<?> opt = (Optional<?>) api.getMethod("getCommonBlockIndex", ResourceLocation.class).invoke(null, blockId);
                    if (opt != null && opt.isPresent()) {
                        Object pojo = opt.get().getClass().getMethod("getPojo").invoke(opt.get());
                        String key = (String) pojo.getClass().getMethod("getName").invoke(pojo);
                        if (key != null && !key.isBlank()) {
                            return styledComponentFromLegacy(translateKey(key));
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    private static Component resolveLrTacticalHoverName(ItemStack stack) {
        try {
            Object index = resolveLrTacticalIndex(stack);
            if (index == null) {
                return null;
            }
            Object raw = null;
            try {
                raw = index.getClass().getMethod("getDescriptionId").invoke(index);
            } catch (NoSuchMethodException ignored) {
                raw = index.getClass().getMethod("getName").invoke(index);
            }
            if (raw instanceof String key && !key.isBlank()) {
                return styledComponentFromLegacy(translateKey(key));
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    static Component styledComponentFromLegacy(String text) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        if (text.indexOf('\u00a7') < 0) {
            return Component.literal(text);
        }
        MutableComponent root = Component.empty();
        Style currentStyle = Style.EMPTY;
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7' && i + 1 < text.length()) {
                char code = text.charAt(++i);
                ChatFormatting fmt = ChatFormatting.getByCode(code);
                if (fmt != null) {
                    if (buf.length() > 0) {
                        root.append(Component.literal(buf.toString()).withStyle(currentStyle));
                        buf.setLength(0);
                    }
                    currentStyle = fmt == ChatFormatting.RESET ? Style.EMPTY : currentStyle.applyFormat(fmt);
                }
            } else {
                buf.append(c);
            }
        }
        if (buf.length() > 0) {
            root.append(Component.literal(buf.toString()).withStyle(currentStyle));
        }
        return root;
    }

    static RarityResult resolveRarity(ItemStack stack, Component displayName) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        // Preserve embedded/styled color on TaCZ ammo/items when vanilla rarity is COMMON (e.g., §a green, §e yellow)
        if (displayName != null) {
            Integer colorRgb = leadingLegacyColor(displayName.getString());
            if (colorRgb == null) {
                colorRgb = NativeChat.segments(displayName).stream().flatMap(List::stream)
                    .map(TooltipText.Segment::rgb).filter(rgb -> rgb >= 0).findFirst().orElse(null);
            }
            if (colorRgb != null) {
                int rgb = colorRgb & 0xFFFFFF;
                net.minecraft.world.item.Rarity vanilla = null;
                try {
                    vanilla = stack.getRarity();
                } catch (Throwable ignored) {
                }
                if ((vanilla == null || vanilla == net.minecraft.world.item.Rarity.COMMON)
                    && rgb != WHITE && rgb != GRAY && rgb != DARK_GRAY && rgb != 0) {
                    return new RarityResult(rarityLabelForRgb(rgb), rgb);
                }
            }
        }
        return null;
    }

    private static Integer leadingLegacyColor(String text) {
        if (text == null || text.length() < 2 || text.charAt(0) != '\u00a7') {
            return null;
        }
        ChatFormatting fmt = ChatFormatting.getByCode(text.charAt(1));
        if (fmt == null || fmt.getColor() == null) {
            return null;
        }
        return fmt.getColor() & 0xFFFFFF;
    }

    private static String rarityLabelForRgb(int rgb) {
        return switch (rgb) {
            case YELLOW -> "Uncommon";
            case AQUA -> "Rare";
            case LIGHT_PURPLE -> "Epic";
            case GREEN -> "Uncommon";
            case GOLD -> "Legendary";
            default -> "Common";
        };
    }

    // -------------------------------------------------------------------------
    // Main ordered in-place tooltip pipeline
    // -------------------------------------------------------------------------

    static List<List<TooltipText.Segment>> applyClientTooltipPipeline(
        ItemStack stack,
        Player player,
        Component displayName,
        List<List<TooltipText.Segment>> baseLines,
        boolean fallbackUsed
    ) {
        if (stack == null || stack.isEmpty()) {
            return baseLines == null ? List.of() : List.copyOf(baseLines);
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        if (baseLines != null && !baseLines.isEmpty()) {
            lines.addAll(baseLines);
            // Replace Line 0 if server-side hover name resolved a better localized pack name (TaCZ / LRTactical)
            if (displayName != null) {
                String expected = stripLegacyCodes(displayName.getString()).strip();
                String current0 = stripLegacyCodes(linePlain(lines.get(0))).strip();
                if (!expected.isEmpty() && !current0.equals(expected)) {
                    List<List<TooltipText.Segment>> headerSegs = segmentsWithLegacy(displayName);
                    if (!headerSegs.isEmpty()) {
                        lines.set(0, headerSegs.get(0));
                    }
                }
            }
        } else {
            lines.addAll(segmentsWithLegacy(displayName != null ? displayName : stack.getHoverName()));
        }

        boolean isTaczGun = isTaczGun(stack);

        // Mod-specific item descriptions and Shift-expanded details (inserted before attributes)
        runIsolated("tacz", () -> stage0TaczTooltips(stack, player, lines));
        runIsolated("lrtactical", () -> stage0LrTacticalTooltips(stack, lines));
        runIsolated("spore", () -> insertBeforeAttributes(lines, sporeShiftTooltip(stack)));
        runIsolated("nameless_trinkets", () -> insertBeforeAttributes(lines, namelessTrinketsTooltip(stack)));
        runIsolated("protection_pixel", () -> insertBeforeAttributes(lines, protectionPixelPlatesTooltip(stack)));
        runIsolated("create", () -> insertBeforeAttributes(lines, createShiftTooltip(stack)));
        runIsolatedAny(() -> stage0EnchantmentsAndStandardData(stack, lines, fallbackUsed, isTaczGun));

        // ApothicAttributes in-place replacement (or vanilla attribute fallback when AttributesLib is absent)
        if (loaded("attributeslib")) {
            runIsolated("attributeslib", () -> stage1ApothicAttributesInPlace(stack, player, lines, fallbackUsed));
        } else if (fallbackUsed) {
            runIsolatedAny(() -> stage1FallbackVanillaAttributes(stack, lines));
        }

        // Better Combat weapon traits and Legendary Survival Overhaul medical/temperature lines
        runIsolated("bettercombat", () -> stage2BetterCombatInPlace(stack, lines));
        runIsolated("legendarysurvivaloverhaul", () -> stage2LegendarySurvivalOverhaul(stack, lines));

        // Curios (Slot: header + When worn as: modifiers) and The Hordes infection cures
        runIsolated("curios", () -> stage3CuriosInPlace(stack, player, lines));
        runIsolated("hordes", () -> stage3HordesTooltip(stack, lines));

        // Armor Set Bonuses (spacecatasb + dcsharp gun name expansion)
        runIsolated("spacecatasb", () -> stage4ArmorSetBonuses(stack, player, lines));

        // Item Scrapper, Hazardous, and Durability footer (always rendered on damageable items)
        runIsolated("item_scrapper", () -> stage5ItemScrapper(stack, player, lines));
        runIsolated("hazardous", () -> stage5Hazardous(stack, player, lines));
        runIsolatedAny(() -> stage5DurabilityFooter(stack, lines));

        // Strip markers, Shift/keybind prompts, private-use font glyphs, and duplicate blank lines
        return cleanupLines(lines);
    }

    // -------------------------------------------------------------------------
    // TaCZ (guns, attachments, ammo, boxes, storage)
    // -------------------------------------------------------------------------

    private static boolean isTaczGun(ItemStack stack) {
        if (!loaded("tacz")) {
            return false;
        }
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> iGun = Class.forName("com.tacz.guns.api.item.IGun", false, cl);
            return iGun.isInstance(stack.getItem());
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return false;
        }
    }

    private static boolean isTaczAmmoBox(ItemStack stack) {
        if (!loaded("tacz") || stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> iAmmoBox = Class.forName("com.tacz.guns.api.item.IAmmoBox", false, cl);
            return iAmmoBox.isInstance(stack.getItem());
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return false;
        }
    }

    private static void stage0TaczTooltips(ItemStack stack, Player player, List<List<TooltipText.Segment>> lines) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Item item = stack.getItem();
            Class<?> iGun = Class.forName("com.tacz.guns.api.item.IGun", false, cl);
            if (iGun.isInstance(item)) {
                stripFlatVanillaEnchantmentLines(stack, lines);
                insertBeforeAttributes(lines, buildTaczGunTooltip(stack, iGun, cl));
                return;
            }
            Class<?> iAtt = Class.forName("com.tacz.guns.api.item.IAttachment", false, cl);
            if (iAtt.isInstance(item)) {
                insertBeforeAttributes(lines, buildTaczAttachmentTooltip(stack, player, iAtt, cl));
                return;
            }
            Class<?> iAmmoBox = Class.forName("com.tacz.guns.api.item.IAmmoBox", false, cl);
            if (iAmmoBox.isInstance(item)) {
                stripAmmoBoxUsageLines(lines);
                insertBeforeAttributes(lines, buildTaczAmmoBoxTooltip(stack, iAmmoBox, cl));
                return;
            }
            Class<?> iAmmo = Class.forName("com.tacz.guns.api.item.IAmmo", false, cl);
            if (iAmmo.isInstance(item)) {
                insertBeforeAttributes(lines, buildTaczAmmoTooltip(stack, iAmmo, cl));
                return;
            }
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(item);
            if (itemId != null && "tacz".equals(itemId.getNamespace())
                && itemId.getPath().startsWith("ammo_storage")) {
                insertBeforeAttributes(lines, buildTaczAmmoStorageTooltip(stack, cl));
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void stripAmmoBoxUsageLines(List<List<TooltipText.Segment>> lines) {
        String depositKey = translateKey("tooltip.tacz.ammo_box.usage.deposit").strip().toLowerCase(Locale.ROOT);
        String removeKey = translateKey("tooltip.tacz.ammo_box.usage.remove").strip().toLowerCase(Locale.ROOT);
        for (int i = 1; i < lines.size(); i++) {
            String plain = stripLegacyCodes(linePlain(lines.get(i))).strip().toLowerCase(Locale.ROOT);
            if (plain.startsWith("- deposit ammo:") || plain.startsWith("- remove ammo:")
                || (!depositKey.isEmpty() && plain.equals(depositKey))
                || (!removeKey.isEmpty() && plain.equals(removeKey))) {
                lines.remove(i--);
            }
        }
    }

    private static void stripFlatVanillaEnchantmentLines(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        Set<String> vanillaPlain = new HashSet<>();
        for (Map.Entry<Enchantment, Integer> entry : EnchantmentHelper.getEnchantments(stack).entrySet()) {
            vanillaPlain.add(entry.getKey().getFullname(entry.getValue()).getString().strip().toLowerCase(Locale.ROOT));
        }
        if (vanillaPlain.isEmpty() && !stack.getEnchantmentTags().isEmpty()) {
            List<Component> raw = new ArrayList<>();
            ItemStack.appendEnchantmentNames(raw, stack.getEnchantmentTags());
            for (Component c : raw) {
                vanillaPlain.add(c.getString().strip().toLowerCase(Locale.ROOT));
            }
        }
        if (vanillaPlain.isEmpty()) {
            return;
        }
        for (int i = 1; i < lines.size(); i++) {
            String p = linePlain(lines.get(i)).strip().toLowerCase(Locale.ROOT);
            if (vanillaPlain.contains(p)) {
                lines.remove(i--);
            }
        }
    }

    private static List<List<TooltipText.Segment>> buildTaczGunTooltip(
        ItemStack stack, Class<?> iGun, ClassLoader cl
    ) throws Throwable {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        Item item = stack.getItem();
        ResourceLocation gunId = (ResourceLocation) iGun.getMethod("getGunId", ItemStack.class).invoke(item, stack);
        if (gunId == null) {
            return out;
        }
        Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI", false, cl);
        Optional<?> opt = (Optional<?>) api.getMethod("getCommonGunIndex", ResourceLocation.class).invoke(null, gunId);
        if (opt == null || opt.isEmpty()) {
            return out;
        }
        Object gunIndex = opt.get();
        Object gunData = gunIndex.getClass().getMethod("getGunData").invoke(gunIndex);
        Object bulletData = gunIndex.getClass().getMethod("getBulletData").invoke(gunIndex);
        Object pojo = gunIndex.getClass().getMethod("getPojo").invoke(gunIndex);

        int hideFlags = taczGunHideFlags(stack, cl);
        Class<?> partEnum = Class.forName("com.tacz.guns.item.GunTooltipPart", false, cl);
        Class<?> attUtils = Class.forName("com.tacz.guns.util.AttachmentDataUtils", false, cl);
        Class<?> gunDataClass = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData", false, cl);

        // 1. DESCRIPTION (0xAAAAAA)
        if (taczPartVisible(hideFlags, partEnum, "DESCRIPTION")) {
            String tooltipKey = (String) pojo.getClass().getMethod("getTooltip").invoke(pojo);
            if (tooltipKey != null && !tooltipKey.isBlank()) {
                String desc = translateKey(tooltipKey);
                if (!desc.equals(tooltipKey) && !desc.isBlank()) {
                    for (String row : desc.split("\n")) {
                        if (!row.isBlank()) {
                            out.add(legacySegments(row, GRAY));
                        }
                    }
                }
            }
        }

        // 2. AMMO_INFO: Ammo Name (GOLD / embedded § color) + Ammo Count (0x777777)
        if (taczPartVisible(hideFlags, partEnum, "AMMO_INFO")) {
            ResourceLocation ammoId = (ResourceLocation) gunData.getClass().getMethod("getAmmoId").invoke(gunData);
            if (ammoId != null) {
                String ammoName = resolveTaczAmmoDisplayName(ammoId, api);
                if (ammoName != null && !ammoName.isBlank()) {
                    out.add(legacySegments(ammoName, GOLD));
                }
            }
            boolean useInvAmmo = Boolean.TRUE.equals(
                iGun.getMethod("useInventoryAmmo", ItemStack.class).invoke(item, stack));
            if (useInvAmmo) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.gun.inventory_mode"), TACZ_MUTED)));
            } else {
                int maxAmmo = ((Number) attUtils
                    .getMethod("getAmmoCountWithAttachment", ItemStack.class, gunDataClass)
                    .invoke(null, stack, gunData)).intValue();
                int curAmmo = ((Number) iGun.getMethod("getCurrentAmmoCount", ItemStack.class).invoke(item, stack)).intValue();
                boolean inBarrel = Boolean.TRUE.equals(
                    iGun.getMethod("hasBulletInBarrel", ItemStack.class).invoke(item, stack));
                Object bolt = gunData.getClass().getMethod("getBolt").invoke(gunData);
                boolean openBolt = "OPEN_BOLT".equals(String.valueOf(bolt));
                int shownCur = curAmmo + (!openBolt && inBarrel ? 1 : 0);
                boolean useDummy = Boolean.TRUE.equals(
                    iGun.getMethod("useDummyAmmo", ItemStack.class).invoke(item, stack));
                if (useDummy) {
                    int dummy = ((Number) iGun.getMethod("getDummyAmmoAmount", ItemStack.class).invoke(item, stack)).intValue();
                    out.add(List.of(new TooltipText.Segment(shownCur + "/" + maxAmmo + " (" + dummy + ")", TACZ_MUTED)));
                } else {
                    out.add(List.of(new TooltipText.Segment(shownCur + "/" + maxAmmo, TACZ_MUTED)));
                }
            }
        }

        // 3. BASE_INFO: Level, Type, Damage (+ Explosion / tacz-tweaks modifier)
        if (taczPartVisible(hideFlags, partEnum, "BASE_INFO")) {
            int level = ((Number) iGun.getMethod("getLevel", ItemStack.class).invoke(item, stack)).intValue();
            int maxLevel = ((Number) iGun.getMethod("getMaxLevel").invoke(item)).intValue();
            int expCur = ((Number) iGun.getMethod("getExpCurrentLevel", ItemStack.class).invoke(item, stack)).intValue();
            int expNext = ((Number) iGun.getMethod("getExpToNextLevel", ItemStack.class).invoke(item, stack)).intValue();
            String levelPrefix = translateKey("tooltip.tacz.gun.level");
            if (level >= maxLevel || expNext <= 0) {
                out.add(List.of(
                    new TooltipText.Segment(levelPrefix, TACZ_MUTED),
                    new TooltipText.Segment(String.format(Locale.ROOT, "%d (MAX)", level), DARK_PURPLE)));
            } else {
                float pct = Math.min(100.0f, (expCur * 100.0f) / expNext);
                out.add(List.of(
                    new TooltipText.Segment(levelPrefix, TACZ_MUTED),
                    new TooltipText.Segment(String.format(Locale.ROOT, "%d (%.1f%%)", level, pct), YELLOW)));
            }

            String typeId = (String) gunIndex.getClass().getMethod("getType").invoke(gunIndex);
            if (typeId != null && !typeId.isBlank()) {
                String typeName = translateKey("tacz.type." + typeId + ".name");
                out.add(List.of(
                    new TooltipText.Segment(translateKey("tooltip.tacz.gun.type"), TACZ_MUTED),
                    new TooltipText.Segment(typeName, AQUA)));
            }

            double dmg = ((Number) attUtils
                .getMethod("getDamageWithAttachment", ItemStack.class, gunDataClass)
                .invoke(null, stack, gunData)).doubleValue();
            dmg = applyTaczTweaksDamageModifier(dmg, cl);
            int bulletAmount = ((Number) bulletData.getClass().getMethod("getBulletAmount").invoke(bulletData)).intValue();
            String dmgText = bulletAmount > 1
                ? TACZ_DMG.format(dmg / bulletAmount) + " x " + bulletAmount
                : TACZ_DMG.format(dmg);
            Object expData = bulletData.getClass().getMethod("getExplosionData").invoke(bulletData);
            boolean explode = Boolean.TRUE.equals(
                attUtils.getMethod("isExplodeEnabled", ItemStack.class, gunDataClass).invoke(null, stack, gunData));
            if (expData != null && (explode || Boolean.TRUE.equals(expData.getClass().getMethod("isExplode").invoke(expData)))) {
                float expDmg = ((Number) expData.getClass().getMethod("getDamage").invoke(expData)).floatValue();
                double baseMult = readTaczSyncDouble(cl, "DAMAGE_BASE_MULTIPLIER", 1.0);
                dmgText = dmgText + " + " + TACZ_DMG.format(expDmg * baseMult) + translateKey("tooltip.tacz.gun.explosion");
            }
            out.add(List.of(
                new TooltipText.Segment(translateKey("tooltip.tacz.gun.damage"), TACZ_MUTED),
                new TooltipText.Segment(dmgText, AQUA)));
        }

        // 4. EXTRA_DAMAGE_INFO: Armor Piercing, Headshot Multiplier, Movement Speed (Weight)
        if (taczPartVisible(hideFlags, partEnum, "EXTRA_DAMAGE_INFO")) {
            Object extraDamage = bulletData.getClass().getMethod("getExtraDamage").invoke(bulletData);
            double ap = 0.0;
            double hs = 1.0;
            if (extraDamage != null) {
                ap = Mth.clamp(((Number) attUtils
                    .getMethod("getArmorIgnoreWithAttachment", ItemStack.class, gunDataClass)
                    .invoke(null, stack, gunData)).doubleValue(), 0.0, 1.0);
                hs = ((Number) attUtils
                    .getMethod("getHeadshotMultiplier", ItemStack.class, gunDataClass)
                    .invoke(null, stack, gunData)).doubleValue();
            }
            String apLine = formatLang("tooltip.tacz.gun.armor_ignore", TACZ_PCT_2.format(ap));
            String hsLine = formatLang("tooltip.tacz.gun.head_shot_multiplier", TACZ_PCT_2.format(hs));
            out.add(List.of(new TooltipText.Segment(apLine, GOLD)));
            out.add(List.of(new TooltipText.Segment(hsLine, GOLD)));

            double weightMult = readTaczSyncDouble(cl, "WEIGHT_SPEED_MULTIPLIER", 0.0);
            double weight = ((Number) attUtils
                .getMethod("getWightWithAttachment", ItemStack.class, gunDataClass)
                .invoke(null, stack, gunData)).doubleValue();
            String moveLine = formatLang("tooltip.tacz.gun.movement_speed", TACZ_PCT_1.format(-weightMult * weight));
            out.add(List.of(new TooltipText.Segment(moveLine, RED)));
        }

        // 5. gundb: Jam Chance (when gundb is loaded & enabled for this gun)
        if (loaded("gundb")) {
            List<TooltipText.Segment> jamRow = buildGundbJamRow(stack, cl);
            if (!jamRow.isEmpty()) {
                out.add(jamRow);
            }
        }

        // 6. tacz_eo: Gun enchantments right below Movement speed / Jam Chance and above Fire Mode / Attachments
        List<List<TooltipText.Segment>> gunEnchs = buildEnchantmentLines(stack);
        if (!gunEnchs.isEmpty()) {
            out.add(BLANK_LINE);
            out.addAll(gunEnchs);
        }

        // Fire mode, RPM, and installed attachments (replaces the client-only "[Z] for Attachments" hint)
        Object fireMode = iGun.getMethod("getFireMode", ItemStack.class).invoke(item, stack);
        String fireModeStr = fireMode == null ? "" : formatFireMode(String.valueOf(fireMode));
        int rpm = 0;
        try {
            rpm = ((Number) iGun.getMethod("getRPM", ItemStack.class).invoke(item, stack)).intValue();
        } catch (Throwable ignored) {
            if (fireMode != null) {
                try {
                    rpm = ((Number) gunData.getClass()
                        .getMethod("getRoundsPerMinute", fireMode.getClass())
                        .invoke(gunData, fireMode)).intValue();
                } catch (Throwable ignored2) {
                }
            }
        }
        List<List<TooltipText.Segment>> installedAttachments = buildTaczInstalledAttachments(stack, iGun, api, cl);
        if (!gunEnchs.isEmpty() && (!fireModeStr.isEmpty() || rpm > 0 || !installedAttachments.isEmpty())) {
            out.add(BLANK_LINE);
        }
        if (!fireModeStr.isEmpty() || rpm > 0) {
            List<TooltipText.Segment> specRow = new ArrayList<>();
            if (!fireModeStr.isEmpty()) {
                specRow.add(new TooltipText.Segment(translateKey("gui.tacz.gun_refit.property_diagrams.fire_mode"), TACZ_MUTED));
                specRow.add(new TooltipText.Segment(fireModeStr, AQUA));
            }
            if (rpm > 0) {
                if (!specRow.isEmpty()) {
                    specRow.add(new TooltipText.Segment("  ", TACZ_MUTED));
                }
                specRow.add(new TooltipText.Segment(translateKey("gui.tacz.gun_refit.property_diagrams.rpm") + ": ", TACZ_MUTED));
                specRow.add(new TooltipText.Segment(Integer.toString(rpm), AQUA));
            }
            out.add(specRow);
        }

        if (!installedAttachments.isEmpty()) {
            out.addAll(installedAttachments);
        }

        // 8. PACK_INFO
        if (taczPartVisible(hideFlags, partEnum, "PACK_INFO")) {
            String packName = resolveTaczPackName(gunId.getNamespace());
            if (packName != null && !packName.isBlank()) {
                out.add(List.of(new TooltipText.Segment(packName, DARK_AQUA)));
            }
        }

        return out;
    }

    private static List<List<TooltipText.Segment>> buildTaczInstalledAttachments(
        ItemStack stack, Class<?> iGun, Class<?> api, ClassLoader cl
    ) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            Class<?> attTypeClass = Class.forName("com.tacz.guns.api.item.attachment.AttachmentType", false, cl);
            Object[] values = attTypeClass.getEnumConstants();
            if (values == null) {
                return out;
            }
            Method getAttachmentId = iGun.getMethod("getAttachmentId", ItemStack.class, attTypeClass);
            Item item = stack.getItem();
            for (Object typeObj : values) {
                String typeName = String.valueOf(typeObj);
                if ("NONE".equals(typeName)) {
                    continue;
                }
                ResourceLocation attId = (ResourceLocation) getAttachmentId.invoke(item, stack, typeObj);
                if (attId == null || "empty".equals(attId.getPath()) || "none".equals(attId.getPath())) {
                    continue;
                }
                String slotLabel = translateKey("tooltip.tacz.attachment." + typeName.toLowerCase(Locale.ROOT));
                String attName = resolveTaczAttachmentDisplayName(attId, api);
                if (attName != null && !attName.isBlank()) {
                    out.add(List.of(
                        new TooltipText.Segment(slotLabel + ": ", TACZ_MUTED),
                        new TooltipText.Segment(stripLegacyCodes(attName), WHITE)));
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static List<TooltipText.Segment> buildGundbJamRow(ItemStack stack, ClassLoader cl) {
        try {
            Class<?> lookup = Class.forName("mod.cdv.gdb.DataLookup", false, cl);
            Object mod = lookup.getMethod("getModifiers", ItemStack.class).invoke(null, stack);
            if (mod == null) {
                return List.of();
            }
            boolean canJam = Boolean.TRUE.equals(mod.getClass().getMethod("jam").invoke(mod));
            if (!canJam || stack.getMaxDamage() <= 0) {
                return List.of();
            }
            float ratio = (float) (stack.getMaxDamage() - stack.getDamageValue()) / (float) stack.getMaxDamage();
            float jamChance = ((Number) mod.getClass().getMethod("jamChance").invoke(mod)).floatValue();
            float jamThreshold = ((Number) mod.getClass().getMethod("jamThreshold").invoke(mod)).floatValue();
            Class<?> gunDur = Class.forName("mod.cdv.gdb.GunDurability", false, cl);
            float chance = ((Number) gunDur
                .getMethod("getJamPossibility", float.class, float.class, float.class)
                .invoke(null, ratio, jamChance, jamThreshold)).floatValue() * 100.0f;
            return List.of(
                new TooltipText.Segment("Jam Chance: ", TACZ_MUTED),
                new TooltipText.Segment(String.format(Locale.ROOT, "%.2f%%", chance), AQUA));
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return List.of();
        }
    }

    private static List<List<TooltipText.Segment>> buildTaczAttachmentTooltip(
        ItemStack stack, Player player, Class<?> iAtt, ClassLoader cl
    ) throws Throwable {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        Item item = stack.getItem();
        ResourceLocation attId = (ResourceLocation) iAtt.getMethod("getAttachmentId", ItemStack.class).invoke(item, stack);
        if (attId == null) {
            return out;
        }
        Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI", false, cl);
        Optional<?> opt = (Optional<?>) api.getMethod("getCommonAttachmentIndex", ResourceLocation.class).invoke(null, attId);
        if (opt == null || opt.isEmpty()) {
            return out;
        }
        Object idx = opt.get();
        Object data = idx.getClass().getMethod("getData").invoke(idx);
        Object pojo = idx.getClass().getMethod("getPojo").invoke(idx);
        Object type = idx.getClass().getMethod("getType").invoke(idx);

        // Built-in attachment marker (matches ClientAttachmentItemTooltip.addText)
        try {
            Class<?> oem = Class.forName("com.tacz.guns.util.VirtualOemAttachment", false, cl);
            if (Boolean.TRUE.equals(oem.getMethod("isBuiltinAttachment", ResourceLocation.class).invoke(null, attId))) {
                out.add(legacySegments(translateKey("tooltip.tacz.attachment.builtin"), BLUE));
            }
        } catch (Throwable ignored) {
        }

        // Attachment description tooltip key (from pojo)
        String tipKey = (String) pojo.getClass().getMethod("getTooltip").invoke(pojo);
        if (tipKey != null && !tipKey.isBlank()) {
            String tip = translateKey(tipKey);
            if (!tip.equals(tipKey) && !tip.isBlank()) {
                for (String row : tip.split("\n")) {
                    if (!row.isBlank()) {
                        out.add(legacySegments(row, GRAY));
                    }
                }
            }
        }

        // Recoil propulsion
        Object modMapObj = data.getClass().getMethod("getModifier").invoke(data);
        if (modMapObj instanceof Map<?, ?> modMap) {
            Object rpProp = modMap.get("recoil_push");
            if (rpProp != null) {
                Object rpVal = rpProp.getClass().getMethod("getValue").invoke(rpProp);
                if (rpVal != null && "com.tacz.guns.resource.pojo.data.gun.GunRecoilPushData".equals(rpVal.getClass().getName())) {
                    out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.recoil_push"), AQUA)));
                }
            }
        }

        // Flash hider / smoke hider
        if (Boolean.TRUE.equals(data.getClass().getMethod("hasFlashHider").invoke(data))) {
            float fh = ((Number) data.getClass().getMethod("getFlashHider").invoke(data)).floatValue();
            if (fh < 1.0f) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.flash_hider.decrease"), GREEN)));
            } else if (fh > 1.0f) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.flash_hider.increase"), RED)));
            }
        }
        if (Boolean.TRUE.equals(data.getClass().getMethod("hasSmokeHider").invoke(data))) {
            float sh = ((Number) data.getClass().getMethod("getSmokeHider").invoke(data)).floatValue();
            if (sh < 1.0f) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.smoke_hider.decrease"), GREEN)));
            } else if (sh > 1.0f) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.smoke_hider.increase"), RED)));
            }
        }

        // Custom laser color
        if (Boolean.TRUE.equals(iAtt.getMethod("hasCustomLaserColor", ItemStack.class).invoke(item, stack))) {
            int color = ((Number) iAtt.getMethod("getLaserColor", ItemStack.class).invoke(item, stack)).intValue() & 0xFFFFFF;
            String hex = String.format(Locale.ROOT, "#%06X", color);
            out.add(List.of(new TooltipText.Segment(formatLang("tooltip.tacz.attachment.laser.color", hex), color)));
        }

        // Extended mag level
        int magLvl = ((Number) data.getClass().getMethod("getExtendedMagLevel").invoke(data)).intValue();
        if ("EXTENDED_MAG".equals(String.valueOf(type))) {
            if (magLvl == 1) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.extended_mag_level_1"), GRAY)));
            } else if (magLvl == 2) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.extended_mag_level_2"), BLUE)));
            } else if (magLvl >= 3) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.extended_mag_level_3"), LIGHT_PURPLE)));
            }
        }

        // AttachmentData modifier components (mirrors dcsharp ClientAttachmentItemTooltipMixin server-safely;
        // WeightModifier is already in data.getModifier(), so weight is emitted once with no duplicate line)
        ItemStack refGun = loaded("dcsharp") ? findCompatibleReferenceGun(player, attId, cl) : null;
        if (modMapObj instanceof Map<?, ?> modMap) {
            if (refGun != null) {
                appendDcsharpAttachmentModifiers(out, refGun, attId, type, data, magLvl, modMap, api, cl);
            } else {
                appendPlainTaczAttachmentModifiers(out, modMap);
            }
        }

        // Shift-expanded compatible guns list (replaces "Press [Shift] to see the support guns")
        List<String> supportedGuns = collectSupportedTaczGunNames(attId, api, cl);
        if (!supportedGuns.isEmpty()) {
            out.add(BLANK_LINE);
            out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.attachment.yaw.support"), GRAY)));
            appendWrappedGunList(out, supportedGuns);
        }

        // Pack info
        String packName = resolveTaczPackName(attId.getNamespace());
        if (packName != null && !packName.isBlank()) {
            out.add(List.of(new TooltipText.Segment(packName, DARK_AQUA)));
        }
        return out;
    }

    private static void appendPlainTaczAttachmentModifiers(
        List<List<TooltipText.Segment>> out, Map<?, ?> modMap
    ) throws Throwable {
        for (Object prop : modMap.values()) {
            if (prop == null) {
                continue;
            }
            Object compsObj = prop.getClass().getMethod("getComponents").invoke(prop);
            if (compsObj instanceof List<?> comps) {
                for (Object c : comps) {
                    if (c instanceof Component comp && !comp.getString().isBlank()) {
                        out.addAll(translateAndSegment(comp, GOLD));
                    }
                }
            }
        }
    }

    private static ItemStack findCompatibleReferenceGun(Player player, ResourceLocation attId, ClassLoader cl) {
        if (player == null || attId == null) {
            return null;
        }
        try {
            Class<?> iGunClass = Class.forName("com.tacz.guns.api.item.IGun", false, cl);
            Class<?> matcherClass = Class.forName("com.tacz.guns.util.AllowAttachmentTagMatcher", false, cl);
            Method getGunId = iGunClass.getMethod("getGunId", ItemStack.class);
            Method match = matcherClass.getMethod("match", ResourceLocation.class, ResourceLocation.class);

            ItemStack main = player.getMainHandItem();
            if (isCompatibleGunStack(main, attId, iGunClass, getGunId, match)) {
                return main.copy();
            }
            ItemStack off = player.getOffhandItem();
            if (isCompatibleGunStack(off, attId, iGunClass, getGunId, match)) {
                return off.copy();
            }
            var inv = player.getInventory();
            if (inv != null) {
                for (int i = 0; i < inv.items.size(); i++) {
                    ItemStack candidate = inv.items.get(i);
                    if (isCompatibleGunStack(candidate, attId, iGunClass, getGunId, match)) {
                        return candidate.copy();
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    private static boolean isCompatibleGunStack(
        ItemStack stack, ResourceLocation attId, Class<?> iGunClass, Method getGunId, Method match
    ) throws Throwable {
        if (stack == null || stack.isEmpty() || !iGunClass.isInstance(stack.getItem())) {
            return false;
        }
        ResourceLocation gunId = (ResourceLocation) getGunId.invoke(stack.getItem(), stack);
        return gunId != null && Boolean.TRUE.equals(match.invoke(null, gunId, attId));
    }

    private static void appendDcsharpAttachmentModifiers(
        List<List<TooltipText.Segment>> out,
        ItemStack gunCopy,
        ResourceLocation attId,
        Object attType,
        Object attData,
        int magLvl,
        Map<?, ?> modMap,
        Class<?> api,
        ClassLoader cl
    ) {
        try {
            Class<?> iGunClass = Class.forName("com.tacz.guns.api.item.IGun", false, cl);
            Object gunItem = gunCopy.getItem();
            ResourceLocation gunId = (ResourceLocation) iGunClass.getMethod("getGunId", ItemStack.class)
                .invoke(gunItem, gunCopy);
            if (gunId == null) {
                appendPlainTaczAttachmentModifiers(out, modMap);
                return;
            }
            Optional<?> gunOpt = (Optional<?>) api.getMethod("getCommonGunIndex", ResourceLocation.class)
                .invoke(null, gunId);
            if (gunOpt == null || gunOpt.isEmpty()) {
                appendPlainTaczAttachmentModifiers(out, modMap);
                return;
            }
            Object gunIndex = gunOpt.get();
            Object gunData = gunIndex.getClass().getMethod("getGunData").invoke(gunIndex);

            // Extended mag ammo capacity & xmag reload delta (matches dcsharp lambda$dcsharp$wrapForEach$0)
            if ("EXTENDED_MAG".equals(String.valueOf(attType)) && magLvl > 0) {
                appendDcsharpExtendedMagDeltas(out, gunData, magLvl);
            }

            // Build clean attachment stack for AttachmentCacheProperty.eval
            Class<?> builderClass = Class.forName("com.tacz.guns.api.item.builder.AttachmentItemBuilder", false, cl);
            Object builder = builderClass.getMethod("create").invoke(null);
            builderClass.getMethod("setId", ResourceLocation.class).invoke(builder, attId);
            ItemStack cleanAtt = (ItemStack) builderClass.getMethod("build").invoke(builder);

            // Unload existing attachment in this slot so beforeCache reflects the gun without this slot
            Class<?> attTypeClass = Class.forName("com.tacz.guns.api.item.attachment.AttachmentType", false, cl);
            ItemStack existing = (ItemStack) iGunClass.getMethod("getAttachment", ItemStack.class, attTypeClass)
                .invoke(gunItem, gunCopy, attType);
            if (existing != null && !existing.isEmpty()) {
                iGunClass.getMethod("unloadAttachment", ItemStack.class, attTypeClass)
                    .invoke(gunItem, gunCopy, attType);
            }

            Class<?> cacheClass = Class.forName("com.tacz.guns.resource.modifier.AttachmentCacheProperty", false, cl);
            Class<?> gunDataClass = Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData", false, cl);
            Method evalMethod = cacheClass.getMethod("eval", ItemStack.class, gunDataClass);

            Object beforeCache = cacheClass.getConstructor().newInstance();
            evalMethod.invoke(beforeCache, gunCopy, gunData);
            Map<String, Double> beforeDeltas = new HashMap<>();
            Map<String, Double> beforeTotals = new HashMap<>();
            extractServerSafeDiagramMetrics(gunCopy, iGunClass, gunData, beforeCache, beforeDeltas, beforeTotals, cl);

            iGunClass.getMethod("installAttachment", ItemStack.class, ItemStack.class)
                .invoke(gunItem, gunCopy, cleanAtt);
            Object afterCache = cacheClass.getConstructor().newInstance();
            evalMethod.invoke(afterCache, gunCopy, gunData);
            Map<String, Double> afterDeltas = new HashMap<>();
            Map<String, Double> afterTotals = new HashMap<>();
            extractServerSafeDiagramMetrics(gunCopy, iGunClass, gunData, afterCache, afterDeltas, afterTotals, cl);

            Map<String, String> formattedDeltas = new HashMap<>();
            for (Map.Entry<String, Double> entry : afterDeltas.entrySet()) {
                String key = entry.getKey();
                if (!beforeDeltas.containsKey(key)) {
                    continue;
                }
                double afterDelta = entry.getValue();
                if (afterDelta == 0.0) {
                    formattedDeltas.put(key, "");
                    continue;
                }
                double diff = afterDelta - beforeDeltas.get(key);
                if (diff == 0.0) {
                    formattedDeltas.put(key, "");
                    continue;
                }
                double denom = afterTotals.getOrDefault(key, 0.0);
                formattedDeltas.put(key, formatDcsharpAttachmentDelta(key, diff, denom));
            }

            // Format each JsonProperty component identically to dcsharp lambda$dcsharp$wrapForEach$7
            for (Object prop : modMap.values()) {
                if (prop == null) {
                    continue;
                }
                Object compsObj = prop.getClass().getMethod("getComponents").invoke(prop);
                if (!(compsObj instanceof List<?> comps)) {
                    continue;
                }
                for (Object c : comps) {
                    if (!(c instanceof Component comp)) {
                        continue;
                    }
                    String transKey = comp.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                        ? tc.getKey() : null;
                    if (transKey == null) {
                        if (!comp.getString().isBlank()) {
                            out.addAll(translateAndSegment(comp, GOLD));
                        }
                        continue;
                    }
                    String[] parts = transKey.split("\\.");
                    if (parts.length < 4) {
                        out.addAll(translateAndSegment(comp, GOLD));
                        continue;
                    }
                    String statKey = "inaccuracy".equals(parts[3]) ? "hipfire_inaccuracy" : parts[3];
                    String rawText = translateKey(transKey);
                    if (rawText.equals(transKey)) {
                        rawText = comp.getString();
                    }
                    String label = "hipfire_inaccuracy".equals(statKey)
                        ? translateKey("gui.tacz.gun_refit.property_diagrams.hipfire_inaccuracy")
                        : rawText.replace("+", "").replace("-", "").strip();
                    String[] tokens = rawText.strip().split("\\s+");
                    String valStr = tokens.length > 0 ? tokens[0] : "";
                    if (formattedDeltas.containsKey(statKey)) {
                        valStr = formattedDeltas.get(statKey);
                    }
                    if (valStr.isEmpty()) {
                        continue;
                    }
                    TextColor tcColor = comp.getStyle().getColor();
                    int rgb = tcColor == null ? WHITE : (tcColor.getValue() & 0xFFFFFF);
                    out.add(List.of(new TooltipText.Segment(label + " " + valStr, rgb)));
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
            try {
                appendPlainTaczAttachmentModifiers(out, modMap);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void appendDcsharpExtendedMagDeltas(
        List<List<TooltipText.Segment>> out, Object gunData, int magLvl
    ) {
        try {
            int[] extAmounts = (int[]) gunData.getClass().getMethod("getExtendedMagAmmoAmount").invoke(gunData);
            if (extAmounts == null || magLvl <= 0 || magLvl > extAmounts.length) {
                return;
            }
            int extAmmo = extAmounts[magLvl - 1];
            if (extAmmo <= 0) {
                return;
            }
            int baseAmmo = ((Number) gunData.getClass().getMethod("getAmmoAmount").invoke(gunData)).intValue();
            double delta = extAmmo - baseAmmo;
            String sign = delta > 0.0 ? "+" : "";
            int pct = baseAmmo == 0 ? 0 : (int) Math.ceil((delta / baseAmmo) * 100.0);
            String ammoLine = "Ammo " + sign + ((int) delta) + " (" + sign + pct + "%)";
            out.add(List.of(new TooltipText.Segment(ammoLine, delta > 0.0 ? GREEN : RED)));

            Object scriptObj = gunData.getClass().getMethod("getScript").invoke(gunData);
            if (scriptObj != null && "tacz:xmag_reload_logic".equals(scriptObj.toString())) {
                Object reloadData = gunData.getClass().getMethod("getReloadData").invoke(gunData);
                Object cooldown = reloadData.getClass().getMethod("getCooldown").invoke(reloadData);
                double baseReload = ((Number) cooldown.getClass().getMethod("getTacticalTime").invoke(cooldown)).doubleValue();
                Object paramsObj = gunData.getClass().getMethod("getScriptParam").invoke(gunData);
                if (paramsObj instanceof Map<?, ?> params) {
                    Object extReloadObj = params.get("reload_xmag_" + magLvl + "_cooldown");
                    if (extReloadObj instanceof Number extReloadNum && baseReload > 0.0) {
                        double rDelta = extReloadNum.doubleValue() - baseReload;
                        String rSign = rDelta > 0.0 ? "+" : "";
                        double rRounded = Math.round(rDelta * 100.0) / 100.0;
                        double rPct = Math.ceil((rDelta / baseReload) * 100.0);
                        String rLine = "Reload " + rSign + rRounded + "s (" + rSign + rPct + "%)";
                        out.add(List.of(new TooltipText.Segment(rLine, rDelta > 0.0 ? RED : GREEN)));
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    /**
     * Computes server-safe attachment diagram metrics mirroring TaCZ's client-only {@code getPropertyDiagramsData}
     * implementations via {@code AttachmentCacheProperty.getCache(String)} (never calling {@code @OnlyIn(Dist.CLIENT)}).
     */
    private static void extractServerSafeDiagramMetrics(
        ItemStack gunStack,
        Class<?> iGunClass,
        Object gunData,
        Object cache,
        Map<String, Double> outDeltas,
        Map<String, Double> outTotals,
        ClassLoader cl
    ) throws Throwable {
        Method getCache = cache.getClass().getMethod("getCache", String.class);
        Object fireMode = iGunClass.getMethod("getFireMode", ItemStack.class).invoke(gunStack.getItem(), gunStack);
        Object fireModeAdjust = fireMode != null
            ? gunData.getClass().getMethod("getFireModeAdjustData", fireMode.getClass()).invoke(gunData, fireMode)
            : null;
        Object bulletData = gunData.getClass().getMethod("getBulletData").invoke(gunData);
        Object extraDamage = bulletData != null ? bulletData.getClass().getMethod("getExtraDamage").invoke(bulletData) : null;

        // 1. ads (%.2f)
        Object adsObj = getCache.invoke(cache, "ads");
        if (adsObj instanceof Number n) {
            double base = ((Number) gunData.getClass().getMethod("getAimTime").invoke(gunData)).doubleValue();
            double cur = n.doubleValue();
            recordDiagramMetric(outDeltas, outTotals, "ads", cur, cur - base, 2);
        }

        // 2. weight (%.2f)
        Object weightObj = getCache.invoke(cache, "weight_modifier");
        if (weightObj instanceof Number n) {
            double base = ((Number) gunData.getClass().getMethod("getWeight").invoke(gunData)).doubleValue();
            double cur = n.doubleValue();
            recordDiagramMetric(outDeltas, outTotals, "weight", cur, cur - base, 2);
        }

        // 3. effective_range (%.1f, clamped at 1024)
        Object rangeObj = getCache.invoke(cache, "effective_range");
        if (rangeObj instanceof Number n) {
            double base = 0.0;
            if (extraDamage != null) {
                Object dmgAdj = extraDamage.getClass().getMethod("getDamageAdjust").invoke(extraDamage);
                if (dmgAdj instanceof List<?> list && !list.isEmpty()) {
                    base = ((Number) list.get(0).getClass().getMethod("getDistance").invoke(list.get(0))).doubleValue();
                }
            }
            base = Math.min(base, 1024.0);
            double cur = Math.min(n.doubleValue(), 1024.0);
            recordDiagramMetric(outDeltas, outTotals, "effective_range", cur, cur - base, 1);
        }

        // 4. rpm (%d)
        Object rpmObj = getCache.invoke(cache, "rpm");
        if (rpmObj instanceof Number n && fireMode != null) {
            int baseRpm;
            int curRpm;
            if ("BURST".equals(String.valueOf(fireMode))) {
                Object burstData = gunData.getClass().getMethod("getBurstData").invoke(gunData);
                int bpm = burstData != null
                    ? Math.max(1, ((Number) burstData.getClass().getMethod("getBpm").invoke(burstData)).intValue())
                    : n.intValue();
                baseRpm = bpm;
                curRpm = bpm;
            } else {
                baseRpm = ((Number) gunData.getClass()
                    .getMethod("getRoundsPerMinute", fireMode.getClass()).invoke(gunData, fireMode)).intValue();
                curRpm = n.intValue();
            }
            recordDiagramMetric(outDeltas, outTotals, "rpm", curRpm, curRpm - baseRpm, 0);
        }

        // 5. inaccuracy: hipfire_inaccuracy, sneak_inaccuracy, lie_inaccuracy (%.2f) & aim_inaccuracy (%.1f%%)
        Object inaccObj = getCache.invoke(cache, "inaccuracy");
        if (inaccObj instanceof Map<?, ?> inaccMap) {
            Class<?> inaccTypeClass = Class.forName("com.tacz.guns.resource.pojo.data.gun.InaccuracyType", false, cl);
            Method getGunInacc = gunData.getClass().getMethod("getInaccuracy", inaccTypeClass);
            float otherAdj = fireModeAdjust != null
                ? ((Number) fireModeAdjust.getClass().getMethod("getOtherInaccuracy").invoke(fireModeAdjust)).floatValue()
                : 0.0f;
            float aimAdj = fireModeAdjust != null
                ? ((Number) fireModeAdjust.getClass().getMethod("getAimInaccuracy").invoke(fireModeAdjust)).floatValue()
                : 0.0f;

            String[][] normalTypes = {
                {"STAND", "hipfire_inaccuracy"},
                {"SNEAK", "sneak_inaccuracy"},
                {"LIE", "lie_inaccuracy"}
            };
            for (String[] pair : normalTypes) {
                Object enumVal = resolveEnumConstant(inaccTypeClass, pair[0]);
                if (enumVal != null && inaccMap.get(enumVal) instanceof Number curNum) {
                    double base = ((Number) getGunInacc.invoke(gunData, enumVal)).floatValue() + otherAdj;
                    double cur = curNum.doubleValue();
                    recordDiagramMetric(outDeltas, outTotals, pair[1], cur, cur - base, 2);
                }
            }
            Object aimEnum = resolveEnumConstant(inaccTypeClass, "AIM");
            if (aimEnum != null && inaccMap.get(aimEnum) instanceof Number curAimNum) {
                float rawBase = ((Number) getGunInacc.invoke(gunData, aimEnum)).floatValue() + aimAdj;
                double baseAcc = Mth.clamp(1.0f - rawBase, 0.0f, 1.0f) * 100.0;
                double curAcc = Mth.clamp(1.0f - curAimNum.floatValue(), 0.0f, 1.0f) * 100.0;
                recordDiagramMetric(outDeltas, outTotals, "aim_inaccuracy", curAcc, curAcc - baseAcc, 1);
            }
        }

        // 6. damage (%.2f)
        Object dmgObj = getCache.invoke(cache, "damage");
        if (dmgObj instanceof List<?> dmgList && !dmgList.isEmpty() && bulletData != null) {
            float dmgAdj = fireModeAdjust != null
                ? ((Number) fireModeAdjust.getClass().getMethod("getDamageAmount").invoke(fireModeAdjust)).floatValue()
                : 0.0f;
            float rawBase = dmgAdj;
            if (extraDamage != null) {
                Object adjListObj = extraDamage.getClass().getMethod("getDamageAdjust").invoke(extraDamage);
                if (adjListObj instanceof List<?> adjList && !adjList.isEmpty()) {
                    rawBase += ((Number) adjList.get(0).getClass().getMethod("getDamage").invoke(adjList.get(0))).floatValue();
                } else {
                    rawBase += ((Number) bulletData.getClass().getMethod("getDamageAmount").invoke(bulletData)).floatValue();
                }
            } else {
                rawBase += ((Number) bulletData.getClass().getMethod("getDamageAmount").invoke(bulletData)).floatValue();
            }
            double base = rawBase * readTaczSyncDouble(cl, "DAMAGE_BASE_MULTIPLIER", 1.0);
            double cur = ((Number) dmgList.get(0).getClass().getMethod("getDamage").invoke(dmgList.get(0))).doubleValue();
            recordDiagramMetric(outDeltas, outTotals, "damage", cur, cur - base, 2);
        }

        // 7. armor_ignore (%.1f%%)
        Object apObj = getCache.invoke(cache, "armor_ignore");
        if (apObj instanceof Number n) {
            float baseAp = extraDamage != null
                ? ((Number) extraDamage.getClass().getMethod("getArmorIgnore").invoke(extraDamage)).floatValue()
                : 0.0f;
            if (fireModeAdjust != null) {
                baseAp += ((Number) fireModeAdjust.getClass().getMethod("getArmorIgnore").invoke(fireModeAdjust)).floatValue();
            }
            double base = baseAp * readTaczSyncDouble(cl, "ARMOR_IGNORE_BASE_MULTIPLIER", 1.0) * 100.0;
            double cur = n.doubleValue() * 100.0;
            recordDiagramMetric(outDeltas, outTotals, "armor_ignore", cur, cur - base, 1);
        }

        // 8. head_shot (%.2f)
        Object hsObj = getCache.invoke(cache, "head_shot");
        if (hsObj instanceof Number n) {
            float baseHs = extraDamage != null
                ? ((Number) extraDamage.getClass().getMethod("getHeadShotMultiplier").invoke(extraDamage)).floatValue()
                : 0.0f;
            if (fireModeAdjust != null) {
                baseHs += ((Number) fireModeAdjust.getClass().getMethod("getHeadShotMultiplier").invoke(fireModeAdjust)).floatValue();
            }
            double base = baseHs * readTaczSyncDouble(cl, "HEAD_SHOT_BASE_MULTIPLIER", 1.0);
            double cur = n.doubleValue();
            recordDiagramMetric(outDeltas, outTotals, "head_shot", cur, cur - base, 2);
        }

        // 9. ammo_speed (%d)
        Object spdObj = getCache.invoke(cache, "ammo_speed");
        if (spdObj instanceof Number n && bulletData != null) {
            double base = ((Number) bulletData.getClass().getMethod("getSpeed").invoke(bulletData)).doubleValue();
            if (fireModeAdjust != null) {
                base += ((Number) fireModeAdjust.getClass().getMethod("getSpeed").invoke(fireModeAdjust)).doubleValue();
            }
            double cur = n.doubleValue();
            recordDiagramMetric(outDeltas, outTotals, "ammo_speed", Math.round(cur), Math.round(cur - base), 0);
        }

        // 10. knockback (%.2f)
        Object kbObj = getCache.invoke(cache, "knockback");
        if (kbObj instanceof Number n && bulletData != null) {
            double base = ((Number) bulletData.getClass().getMethod("getKnockback").invoke(bulletData)).doubleValue();
            if (fireModeAdjust != null) {
                base += ((Number) fireModeAdjust.getClass().getMethod("getKnockback").invoke(fireModeAdjust)).doubleValue();
            }
            double cur = n.doubleValue();
            recordDiagramMetric(outDeltas, outTotals, "knockback", cur, cur - base, 2);
        }

        // 11. pierce (%d)
        Object pierceObj = getCache.invoke(cache, "pierce");
        if (pierceObj instanceof Number n && bulletData != null) {
            int base = ((Number) bulletData.getClass().getMethod("getPierce").invoke(bulletData)).intValue();
            int cur = n.intValue();
            recordDiagramMetric(outDeltas, outTotals, "pierce", cur, cur - base, 0);
        }

        // 12. recoil: pitch & yaw (%.2f)
        Object recoilObj = getCache.invoke(cache, "recoil");
        Object gunRecoil = gunData.getClass().getMethod("getRecoil").invoke(gunData);
        if (recoilObj != null && gunRecoil != null) {
            Object left = recoilObj.getClass().getMethod("left").invoke(recoilObj);
            Object right = recoilObj.getClass().getMethod("right").invoke(recoilObj);
            if (left != null) {
                Object defLeft = left.getClass().getMethod("getDefaultValue").invoke(left);
                if (defLeft instanceof Number defNum) {
                    double basePitch = defNum.doubleValue();
                    float maxPitch = maxRecoilKeyFrame(gunRecoil.getClass().getMethod("getPitch").invoke(gunRecoil));
                    double curPitch = ((Number) left.getClass().getMethod("eval", double.class)
                        .invoke(left, (double) maxPitch)).doubleValue();
                    recordDiagramMetric(outDeltas, outTotals, "pitch", curPitch, curPitch - basePitch, 2);
                }
            }
            if (right != null) {
                Object defRight = right.getClass().getMethod("getDefaultValue").invoke(right);
                if (defRight instanceof Number defNum) {
                    double baseYaw = defNum.doubleValue();
                    float maxYaw = maxRecoilKeyFrame(gunRecoil.getClass().getMethod("getYaw").invoke(gunRecoil));
                    double curYaw = ((Number) right.getClass().getMethod("eval", double.class)
                        .invoke(right, (double) maxYaw)).doubleValue();
                    recordDiagramMetric(outDeltas, outTotals, "yaw", curYaw, curYaw - baseYaw, 2);
                }
            }
        }
    }

    private static float maxRecoilKeyFrame(Object framesObj) throws Throwable {
        if (!(framesObj instanceof Object[] frames) || frames.length == 0) {
            return 0.0f;
        }
        float[] values = (float[]) frames[0].getClass().getMethod("getValue").invoke(frames[0]);
        if (values == null || values.length < 2) {
            return 0.0f;
        }
        return Math.max(Math.abs(values[0]), Math.abs(values[1]));
    }

    private static Object resolveEnumConstant(Class<?> enumClass, String name) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants == null) {
            return null;
        }
        for (Object c : constants) {
            if (name.equals(String.valueOf(c))) {
                return c;
            }
        }
        return null;
    }

    private static void recordDiagramMetric(
        Map<String, Double> outDeltas, Map<String, Double> outTotals, String key, double total, double delta, int decimals
    ) {
        outTotals.put(key, roundToDecimals(total, decimals));
        outDeltas.put(key, roundToDecimals(delta, decimals));
    }

    private static double roundToDecimals(double value, int decimals) {
        if (decimals <= 0) {
            return Math.rint(value);
        }
        double scale = Math.pow(10.0, decimals);
        return Math.round(value * scale) / scale;
    }

    /** Formats a TaCZ attachment stat delta & percentage identically to {@code dcsharp}'s ClientAttachmentItemTooltipMixin. */
    static String formatDcsharpAttachmentDelta(String statKey, double diff, double denom) {
        StringBuilder sb = new StringBuilder();
        if (diff > 0.0) {
            sb.append('+');
        }
        double rounded = Math.round(diff * 100.0) / 100.0;
        if (rounded == Math.floor(rounded)) {
            sb.append((int) rounded);
        } else {
            sb.append(rounded);
        }
        switch (statKey) {
            case "weight" -> sb.append("kg");
            case "ads" -> sb.append('s');
            case "aim_inaccuracy", "armor_ignore" -> sb.append('%');
            case "rpm" -> sb.append("rpm");
            case "effective_range" -> sb.append('m');
            default -> {
            }
        }
        if (statKey.contains("ammo_speed")) {
            sb.append("m/s");
        }
        if (statKey.contains("time")) {
            sb.append('s');
        }
        String pctStr;
        if (denom == 0.0) {
            pctStr = "0";
        } else {
            double pct = Math.ceil((diff / denom) * 100.0);
            String pctNum = pct == Math.floor(pct) ? Integer.toString((int) pct) : Double.toString(pct);
            pctStr = (diff > 0.0 ? "+" : "") + pctNum;
        }
        sb.append(" (").append(pctStr).append("%)");
        return sb.toString();
    }

    private static List<String> collectSupportedTaczGunNames(ResourceLocation attId, Class<?> api, ClassLoader cl) {
        List<String> names = new ArrayList<>();
        try {
            Class<?> attBuilderClass = Class.forName("com.tacz.guns.api.item.builder.AttachmentItemBuilder", false, cl);
            Object attBuilder = attBuilderClass.getMethod("create").invoke(null);
            attBuilderClass.getMethod("setId", ResourceLocation.class).invoke(attBuilder, attId);
            ItemStack attStack = (ItemStack) attBuilderClass.getMethod("build").invoke(attBuilder);

            Class<?> gunBuilderClass = Class.forName("com.tacz.guns.api.item.builder.GunItemBuilder", false, cl);
            Method createGunBuilder = gunBuilderClass.getMethod("create");
            Method setGunId = gunBuilderClass.getMethod("setId", ResourceLocation.class);
            Method buildGun = gunBuilderClass.getMethod("build");

            Class<?> iGunClass = Class.forName("com.tacz.guns.api.item.IGun", false, cl);
            Method allowAttachment = iGunClass.getMethod("allowAttachment", ItemStack.class, ItemStack.class);

            Object allGunsObj = api.getMethod("getAllCommonGunIndex").invoke(null);
            if (!(allGunsObj instanceof Set<?> allGuns)) {
                return names;
            }
            Set<String> seen = new HashSet<>();
            for (Object rawEntry : allGuns) {
                if (!(rawEntry instanceof Map.Entry<?, ?> entry) || !(entry.getKey() instanceof ResourceLocation gunId)) {
                    continue;
                }
                Object gb = createGunBuilder.invoke(null);
                setGunId.invoke(gb, gunId);
                ItemStack gunStack = (ItemStack) buildGun.invoke(gb);
                if (gunStack == null || gunStack.isEmpty() || !iGunClass.isInstance(gunStack.getItem())) {
                    continue;
                }
                if (Boolean.TRUE.equals(allowAttachment.invoke(gunStack.getItem(), gunStack, attStack))) {
                    String gunName = resolveTaczGunDisplayName(gunId, cl);
                    if (gunName != null && !gunName.isBlank() && seen.add(gunName.toLowerCase(Locale.ROOT))) {
                        names.add(gunName);
                    }
                }
            }
            names.sort(String.CASE_INSENSITIVE_ORDER);
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return names;
    }

    private static void appendWrappedGunList(List<List<TooltipText.Segment>> out, List<String> guns) {
        final int maxCharsPerLine = 56;
        final int maxLines = 6;
        StringBuilder current = new StringBuilder(" ");
        int emittedLines = 0;
        for (int i = 0; i < guns.size(); i++) {
            String gun = guns.get(i);
            String piece = current.length() > 1 ? ", " + gun : gun;
            if (current.length() > 1 && current.length() + piece.length() > maxCharsPerLine) {
                out.add(List.of(new TooltipText.Segment(current.toString(), WHITE)));
                emittedLines++;
                if (emittedLines >= maxLines - 1 && i < guns.size() - 1) {
                    int remaining = guns.size() - i;
                    out.add(List.of(new TooltipText.Segment(" " + gun + " (+" + (remaining - 1) + " more)", WHITE)));
                    return;
                }
                current = new StringBuilder(" ").append(gun);
            } else {
                current.append(piece);
            }
        }
        if (current.length() > 1) {
            out.add(List.of(new TooltipText.Segment(current.toString(), WHITE)));
        }
    }

    private static List<List<TooltipText.Segment>> buildTaczAmmoBoxTooltip(
        ItemStack stack, Class<?> iAmmoBox, ClassLoader cl
    ) throws Throwable {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        Item item = stack.getItem();
        boolean allCreative = Boolean.TRUE.equals(
            iAmmoBox.getMethod("isAllTypeCreative", ItemStack.class).invoke(item, stack));
        if (allCreative) {
            out.add(List.of(new TooltipText.Segment(translateKey("tooltip.tacz.ammo_box.usage.all_type_creative"), GOLD)));
            return out;
        }
        ResourceLocation ammoId = (ResourceLocation) iAmmoBox.getMethod("getAmmoId", ItemStack.class).invoke(item, stack);
        int count = ((Number) iAmmoBox.getMethod("getAmmoCount", ItemStack.class).invoke(item, stack)).intValue();
        boolean creative = Boolean.TRUE.equals(
            iAmmoBox.getMethod("isCreative", ItemStack.class).invoke(item, stack));
        if (ammoId != null && !"empty".equals(ammoId.getPath())) {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI", false, cl);
            String ammoName = resolveTaczAmmoDisplayName(ammoId, api);
            if (ammoName != null && !ammoName.isBlank()) {
                out.add(legacySegments(ammoName, GOLD));
            }
            if (creative) {
                out.add(List.of(new TooltipText.Segment(formatLang("tooltip.tacz.ammo_box.count", "\u221e"), GRAY)));
            } else {
                out.add(List.of(new TooltipText.Segment(formatLang("tooltip.tacz.ammo_box.count", count), GRAY)));
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> buildTaczAmmoTooltip(
        ItemStack stack, Class<?> iAmmo, ClassLoader cl
    ) throws Throwable {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        ResourceLocation ammoId = (ResourceLocation) iAmmo.getMethod("getAmmoId", ItemStack.class).invoke(stack.getItem(), stack);
        if (ammoId != null) {
            String packName = resolveTaczPackName(ammoId.getNamespace());
            if (packName != null && !packName.isBlank()) {
                out.add(List.of(new TooltipText.Segment(packName, DARK_AQUA)));
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> buildTaczAmmoStorageTooltip(ItemStack stack, ClassLoader cl) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            Optional<?> opt = stack.getTooltipImage();
            if (opt.isPresent()) {
                Object tt = opt.get();
                if ("com.tacz.guns.inventory.tooltip.AmmoStorageTooltip".equals(tt.getClass().getName())) {
                    Object entriesObj = tt.getClass().getMethod("getEntries").invoke(tt);
                    if (entriesObj instanceof List<?> entries) {
                        for (Object entry : entries) {
                            if (entry == null) {
                                continue;
                            }
                            Object nameComp = entry.getClass().getMethod("getAmmoName").invoke(entry);
                            long count = ((Number) entry.getClass().getMethod("count").invoke(entry)).longValue();
                            String label = nameComp instanceof Component c ? c.getString() : "";
                            if (!label.isBlank()) {
                                out.add(List.of(
                                    new TooltipText.Segment(stripLegacyCodes(label) + " ", GOLD),
                                    new TooltipText.Segment(formatLang("tooltip.tacz.ammo_box.count", count), GRAY)));
                            }
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static String resolveTaczAmmoDisplayName(ResourceLocation ammoId, Class<?> api) {
        try {
            Optional<?> opt = (Optional<?>) api.getMethod("getCommonAmmoIndex", ResourceLocation.class).invoke(null, ammoId);
            if (opt != null && opt.isPresent()) {
                Object pojo = opt.get().getClass().getMethod("getPojo").invoke(opt.get());
                String key = (String) pojo.getClass().getMethod("getName").invoke(pojo);
                if (key != null && !key.isBlank()) {
                    return translateKey(key);
                }
            }
        } catch (Throwable ignored) {
        }
        return titleCase(ammoId.getPath());
    }

    private static String resolveTaczAttachmentDisplayName(ResourceLocation attId, Class<?> api) {
        try {
            Optional<?> opt = (Optional<?>) api.getMethod("getCommonAttachmentIndex", ResourceLocation.class).invoke(null, attId);
            if (opt != null && opt.isPresent()) {
                Object pojo = opt.get().getClass().getMethod("getPojo").invoke(opt.get());
                String key = (String) pojo.getClass().getMethod("getName").invoke(pojo);
                if (key != null && !key.isBlank()) {
                    return translateKey(key);
                }
            }
        } catch (Throwable ignored) {
        }
        return titleCase(attId.getPath());
    }

    private static String resolveTaczGunDisplayName(ResourceLocation gunId, ClassLoader cl) {
        try {
            Class<?> api = Class.forName("com.tacz.guns.api.TimelessAPI", false, cl);
            Optional<?> opt = (Optional<?>) api.getMethod("getCommonGunIndex", ResourceLocation.class).invoke(null, gunId);
            if (opt != null && opt.isPresent()) {
                Object pojo = opt.get().getClass().getMethod("getPojo").invoke(opt.get());
                String key = (String) pojo.getClass().getMethod("getName").invoke(pojo);
                if (key != null && !key.isBlank()) {
                    return stripLegacyCodes(translateKey(key));
                }
            }
        } catch (Throwable ignored) {
        }
        String fallbackKey = gunId.getNamespace() + ".gun." + gunId.getPath() + ".name";
        String translated = translateKey(fallbackKey);
        return translated.equals(fallbackKey) ? titleCase(gunId.getPath()) : stripLegacyCodes(translated);
    }

    private static int taczGunHideFlags(ItemStack stack, ClassLoader cl) {
        try {
            Class<?> partEnum = Class.forName("com.tacz.guns.item.GunTooltipPart", false, cl);
            return ((Number) partEnum.getMethod("getHideFlags", ItemStack.class).invoke(null, stack)).intValue();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean taczPartVisible(int hideFlags, Class<?> partEnum, String name) {
        try {
            Object constant = Enum.valueOf((Class<? extends Enum>) partEnum, name);
            int mask = ((Number) partEnum.getMethod("getMask").invoke(constant)).intValue();
            return (hideFlags & mask) == 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static double readTaczSyncDouble(ClassLoader cl, String fieldName, double fallback) {
        try {
            Class<?> cfg = Class.forName("com.tacz.guns.config.sync.SyncConfig", false, cl);
            Object valObj = cfg.getField(fieldName).get(null);
            Object num = valObj.getClass().getMethod("get").invoke(valObj);
            if (num instanceof Number n) {
                return n.doubleValue();
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static double applyTaczTweaksDamageModifier(double damage, ClassLoader cl) {
        if (!loaded("tacztweaks")) {
            return damage;
        }
        try {
            Class<?> mod = Class.forName("me.muksc.tacztweaks.config.Config$Modifiers$Damage", false, cl);
            Object inst = mod.getField("INSTANCE").get(null);
            Object res = mod.getMethod("eval", double.class).invoke(inst, damage);
            if (res instanceof Number n) {
                return n.doubleValue();
            }
        } catch (Throwable ignored) {
        }
        return damage;
    }

    private static String formatFireMode(String raw) {
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "AUTO" -> translateKey("gui.tacz.gun_refit.property_diagrams.auto");
            case "SEMI" -> translateKey("gui.tacz.gun_refit.property_diagrams.semi");
            case "BURST" -> translateKey("gui.tacz.gun_refit.property_diagrams.burst");
            default -> "";
        };
    }

    // -------------------------------------------------------------------------
    // LesRaisins Tactical (lrtactical)
    // -------------------------------------------------------------------------

    private static Object resolveLrTacticalIndex(ItemStack stack) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> api = Class.forName("me.xjqsh.lrtactical.api.LrTacticalAPI", false, cl);
            Item item = stack.getItem();
            Class<?> melee = Class.forName("me.xjqsh.lrtactical.api.item.IMeleeWeapon", false, cl);
            if (melee.isInstance(item)) {
                Optional<?> opt = (Optional<?>) api.getMethod("getMeleeIndex", ItemStack.class).invoke(null, stack);
                return opt != null && opt.isPresent() ? opt.get() : null;
            }
            Class<?> thr = Class.forName("me.xjqsh.lrtactical.api.item.IThrowable", false, cl);
            if (thr.isInstance(item)) {
                Optional<?> opt = (Optional<?>) api.getMethod("getThrowableIndex", ItemStack.class).invoke(null, stack);
                return opt != null && opt.isPresent() ? opt.get() : null;
            }
            Class<?> cons = Class.forName("me.xjqsh.lrtactical.api.item.IConsumable", false, cl);
            if (cons.isInstance(item)) {
                Optional<?> opt = (Optional<?>) api.getMethod("getConsumableIndex", ItemStack.class).invoke(null, stack);
                return opt != null && opt.isPresent() ? opt.get() : null;
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return null;
    }

    private static void stage0LrTacticalTooltips(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        try {
            Object index = resolveLrTacticalIndex(stack);
            if (index == null) {
                return;
            }
            List<List<TooltipText.Segment>> out = new ArrayList<>();
            List<TooltipText.Segment> meleeSummary = buildLrTacticalMeleeSummary(stack, index);
            if (!meleeSummary.isEmpty()) {
                out.add(meleeSummary);
            }
            Object tipKeyObj = index.getClass().getMethod("getTooltip").invoke(index);
            if (tipKeyObj instanceof String tipKey && !tipKey.isBlank()) {
                String desc = translateKey(tipKey);
                if (!desc.equals(tipKey) && !desc.isBlank()) {
                    for (String row : desc.split("\n")) {
                        if (!row.isBlank()) {
                            out.add(legacySegments(row, GRAY));
                        }
                    }
                }
            }
            Object data = index.getClass().getMethod("getData").invoke(index);
            if (data != null) {
                try {
                    Object tipLinesObj = data.getClass().getMethod("getTooltipLines").invoke(data);
                    if (tipLinesObj instanceof List<?> tipLines) {
                        for (Object tl : tipLines) {
                            if (tl == null) {
                                continue;
                            }
                            Object textObj = tl.getClass().getMethod("text").invoke(tl);
                            if (textObj instanceof Component comp && !comp.getString().isBlank()) {
                                // AbstractClientItemTooltip.renderText draws TooltipLine rows in 0xFFAA00 (GOLD)
                                out.addAll(translateAndSegment(comp, GOLD));
                            }
                        }
                    }
                } catch (NoSuchMethodException ignored) {
                }
            }
            insertBeforeAttributes(lines, out);
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static List<TooltipText.Segment> buildLrTacticalMeleeSummary(ItemStack stack, Object index) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> meleeIface = Class.forName("me.xjqsh.lrtactical.api.item.IMeleeWeapon", false, cl);
            if (!meleeIface.isInstance(stack.getItem())) {
                return List.of();
            }
            Multimap<Attribute, AttributeModifier> mods = stack.getAttributeModifiers(EquipmentSlot.MAINHAND);
            if (mods == null || mods.isEmpty()) {
                Object defObj = index.getClass().getMethod("getDefaultModifiers").invoke(index);
                if (defObj instanceof Multimap<?, ?> raw) {
                    Multimap<Attribute, AttributeModifier> copy = LinkedHashMultimap.create();
                    for (Map.Entry<?, ?> e : raw.entries()) {
                        if (e.getKey() instanceof Attribute a && e.getValue() instanceof AttributeModifier m) {
                            copy.put(a, m);
                        }
                    }
                    mods = copy;
                }
            }
            if (mods == null || mods.isEmpty()) {
                return List.of();
            }
            List<String> parts = new ArrayList<>(3);
            if (mods.containsKey(Attributes.ATTACK_DAMAGE)) {
                double dmg = computeTotalAttribute(1.0, mods.get(Attributes.ATTACK_DAMAGE));
                dmg += EnchantmentHelper.getDamageBonus(stack, MobType.UNDEFINED);
                parts.add(formatNumber(dmg) + " damage");
            }
            if (mods.containsKey(Attributes.MOVEMENT_SPEED)) {
                double speedMult = computeMultiplierAttribute(mods.get(Attributes.MOVEMENT_SPEED));
                if (speedMult > 0.0 && Math.abs(speedMult - 1.0) > 1e-6) {
                    parts.add(formatNumber(speedMult) + "x speed");
                }
            }
            if (mods.containsKey(Attributes.ATTACK_SPEED) || mods.containsKey(Attributes.ATTACK_DAMAGE)) {
                double atkSpeed = mods.containsKey(Attributes.ATTACK_SPEED)
                    ? computeTotalAttribute(4.0, mods.get(Attributes.ATTACK_SPEED))
                    : 4.0;
                parts.add(formatNumber(atkSpeed) + " attack speed");
            }
            if (parts.isEmpty()) {
                return List.of();
            }
            List<TooltipText.Segment> row = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    row.add(new TooltipText.Segment(" / ", GRAY));
                }
                row.add(new TooltipText.Segment(parts.get(i), WHITE));
            }
            return row;
        } catch (Throwable failure) {
            rethrowVmError(failure);
            return List.of();
        }
    }

    private static double computeTotalAttribute(double base, Collection<AttributeModifier> mods) {
        double add = base;
        double multBase = 1.0;
        double multTotal = 1.0;
        for (AttributeModifier m : mods) {
            if (m.getOperation() == AttributeModifier.Operation.ADDITION) {
                add += m.getAmount();
            } else if (m.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) {
                multBase += m.getAmount();
            } else if (m.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) {
                multTotal *= (1.0 + m.getAmount());
            }
        }
        return add * multBase * multTotal;
    }

    private static double computeMultiplierAttribute(Collection<AttributeModifier> mods) {
        double multBase = 1.0;
        double multTotal = 1.0;
        for (AttributeModifier m : mods) {
            if (m.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) {
                multBase += m.getAmount();
            } else if (m.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) {
                multTotal *= (1.0 + m.getAmount());
            }
        }
        return multBase * multTotal;
    }

    // -------------------------------------------------------------------------
    // Spore, Nameless Trinkets, Protection Pixel, Create, Enchantments
    // -------------------------------------------------------------------------

    private static List<List<TooltipText.Segment>> sporeShiftTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Item item = stack.getItem();
            Class<?> baseArmor = Class.forName("com.Harbinger.Spore.Sitems.BaseWeapons.SporeBaseArmor", false, cl);
            Class<?> baseTool = Class.forName("com.Harbinger.Spore.Sitems.BaseWeapons.SporeToolsBaseItem", false, cl);
            if (!baseArmor.isInstance(item) && !baseTool.isInstance(item)) {
                return out;
            }
            if (invokeBoolean(item, "tooHurt", stack)) {
                out.add(List.of(new TooltipText.Segment(translateKey("spore.item.hurt"), RED)));
            }
            double extraProt = invokeDouble(item, "getAdditionalProtection", stack);
            if (extraProt > 0.0) {
                out.add(List.of(new TooltipText.Segment(
                    translateKey("spore.item.armor_increase") + " " + formatNumber(extraProt), GRAY)));
            }
            double extraTough = invokeDouble(item, "getAdditionalToughness", stack);
            if (extraTough > 0.0) {
                out.add(List.of(new TooltipText.Segment(
                    translateKey("spore.item.toughness_increase") + " " + formatNumber(extraTough), GRAY)));
            }
            double extraDmg = invokeDouble(item, "getAdditionalDamage", stack);
            if (extraDmg > 0.0) {
                out.add(List.of(new TooltipText.Segment(
                    translateKey("spore.item.damage_increase") + " " + formatNumber(extraDmg), GRAY)));
            }
            int maxAddDur = invokeInt(item, "getMaxAdditionalDurability", stack);
            if (maxAddDur > 0) {
                out.add(List.of(new TooltipText.Segment(
                    translateKey("spore.item.durability_increase") + " " + maxAddDur, GRAY)));
            }
            int addDur = invokeInt(item, "getAdditionalDurability", stack);
            if (addDur > 0) {
                out.add(List.of(new TooltipText.Segment(
                    translateKey("spore.item.additional_durability") + " " + addDur, GRAY)));
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> namelessTrinketsTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"nameless_trinkets".equals(id.getNamespace())) {
            return out;
        }
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> trinketBase = Class.forName(
                "com.cozary.nameless_trinkets.items.subTrinket.TrinketItem", false, cl);
            Item item = stack.getItem();
            if (!trinketBase.isInstance(item)) {
                return out;
            }
            Object cfg = trinketBase.getMethod("getConfig").invoke(item);
            if (cfg == null) {
                try {
                    Class<?> cfgClass = Class.forName(
                        "com.cozary.nameless_trinkets.config.TrinketConfiguration", false, cl);
                    Object itemData = cfgClass.getMethod("readConfig", trinketBase).invoke(null, item);
                    if (itemData != null) {
                        cfg = itemData.getClass().getMethod("getConfig").invoke(itemData);
                    }
                } catch (Throwable ignored) {
                }
            }
            if (cfg != null && !readDeclaredBoolean(cfg, "isEnable", true)) {
                out.add(List.of(new TooltipText.Segment(translateKey("tooltip.nameless_trinkets.isDisabled"), RED)));
                return out;
            }
            String path = id.getPath();
            String loreKey = "tooltip.nameless_trinkets." + path + "_lore";
            if (Language.getInstance().has(loreKey)) {
                out.add(List.of(new TooltipText.Segment(translateKey(loreKey), AQUA)));
            }
            appendNamelessTrinketDetails(path, cfg, out);
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
        return out;
    }

    private static void appendNamelessTrinketDetails(
        String path, Object cfg, List<List<TooltipText.Segment>> out
    ) {
        String prefix = "tooltip.nameless_trinkets." + path + "_";
        switch (path) {
            case "amphibious_hands" -> addNtLine(out, prefix + "1",
                formatNumber(readDeclaredDouble(cfg, "miningUnderwaterSpeedPercentage")) + "%");
            case "blaze_nucleus" -> {
                double fireRed = readDeclaredDouble(cfg, "fireDamageReductionPercentage");
                if (fireRed == 100.0) {
                    addNtLine(out, prefix + "1");
                } else {
                    addNtLine(out, prefix + "2", formatNumber(fireRed) + "%");
                }
                addNtLine(out, prefix + "3");
            }
            case "broken_ankh" -> addNtLine(out, prefix + "1",
                Integer.toString(readDeclaredInt(cfg, "cooldown") / 60 / 20));
            case "broken_magnet", "experience_magnet", "super_magnet", "what_magnet" ->
                addNtLine(out, prefix + "1", formatNumber(readDeclaredDouble(cfg, "range")));
            case "callus" -> {
                addNtLine(out, prefix + "1");
                addNtLine(out, prefix + "2",
                    formatNumber(readDeclaredDouble(cfg, "fallDamageReductionPercentage")) + "%");
                addNtLine(out, prefix + "3",
                    formatNumber(readDeclaredDouble(cfg, "generalDamageReductionPercentage")) + "%");
            }
            case "cracked_crown" -> {
                double avg = (readDeclaredDouble(cfg, "percentageExtraArmor")
                    + readDeclaredDouble(cfg, "percentageExtraArmorToughness")
                    + readDeclaredDouble(cfg, "percentageExtraAttack")
                    + readDeclaredDouble(cfg, "percentageExtraAttackKnockback")
                    + readDeclaredDouble(cfg, "percentageExtraAttackSpeed")
                    + readDeclaredDouble(cfg, "percentageExtraKnockbackResistance")) / 6.0;
                addNtLine(out, prefix + (avg == 50.0 ? "1" : "2"));
            }
            case "dragons_eye" -> addNtLine(out, prefix + "1", formatNumber(readDeclaredDouble(cfg, "radius")));
            case "electric_paddle" -> addNtLine(out, prefix + "1",
                formatNumber(readDeclaredDouble(cfg, "boatSpeedMultiplierPercentage")) + "%");
            case "explosion_proof_jacket" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "blastDamagePercentageReduction")) + "%");
                addNtLine(out, prefix + "2");
            }
            case "fate_emerald" -> {
                addNtLine(out, prefix + "1");
                addNtLine(out, prefix + "2",
                    String.format(Locale.ROOT, "%.2f", readDeclaredDouble(cfg, "secondsToUnequip") / 20.0));
                addNtLine(out, prefix + "3",
                    String.format(Locale.ROOT, "%.2f", readDeclaredDouble(cfg, "hungerPerSecond")));
            }
            case "four_leaf_clover" -> addNtLine(out, prefix + "1",
                Integer.toString(readDeclaredInt(cfg, "extraLoots")));
            case "fractured_nullstone" -> addNtLine(out, prefix + "1",
                formatNumber(readDeclaredDouble(cfg, "magicDamageReductionPercentage")) + "%");
            case "ghast_eye" -> {
                addNtLine(out, prefix + "1",
                    String.format(Locale.ROOT, "%.1f", readDeclaredDouble(cfg, "extraHearts") / 2.0));
                addNtLine(out, prefix + "2");
                addNtLine(out, prefix + "3");
            }
            case "gods_crown" -> {
                double avg = (readDeclaredDouble(cfg, "percentageExtraAttack")
                    + readDeclaredDouble(cfg, "percentageExtraAttackKnockback")
                    + readDeclaredDouble(cfg, "percentageExtraAttackSpeed")
                    + readDeclaredDouble(cfg, "percentageExtraMaxHealth")
                    + readDeclaredDouble(cfg, "percentageExtraSpeed")) / 5.0;
                addNtLine(out, prefix + (avg == 120.0 ? "1" : "2"));
            }
            case "ice_cube" -> {
                addNtLine(out, prefix + "1",
                    Integer.toString(readDeclaredInt(cfg, "slownessLevel") + 1),
                    Integer.toString(readDeclaredInt(cfg, "slownessTime") / 20));
                addNtLine(out, prefix + "2");
            }
            case "light_gloves" -> addNtLine(out, prefix + "1",
                formatNumber(readDeclaredDouble(cfg, "miningSpeedPercentage")) + "%");
            case "lucky_rock" -> addNtLine(out, prefix + "1",
                formatNumber(readDeclaredDouble(cfg, "percentageOfObtaining")) + "%");
            case "miners_soul" -> addNtLine(out, prefix + "1",
                Integer.toString(readDeclaredInt(cfg, "extraLootingLevel")));
            case "missing_page" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "activationPercentage")) + "%",
                    formatNumber(readDeclaredDouble(cfg, "radiusInBlocks")));
                addNtLine(out, prefix + "2",
                    formatNumber(readDeclaredDouble(cfg, "percentageOfDamage")) + "%");
            }
            case "moon_stone" -> {
                double pct = readDeclaredDouble(cfg, "gravityValue") * 100.0 / 0.08;
                addNtLine(out, prefix + "1", String.format(Locale.ROOT, "%.1f%%", pct));
                addNtLine(out, prefix + "2");
            }
            case "puffer_fish_liver" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "chanceToApplyPoison")) + "%",
                    Integer.toString(readDeclaredInt(cfg, "poisonLevel") + 1),
                    Integer.toString(readDeclaredInt(cfg, "poisonTime") / 20));
                addNtLine(out, prefix + "2");
            }
            case "rage_mind" -> {
                addNtLine(out, prefix + "1");
                addNtLine(out, prefix + "2",
                    formatNumber(readDeclaredDouble(cfg, "damageMultiplierPercentage")) + "%");
            }
            case "reverse_card" -> addNtLine(out, prefix + "1",
                formatNumber(readDeclaredDouble(cfg, "chanceToActivate")) + "%");
            case "scarab_amulet" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "speedMultiplierPercentage")) + "%");
                addNtLine(out, prefix + "2");
                addNtLine(out, prefix + "3");
            }
            case "sleeping_pills" -> {
                addNtLine(out, prefix + "1", formatNumber(readDeclaredDouble(cfg, "phantomRange")));
                addNtLine(out, prefix + "2");
                addNtLine(out, prefix + "3");
                addNtLine(out, prefix + "4");
            }
            case "speed_force" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "speedMultiplierPercentage")) + "%");
                addNtLine(out, prefix + "2");
            }
            case "tear_of_the_sea" -> addNtLine(out, prefix + "1",
                formatNumber(readDeclaredDouble(cfg, "swimSpeedMultiplierPercentage")) + "%");
            case "tick" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "entityDamagePercentage")) + "%");
                addNtLine(out, prefix + "2");
                addNtLine(out, prefix + "3");
                addNtLine(out, prefix + "4");
            }
            case "true_heart_of_the_sea" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "swimSpeedMultiplierPercentage")) + "%");
                addNtLine(out, prefix + "2");
                addNtLine(out, prefix + "3");
                addNtLine(out, prefix + "4",
                    formatNumber(readDeclaredDouble(cfg, "miningUnderwaterSpeedPercentage")) + "%");
            }
            case "vampire_blood" -> {
                addNtLine(out, prefix + "1",
                    formatNumber(readDeclaredDouble(cfg, "damageMultiplierPercentage")) + "%");
                addNtLine(out, prefix + "2",
                    formatNumber(readDeclaredDouble(cfg, "healingPercentage")) + "%");
                addNtLine(out, prefix + "3");
            }
            case "wooden_stick" -> {
                addNtLine(out, prefix + "1");
                addNtLine(out, prefix + "2", formatNumber(readDeclaredDouble(cfg, "cooldown") / 20.0));
            }
            default -> {
                for (int i = 1; i <= 5; i++) {
                    String key = prefix + i;
                    if (Language.getInstance().has(key)) {
                        String template = Language.getInstance().getOrDefault(key);
                        if (!template.contains("%") && !template.isBlank()) {
                            out.add(List.of(new TooltipText.Segment(template, GOLD)));
                        }
                    }
                }
            }
        }
    }

    private static void addNtLine(List<List<TooltipText.Segment>> out, String key, Object... args) {
        if (!Language.getInstance().has(key)) {
            return;
        }
        String rendered = args.length == 0
            ? translateKey(key)
            : Component.translatable(key, args).getString();
        if (!rendered.isBlank()) {
            out.add(List.of(new TooltipText.Segment(rendered, GOLD)));
        }
    }

    private static List<List<TooltipText.Segment>> protectionPixelPlatesTooltip(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"protection_pixel".equals(id.getNamespace())) {
            return List.of();
        }
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return List.of();
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        double plateArmor = tag.getDouble("platearmor");
        double plateTough = tag.getDouble("platetoughness");
        if (plateArmor > 0.0) {
            out.add(List.of(new TooltipText.Segment(
                "+" + formatNumber(plateArmor) + translateKey("info.protection_pixel.platearmor"), GREEN)));
        }
        if (plateTough > 0.0) {
            out.add(List.of(new TooltipText.Segment(
                "+" + formatNumber(plateTough) + translateKey("info.protection_pixel.platetoughness"), GREEN)));
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> createShiftTooltip(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"create".equals(id.getNamespace())) {
            return List.of();
        }
        Language lang = Language.getInstance();
        String base = "item." + id.getNamespace() + "." + id.getPath() + ".tooltip";
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        if (lang.has(base + ".summary")) {
            out.add(List.of(new TooltipText.Segment(
                Component.translatable(base + ".summary").getString().replace("_", ""), GRAY)));
        }
        for (int i = 1; i <= 4; i++) {
            if (lang.has(base + ".condition" + i)) {
                out.add(List.of(new TooltipText.Segment(
                    Component.translatable(base + ".condition" + i).getString().replace("_", ""), GRAY)));
            }
            if (lang.has(base + ".behaviour" + i)) {
                out.add(List.of(new TooltipText.Segment(
                    " " + Component.translatable(base + ".behaviour" + i).getString().replace("_", ""), GOLD)));
            }
        }
        return out;
    }

    private static void stage0EnchantmentsAndStandardData(
        ItemStack stack, List<List<TooltipText.Segment>> lines, boolean fallbackUsed, boolean isTaczGun
    ) {
        int hideFlags = getHideFlags(stack);
        // Enchantments (for TaCZ guns, stage0TaczTooltips already replaced flat vanilla rows with tacz_eo section)
        if (!isTaczGun && (hideFlags & ItemStack.TooltipPart.ENCHANTMENTS.getMask()) == 0) {
            Map<Enchantment, Integer> enchs = EnchantmentHelper.getEnchantments(stack);
            if (!enchs.isEmpty()) {
                if (loaded("clean_tooltips")) {
                    // Replace flat vanilla enchantment lines with clean_tooltips styled section
                    Set<String> vanillaPlain = new HashSet<>();
                    for (Map.Entry<Enchantment, Integer> entry : enchs.entrySet()) {
                        vanillaPlain.add(entry.getKey().getFullname(entry.getValue()).getString().strip().toLowerCase(Locale.ROOT));
                    }
                    int firstIdx = -1;
                    for (int i = 1; i < lines.size(); i++) {
                        String p = linePlain(lines.get(i)).strip().toLowerCase(Locale.ROOT);
                        if (vanillaPlain.contains(p)) {
                            if (firstIdx < 0) {
                                firstIdx = i;
                            }
                            lines.remove(i--);
                        }
                    }
                    List<List<TooltipText.Segment>> section = buildEnchantmentLines(stack);
                    if (!section.isEmpty() && !containsPlainIgnoreCase(lines, translateKey("item.clean_tooltips.enchantments"))) {
                        if (firstIdx >= 1 && firstIdx <= lines.size()) {
                            lines.addAll(firstIdx, section);
                        } else {
                            insertBeforeAttributes(lines, section);
                        }
                    }
                } else if (fallbackUsed) {
                    List<List<TooltipText.Segment>> enchLines = NativeChat.enchantments(stack);
                    insertBeforeAttributes(lines, enchLines);
                }
            }
        }

        CompoundTag tag = stack.getTag();
        if (tag != null && fallbackUsed) {
            if (tag.contains("display", Tag.TAG_COMPOUND)) {
                ListTag lore = tag.getCompound("display").getList("Lore", Tag.TAG_STRING);
                List<List<TooltipText.Segment>> loreLines = new ArrayList<>();
                for (int i = 0; i < lore.size(); i++) {
                    String json = lore.getString(i);
                    Component c = Component.Serializer.fromJson(json);
                    loreLines.addAll(NativeChat.segments(c == null ? Component.literal(json) : c));
                }
                insertBeforeAttributes(lines, loreLines);
            }
            if ((hideFlags & ItemStack.TooltipPart.UNBREAKABLE.getMask()) == 0
                && tag.getBoolean("Unbreakable") && !containsPlainIgnoreCase(lines, "Unbreakable")) {
                lines.add(List.of(new TooltipText.Segment("Unbreakable", BLUE)));
            }
        }
    }

    private static List<List<TooltipText.Segment>> buildEnchantmentLines(ItemStack stack) {
        Map<Enchantment, Integer> enchs = EnchantmentHelper.getEnchantments(stack);
        if (enchs.isEmpty()) {
            ListTag rawTags = stack.getEnchantmentTags();
            if (rawTags.isEmpty()) {
                return List.of();
            }
            List<Component> rawComps = new ArrayList<>();
            ItemStack.appendEnchantmentNames(rawComps, rawTags);
            if (rawComps.isEmpty()) {
                return List.of();
            }
            List<List<TooltipText.Segment>> fallback = new ArrayList<>();
            if (loaded("clean_tooltips")) {
                fallback.add(List.of(new TooltipText.Segment(translateKey("item.clean_tooltips.enchantments"), GRAY)));
                for (Component c : rawComps) {
                    fallback.add(List.of(new TooltipText.Segment(" " + c.getString(), GREEN)));
                }
            } else {
                for (Component c : rawComps) {
                    fallback.addAll(translateAndSegment(c, GRAY));
                }
            }
            return fallback;
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        boolean clean = loaded("clean_tooltips");
        if (clean) {
            out.add(List.of(new TooltipText.Segment(translateKey("item.clean_tooltips.enchantments"), GRAY)));
            List<List<TooltipText.Segment>> curses = new ArrayList<>();
            for (Map.Entry<Enchantment, Integer> entry : enchs.entrySet()) {
                Enchantment ench = entry.getKey();
                int lvl = entry.getValue();
                String text = " " + ench.getFullname(lvl).getString();
                if (ench.isCurse()) {
                    curses.add(List.of(new TooltipText.Segment(text, RED)));
                } else if (lvl >= ench.getMaxLevel()) {
                    out.add(List.of(new TooltipText.Segment(text, GOLD)));
                } else {
                    out.add(List.of(new TooltipText.Segment(text, GREEN)));
                }
            }
            out.addAll(curses);
            // EnchantmentDescriptions on Enchanted Books
            if (stack.getItem() instanceof EnchantedBookItem && loaded("enchdesc")) {
                for (Enchantment ench : enchs.keySet()) {
                    String descKey = ench.getDescriptionId() + ".desc";
                    if (Language.getInstance().has(descKey)) {
                        String desc = Language.getInstance().getOrDefault(descKey);
                        if (!desc.isBlank()) {
                            out.add(List.of(new TooltipText.Segment(" " + desc, DARK_GRAY)));
                        }
                    }
                }
            }
        } else {
            for (Map.Entry<Enchantment, Integer> entry : enchs.entrySet()) {
                Enchantment ench = entry.getKey();
                int lvl = entry.getValue();
                out.add(List.of(new TooltipText.Segment(
                    ench.getFullname(lvl).getString(), ench.isCurse() ? RED : GRAY)));
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // ApothicAttributes (1.20.1) in-place replacement
    // -------------------------------------------------------------------------

    private static void stage1ApothicAttributesInPlace(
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
            int adjEnd = indexOfExact(lines, APOTH_END);
            if (adjEnd >= 0) {
                lines.remove(adjEnd);
            }
            insertAt = fallbackUsed ? lines.size() : -1;
        }
        if (insertAt < 0) {
            return;
        }
        int hideFlags = getHideFlags(stack);
        if ((hideFlags & ItemStack.TooltipPart.MODIFIERS.getMask()) != 0) {
            return;
        }
        List<List<TooltipText.Segment>> attrLines = buildApothicAttributeLines(stack, player);
        if (!attrLines.isEmpty()) {
            lines.addAll(insertAt, attrLines);
        }
    }

    private static List<List<TooltipText.Segment>> buildApothicAttributeLines(ItemStack stack, Player player) {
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

            appendApothicSlotBlock(player, stack, out, bothHands, "both_hands");
            appendApothicSlotBlock(player, stack, out, mainhand, EquipmentSlot.MAINHAND.getName());
            appendApothicSlotBlock(player, stack, out, offhand, EquipmentSlot.OFFHAND.getName());
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot.ordinal() < 2) {
                    continue;
                }
                appendApothicSlotBlock(player, stack, out, sortedModifiersCopy(stack, slot), slot.getName());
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
            raw = stack.getItem().getAttributeModifiers(slot, stack);
        }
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
                (Map.Entry<Attribute, AttributeModifier> e) -> BuiltInRegistries.ATTRIBUTE.getKey(e.getKey()),
                DeceasedCraft::compareAttributeKeys)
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

    private static void appendApothicSlotBlock(
        Player player,
        ItemStack stack,
        List<List<TooltipText.Segment>> out,
        Multimap<Attribute, AttributeModifier> map,
        String slotName
    ) throws Throwable {
        if (map.isEmpty()) {
            return;
        }
        ClassLoader cl = DeceasedCraft.class.getClassLoader();
        Class<?> formattableClass = Class.forName("dev.shadowsoffire.attributeslib.api.IFormattableAttribute", false, cl);
        Method toCompStatic = formattableClass.getMethod(
            "toComponent", Attribute.class, AttributeModifier.class, TooltipFlag.class);
        Method toBaseStatic = formattableClass.getMethod(
            "toBaseComponent", Attribute.class, double.class, double.class, boolean.class, TooltipFlag.class);
        Method getBaseUuid = formattableClass.getMethod("getBaseUUID");
        Method getBonusBase = formattableClass.getMethod("getBonusBaseValue", ItemStack.class);

        out.add(BLANK_LINE);
        String headerKey = "item.modifiers." + slotName;
        String header = Language.getInstance().has(headerKey)
            ? Component.translatable(headerKey).getString()
            : fallbackSlotHeader(slotName);
        out.add(List.of(new TooltipText.Segment(header, GRAY)));

        // Identify base modifiers (matching AttributesLibClient.applyTextFor: getBaseUUID() + KubeJS custom UUIDs on AD/AS)
        Map<Attribute, AttributeModifier> baseMods = new LinkedHashMap<>();
        Map<Attribute, List<AttributeModifier>> baseChildren = new LinkedHashMap<>();
        for (Attribute attr : new ArrayList<>(map.keySet())) {
            UUID expectedBase = formattableClass.isInstance(attr)
                ? (UUID) getBaseUuid.invoke(attr)
                : (Attributes.ATTACK_DAMAGE.equals(attr) ? BASE_ATTACK_DAMAGE_UUID
                    : (Attributes.ATTACK_SPEED.equals(attr) ? BASE_ATTACK_SPEED_UUID : null));
            if (expectedBase == null) {
                continue;
            }
            for (AttributeModifier mod : map.get(attr)) {
                if (expectedBase.equals(mod.getId())) {
                    baseMods.put(attr, mod);
                    break;
                }
            }
        }
        // Group all modifiers targeting a base-present attribute into baseChildren
        for (Map.Entry<Attribute, AttributeModifier> baseEntry : baseMods.entrySet()) {
            Attribute attr = baseEntry.getKey();
            AttributeModifier baseMod = baseEntry.getValue();
            List<AttributeModifier> children = new ArrayList<>();
            for (AttributeModifier mod : map.get(attr)) {
                if (mod != baseMod) {
                    children.add(mod);
                }
            }
            baseChildren.put(attr, children);
            map.removeAll(attr);
        }

        // Render base attribute rows (with merged Shift breakdown sub-rows)
        for (Map.Entry<Attribute, AttributeModifier> baseEntry : baseMods.entrySet()) {
            Attribute attr = baseEntry.getKey();
            AttributeModifier baseMod = baseEntry.getValue();
            List<AttributeModifier> children = baseChildren.getOrDefault(attr, List.of());

            double entityBase = player != null ? player.getAttributeBaseValue(attr) : attr.getDefaultValue();
            double base = baseMod.getAmount() + entityBase;
            double rawBase = base;
            double bonusBase = formattableClass.isInstance(attr)
                ? ((Number) getBonusBase.invoke(attr, stack)).doubleValue()
                : (Attributes.ATTACK_DAMAGE.equals(attr) ? EnchantmentHelper.getDamageBonus(stack, MobType.UNDEFINED) : 0.0);
            base += bonusBase;

            double sumAdd = base;
            double multBase = 1.0;
            double multTotal = 1.0;
            for (AttributeModifier child : children) {
                if (child.getOperation() == AttributeModifier.Operation.ADDITION) {
                    sumAdd += child.getAmount();
                } else if (child.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) {
                    multBase += child.getAmount();
                } else if (child.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) {
                    multTotal *= (1.0 + child.getAmount());
                }
            }
            double total = sumAdd * multBase * multTotal;
            boolean merged = !children.isEmpty() || bonusBase != 0.0;
            Component baseComp = (Component) toBaseStatic.invoke(
                null, attr, total, entityBase, merged, TooltipFlag.Default.NORMAL);
            // AttributesLibClient.applyTextFor wraps toBaseComponent in padded(" ", comp) + GOLD (merged) or DARK_GREEN
            MutableComponent styledBase = Component.literal(" ").append(baseComp)
                .withStyle(merged ? ChatFormatting.GOLD : ChatFormatting.DARK_GREEN);
            out.addAll(NativeChat.segments(styledBase));

            if (merged) {
                Component rawComp = (Component) toBaseStatic.invoke(
                    null, attr, rawBase, entityBase, false, TooltipFlag.Default.NORMAL);
                out.add(List.of(
                    new TooltipText.Segment(" \u2507 ", GRAY),
                    new TooltipText.Segment(rawComp.getString().strip(), DARK_GREEN)));
                if (formattableClass.isInstance(attr) && bonusBase != 0.0) {
                    try {
                        Method addBonus = formattableClass.getMethod(
                            "addBonusTooltips", ItemStack.class, java.util.function.Consumer.class, TooltipFlag.class);
                        java.util.function.Consumer<Component> bonusConsumer = bonusComp -> {
                            List<List<TooltipText.Segment>> segs = NativeChat.segments(bonusComp);
                            if (!segs.isEmpty()) {
                                List<TooltipText.Segment> sub = new ArrayList<>();
                                sub.add(new TooltipText.Segment(" \u2507 ", GRAY));
                                sub.addAll(segs.get(0));
                                out.add(sub);
                            }
                        };
                        addBonus.invoke(attr, stack, bonusConsumer, TooltipFlag.Default.NORMAL);
                    } catch (Throwable ignored) {
                    }
                }
                for (AttributeModifier child : children) {
                    Component childComp = (Component) toCompStatic.invoke(null, attr, child, TooltipFlag.Default.NORMAL);
                    List<TooltipText.Segment> sub = new ArrayList<>();
                    sub.add(new TooltipText.Segment(" \u2507 ", GRAY));
                    List<List<TooltipText.Segment>> segs = NativeChat.segments(childComp);
                    if (!segs.isEmpty()) {
                        sub.addAll(segs.get(0));
                    }
                    out.add(sub);
                }
            }
        }

        // Render remaining attributes (merging multiple same-operation modifiers with Shift ┇ breakdown)
        for (Attribute attr : map.keySet()) {
            Collection<AttributeModifier> mods = map.get(attr);
            if (mods.isEmpty()) {
                continue;
            }
            Map<AttributeModifier.Operation, List<AttributeModifier>> byOp = new EnumMap<>(AttributeModifier.Operation.class);
            for (AttributeModifier mod : mods) {
                if (mod.getAmount() != 0.0) {
                    byOp.computeIfAbsent(mod.getOperation(), k -> new ArrayList<>()).add(mod);
                }
            }
            for (AttributeModifier.Operation op : AttributeModifier.Operation.values()) {
                List<AttributeModifier> list = byOp.get(op);
                if (list == null || list.isEmpty()) {
                    continue;
                }
                if (list.size() == 1) {
                    Component c = (Component) toCompStatic.invoke(null, attr, list.get(0), TooltipFlag.Default.NORMAL);
                    out.addAll(NativeChat.segments(c));
                } else {
                    double combined;
                    if (op == AttributeModifier.Operation.MULTIPLY_TOTAL) {
                        double prod = 1.0;
                        for (AttributeModifier m : list) {
                            prod *= (1.0 + m.getAmount());
                        }
                        combined = prod - 1.0;
                    } else {
                        double sum = 0.0;
                        for (AttributeModifier m : list) {
                            sum += m.getAmount();
                        }
                        combined = sum;
                    }
                    if (combined == 0.0) {
                        continue;
                    }
                    AttributeModifier mergedMod = new AttributeModifier(FAKE_MERGED_UUID, "merged", combined, op);
                    MutableComponent c = ((Component) toCompStatic.invoke(
                        null, attr, mergedMod, TooltipFlag.Default.NORMAL)).copy();
                    c.withStyle(c.getStyle().withColor(TextColor.fromRgb(combined < 0.0 ? APOTH_MERGED_NEG : APOTH_MERGED_POS)));
                    out.addAll(NativeChat.segments(c));
                    for (AttributeModifier child : list) {
                        Component childComp = (Component) toCompStatic.invoke(null, attr, child, TooltipFlag.Default.NORMAL);
                        List<TooltipText.Segment> sub = new ArrayList<>();
                        sub.add(new TooltipText.Segment(" \u2507 ", GRAY));
                        List<List<TooltipText.Segment>> segs = NativeChat.segments(childComp);
                        if (!segs.isEmpty()) {
                            sub.addAll(segs.get(0));
                        }
                        out.add(sub);
                    }
                }
            }
        }
    }

    private static void stage1FallbackVanillaAttributes(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        int hideFlags = getHideFlags(stack);
        if ((hideFlags & ItemStack.TooltipPart.MODIFIERS.getMask()) != 0) {
            return;
        }
        List<List<TooltipText.Segment>> attrs = NativeChat.attributeLines(stack);
        if (!attrs.isEmpty() && findAttributeSectionStart(lines) >= lines.size()) {
            lines.add(BLANK_LINE);
            lines.addAll(attrs);
        }
    }

    // -------------------------------------------------------------------------
    // Better Combat & Legendary Survival Overhaul
    // -------------------------------------------------------------------------

    private static void stage2BetterCombatInPlace(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> registry = Class.forName("net.bettercombat.logic.WeaponRegistry", false, cl);
            Object attrs = registry.getMethod("getAttributes", ItemStack.class).invoke(null, stack);
            if (attrs == null) {
                return;
            }
            if (Boolean.TRUE.equals(attrs.getClass().getMethod("isTwoHanded").invoke(attrs))) {
                String twoHanded = translateKey("item.modifiers.two_handed");
                if (twoHanded.equals("item.modifiers.two_handed")) {
                    twoHanded = "Two-Handed";
                }
                if (!containsPlainIgnoreCase(lines, twoHanded)) {
                    lines.add(Math.min(1, lines.size()), List.of(new TooltipText.Segment(twoHanded, GRAY)));
                }
            }
            double range = ((Number) attrs.getClass().getMethod("attackRange").invoke(attrs)).doubleValue();
            if (range > 0.0) {
                String rangeLabel = translateKey("attribute.name.generic.attack_range");
                if (rangeLabel.equals("attribute.name.generic.attack_range")) {
                    rangeLabel = "Attack Range";
                }
                if (!containsPlainIgnoreCase(lines, rangeLabel)) {
                    int mainIdx = indexOfMainHandHeader(lines);
                    if (mainIdx >= 0) {
                        int mainEnd = findSlotBlockEnd(lines, mainIdx);
                        lines.add(mainEnd, List.of(new TooltipText.Segment(
                            " " + formatNumber(range) + " " + rangeLabel, DARK_GREEN)));
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void stage2LegendarySurvivalOverhaul(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId == null) {
                return;
            }
            // 1. Recolor temperature attributes in existing tooltip lines
            recolorLsoTemperatureLines(lines);

            // 2. Armor Coat tooltip (TemperatureUtil.getArmorCoatTag(stack))
            try {
                Class<?> tempUtil = Class.forName("sfiomn.legendarysurvivaloverhaul.api.temperature.TemperatureUtil", false, cl);
                Object coatObj = tempUtil.getMethod("getArmorCoatTag", ItemStack.class).invoke(null, stack);
                if (coatObj instanceof String coat && !coat.isBlank()) {
                    String coatKey = "tooltip.legendarysurvivaloverhaul.armor_coat." + coat.toLowerCase(Locale.ROOT);
                    String text = translateKey(coatKey);
                    if (!text.equals(coatKey) && !containsPlainIgnoreCase(lines, text)) {
                        int color = coat.toLowerCase(Locale.ROOT).contains("heating") ? LSO_COLD_RGB
                            : (coat.toLowerCase(Locale.ROOT).contains("cooling") ? LSO_HEAT_RGB : LSO_THERMAL_RGB);
                        lines.add(List.of(new TooltipText.Segment(text, color)));
                    }
                }
            } catch (Throwable ignored) {
            }

            // 3. Body-limb healing items (BodyDamageDataManager.getHealingItem)
            try {
                Class<?> bdMgr = Class.forName(
                    "sfiomn.legendarysurvivaloverhaul.api.data.manager.BodyDamageDataManager", false, cl);
                Object heal = bdMgr.getMethod("getHealingItem", ResourceLocation.class).invoke(null, itemId);
                if (heal != null) {
                    int charges = readIntField(heal, "healingCharges");
                    float healVal = readFloatField(heal, "healingValue");
                    int healTime = readIntField(heal, "healingTime");
                    int recDur = readIntField(heal, "recoveryEffectDuration");
                    int recAmp = readIntField(heal, "recoveryEffectAmplifier");

                    if (charges > 0) {
                        String limbText = formatLang("tooltip.legendarysurvivaloverhaul.body_heal_item.body_part", charges);
                        appendLineIfMissing(lines, limbText, BLUE);
                    } else if (charges == 0 && healVal > 0.0f) {
                        String wholeText = translateKey("tooltip.legendarysurvivaloverhaul.body_heal_item.whole_body");
                        appendLineIfMissing(lines, wholeText, BLUE);
                    }
                    if (healVal > 0.0f && healTime > 0) {
                        float seconds = Math.round((healTime / 20.0f) * 10.0f) / 10.0f;
                        String regenText = formatLang(
                            "tooltip.legendarysurvivaloverhaul.body_heal_item.healing_value",
                            formatNumber(healVal), formatNumber(seconds));
                        appendLineIfMissing(lines, regenText, BLUE);
                    }
                    if ("morphine".equals(itemId.getPath()) && "legendarysurvivaloverhaul".equals(itemId.getNamespace())) {
                        String morphText = translateKey("tooltip.legendarysurvivaloverhaul.body_heal_item.morphine");
                        appendLineIfMissing(lines, morphText, BLUE);
                    }
                    if (recDur > 0) {
                        MobEffect recovery = BuiltInRegistries.MOB_EFFECT.get(
                            new ResourceLocation("legendarysurvivaloverhaul", "recovery"));
                        if (recovery != null) {
                            MobEffectInstance inst = new MobEffectInstance(recovery, recDur, recAmp);
                            Component name = recovery.getDisplayName();
                            if (recAmp > 0) {
                                name = Component.translatable("potion.withAmplifier", name,
                                    Component.translatable("potion.potency." + recAmp));
                            }
                            Component full = Component.translatable("potion.withDuration", name,
                                MobEffectUtil.formatDuration(inst, 1.0f));
                            appendLineIfMissing(lines, full.getString(), BLUE);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }

            // 4. Thirst / Hydration consumables (ThirstDataManager.getConsumable)
            try {
                Class<?> thMgr = Class.forName(
                    "sfiomn.legendarysurvivaloverhaul.api.data.manager.ThirstDataManager", false, cl);
                Object drink = thMgr.getMethod("getConsumable", ItemStack.class).invoke(null, stack);
                if (drink != null) {
                    int hydration = readIntField(drink, "hydration");
                    float saturation = readFloatField(drink, "saturation");
                    if (hydration > 0) {
                        String line = "Hydration: +" + hydration
                            + (saturation > 0.0f ? " (+" + formatNumber(saturation) + " Saturation)" : "");
                        appendLineIfMissing(lines, line, AQUA);
                    }
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void recolorLsoTemperatureLines(List<List<TooltipText.Segment>> lines) {
        for (int i = 1; i < lines.size(); i++) {
            String plain = linePlain(lines.get(i));
            String low = plain.toLowerCase(Locale.ROOT);
            if (low.contains("heating temperature") || low.contains("heat resistance")) {
                lines.set(i, List.of(new TooltipText.Segment(plain, LSO_HEAT_RGB)));
            } else if (low.contains("cooling temperature") || low.contains("cold resistance")) {
                lines.set(i, List.of(new TooltipText.Segment(plain, LSO_COLD_RGB)));
            } else if (low.contains("thermal resistance")) {
                lines.set(i, List.of(new TooltipText.Segment(plain, LSO_THERMAL_RGB)));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Curios (1.20.1 CuriosApi 5.x) & The Hordes
    // -------------------------------------------------------------------------

    private static void stage3CuriosInPlace(ItemStack stack, Player player, List<List<TooltipText.Segment>> lines) {
        if (isTaczAmmoBox(stack)) {
            return;
        }
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi", false, cl);
            Object slotsObj = player != null
                ? curiosApi.getMethod("getItemStackSlots", ItemStack.class, LivingEntity.class).invoke(null, stack, player)
                : curiosApi.getMethod("getItemStackSlots", ItemStack.class, boolean.class).invoke(null, stack, false);
            if (!(slotsObj instanceof Map<?, ?> slotMap) || slotMap.isEmpty()) {
                return;
            }
            List<String> slotIds = new ArrayList<>();
            for (Object key : slotMap.keySet()) {
                if (key instanceof String s && !s.isBlank() && !"curio".equals(s)) {
                    slotIds.add(s);
                }
            }
            if (slotIds.isEmpty() && slotMap.containsKey("curio")) {
                slotIds.add("curio");
            }
            if (slotIds.isEmpty()) {
                return;
            }

            // 1. Slot: <Slot1>, <Slot2> at index 1
            if (!hasLineStartingWithIgnoreCase(lines, "Slot:")) {
                List<TooltipText.Segment> slotRow = new ArrayList<>();
                slotRow.add(new TooltipText.Segment(translateKey("curios.slot") + ": ", GOLD));
                StringBuilder joined = new StringBuilder();
                for (int i = 0; i < slotIds.size(); i++) {
                    String slotId = slotIds.get(i);
                    String k = "curios.identifier." + slotId;
                    String label = Language.getInstance().has(k) ? translateKey(k) : titleCase(slotId);
                    if (i > 0) {
                        joined.append(", ");
                    }
                    joined.append(label);
                }
                slotRow.add(new TooltipText.Segment(joined.toString(), YELLOW));
                lines.add(Math.min(1, lines.size()), slotRow);
            }

            // 2. When worn as <slot>: attribute modifiers at bottom
            int hideFlags = getHideFlags(stack);
            if ((hideFlags & ItemStack.TooltipPart.MODIFIERS.getMask()) != 0
                || hasLineStartingWithIgnoreCase(lines, "When worn as")) {
                return;
            }
            Class<?> slotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext", false, cl);
            var ctor = slotContextClass.getConstructor(
                String.class, LivingEntity.class, int.class, boolean.class, boolean.class);
            Method getAttrs = curiosApi.getMethod("getAttributeModifiers", slotContextClass, UUID.class, ItemStack.class);

            for (String slotId : slotIds) {
                Object ctx = ctor.newInstance(slotId, player, 0, false, true);
                Object modsObj = getAttrs.invoke(null, ctx, UUID.randomUUID(), stack);
                if (!(modsObj instanceof Multimap<?, ?> mods) || mods.isEmpty()) {
                    continue;
                }
                boolean headerAdded = false;
                for (Map.Entry<?, ?> entry : mods.entries()) {
                    if (!(entry.getKey() instanceof Attribute attr) || !(entry.getValue() instanceof AttributeModifier mod)) {
                        continue;
                    }
                    if (mod.getAmount() == 0.0) {
                        continue;
                    }
                    if (!headerAdded) {
                        lines.add(BLANK_LINE);
                        String modKey = "curios.modifiers." + slotId;
                        String modHeader = Language.getInstance().has(modKey)
                            ? translateKey(modKey)
                            : "When worn as " + titleCase(slotId) + ":";
                        lines.add(List.of(new TooltipText.Segment(modHeader, GOLD)));
                        headerAdded = true;
                    }
                    lines.addAll(formatAttributeModifierLine(attr, mod));
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void stage3HordesTooltip(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> hordesInf = Class.forName("net.smileycorp.hordes.infection.HordesInfection", false, cl);
            Object tagObj = hordesInf.getField("INFECTION_CURES_TAG").get(null);
            if (tagObj instanceof net.minecraft.tags.TagKey<?> rawTag) {
                @SuppressWarnings("unchecked")
                net.minecraft.tags.TagKey<Item> cureTag = (net.minecraft.tags.TagKey<Item>) rawTag;
                if (stack.is(cureTag)) {
                    String cureText = translateKey("tooltip.hordes.cure");
                    if (!cureText.equals("tooltip.hordes.cure") && !containsPlainIgnoreCase(lines, cureText)) {
                        lines.add(List.of(new TooltipText.Segment(cureText, GRAY)));
                    }
                }
            }
            Class<?> infData = Class.forName("net.smileycorp.hordes.infection.data.InfectionData", false, cl);
            Object instance = infData.getField("INSTANCE").get(null);
            int immunityTicks = ((Number) infData.getMethod("getImmunityLength", ItemStack.class)
                .invoke(instance, stack)).intValue();
            if (immunityTicks > 0) {
                Object immReg = hordesInf.getField("IMMUNITY").get(null);
                Object effectObj = immReg.getClass().getMethod("get").invoke(immReg);
                if (effectObj instanceof MobEffect effect) {
                    List<Component> effectLines = new ArrayList<>();
                    PotionUtils.addPotionTooltip(List.of(new MobEffectInstance(effect, immunityTicks)), effectLines, 1.0f);
                    for (Component c : effectLines) {
                        if (!c.getString().isBlank() && !containsPlainIgnoreCase(lines, c.getString())) {
                            lines.addAll(NativeChat.segments(c));
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    // -------------------------------------------------------------------------
    // Armor Set Bonuses (spacecatasb + dcsharp gun name expansion)
    // -------------------------------------------------------------------------

    private static void stage4ArmorSetBonuses(ItemStack stack, Player player, List<List<TooltipText.Segment>> lines) {
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> cfgHandler = Class.forName("uk.co.dotcode.asb.config.ConfigHandler", false, cl);
            Object setsObj = cfgHandler.getField("serverArmorSets").get(null);
            if (!(setsObj instanceof List<?> sets) || sets.isEmpty()) {
                return;
            }
            ResourceLocation itemKeyRl = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemKeyRl == null) {
                return;
            }
            String itemKey = itemKeyRl.toString();
            Class<?> armorSetClass = Class.forName("uk.co.dotcode.asb.config.ArmorSet", false, cl);
            Class<?> setPieceClass = Class.forName("uk.co.dotcode.asb.config.SetPiece", false, cl);
            Class<?> bonusClass = Class.forName("uk.co.dotcode.asb.config.Bonus", false, cl);
            Class<?> compMgr = Class.forName("uk.co.dotcode.asb.ComponentManager", false, cl);

            Method isPartOfSet = armorSetClass.getMethod("isPartOfSet", String.class);
            Method pieceTooltip = setPieceClass.getMethod("toolTipText", Player.class, int.class, boolean.class);
            Method pieceEnchants = setPieceClass.getMethod("toolTipEnchantmentText", Player.class, int.class);
            Method bonusInteraction = bonusClass.getMethod("getInteractionTypeComponent");
            Method bonusConditions = bonusClass.getMethod("getConditionsComponent");
            Method createComp = compMgr.getMethod("createComponent", String.class, boolean.class);

            String titlePrefix = ((Component) compMgr.getField("setTitlePrefix").get(null)).getString();
            String titleSuffix = ((Component) compMgr.getField("setTitleSuffix").get(null)).getString();
            String partialPrefix = ((Component) compMgr.getField("partialSetBonusesPrefix").get(null)).getString();
            String partialSuffix = ((Component) compMgr.getField("partialSetBonusesSuffix").get(null)).getString();
            String fullTitle = ((Component) compMgr.getField("fullSetBonusesTitle").get(null)).getString();

            for (Object set : sets) {
                if (set == null || !Boolean.TRUE.equals(isPartOfSet.invoke(set, itemKey))) {
                    continue;
                }
                Object customTipsObj = armorSetClass.getField("customTooltips").get(set);
                if (customTipsObj instanceof String[] customTips && customTips.length > 0) {
                    for (String tip : customTips) {
                        if (tip == null || tip.isBlank()) {
                            continue;
                        }
                        String tipText = translateKey(tip);
                        if (tipText.equals(tip)) {
                            Object created = createComp.invoke(null, tip, true);
                            if (created instanceof Component c) {
                                tipText = c.getString();
                            }
                        }
                        appendLineIfMissing(lines, tipText, GRAY);
                    }
                }
                if (readBooleanFieldOrDefault(set, "hideGeneratedTooltip", false)) {
                    continue;
                }
                // For tacz:modern_kinetic_gun, only match sets whose mainHand/offHand TagData includes this gun's GunId
                if ("tacz:modern_kinetic_gun".equals(itemKey) && !armorSetMatchesTaczGun(set, stack)) {
                    continue;
                }

                String rawName = (String) armorSetClass.getField("armorSetName").get(set);
                String translatedName = cleanArmorSetTitle(rawName);
                String titleLine = (titlePrefix + " " + translatedName + " " + titleSuffix).strip();
                if (containsPlainIgnoreCase(lines, titleLine)) {
                    continue;
                }
                lines.add(BLANK_LINE);
                lines.add(List.of(new TooltipText.Segment(titleLine, AQUA)));

                // Set pieces matching spacecatasb TooltipEvent slot indices (head=3, chest=2, legs=1, feet=0, mainHand=-1, offHand=-2)
                String[] slotFields = {"head", "chest", "legs", "boots", "mainHand", "offHand"};
                int[] slotIndices = {3, 2, 1, 0, -1, -2};
                for (int i = 0; i < slotFields.length; i++) {
                    Object piece = armorSetClass.getField(slotFields[i]).get(set);
                    if (piece == null) {
                        continue;
                    }
                    String pieceKey = (String) setPieceClass.getField("itemKey").get(piece);
                    if ("tacz:modern_kinetic_gun".equals(pieceKey)) {
                        String slotName = i == 4
                            ? translateKey("tooltip.translation.spacecatasb.slot.mainhand")
                            : translateKey("tooltip.translation.spacecatasb.slot.offhand");
                        ResourceLocation activeGunId = findActiveArmorSetGunId(piece, player, i == 4, stack, itemKey);
                        if (activeGunId != null) {
                            String activeName = resolveTaczGunDisplayName(activeGunId, cl);
                            lines.add(List.of(new TooltipText.Segment("- " + activeName + " (" + slotName + ")", GREEN)));
                            continue;
                        }
                        List<String> gunNames = extractArmorSetGunNames(piece, cl);
                        if (!gunNames.isEmpty()) {
                            String summary = gunNames.size() <= 4
                                ? String.join(", ", gunNames)
                                : String.join(", ", gunNames.subList(0, 4)) + " (+" + (gunNames.size() - 4) + " more)";
                            lines.add(List.of(new TooltipText.Segment("- " + summary + " (" + slotName + ")", GRAY)));
                            continue;
                        }
                    }
                    if (player != null) {
                        Object compObj = pieceTooltip.invoke(piece, player, slotIndices[i], true);
                        if (compObj instanceof Component c && !c.getString().isBlank()) {
                            lines.addAll(NativeChat.segments(c));
                        }
                        Object enchObj = pieceEnchants.invoke(piece, player, slotIndices[i]);
                        if (enchObj instanceof List<?> enchList) {
                            for (Object ec : enchList) {
                                if (ec instanceof Component c && !c.getString().isBlank()) {
                                    lines.addAll(NativeChat.segments(c));
                                }
                            }
                        }
                    } else if (pieceKey != null && !pieceKey.isBlank()) {
                        Item pieceItem = BuiltInRegistries.ITEM.get(new ResourceLocation(pieceKey));
                        String label = pieceItem.getDescription().getString();
                        String suffix = i == 4
                            ? " (" + translateKey("tooltip.translation.spacecatasb.slot.mainhand") + ")"
                            : (i == 5 ? " (" + translateKey("tooltip.translation.spacecatasb.slot.offhand") + ")" : "");
                        lines.add(List.of(new TooltipText.Segment("- " + label + suffix, GRAY)));
                    }
                }

                // Partial set bonuses
                Object partialObj = armorSetClass.getField("partialSetBonuses").get(set);
                if (partialObj instanceof Object[] partialBonuses && partialBonuses.length > 0) {
                    Integer reqAmt = (Integer) armorSetClass.getField("partialBonusRequiredAmount").get(set);
                    lines.add(BLANK_LINE);
                    String hdr = partialPrefix + " (" + (reqAmt == null ? 0 : reqAmt) + ")" + partialSuffix;
                    lines.add(List.of(new TooltipText.Segment(hdr, GRAY)));
                    appendAsbBonuses(lines, partialBonuses, bonusClass, bonusInteraction, bonusConditions, createComp);
                }

                // Full set bonuses
                Object fullObj = armorSetClass.getField("fullSetBonuses").get(set);
                if (fullObj instanceof Object[] fullBonuses && fullBonuses.length > 0) {
                    lines.add(BLANK_LINE);
                    lines.add(List.of(new TooltipText.Segment(fullTitle + ":", GRAY)));
                    appendAsbBonuses(lines, fullBonuses, bonusClass, bonusInteraction, bonusConditions, createComp);
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void appendAsbBonuses(
        List<List<TooltipText.Segment>> lines,
        Object[] bonuses,
        Class<?> bonusClass,
        Method bonusInteraction,
        Method bonusConditions,
        Method createComp
    ) throws Throwable {
        for (Object bonus : bonuses) {
            if (bonus == null || readBooleanFieldOrDefault(bonus, "hideBonusDescription", false)) {
                continue;
            }
            String desc = (String) bonusClass.getField("description").get(bonus);
            if (desc == null || desc.isBlank()) {
                continue;
            }
            Object interObj = bonusInteraction.invoke(bonus);
            String interStr = interObj instanceof Component c ? c.getString().strip() : "";
            String descText = translateKey(desc);
            if (descText.equals(desc)) {
                Object created = createComp.invoke(null, desc, true);
                if (created instanceof Component c) {
                    descText = c.getString();
                }
            }
            StringBuilder row = new StringBuilder();
            if (!interStr.isEmpty()) {
                row.append("(").append(interStr).append(") ");
            }
            row.append(descText);
            float chance = readFloatField(bonus, "percentageChance");
            if (chance > 0.0f && chance < 100.0f) {
                row.append(" (").append(formatNumber(chance)).append("% ")
                    .append(translateKey("tooltip.translation.spacecatasb.chanceofapplying")).append(")");
            }
            Object condObj = bonusConditions.invoke(bonus);
            if (condObj instanceof Component condComp && !condComp.getString().isBlank()) {
                row.append(" ").append(condComp.getString().strip());
            }
            lines.add(legacySegments(row.toString(), GREEN));
        }
    }

    static String cleanArmorSetTitle(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "";
        }
        String prefixedKey = "tooltip.translation.spacecatasb.settitle." + rawName;
        String resolved = translateKey(prefixedKey);
        if (resolved.equals(prefixedKey)) {
            resolved = translateKey(rawName);
        }
        if (resolved.equals(rawName) && rawName.contains(".")) {
            String stripped = rawName;
            if (stripped.startsWith("armors.")) {
                stripped = stripped.substring("armors.".length());
            }
            if (stripped.endsWith(".title")) {
                stripped = stripped.substring(0, stripped.length() - ".title".length());
            }
            resolved = titleCase(stripped);
        }
        resolved = stripLegacyCodes(resolved).strip();
        if (resolved.endsWith(" Title") && resolved.length() > " Title".length()) {
            resolved = resolved.substring(0, resolved.length() - " Title".length()).strip();
        }
        return resolved;
    }

    private static ResourceLocation findActiveArmorSetGunId(
        Object piece, Player player, boolean mainHand, ItemStack inspectedStack, String inspectedKey
    ) {
        if (player != null) {
            ItemStack held = mainHand ? player.getMainHandItem() : player.getOffhandItem();
            ResourceLocation heldId = matchingGunIdForPiece(piece, held);
            if (heldId != null) {
                return heldId;
            }
        }
        if ("tacz:modern_kinetic_gun".equals(inspectedKey)) {
            return matchingGunIdForPiece(piece, inspectedStack);
        }
        return null;
    }

    private static ResourceLocation matchingGunIdForPiece(Object piece, ItemStack candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return null;
        }
        CompoundTag tag = candidate.getTag();
        String gunId = tag == null ? "" : tag.getString("GunId");
        if (gunId.isEmpty()) {
            return null;
        }
        try {
            Object tagData = piece.getClass().getField("tagData").get(piece);
            if (tagData == null) {
                return null;
            }
            Object tagsObj = tagData.getClass().getField("tags").get(tagData);
            if (tagsObj instanceof String[] tags) {
                for (String t : tags) {
                    if (t != null && t.contains(gunId)) {
                        return ResourceLocation.tryParse(gunId);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean armorSetMatchesTaczGun(Object set, ItemStack stack) {
        CompoundTag tag = stack.getTag();
        String gunId = tag == null ? "" : tag.getString("GunId");
        if (gunId.isEmpty()) {
            return false;
        }
        try {
            for (String field : new String[]{"mainHand", "offHand"}) {
                Object piece = set.getClass().getField(field).get(set);
                if (piece == null) {
                    continue;
                }
                Object tagData = piece.getClass().getField("tagData").get(piece);
                if (tagData == null) {
                    continue;
                }
                Object tagsObj = tagData.getClass().getField("tags").get(tagData);
                if (tagsObj instanceof String[] tags) {
                    for (String t : tags) {
                        if (t != null && t.contains(gunId)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static List<String> extractArmorSetGunNames(Object piece, ClassLoader cl) {
        List<String> names = new ArrayList<>();
        try {
            Object tagData = piece.getClass().getField("tagData").get(piece);
            if (tagData == null) {
                return names;
            }
            Object tagsObj = tagData.getClass().getField("tags").get(tagData);
            if (tagsObj instanceof String[] tags) {
                for (String raw : tags) {
                    if (raw == null || raw.isBlank()) {
                        continue;
                    }
                    try {
                        CompoundTag parsed = TagParser.parseTag(raw);
                        if (parsed.contains("GunId", Tag.TAG_STRING)) {
                            ResourceLocation gid = ResourceLocation.tryParse(parsed.getString("GunId"));
                            if (gid != null) {
                                names.add(resolveTaczGunDisplayName(gid, cl));
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return names;
    }

    // -------------------------------------------------------------------------
    // Item Scrapper, Hazardous, & Clean Tooltips / Durability footer
    // -------------------------------------------------------------------------

    private static void stage5ItemScrapper(ItemStack stack, Player player, List<List<TooltipText.Segment>> lines) {
        if (player == null) {
            return;
        }
        try {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null) {
                return;
            }
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> mgr = Class.forName("com.keerdm.item_scrapper.data.ScrapperDataManager", false, cl);
            Object cfg = mgr.getMethod("getConfigForItem", String.class, CompoundTag.class, net.minecraft.world.level.Level.class)
                .invoke(null, id.toString(), stack.getTag(), player.level());
            if (cfg == null) {
                return;
            }
            String scrappable = translateKey("tooltip.item_scrapper.scrappable");
            if (!scrappable.equals("tooltip.item_scrapper.scrappable") && !containsPlainIgnoreCase(lines, scrappable)) {
                lines.add(List.of(new TooltipText.Segment(scrappable, GREEN)));
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void stage5Hazardous(ItemStack stack, Player player, List<List<TooltipText.Segment>> lines) {
        if (player == null || player.level() == null) {
            return;
        }
        try {
            ClassLoader cl = DeceasedCraft.class.getClassLoader();
            Class<?> mgr = Class.forName("mcjty.hazardous.data.HazardManager", false, cl);
            Object rules = mgr.getMethod("getItemEmissionRules", net.minecraft.core.RegistryAccess.class)
                .invoke(null, player.level().registryAccess());
            Object emissionsObj = mgr.getMethod("calculateItemEmissions", ItemStack.class, List.class)
                .invoke(null, stack, rules);
            if (emissionsObj instanceof List<?> emissions) {
                for (Object em : emissions) {
                    if (em == null) {
                        continue;
                    }
                    ResourceLocation typeId = (ResourceLocation) em.getClass().getMethod("hazardTypeId").invoke(em);
                    double intensity = ((Number) em.getClass().getMethod("intensity").invoke(em)).doubleValue();
                    if (typeId != null && intensity > 0.0) {
                        String row = titleCase(typeId.getPath()) + ": " + String.format(Locale.ROOT, "%.2f", intensity);
                        appendLineIfMissing(lines, row, GRAY);
                    }
                }
            }
        } catch (Throwable failure) {
            rethrowVmError(failure);
        }
    }

    private static void stage5DurabilityFooter(ItemStack stack, List<List<TooltipText.Segment>> lines) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem() || stack.getMaxDamage() <= 0) {
            return;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id != null && ("tconstruct".equals(id.getNamespace()) || "supplementaries".equals(id.getNamespace()))) {
            return;
        }
        String label = durabilityLabel().toLowerCase(Locale.ROOT);
        for (int i = 1; i < lines.size(); i++) {
            String low = linePlain(lines.get(i)).strip().toLowerCase(Locale.ROOT);
            if (low.startsWith("durability:") || low.startsWith(label)) {
                lines.remove(i--);
            }
        }
        int max = stack.getMaxDamage();
        int rem = Math.max(0, max - stack.getDamageValue());
        lines.add(BLANK_LINE);
        lines.add(formatDurabilityLine(rem, max));
    }

    private static String durabilityLabel() {
        return Language.getInstance().has("item.clean_tooltips.durability")
            ? translateKey("item.clean_tooltips.durability")
            : "Durability:";
    }

    static List<TooltipText.Segment> formatDurabilityLine(int remaining, int max) {
        int rem = Math.max(0, Math.min(remaining, max));
        double ratio = max > 0 ? (double) rem / (double) max : 0.0;
        int valColor = ratio > 0.5 ? GREEN : (ratio > 0.1 ? YELLOW : RED);
        String label = durabilityLabel();
        if (rem == max) {
            return List.of(
                new TooltipText.Segment(label + " ", GRAY),
                new TooltipText.Segment(Integer.toString(max), GREEN));
        }
        return List.of(
            new TooltipText.Segment(label + " ", GRAY),
            new TooltipText.Segment(Integer.toString(rem), valColor),
            new TooltipText.Segment(" / " + max, GRAY));
    }

    // -------------------------------------------------------------------------
    // Cleanup (markers, Shift/keybind hints, private-use glyphs, blanks)
    // -------------------------------------------------------------------------

    static List<List<TooltipText.Segment>> cleanupLines(List<List<TooltipText.Segment>> lines) {
        List<List<TooltipText.Segment>> cleaned = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            List<TooltipText.Segment> line = lines.get(i);
            String trimmed = linePlain(line).strip();
            if (i > 0 && (trimmed.equals(APOTH_START) || trimmed.equals(APOTH_END))) {
                continue;
            }
            List<TooltipText.Segment> puaCleaned = cleanSegmentsPua(line);
            String plain = linePlain(puaCleaned).strip();
            if (i > 0 && isUiPromptOrNoise(plain)) {
                continue;
            }
            if (plain.isEmpty()) {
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

    static boolean isUiPromptOrNoise(String strippedPlain) {
        if (strippedPlain == null || strippedPlain.isEmpty()) {
            return false;
        }
        String low = stripLegacyCodes(strippedPlain).strip().toLowerCase(Locale.ROOT);
        return low.equals("hold shift for more information")
            || low.equals("hold [shift] for more information")
            || low.equals("hold shift for more info")
            || low.equals("hold [shift] for more info")
            || low.equals("hold [shift] for summary")
            || low.equals("hold shift+ctrl for more details")
            || low.equals("press shift for more information")
            || low.equals("press shift to check the plates system")
            || low.contains("in-game for attachments")
            || low.contains("hold shift to expand")
            || low.contains("hold [shift] to expand")
            || low.contains("hold shift to view")
            || low.contains("hold [shift] to view")
            || low.contains("press shift to show")
            || low.equals("press [shift] to see the support guns")
            || low.startsWith("- deposit ammo:")
            || low.startsWith("- remove ammo:")
            || low.equals("[-]")
            || low.equals("[+]");
    }

    static String stripPrivateUseGlyphs(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        boolean found = false;
        for (int i = 0; i < text.length(); i++) {
            if (isPrivateUseGlyph(text.charAt(i))) {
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

    // -------------------------------------------------------------------------
    // Server-side TaCZ gun pack lang & metadata loader
    // -------------------------------------------------------------------------

    static String translateKey(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        Language lang = Language.getInstance();
        if (lang.has(key)) {
            return lang.getOrDefault(key);
        }
        ensurePackLangLoaded();
        Map<String, String> cache = packTranslations;
        if (cache != null) {
            String hit = cache.get(key);
            if (hit != null) {
                return hit;
            }
        }
        return key;
    }

    private static String formatLang(String key, Object... args) {
        String template = translateKey(key);
        try {
            return String.format(Locale.ROOT, template, args);
        } catch (Throwable ignored) {
            return Component.translatable(key, args).getString();
        }
    }

    private static String resolveTaczPackName(String namespace) {
        if (namespace == null || namespace.isBlank()) {
            return null;
        }
        ensurePackLangLoaded();
        Map<String, String> names = packNames;
        if (names != null) {
            String nameKey = names.get(namespace);
            if (nameKey != null && !nameKey.isBlank()) {
                return translateKey(nameKey);
            }
        }
        return null;
    }

    private static void ensurePackLangLoaded() {
        if (packTranslations != null) {
            return;
        }
        synchronized (PACK_CACHE_LOCK) {
            if (packTranslations != null) {
                return;
            }
            Map<String, String> langMap = new HashMap<>();
            Map<String, String> metaMap = new HashMap<>();
            try {
                Path gameDir = FMLPaths.GAMEDIR.get();
                if (gameDir != null) {
                    loadTaczPacksFrom(gameDir.resolve("tacz"), langMap, metaMap);
                }
            } catch (Throwable failure) {
                rethrowVmError(failure);
            }
            packTranslations = Map.copyOf(langMap);
            packNames = Map.copyOf(metaMap);
        }
    }

    private static void loadTaczPacksFrom(Path taczDir, Map<String, String> langMap, Map<String, String> metaMap) {
        if (taczDir == null || !Files.isDirectory(taczDir)) {
            return;
        }
        try (Stream<Path> entries = Files.list(taczDir)) {
            for (Path entry : entries.toList()) {
                if (Files.isDirectory(entry)) {
                    loadDirectoryPack(entry, langMap, metaMap);
                } else if (Files.isRegularFile(entry) && entry.getFileName().toString().endsWith(".zip")) {
                    loadZipPack(entry, langMap, metaMap);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static void loadDirectoryPack(Path packDir, Map<String, String> langMap, Map<String, String> metaMap) {
        Path assetsDir = packDir.resolve("assets");
        if (!Files.isDirectory(assetsDir)) {
            return;
        }
        try (Stream<Path> namespaces = Files.list(assetsDir)) {
            for (Path nsDir : namespaces.toList()) {
                if (!Files.isDirectory(nsDir)) {
                    continue;
                }
                String ns = nsDir.getFileName().toString();
                Path langFile = nsDir.resolve("lang").resolve("en_us.json");
                if (Files.isRegularFile(langFile)) {
                    parseLangJson(Files.readString(langFile, StandardCharsets.UTF_8), langMap);
                }
                Path infoFile = nsDir.resolve("gunpack_info.json");
                if (Files.isRegularFile(infoFile)) {
                    parsePackInfoJson(ns, Files.readString(infoFile, StandardCharsets.UTF_8), metaMap);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static void loadZipPack(Path zipPath, Map<String, String> langMap, Map<String, String> metaMap) {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.isDirectory()) {
                    continue;
                }
                String name = e.getName();
                if (name.startsWith("assets/") && name.endsWith("/lang/en_us.json")) {
                    try (InputStream in = zip.getInputStream(e)) {
                        parseLangJson(new String(in.readAllBytes(), StandardCharsets.UTF_8), langMap);
                    }
                } else if (name.startsWith("assets/") && name.endsWith("/gunpack_info.json")) {
                    String[] parts = name.split("/");
                    if (parts.length >= 3) {
                        try (InputStream in = zip.getInputStream(e)) {
                            parsePackInfoJson(parts[1], new String(in.readAllBytes(), StandardCharsets.UTF_8), metaMap);
                        }
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static void parseLangJson(String raw, Map<String, String> langMap) {
        try {
            JsonElement parsed = JsonParser.parseString(stripJsonComments(raw));
            if (parsed.isJsonObject()) {
                JsonObject obj = parsed.getAsJsonObject();
                for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                    if (entry.getValue().isJsonPrimitive()) {
                        langMap.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void parsePackInfoJson(String ns, String raw, Map<String, String> metaMap) {
        try {
            JsonElement parsed = JsonParser.parseString(stripJsonComments(raw));
            if (parsed.isJsonObject()) {
                JsonObject obj = parsed.getAsJsonObject();
                if (obj.has("name") && obj.get("name").isJsonPrimitive()) {
                    metaMap.put(ns, obj.get("name").getAsString());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Strips // and /* * / comments from TaCZ JSON files without touching URLs inside string literals. */
    static String stripJsonComments(String json) {
        if (json == null || json.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(json.length());
        boolean inString = false;
        boolean escaped = false;
        int len = json.length();
        for (int i = 0; i < len; i++) {
            char c = json.charAt(i);
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
                out.append(c);
            } else if (c == '/' && i + 1 < len && json.charAt(i + 1) == '/') {
                i += 2;
                while (i < len && json.charAt(i) != '\n') {
                    i++;
                }
                if (i < len) {
                    out.append('\n');
                }
            } else if (c == '/' && i + 1 < len && json.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < len && !(json.charAt(i) == '*' && json.charAt(i + 1) == '/')) {
                    i++;
                }
                i++;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    // -------------------------------------------------------------------------
    // Generic formatting, reflection & list helpers
    // -------------------------------------------------------------------------

    private static List<List<TooltipText.Segment>> formatAttributeModifierLine(Attribute attr, AttributeModifier mod) {
        double raw = mod.getAmount();
        AttributeModifier.Operation op = mod.getOperation();
        double display = (op == AttributeModifier.Operation.MULTIPLY_BASE
            || op == AttributeModifier.Operation.MULTIPLY_TOTAL)
            ? raw * 100.0
            : (Attributes.KNOCKBACK_RESISTANCE.equals(attr) ? raw * 10.0 : raw);
        String key = (raw > 0.0 ? "attribute.modifier.plus." : "attribute.modifier.take.") + op.toValue();
        Component c = Component.translatable(key, formatNumber(Math.abs(display)),
            Component.translatable(attr.getDescriptionId()))
            .withStyle(raw > 0.0 ? ChatFormatting.BLUE : ChatFormatting.RED);
        return NativeChat.segments(c);
    }

    private static List<List<TooltipText.Segment>> translateAndSegment(Component comp, int defaultRgb) {
        if (comp.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc) {
            String key = tc.getKey();
            if (!Language.getInstance().has(key)) {
                String resolved = translateKey(key);
                if (!resolved.equals(key)) {
                    Object[] args = tc.getArgs();
                    String formatted = args.length == 0 ? resolved : formatLang(key, args);
                    TextColor c = comp.getStyle().getColor();
                    int rgb = c == null ? defaultRgb : (c.getValue() & 0xFFFFFF);
                    return List.of(legacySegments(formatted, rgb));
                }
            }
        }
        List<List<TooltipText.Segment>> segs = NativeChat.segments(comp);
        if (defaultRgb >= 0) {
            List<List<TooltipText.Segment>> colored = new ArrayList<>(segs.size());
            for (List<TooltipText.Segment> row : segs) {
                List<TooltipText.Segment> mapped = new ArrayList<>(row.size());
                for (TooltipText.Segment s : row) {
                    mapped.add(s.rgb() < 0 ? new TooltipText.Segment(s.text(), defaultRgb) : s);
                }
                colored.add(mapped);
            }
            return colored;
        }
        return segs;
    }

    private static List<List<TooltipText.Segment>> segmentsWithLegacy(Component comp) {
        List<List<TooltipText.Segment>> raw = NativeChat.segments(comp);
        List<List<TooltipText.Segment>> out = new ArrayList<>(raw.size());
        for (List<TooltipText.Segment> row : raw) {
            List<TooltipText.Segment> expanded = new ArrayList<>();
            for (TooltipText.Segment seg : row) {
                if (seg.text().indexOf('\u00a7') >= 0) {
                    expanded.addAll(legacySegments(seg.text(), seg.rgb() < 0 ? WHITE : seg.rgb()));
                } else {
                    expanded.add(seg);
                }
            }
            out.add(expanded);
        }
        return out;
    }

    private static List<TooltipText.Segment> legacySegments(String text, int defaultRgb) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        if (text.indexOf('\u00a7') < 0) {
            return List.of(new TooltipText.Segment(text, defaultRgb));
        }
        List<TooltipText.Segment> segs = new ArrayList<>();
        int rgb = defaultRgb;
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7' && i + 1 < text.length()) {
                char code = text.charAt(++i);
                ChatFormatting fmt = ChatFormatting.getByCode(code);
                if (fmt != null) {
                    if (buf.length() > 0) {
                        segs.add(new TooltipText.Segment(buf.toString(), rgb));
                        buf.setLength(0);
                    }
                    if (fmt == ChatFormatting.RESET) {
                        rgb = defaultRgb;
                    } else if (fmt.getColor() != null) {
                        rgb = fmt.getColor() & 0xFFFFFF;
                    }
                }
            } else {
                buf.append(c);
            }
        }
        if (buf.length() > 0) {
            segs.add(new TooltipText.Segment(buf.toString(), rgb));
        }
        return segs;
    }

    private static String stripLegacyCodes(String text) {
        if (text == null || text.indexOf('\u00a7') < 0) {
            return text == null ? "" : text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7' && i + 1 < text.length()) {
                i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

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

    private static void appendLineIfMissing(List<List<TooltipText.Segment>> lines, String text, int rgb) {
        if (text != null && !text.isBlank() && !containsPlainIgnoreCase(lines, text)) {
            lines.add(List.of(new TooltipText.Segment(text, rgb)));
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
        lines.addAll(findAttributeSectionStart(lines), filtered);
    }

    private static boolean isSlotHeader(String plain) {
        return "When in Main Hand:".equals(plain)
            || "When in Off Hand:".equals(plain)
            || "When in Either Hand:".equals(plain)
            || "When on Head:".equals(plain)
            || "When on Body:".equals(plain)
            || "When on Legs:".equals(plain)
            || "When on Feet:".equals(plain)
            || plain.startsWith("When worn as ");
    }

    private static int indexOfMainHandHeader(List<List<TooltipText.Segment>> lines) {
        for (int i = 0; i < lines.size(); i++) {
            String plain = linePlain(lines.get(i)).strip();
            if ("When in Main Hand:".equals(plain) || "When in Either Hand:".equals(plain)) {
                return i;
            }
        }
        return -1;
    }

    private static int findSlotBlockEnd(List<List<TooltipText.Segment>> lines, int slotHeaderIdx) {
        int i = slotHeaderIdx + 1;
        while (i < lines.size()) {
            String plain = linePlain(lines.get(i)).strip();
            if (plain.isEmpty() || isSlotHeader(plain) || plain.equals(APOTH_END)) {
                break;
            }
            i++;
        }
        return i;
    }

    static List<List<TooltipText.Segment>> appendUniqueDeepData(
        List<List<TooltipText.Segment>> primary, List<List<TooltipText.Segment>> deep
    ) {
        if (deep == null || deep.isEmpty()) {
            return primary;
        }
        List<List<TooltipText.Segment>> result = new ArrayList<>(primary);
        // Preserve trailing Durability: footer at the very bottom of the tooltip
        List<TooltipText.Segment> durabilityFooter = null;
        boolean hadBlankBeforeDurability = false;
        if (result.size() > 1) {
            String lastLow = linePlain(result.get(result.size() - 1)).strip().toLowerCase(Locale.ROOT);
            String labelLow = durabilityLabel().toLowerCase(Locale.ROOT);
            if (lastLow.startsWith("durability:") || lastLow.startsWith(labelLow)) {
                durabilityFooter = result.remove(result.size() - 1);
                if (result.size() > 1 && isBlankLine(result.get(result.size() - 1))) {
                    result.remove(result.size() - 1);
                    hadBlankBeforeDurability = true;
                }
            }
        }
        Set<String> seen = new HashSet<>();
        int chars = 0;
        for (List<TooltipText.Segment> line : result) {
            String plain = linePlain(line);
            chars += plain.length();
            String norm = plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            if (!norm.isEmpty()) {
                seen.add(norm);
            }
        }
        int footerLines = durabilityFooter == null ? 0 : (hadBlankBeforeDurability ? 2 : 1);
        int footerChars = durabilityFooter == null ? 0 : linePlain(durabilityFooter).length();
        for (List<TooltipText.Segment> line : deep) {
            String plain = linePlain(line);
            if (plain.isBlank()) {
                continue;
            }
            String norm = plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            if (norm.isEmpty() || !seen.add(norm)) {
                continue;
            }
            if (result.size() + footerLines >= com.spunky.chromabridge.TooltipMerge.MAX_LINES
                || chars + footerChars + plain.length() > com.spunky.chromabridge.TooltipMerge.MAX_CHARS) {
                break;
            }
            result.add(line);
            chars += plain.length();
        }
        if (durabilityFooter != null) {
            if (hadBlankBeforeDurability) {
                result.add(BLANK_LINE);
            }
            result.add(durabilityFooter);
        }
        return List.copyOf(result);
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
        if (target == null || target.isBlank()) {
            return -1;
        }
        String low = target.strip().toLowerCase(Locale.ROOT);
        for (int i = 0; i < lines.size(); i++) {
            if (linePlain(lines.get(i)).strip().toLowerCase(Locale.ROOT).equals(low)) {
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

    private static boolean invokeBoolean(Object target, String method, ItemStack arg) {
        try {
            return Boolean.TRUE.equals(target.getClass().getMethod(method, ItemStack.class).invoke(target, arg));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static double invokeDouble(Object target, String method, ItemStack arg) {
        try {
            Object val = target.getClass().getMethod(method, ItemStack.class).invoke(target, arg);
            return val instanceof Number n ? n.doubleValue() : 0.0;
        } catch (Throwable ignored) {
            return 0.0;
        }
    }

    private static int invokeInt(Object target, String method, ItemStack arg) {
        try {
            Object val = target.getClass().getMethod(method, ItemStack.class).invoke(target, arg);
            return val instanceof Number n ? n.intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean readBooleanFieldOrDefault(Object obj, String field, boolean fallback) {
        try {
            Field f = obj.getClass().getField(field);
            return f.getBoolean(obj);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    private static boolean readDeclaredBoolean(Object obj, String field, boolean fallback) {
        if (obj == null) {
            return fallback;
        }
        try {
            Field f = findField(obj.getClass(), field);
            return f != null ? f.getBoolean(obj) : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static double readDeclaredDouble(Object obj, String field) {
        if (obj == null) {
            return 0.0;
        }
        try {
            Field f = findField(obj.getClass(), field);
            Object v = f != null ? f.get(obj) : null;
            return v instanceof Number n ? n.doubleValue() : 0.0;
        } catch (Throwable ignored) {
            return 0.0;
        }
    }

    private static int readDeclaredInt(Object obj, String field) {
        if (obj == null) {
            return 0;
        }
        try {
            Field f = findField(obj.getClass(), field);
            Object v = f != null ? f.get(obj) : null;
            return v instanceof Number n ? n.intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int readIntField(Object obj, String field) {
        try {
            Field f = obj.getClass().getField(field);
            return f.getInt(obj);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static float readFloatField(Object obj, String field) {
        try {
            Field f = obj.getClass().getField(field);
            return f.getFloat(obj);
        } catch (Throwable ignored) {
            return 0.0f;
        }
    }

    private static String formatNumber(double value) {
        return ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(value);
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
}
