package com.spunky.chromabridge.forge;

import com.google.common.collect.Multimap;
import com.spunky.chromabridge.TooltipText;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.Registry;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

/**
 * Isolated, dedicated-server-safe tooltip and rarity extractors for DawnCraft (Forge 1.18.2).
 * Every hook is strictly gated behind ModList.get().isLoaded(...) and only invoked for non-Vault items.
 */
final class DawnCraft {
    record RarityResult(String name, int rgb) { }

    private static final int DARK_GRAY = 0x555555;
    private static final int GRAY = 0xAAAAAA;
    private static final int DARK_GREEN = 0x00AA00;
    private static final int DARK_AQUA = 0x00AAAA;
    private static final int DARK_RED = 0xAA0000;
    private static final int DARK_PURPLE = 0xAA00AA;
    private static final int AQUA = 0x55FFFF;
    private static final int BLUE = 0x5555FF;
    private static final int RED = 0xFF5555;
    private static final int GOLD = 0xFFAA00;
    private static final int YELLOW = 0xFFFF55;
    private static final int IRONS_UNIQUE_RGB = 0xE04124; // 14697252 in SpellBook.m_7373_

    private DawnCraft() {
    }

    private static boolean loaded(String modId) {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(modId);
    }

    static RarityResult rarity(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        try {
            RarityResult apoth = apotheosisRarity(stack);
            if (apoth != null) {
                return apoth;
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        try {
            return ironsSpellbookRarity(stack);
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
            return null;
        }
    }

    static List<List<TooltipText.Segment>> tooltipLines(ItemStack stack, Player player) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        collectIsolated(lines, "epicfight", () -> epicFightPreSlotTooltip(stack, player));
        collectIsolated(lines, "apotheosis", () -> apotheosisTooltip(stack));
        collectIsolated(lines, "irons_spellbooks", () -> ironsSpellbooksTooltip(stack));
        collectIsolated(lines, "bloodandmadness", () -> bloodAndMadnessTooltip(stack));
        collectIsolated(lines, "darksouls", () -> darkerSoulsTooltip(stack));
        collectIsolated(lines, "blue_skies", () -> blueSkiesTooltip(stack));
        collectIsolated(lines, "obscure_api", () -> obscureApiTooltip(stack));
        collectIsolated(lines, "ob_core", () -> obscuriaEssentialsTooltip(stack));
        collectIsolated(lines, "goblinsanddungeons", () -> goblinsAndDungeonsTooltip(stack));
        collectIsolated(lines, "dawncraft", () -> dawnCraftMaskTooltip(stack));
        collectIsolated(lines, "mlib", () -> majruszItemSetTooltip(stack, player));
        collectIsolated(lines, "curios", () -> curiosTooltip(stack, player));
        collectIsolated(lines, "create", () -> createTooltip(stack));
        return lines;
    }

    static List<List<TooltipText.Segment>> epicFightMainHandStats(ItemStack stack, Player player) {
        if (stack == null || stack.isEmpty() || !loaded("epicfight")) {
            return List.of();
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            Object cap = epicFightCapability(stack);
            if (cap == null) {
                return out;
            }
            Object style = epicFightStyle(cap, player);
            Map<?, ?> dmgAttrs = epicFightDamageAttributes(cap, style);
            if (dmgAttrs == null || dmgAttrs.isEmpty()) {
                return out;
            }
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> efAttrs = Class.forName(
                "yesman.epicfight.world.entity.ai.attribute.EpicFightAttributes", false, cl);
            Attribute armorNeg = resolveRegistryAttribute(efAttrs, "ARMOR_NEGATION");
            Attribute impact = resolveRegistryAttribute(efAttrs, "IMPACT");
            Attribute maxStrikes = resolveRegistryAttribute(efAttrs, "MAX_STRIKES");
            if (armorNeg != null && dmgAttrs.get(armorNeg) instanceof AttributeModifier mod) {
                double val = mod.getAmount() + attributeBaseValue(player, armorNeg);
                if (val > 0.0) {
                    out.add(List.of(new TooltipText.Segment(
                        " " + new TranslatableComponent(armorNeg.getDescriptionId(), formatNumber(val)).getString(),
                        DARK_GREEN)));
                }
            }
            if (impact != null && dmgAttrs.get(impact) instanceof AttributeModifier mod) {
                double val = mod.getAmount() + attributeBaseValue(player, impact);
                if (val > 0.0) {
                    int kb = net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                        net.minecraft.world.item.enchantment.Enchantments.KNOCKBACK, stack);
                    val *= (1.0 + 0.12 * kb);
                    out.add(List.of(new TooltipText.Segment(
                        " " + new TranslatableComponent(impact.getDescriptionId(), formatNumber(val)).getString(),
                        DARK_GREEN)));
                }
            }
            if (maxStrikes != null && dmgAttrs.get(maxStrikes) instanceof AttributeModifier mod) {
                double val = mod.getAmount() + attributeBaseValue(player, maxStrikes);
                if (val > 0.0) {
                    out.add(List.of(new TooltipText.Segment(
                        " " + new TranslatableComponent(maxStrikes.getDescriptionId(), formatNumber(val)).getString(),
                        DARK_GREEN)));
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    static List<List<TooltipText.Segment>> postAttributeLines(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        collectIsolated(out, "enchantlimiter", () -> enchantLimiterTooltip(stack));
        return out;
    }

    private static List<List<TooltipText.Segment>> enchantLimiterTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            if (!stack.isEnchantable() && !stack.isEnchanted()
                && !(stack.getItem() instanceof net.minecraft.world.item.EnchantedBookItem)) {
                return out;
            }
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> limiter = Class.forName("jackiecrazy.enchantlimiter.EnchantLimiter", false, cl);
            double used = ((Number) limiter.getMethod("getUsedEnchantPoints", ItemStack.class).invoke(null, stack)).doubleValue();
            double total = ((Number) limiter.getMethod("getTotalEnchantPoints", ItemStack.class).invoke(null, stack)).doubleValue();
            String prefix = "Enchantment Points: ";
            if (used > total) {
                out.add(List.of(
                    new TooltipText.Segment(prefix, 0xFFFFFF),
                    new TooltipText.Segment(Double.toString(used), RED),
                    new TooltipText.Segment("/" + total, 0xFFFFFF)
                ));
            } else {
                out.add(List.of(new TooltipText.Segment(prefix + used + "/" + total, 0xFFFFFF)));
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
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
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
    }

    static boolean suppressesNbtKey(String key) {
        if (key == null) {
            return false;
        }
        return switch (key) {
            case "affix_data", "ISB_spellbook", "ISB_spell", "ISB_Spells", "CustomModelData" -> true;
            default -> false;
        };
    }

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
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
            return null;
        }
    }

    static int apotheosisColorFallback(String id) {
        if (id == null) {
            return 0xFFFFFF;
        }
        return switch (id.toLowerCase(Locale.ROOT)) {
            case "common" -> 0x808080;   // 8421504
            case "uncommon" -> 0x33FF33; // 3407667
            case "rare" -> 0x5555FF;     // 5592575
            case "epic" -> 0xBB00BB;     // 12255419
            case "mythic" -> 0xED7014;
            case "ancient" -> 0xFF55FF;
            default -> 0xFFFFFF;
        };
    }

    private static RarityResult ironsSpellbookRarity(ItemStack stack) {
        if (!loaded("irons_spellbooks")) {
            return null;
        }
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> spellBookClass = Class.forName("io.redspace.ironsspellbooks.item.SpellBook", false, cl);
            if (!spellBookClass.isInstance(stack.getItem())) {
                return null;
            }
            Object unique = spellBookClass.getMethod("isUnique").invoke(stack.getItem());
            if (Boolean.TRUE.equals(unique)) {
                return new RarityResult("Unique", IRONS_UNIQUE_RGB);
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return null;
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
            return capsClass.getMethod("getEntityPatch", net.minecraft.world.entity.Entity.class, Class.class)
                .invoke(null, player, serverPatchClass);
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
            return null;
        }
    }

    private static Object epicFightStyle(Object cap, Player player) {
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> capItemClass = Class.forName("yesman.epicfight.world.capabilities.item.CapabilityItem", false, cl);
            Class<?> livingPatchClass = Class.forName(
                "yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch", false, cl);
            Object patch = epicFightPlayerPatch(player);
            try {
                Object style = capItemClass.getMethod("getStyle", livingPatchClass).invoke(cap, patch);
                if (style != null) {
                    return style;
                }
            } catch (Throwable ignored) {
            }
            var attrMapField = capItemClass.getDeclaredField("attributeMap");
            attrMapField.setAccessible(true);
            Object mapObj = attrMapField.get(cap);
            if (mapObj instanceof Map<?, ?> map && !map.isEmpty()) {
                return map.keySet().iterator().next();
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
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
            var attrMapField = capItemClass.getDeclaredField("attributeMap");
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
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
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

    private static List<List<TooltipText.Segment>> epicFightPreSlotTooltip(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            Object cap = epicFightCapability(stack);
            if (cap == null) {
                return out;
            }
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> capItemClass = Class.forName("yesman.epicfight.world.capabilities.item.CapabilityItem", false, cl);
            Class<?> styleClass = Class.forName("yesman.epicfight.world.capabilities.item.Style", false, cl);
            Object style = epicFightStyle(cap, player);
            if (style != null) {
                Object canOffhand = styleClass.getMethod("canUseOffhand").invoke(style);
                if (Boolean.FALSE.equals(canOffhand)) {
                    out.add(List.of(new TooltipText.Segment(
                        new TranslatableComponent("attribute.name.epicfight.twohanded").getString(), DARK_GRAY)));
                }
            }
            Class<?> playerPatchClass = Class.forName(
                "yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch", false, cl);
            Object patch = epicFightPlayerPatch(player);
            try {
                Object skill = capItemClass.getMethod("getInnateSkill", playerPatchClass, ItemStack.class)
                    .invoke(cap, patch, stack);
                if (skill != null) {
                    Object display = skill.getClass().getMethod("getDisplayName").invoke(skill);
                    if (display instanceof Component comp && !comp.getString().isBlank()) {
                        out.add(List.of(
                            new TooltipText.Segment("Innate Skill: ", GRAY),
                            new TooltipText.Segment(comp.getString(), GOLD)
                        ));
                    }
                }
            } catch (Throwable ignored) {
            }
            Class<?> armorCapClass = Class.forName(
                "yesman.epicfight.world.capabilities.item.ArmorCapability", false, cl);
            if (armorCapClass.isInstance(cap)) {
                for (EquipmentSlot slot : EquipmentSlot.values()) {
                    Object modsObj = capItemClass.getMethod("getAllAttributeModifiers", EquipmentSlot.class)
                        .invoke(cap, slot);
                    if (modsObj instanceof Multimap<?, ?> mods && !mods.isEmpty()) {
                        for (Map.Entry<?, ?> entry : mods.entries()) {
                            if (entry.getKey() instanceof Attribute attr
                                && entry.getValue() instanceof AttributeModifier mod
                                && mod.getAmount() != 0.0) {
                                out.add(List.of(new TooltipText.Segment(
                                    " " + formatSigned(mod.getAmount()) + " " + attributeLabel(attr), BLUE)));
                            }
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> apotheosisTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("affix_data")) {
            return out;
        }
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> affixHelper = Class.forName("shadows.apotheosis.adventure.affix.AffixHelper", false, cl);
            Object affixesObj = affixHelper.getMethod("getAffixes", ItemStack.class).invoke(null, stack);
            if (affixesObj instanceof Map<?, ?> affixes) {
                List<Component> raw = new ArrayList<>();
                Consumer<Component> collector = raw::add;
                for (Object inst : affixes.values()) {
                    if (inst != null) {
                        inst.getClass().getMethod("addInformation", Consumer.class).invoke(inst, collector);
                    }
                }
                for (Component comp : raw) {
                    if (!comp.getString().isBlank()) {
                        out.addAll(NativeChat.segments(comp));
                    }
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> socketHelper = Class.forName("shadows.apotheosis.adventure.affix.socket.SocketHelper", false, cl);
            int sockets = ((Number) socketHelper.getMethod("getSockets", ItemStack.class).invoke(null, stack)).intValue();
            if (sockets > 0) {
                Class<?> gemItem = Class.forName("shadows.apotheosis.adventure.affix.socket.GemItem", false, cl);
                Object gemsObj = socketHelper.getMethod("getGems", ItemStack.class).invoke(null, stack);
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
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> ironsSpellbooksTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> spellBookClass = Class.forName("io.redspace.ironsspellbooks.item.SpellBook", false, cl);
            if (spellBookClass.isInstance(stack.getItem())) {
                Class<?> bookDataClass = Class.forName(
                    "io.redspace.ironsspellbooks.capabilities.spellbook.SpellBookData", false, cl);
                Object bookData = bookDataClass.getMethod("getSpellBookData", ItemStack.class).invoke(null, stack);
                if (bookData != null) {
                    int slots = ((Number) bookDataClass.getMethod("getSpellSlots").invoke(bookData)).intValue();
                    if (slots > 0) {
                        out.add(List.of(new TooltipText.Segment("Spell Slots: " + slots, GRAY)));
                    }
                    Object activeSpells = bookDataClass.getMethod("getActiveInscribedSpells").invoke(bookData);
                    if (activeSpells instanceof List<?> list && !list.isEmpty()) {
                        for (Object spell : list) {
                            appendIronsSpellLine(spell, out);
                        }
                    }
                }
                return out;
            }
            Class<?> spellDataClass = Class.forName(
                "io.redspace.ironsspellbooks.capabilities.spell.SpellData", false, cl);
            if (Boolean.TRUE.equals(spellDataClass.getMethod("hasSpellData", ItemStack.class).invoke(null, stack))) {
                Class<?> scrollClass = Class.forName("io.redspace.ironsspellbooks.item.Scroll", false, cl);
                boolean isScroll = scrollClass.isInstance(stack.getItem());
                if (!isScroll) {
                    String header = Language.getInstance().has("tooltip.irons_spellbooks.imbued_tooltip")
                        ? new TranslatableComponent("tooltip.irons_spellbooks.imbued_tooltip").getString()
                        : "Imbued Spell:";
                    out.add(List.of(new TooltipText.Segment(header, GRAY)));
                }
                Object spellData = spellDataClass.getMethod("getSpellData", ItemStack.class).invoke(null, stack);
                if (spellData != null) {
                    Object spell = spellDataClass.getMethod("getSpell").invoke(spellData);
                    if (spell != null) {
                        appendIronsSpellLine(spell, out);
                    } else {
                        Object display = spellDataClass.getMethod("getDisplayName").invoke(spellData);
                        if (display instanceof Component comp && !comp.getString().isBlank()) {
                            out.addAll(NativeChat.segments(comp));
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    private static void appendIronsSpellLine(Object spell, List<List<TooltipText.Segment>> out) {
        if (spell == null) {
            return;
        }
        try {
            Object spellIdObj = spell.getClass().getMethod("getSpellId").invoke(spell);
            if (spellIdObj instanceof Number n && n.intValue() == 0) {
                return;
            }
            Object display = spell.getClass().getMethod("getDisplayName").invoke(spell);
            int rgb = AQUA;
            try {
                Object school = spell.getClass().getMethod("getSchoolType").invoke(spell);
                if (school != null) {
                    Object schoolDisplay = school.getClass().getMethod("getDisplayName").invoke(school);
                    if (schoolDisplay instanceof Component sc && sc.getStyle().getColor() != null) {
                        rgb = sc.getStyle().getColor().getValue() & 0xFFFFFF;
                    }
                }
            } catch (Throwable ignored) {
            }
            int level = ((Number) spell.getClass().getMethod("getLevel").invoke(spell)).intValue();
            String name = display instanceof Component c ? c.getString() : String.valueOf(display);
            if (!name.isBlank()) {
                out.add(List.of(new TooltipText.Segment(
                    " " + name + (level > 0 ? " " + roman(level) : ""), rgb)));
            }
            try {
                int mana = ((Number) spell.getClass().getMethod("getManaCost").invoke(spell)).intValue();
                if (mana > 0) {
                    out.add(List.of(new TooltipText.Segment("  " + mana + " Mana", AQUA)));
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
    }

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
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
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
            int level = tag != null && tag.contains("DSLevel") ? tag.getInt("DSLevel") : 0;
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
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    private static void addScaledDamageLine(
        List<List<TooltipText.Segment>> out, double value, String label, int rgb
    ) {
        double rounded = Math.round(value * 100.0) / 100.0;
        if (rounded > 0.0) {
            out.add(List.of(new TooltipText.Segment(formatNumber(rounded) + label, rgb)));
        }
    }

    private static boolean readBooleanField(Class<?> owner, Object instance, String name) {
        try {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.getBoolean(instance);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static float readFloatField(Class<?> owner, Object instance, String name) {
        try {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.getFloat(instance);
        } catch (Throwable ignored) {
            return 0.0f;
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
        String[] candidates = {
            "ability." + keyBase + "_active",
            "ability." + keyBase + "_active_line1",
            "ability." + keyBase + "_active_line2",
            "ability." + keyBase + "_passive_line1",
            "ability." + keyBase + "_passive_line2",
            "ability." + keyBase + "_line1",
            "ability." + keyBase + "_line2",
            "ability." + keyBase + "_line3"
        };
        for (String key : candidates) {
            if (lang.has(key)) {
                out.add(List.of(new TooltipText.Segment(new TranslatableComponent(key).getString(), GOLD)));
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
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return List.of();
    }

    private static List<List<TooltipText.Segment>> majruszItemSetTooltip(ItemStack stack, Player player) {
        if (player == null) {
            return List.of();
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> itemSetClass = Class.forName("com.mlib.itemsets.ItemSet", false, cl);
            Class<?> tooltipClass = Class.forName("com.mlib.itemsets.ItemSetTooltip", false, cl);
            Object setsObj = itemSetClass.getField("ITEM_SETS").get(null);
            if (!(setsObj instanceof List<?> sets) || sets.isEmpty()) {
                return out;
            }
            Method isPartOfSet = itemSetClass.getMethod("isPartOfSet", ItemStack.class);
            Method addItemList = tooltipClass.getDeclaredMethod("addItemList", List.class, itemSetClass, Player.class);
            Method addBonusList = tooltipClass.getDeclaredMethod("addBonusList", List.class, itemSetClass, Player.class);
            addItemList.setAccessible(true);
            addBonusList.setAccessible(true);
            List<Component> raw = new ArrayList<>();
            for (Object set : sets) {
                if (set != null && Boolean.TRUE.equals(isPartOfSet.invoke(set, stack))) {
                    addItemList.invoke(null, raw, set, player);
                    addBonusList.invoke(null, raw, set, player);
                }
            }
            for (Component comp : raw) {
                if (comp != null && !comp.getString().isBlank()) {
                    out.addAll(NativeChat.segments(comp));
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> blueSkiesTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> spearClass = Class.forName("com.legacy.blue_skies.items.tools.weapons.SpearItem", false, cl);
            if (spearClass.isInstance(stack.getItem())) {
                Object stick = spearClass.getMethod("getStick").invoke(stack.getItem());
                Class<?> toolUtils = Class.forName("com.legacy.blue_skies.items.util.ToolUtils", false, cl);
                float dmg = ((Number) toolUtils.getMethod("getProjectileDamage", float.class, Item.class)
                    .invoke(null, 8.0f, stick)).floatValue();
                out.add(List.of(new TooltipText.Segment(
                    new TranslatableComponent("gui.blue_skies.item.spear.when_thrown").getString(), GRAY)));
                out.add(List.of(new TooltipText.Segment(
                    new TranslatableComponent("gui.blue_skies.item.spear.thrown_damage",
                        ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(dmg)).getString(), DARK_GREEN)));
            }
            Class<?> falsiteClass = Class.forName("com.legacy.blue_skies.items.util.IFalsiteItem", false, cl);
            if (falsiteClass.isInstance(stack.getItem())
                && Boolean.TRUE.equals(falsiteClass.getMethod("isFalsiteCompatible", ItemStack.class)
                    .invoke(stack.getItem(), stack))
                && Boolean.TRUE.equals(falsiteClass.getMethod("hasUses", ItemStack.class).invoke(null, stack))) {
                int uses = ((Number) falsiteClass.getMethod("getUses", ItemStack.class).invoke(null, stack)).intValue();
                out.add(List.of(new TooltipText.Segment(
                    new TranslatableComponent("gui.blue_skies.item.falsite_uses", uses).getString(), GRAY)));
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> obscureApiTooltip(ItemStack stack) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> modules = Class.forName(
                "com.obscuria.obscureapi.world.classes.TooltipHandler$Modules", false, cl);
            List<Component> raw = new ArrayList<>();
            modules.getMethod("itemClass", ItemStack.class, List.class).invoke(null, stack, raw);
            modules.getMethod("perks", ItemStack.class, List.class).invoke(null, stack, raw);
            modules.getMethod("lore", ItemStack.class, List.class).invoke(null, stack, raw);
            for (Component comp : raw) {
                if (comp != null && !comp.getString().isBlank()) {
                    out.addAll(NativeChat.segments(comp));
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    private static List<List<TooltipText.Segment>> curiosTooltip(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            ClassLoader cl = DawnCraft.class.getClassLoader();
            Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi", false, cl);
            Object helper = curiosApi.getMethod("getCuriosHelper").invoke(null);
            Object tagsObj = helper.getClass().getMethod("getCurioTags", Item.class).invoke(helper, stack.getItem());
            if (!(tagsObj instanceof Set<?> tags) || tags.isEmpty()) {
                return out;
            }
            Class<?> slotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext", false, cl);
            Constructor<?> slotCtor = slotContextClass.getConstructor(
                String.class, LivingEntity.class, int.class, boolean.class, boolean.class);
            Method getAttrs = helper.getClass().getMethod(
                "getAttributeModifiers", slotContextClass, UUID.class, ItemStack.class);
            for (Object tagObj : tags) {
                if (!(tagObj instanceof String slotId) || slotId.isBlank()) {
                    continue;
                }
                String slotName = Language.getInstance().has("curios.identifier." + slotId)
                    ? new TranslatableComponent("curios.identifier." + slotId).getString()
                    : titleCase(slotId);
                out.add(List.of(
                    new TooltipText.Segment("Slot: ", GOLD),
                    new TooltipText.Segment(slotName, YELLOW)
                ));
                Object ctx = slotCtor.newInstance(slotId, player, 0, false, true);
                UUID uuid = UUID.nameUUIDFromBytes(("curios:" + slotId).getBytes());
                Object modsObj = getAttrs.invoke(helper, ctx, uuid, stack);
                if (modsObj instanceof Multimap<?, ?> mods && !mods.isEmpty()) {
                    String modHeader = Language.getInstance().has("curios.modifiers." + slotId)
                        ? new TranslatableComponent("curios.modifiers." + slotId).getString()
                        : "When worn as " + slotName + ":";
                    out.add(List.of(new TooltipText.Segment(modHeader, GOLD)));
                    for (Map.Entry<?, ?> entry : mods.entries()) {
                        if (entry.getKey() instanceof Attribute attr
                            && entry.getValue() instanceof AttributeModifier mod
                            && mod.getAmount() != 0.0) {
                            boolean isAdd = mod.getOperation() == AttributeModifier.Operation.ADDITION;
                            double val = isAdd ? mod.getAmount() : mod.getAmount() * 100.0;
                            String suffix = isAdd ? "" : "%";
                            out.add(List.of(new TooltipText.Segment(
                                formatSigned(val) + suffix + " " + attributeLabel(attr),
                                val > 0.0 ? BLUE : RED)));
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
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

    static String attributeLabel(Attribute attr) {
        String descId = attr.getDescriptionId();
        String translated = new TranslatableComponent(descId).getString();
        if (translated != null && !translated.isBlank() && !translated.equals(descId)) {
            return translated;
        }
        String key = descId;
        for (String prefix : new String[]{"attribute.name.generic.", "attribute.name.", "attribute."}) {
            if (key.startsWith(prefix)) {
                key = key.substring(prefix.length());
                break;
            }
        }
        if (key.contains(".")) {
            key = key.substring(key.lastIndexOf('.') + 1);
        }
        return titleCase(key);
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

    private static String formatSigned(double value) {
        return (value > 0.0 ? "+" : "") + formatNumber(value);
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
