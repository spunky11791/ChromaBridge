package com.spunky.chromabridge.fabric;

import com.spunky.chromabridge.ItemCard;
import com.spunky.chromabridge.ItemLinkResolver;
import com.spunky.chromabridge.TooltipText;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Compiled (remapped) Minecraft access for chat item links; no reflection. */
final class NativeChat {
    record AdvancementAnnouncement(String playerName, String title) { }
    record EquippedStack(ItemStack stack, String location) { }

    private static final int MAX_NODES = 4096;
    private static final int MAX_TOOLTIP_LINES = com.spunky.chromabridge.TooltipMerge.MAX_LINES;
    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private static final java.util.concurrent.atomic.AtomicInteger WARNINGS = new java.util.concurrent.atomic.AtomicInteger();

    private NativeChat() {
    }

    static List<ItemCard> cards(Component chat, String rawText, Player player) {
        List<ItemCard> linked = new ArrayList<>();
        List<ItemCard> textCards = new ArrayList<>();
        try {
            walk(chat, player, linked, textCards);
            return ItemLinkResolver.resolve(linked, texts(chat, rawText), candidates(player), textCards);
        } catch (RuntimeException | LinkageError exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Item-card extraction failed; relaying the message without a card", exception);
            return List.of();
        }
    }

    static String locale(net.minecraft.server.level.ServerPlayer player, String fallback) {
        return com.spunky.chromabridge.BridgeTranslations.selectLocale(
            java.util.Objects.requireNonNullElse(PlayerLanguages.get(player.getUUID()), fallback), fallback);
    }

    static String announcedTitle(net.minecraft.advancements.DisplayInfo display) {
        return display != null && display.shouldAnnounceChat() ? display.getTitle().getString().strip() : "";
    }

    static AdvancementAnnouncement advancementAnnouncement(Component message) {
        if (message == null || !(message.getContents() instanceof TranslatableContents translated)
            || !translated.getKey().startsWith("chat.type.advancement.")) {
            return null;
        }
        Object[] arguments = translated.getArgs();
        if (arguments.length < 2) {
            return null;
        }
        String playerName = arguments[0] instanceof Component component ? component.getString().strip() : "";
        String title = arguments[1] instanceof Component component ? component.getString().strip() : "";
        return playerName.isBlank() || title.isBlank() ? null : new AdvancementAnnouncement(playerName, title);
    }

    static String displayName(net.minecraft.server.level.ServerPlayer player) {
        return com.spunky.chromabridge.PlayerNames.display(player.getDisplayName().getString(),
            player.getGameProfile().getName());
    }

    static List<String> dump(ItemStack stack, Player player) {
        ItemCard card = card(stack, player);
        List<String> out = new ArrayList<>();
        out.add(card.title() + " [" + card.itemId() + "] x" + card.count());
        out.add("Rarity: " + card.rarityName() + String.format(" #%06X", card.rarityRgb()));
        out.addAll(java.util.Arrays.asList(card.details().split("\n")));
        return out;
    }

    static boolean hasLabel(Component chat, String rawText) {
        return ItemLinkResolver.hasLabel(texts(chat, rawText));
    }

    static String describe(Component chat, String rawText, Player player) {
        List<String> hovers = new ArrayList<>();
        Deque<Component> pending = new ArrayDeque<>();
        if (chat != null) {
            pending.add(chat);
        }
        int visited = 0;
        while (!pending.isEmpty() && visited++ < MAX_NODES) {
            Component component = pending.poll();
            HoverEvent hover = component.getStyle().getHoverEvent();
            if (hover != null) {
                hovers.add(String.valueOf(hover.getAction()));
            }
            pending.addAll(children(component));
        }
        List<String> names = new ArrayList<>();
        for (EquippedStack equipped : candidateStacks(player)) {
            names.add((equipped.location() == null ? "" : equipped.location() + "=")
                + equipped.stack().getHoverName().getString());
        }
        return "component=" + (chat == null ? "null" : chat.getClass().getName()) + ", text=\""
            + (chat == null ? "" : chat.getString()) + "\", raw=\"" + rawText + "\", hovers=" + hovers
            + ", inventory=" + names;
    }

    private static List<String> texts(Component chat, String rawText) {
        List<String> texts = new ArrayList<>();
        if (chat != null) {
            texts.add(chat.getString());
        }
        if (rawText != null) {
            texts.add(rawText);
        }
        return texts;
    }

    private static void walk(Component root, Player player, List<ItemCard> linked, List<ItemCard> textCards) {
        if (root == null) {
            return;
        }
        Deque<Component> pending = new ArrayDeque<>();
        pending.add(root);
        int visited = 0;
        while (!pending.isEmpty() && visited++ < MAX_NODES) {
            Component component = pending.pollFirst();
            HoverEvent hover = component.getStyle().getHoverEvent();
            if (hover != null) {
                if (hover.getAction() == HoverEvent.Action.SHOW_ITEM) {
                    HoverEvent.ItemStackInfo info = hover.getValue(HoverEvent.Action.SHOW_ITEM);
                    ItemStack stack = info == null ? ItemStack.EMPTY : info.getItemStack();
                    if (!stack.isEmpty()) {
                        ItemCard card = card(stack, player);
                        if (card != null) {
                            linked.add(card);
                        }
                    }
                } else if (hover.getAction() == HoverEvent.Action.SHOW_TEXT) {
                    Component tip = hover.getValue(HoverEvent.Action.SHOW_TEXT);
                    if (tip != null) {
                        String label = component.getString().strip();
                        if (label.length() > 2 && label.startsWith("[") && label.endsWith("]")) {
                            textCards.add(textCard(label, tip));
                        }
                        pending.addFirst(tip);
                    }
                }
            }
            List<Component> children = children(component);
            for (int index = children.size() - 1; index >= 0; index--) {
                pending.addFirst(children.get(index));
            }
        }
    }

    private static List<Component> children(Component component) {
        List<Component> children = new ArrayList<>();
        if (component.getContents() instanceof TranslatableContents translatable) {
            for (Object argument : translatable.getArgs()) {
                if (argument instanceof Component child) {
                    children.add(child);
                }
            }
        }
        children.addAll(component.getSiblings());
        return children;
    }

    private static List<ItemLinkResolver.Candidate> candidates(Player player) {
        List<ItemLinkResolver.Candidate> candidates = new ArrayList<>();
        for (EquippedStack equipped : candidateStacks(player)) {
            ItemStack stack = equipped.stack();
            List<String> tooltipLines = TooltipText.plain(tooltip(stack, player)).lines().toList();
            candidates.add(new ItemLinkResolver.Candidate(
                List.of(stack.getHoverName().getString(), stack.getDisplayName().getString()), tooltipLines,
                () -> card(stack, player, equipped.location())));
        }
        return candidates;
    }

    // Hand and armor slots come first so a held item wins over a same-named stack elsewhere.
    private static List<ItemStack> inventory(Player player) {
        List<ItemStack> stacks = new ArrayList<>();
        if (player == null) {
            return stacks;
        }
        stacks.add(player.getMainHandItem());
        stacks.add(player.getOffhandItem());
        stacks.addAll(player.getInventory().armor);
        stacks.addAll(player.getInventory().items);
        for (int slot = 0; slot < player.getEnderChestInventory().getContainerSize(); slot++) {
            stacks.add(player.getEnderChestInventory().getItem(slot));
        }
        player.containerMenu.slots.forEach(slot -> stacks.add(slot.getItem()));
        stacks.removeIf(ItemStack::isEmpty);
        return stacks;
    }

    static List<EquippedStack> candidateStacks(Player player) {
        List<EquippedStack> equipped = new ArrayList<>();
        java.util.Set<ItemStack> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (ItemStack stack : inventory(player)) {
            if (seen.add(stack)) {
                equipped.add(new EquippedStack(stack, null));
            }
        }
        if (player != null && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("trinkets")) {
            appendAccessories(equipped, seen, player);
        }
        return List.copyOf(equipped);
    }

    private static void appendAccessories(List<EquippedStack> equipped, java.util.Set<ItemStack> seen, Player player) {
        try {
            for (EquippedStack accessory : TrinketLinks.equipped(player)) {
                if (seen.add(accessory.stack())) {
                    equipped.add(accessory);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            if (WARNINGS.getAndIncrement() < 10) {
                LOGGER.log(System.Logger.Level.WARNING, "Trinkets item-link lookup unavailable", failure);
            }
        }
    }

    static ItemCard card(ItemStack stack, Player player) {
        return card(stack, player, null);
    }

    private static ItemCard card(ItemStack stack, Player player, String location) {
        ItemInspector.Inspection inspection = ItemInspector.inspect(stack, player);
        String id = "unknown:item";
        try {
            id = String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        } catch (Throwable exception) {
            warn("id", stack, exception);
        }
        List<List<TooltipText.Segment>> lines = new ArrayList<>(inspection.lines());
        if (location != null) {
            lines.add(List.of(new TooltipText.Segment(location, 0xAAAAAA)));
        }
        return new ItemCard(inspection.name().getString().strip(), id, stack.getCount(), inspection.rarityName(),
            inspection.rgb(), List.of(), TooltipText.plain(lines), TooltipText.ansi(lines));
    }

    static void warn(String part, ItemStack stack, Throwable failure) {
        if (WARNINGS.getAndIncrement() < 10) {
            LOGGER.log(System.Logger.Level.WARNING,
                "Item card " + part + " unavailable for " + stack.getItem() + "; continuing with what could be read", failure);
        }
    }

    private static ItemCard textCard(String label, Component tip) {
        List<List<TooltipText.Segment>> lines = segments(tip);
        int rgb = lines.isEmpty() || lines.get(0).isEmpty() ? 0xFFFFFF : Math.max(0, lines.get(0).get(0).rgb());
        return new ItemCard(label.substring(1, label.length() - 1).strip(), "chat:hover", 1, "", rgb,
            List.of(), TooltipText.plain(lines), TooltipText.ansi(lines));
    }

    static List<List<TooltipText.Segment>> tooltip(ItemStack stack, Player player) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        try {
            for (Component line : stack.getTooltipLines(player, TooltipFlag.Default.NORMAL)) {
                lines.addAll(segments(line));
                if (lines.size() >= MAX_TOOLTIP_LINES) {
                    return new ArrayList<>(lines.subList(0, MAX_TOOLTIP_LINES));
                }
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
            // Some mods hook ItemTooltipCallback with client-only classes; fall back to Item.appendHoverText directly.
            warn("tooltip", stack, failure);
            appendHoverTextFallback(stack, player, lines);
        }
        if (lines.size() <= 1) {
            appendHoverTextFallback(stack, player, lines);
        }
        return lines;
    }

    private static void appendHoverTextFallback(ItemStack stack, Player player, List<List<TooltipText.Segment>> lines) {
        List<Component> raw = new ArrayList<>();
        try {
            stack.getItem().appendHoverText(stack, player == null ? null : player.level(), raw, TooltipFlag.Default.NORMAL);
        } catch (Throwable inner) {
            if (inner instanceof VirtualMachineError vme) {
                throw vme;
            }
            warn("appendHoverText", stack, inner);
        }
        for (Component line : raw) {
            String plain = line.getString().strip();
            if (plain.contains("Hold [Shift] for Summary")
                || plain.contains("(Hold Left Alt for details)")
                || plain.equalsIgnoreCase("Hold SHIFT for details")
                || plain.equalsIgnoreCase("Hold CTRL for details")) {
                continue;
            }
            lines.addAll(segments(line));
            if (lines.size() >= MAX_TOOLTIP_LINES) {
                return;
            }
        }
    }

    static List<List<TooltipText.Segment>> standardDataFallback(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null) {
            return lines;
        }
        try {
            net.minecraft.nbt.CompoundTag display = tag.getCompound("display");
            net.minecraft.nbt.ListTag lore = display.getList("Lore", net.minecraft.nbt.Tag.TAG_STRING);
            for (int index = 0; index < lore.size(); index++) {
                String json = lore.getString(index);
                Component component = Component.Serializer.fromJson(json);
                lines.addAll(segments(component == null ? Component.literal(json) : component));
            }
        } catch (RuntimeException | LinkageError exception) {
            warn("lore", stack, exception);
        }
        if (tag.getBoolean("Unbreakable")) {
            lines.add(List.of(new TooltipText.Segment("Unbreakable", 0x55FFFF)));
        }
        return lines;
    }

    private static List<TooltipText.Segment> advancedNetheriteLine(String key, int rgb) {
        return List.of(new TooltipText.Segment(Component.translatable(key).getString().replace("%s", "+"), rgb));
    }

    static List<List<TooltipText.Segment>> advancedNetheriteFallback(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"advancednetherite".equals(id.getNamespace())) {
            return List.of();
        }
        String path = id.getPath();
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        if (path.endsWith("_sword")) {
            if (path.contains("iron")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.sword.additional_phantom_mob_drop", 0xAAAAAA));
            } else if (path.contains("gold")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.sword.additional_piglin_mob_drop", 0xFFAA00));
            } else if (path.contains("emerald")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.sword.additional_zombified_piglin_mob_drop", 0xFFAA00));
            } else if (path.contains("diamond")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.sword.additional_piglin_mob_drop", 0xFFAA00));
                out.add(advancedNetheriteLine("tooltip.advancednetherite.sword.additional_zombified_piglin_mob_drop", 0xFFAA00));
                out.add(advancedNetheriteLine("tooltip.advancednetherite.sword.additional_enderman_mob_drop", 0x00AA00));
            }
        } else if (path.endsWith("_pickaxe")) {
            if (path.contains("iron")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.pickaxe.additional_iron_drop", 0xAAAAAA));
            } else if (path.contains("gold")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.pickaxe.additional_gold_drop", 0xFFAA00));
            } else if (path.contains("emerald")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.pickaxe.additional_emerald_drop", 0x00AA00));
            } else if (path.contains("diamond")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.pickaxe.additional_diamond_drop", 0x55FFFF));
            }
        } else if (path.endsWith("_hoe")) {
            out.add(advancedNetheriteLine("tooltip.advancednetherite.hoe.additional_crop_drops", 0x00AA00));
        } else if (path.endsWith("_helmet") || path.endsWith("_chestplate") || path.endsWith("_leggings") || path.endsWith("_boots")) {
            if (path.contains("iron")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.armor.phantom_passive", 0xAAAAAA));
            } else if (path.contains("gold")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.armor.piglin_passive", 0xFFAA00));
            } else if (path.contains("emerald")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.armor.enderman_passive", 0x00AA00));
            } else if (path.contains("diamond")) {
                out.add(advancedNetheriteLine("tooltip.advancednetherite.armor.enderman_passive", 0x00AA00));
                out.add(advancedNetheriteLine("tooltip.advancednetherite.armor.piglin_passive", 0xFFAA00));
                out.add(advancedNetheriteLine("tooltip.advancednetherite.armor.phantom_passive", 0xAAAAAA));
            }
        }
        return out;
    }

    static List<List<TooltipText.Segment>> artifactsFallback(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"artifacts".equals(id.getNamespace())) {
            return List.of();
        }
        String path = id.getPath();
        var lang = net.minecraft.locale.Language.getInstance();
        List<String> keys = new ArrayList<>();
        String base = "artifacts.tooltip.item." + path;
        if (lang.has(base)) {
            keys.add(base);
        }
        String[] suffixes = {
            ".movement_speed", ".step_height", ".fall_damage", ".jump_height",
            ".drinking", ".eating", ".mining_speed", ".constant", ".not_consumed",
            ".swimming", ".fire_resistance", ".strike_chance", ".full",
            ".single_level", ".1", ".2", ".3"
        };
        String effectiveBase = switch (path) {
            case "novelty_drinking_hat", "plastic_drinking_hat" -> "artifacts.tooltip.item.drinking_hat";
            default -> base;
        };
        for (String suffix : suffixes) {
            String candidate = effectiveBase + suffix;
            if (lang.has(candidate) && !keys.contains(candidate)) {
                keys.add(candidate);
            }
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        for (String key : keys) {
            out.add(List.of(new TooltipText.Segment(Component.translatable(key).getString(), 0xAAAAAA)));
        }
        return out;
    }

    static List<List<TooltipText.Segment>> prominentArmorSetFallback(ItemStack stack) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("prominent")) {
            return List.of();
        }
        try {
            Class<?> bonusesClass = Class.forName("elocindev.prominent.primordial.ArmorSetBonuses",
                false, NativeChat.class.getClassLoader());
            @SuppressWarnings("unchecked")
            var opt = (java.util.Optional<?>) bonusesClass.getMethod("definitionFor", ItemStack.class).invoke(null, stack);
            if (opt == null || opt.isEmpty()) {
                return List.of();
            }
            Object def = opt.get();
            @SuppressWarnings("unchecked")
            List<?> tiers = (List<?>) def.getClass().getMethod("resolveTiers", String.class).invoke(def, (Object) null);
            if (tiers == null || tiers.isEmpty()) {
                return List.of();
            }
            List<List<TooltipText.Segment>> out = new ArrayList<>();
            for (Object tier : tiers) {
                Object title = tier.getClass().getMethod("title").invoke(tier);
                if (title instanceof Component comp) {
                    out.add(List.of(new TooltipText.Segment(comp.getString(), 0xEC7E41)));
                }
                Object descLines = tier.getClass().getMethod("description").invoke(tier);
                if (descLines instanceof List<?> list) {
                    for (Object line : list) {
                        if (line instanceof Component comp) {
                            out.add(List.of(new TooltipText.Segment(" " + comp.getString(), 0xFFB489)));
                        }
                    }
                }
            }
            return out;
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return List.of();
    }

    static List<List<TooltipText.Segment>> betterCombatFallback(ItemStack stack) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("bettercombat")) {
            return List.of();
        }
        try {
            Class<?> registry = Class.forName("net.bettercombat.logic.WeaponRegistry", false, NativeChat.class.getClassLoader());
            Object attrs = registry.getMethod("getAttributes", ItemStack.class).invoke(null, stack);
            if (attrs != null && Boolean.TRUE.equals(attrs.getClass().getMethod("isTwoHanded").invoke(attrs))) {
                return List.of(List.of(new TooltipText.Segment(
                    Component.translatable("item.held.two_handed").getString(), 0xAAAAAA)));
            }
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return List.of();
    }

    static List<List<TooltipText.Segment>> spellEngineContainerFallback(ItemStack stack) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("spell_engine")) {
            return List.of();
        }
        try {
            Class<?> helper = Class.forName("net.spell_engine.internals.SpellContainerHelper", false, NativeChat.class.getClassLoader());
            Object container = helper.getMethod("containerFromItemStack", ItemStack.class).invoke(null, stack);
            if (container == null || !Boolean.TRUE.equals(container.getClass().getMethod("isValid").invoke(container))) {
                return List.of();
            }
            boolean isProxy = container.getClass().getField("is_proxy").getBoolean(container);
            @SuppressWarnings("unchecked")
            List<String> spellIds = (List<String>) container.getClass().getField("spell_ids").get(container);
            List<List<TooltipText.Segment>> out = new ArrayList<>();
            if (isProxy) {
                out.add(List.of(new TooltipText.Segment(
                    Component.translatable("spell.tooltip.host.proxy.spell").getString(), 0xAAAAAA)));
            }
            if (spellIds != null && !spellIds.isEmpty()) {
                out.add(List.of(new TooltipText.Segment(
                    Component.translatable(isProxy ? "spell.tooltip.host.additional" : "spell.tooltip.host.list.spell").getString(),
                    0xAAAAAA)));
                for (int i = 0; i < spellIds.size(); i++) {
                    String rawId = spellIds.get(i);
                    String name = formatSpellName(rawId);
                    if (!isProxy && i == 0) {
                        name = name + " " + Component.translatable("spell.group.primary").getString();
                    }
                    out.add(List.of(new TooltipText.Segment(" " + name, 0xFFAA00)));
                    appendSpellDetails(rawId, stack, out);
                }
            }
            return out;
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return List.of();
    }

    private static String formatSpellName(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return "";
        }
        int colon = rawId.indexOf(':');
        if (colon > 0) {
            String key = "spell." + rawId.substring(0, colon) + "." + rawId.substring(colon + 1) + ".name";
            if (net.minecraft.locale.Language.getInstance().has(key)) {
                return Component.translatable(key).getString();
            }
        }
        String path = colon >= 0 ? rawId.substring(colon + 1) : rawId;
        StringBuilder sb = new StringBuilder();
        for (String word : path.replace('_', ' ').replace('/', ' ').split("\\s+")) {
            if (!word.isEmpty()) {
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return sb.toString();
    }

    private static void appendSpellDetails(String rawId, ItemStack stack, List<List<TooltipText.Segment>> out) {
        if (rawId == null || rawId.isBlank()) {
            return;
        }
        int colon = rawId.indexOf(':');
        if (colon <= 0) {
            return;
        }
        String ns = rawId.substring(0, colon);
        String path = rawId.substring(colon + 1);
        var lang = net.minecraft.locale.Language.getInstance();
        String descKey = "spell." + ns + "." + path + ".description";
        String desc = lang.has(descKey) ? Component.translatable(descKey).getString() : "";
        try {
            Class<?> registryClass = Class.forName("net.spell_engine.internals.SpellRegistry", false, NativeChat.class.getClassLoader());
            Class<?> spellClass = Class.forName("net.spell_engine.api.spell.Spell", false, NativeChat.class.getClassLoader());
            Class<?> helperClass = Class.forName("net.spell_engine.internals.SpellHelper", false, NativeChat.class.getClassLoader());
            var rl = new net.minecraft.resources.ResourceLocation(ns, path);
            Object spell = registryClass.getMethod("getSpell", net.minecraft.resources.ResourceLocation.class).invoke(null, rl);
            if (spell != null) {
                if (!desc.isEmpty()) {
                    float range = spellClass.getField("range").getFloat(spell);
                    if (range > 0.0f) {
                        desc = desc.replace("{range}", formatSpellNum(range));
                    }
                    Object cast = spellClass.getField("cast").get(spell);
                    if (cast != null) {
                        float dur = cast.getClass().getField("duration").getFloat(cast);
                        if (dur > 0.0f) {
                            desc = desc.replace("{duration}", formatSpellNum(dur));
                        }
                    }
                    Object areaImpact = spellClass.getField("area_impact").get(spell);
                    if (areaImpact != null) {
                        float rad = areaImpact.getClass().getField("radius").getFloat(areaImpact);
                        if (rad > 0.0f) {
                            desc = desc.replace("{impact_range}", formatSpellNum(rad));
                        }
                    }
                    desc = substituteSpellImpacts(desc, spell, spellClass, stack);
                    out.add(List.of(new TooltipText.Segment("  " + desc, 0xAAAAAA)));
                }
                boolean instant = Boolean.TRUE.equals(helperClass.getMethod("isInstant", spellClass).invoke(null, spell));
                if (instant) {
                    out.add(List.of(new TooltipText.Segment("  " + Component.translatable("spell.tooltip.cast_instant").getString(), 0x00AA00)));
                } else {
                    float castDur = ((Number) helperClass.getMethod("getCastDuration",
                        net.minecraft.world.entity.LivingEntity.class, spellClass, ItemStack.class).invoke(null, null, spell, stack)).floatValue();
                    if (castDur > 0.0f) {
                        String key = castDur == 1.0f ? "spell.tooltip.cast_time" : "spell.tooltip.cast_time.plural";
                        out.add(List.of(new TooltipText.Segment(
                            "  " + Component.translatable(key).getString().replace("{duration}", formatSpellNum(castDur)), 0x00AA00)));
                    }
                }
                float cd = ((Number) helperClass.getMethod("getCooldownDuration",
                    net.minecraft.world.entity.LivingEntity.class, spellClass, ItemStack.class).invoke(null, null, spell, stack)).floatValue();
                if (cd > 0.0f) {
                    Object cost = spellClass.getField("cost").get(spell);
                    boolean prop = cost != null && cost.getClass().getField("cooldown_proportional").getBoolean(cost);
                    if (prop) {
                        out.add(List.of(new TooltipText.Segment("  " + Component.translatable("spell.tooltip.cooldown.proportional").getString(), 0x00AA00)));
                    } else {
                        String key = cd == 1.0f ? "spell.tooltip.cooldown" : "spell.tooltip.cooldown.plural";
                        out.add(List.of(new TooltipText.Segment(
                            "  " + Component.translatable(key).getString().replace("{duration}", formatSpellNum(cd)), 0x00AA00)));
                    }
                }
                Object cost = spellClass.getField("cost").get(spell);
                if (cost != null) {
                    Object itemIdObj = cost.getClass().getField("item_id").get(cost);
                    if (itemIdObj instanceof String itemId && !itemId.isEmpty()) {
                        var itemRl = net.minecraft.resources.ResourceLocation.tryParse(itemId);
                        var costItem = itemRl == null ? null : BuiltInRegistries.ITEM.get(itemRl);
                        if (costItem != null && costItem != net.minecraft.world.item.Items.AIR) {
                            String itemName = Component.translatable(costItem.getDescriptionId()).getString();
                            out.add(List.of(new TooltipText.Segment(
                                "  " + Component.translatable("spell.tooltip.ammo").getString().replace("{item}", itemName), 0x55FF55)));
                        }
                    }
                }
                return;
            }
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        if (!desc.isEmpty()) {
            out.add(List.of(new TooltipText.Segment("  " + desc, 0xAAAAAA)));
        }
    }

    private static String substituteSpellImpacts(String desc, Object spell, Class<?> spellClass, ItemStack stack) {
        try {
            Object spellSchool = spellClass.getField("school").get(spell);
            Object impactsObj = spellClass.getField("impact").get(spell);
            if (!(impactsObj instanceof Object[] impacts) || impacts.length == 0) {
                return desc;
            }
            List<Double> damages = new ArrayList<>();
            List<Double> heals = new ArrayList<>();
            for (Object impact : impacts) {
                if (impact == null) {
                    continue;
                }
                Object impactSchool = impact.getClass().getField("school").get(impact);
                if (impactSchool == null) {
                    impactSchool = spellSchool;
                }
                Object action = impact.getClass().getField("action").get(impact);
                if (action == null) {
                    continue;
                }
                float minPower = action.getClass().getField("min_power").getFloat(action);
                double basePower = Math.max(itemSchoolPower(stack, impactSchool), minPower);
                Object typeObj = action.getClass().getField("type").get(action);
                String typeName = typeObj == null ? "" : typeObj.toString();
                if ("DAMAGE".equals(typeName)) {
                    Object dmg = action.getClass().getField("damage").get(action);
                    if (dmg != null) {
                        float coeff = dmg.getClass().getField("spell_power_coefficient").getFloat(dmg);
                        damages.add(basePower * coeff);
                    }
                } else if ("HEAL".equals(typeName)) {
                    Object heal = action.getClass().getField("heal").get(action);
                    if (heal != null) {
                        float coeff = heal.getClass().getField("spell_power_coefficient").getFloat(heal);
                        heals.add(basePower * coeff);
                    }
                } else if ("STATUS_EFFECT".equals(typeName)) {
                    Object se = action.getClass().getField("status_effect").get(action);
                    if (se != null) {
                        int amp = se.getClass().getField("amplifier").getInt(se) + 1;
                        float dur = se.getClass().getField("duration").getFloat(se);
                        desc = desc.replace("{effect_amplifier}", Integer.toString(amp))
                            .replace("{effect_duration}", formatSpellNum(dur));
                    }
                } else if ("TELEPORT".equals(typeName)) {
                    Object tp = action.getClass().getField("teleport").get(action);
                    if (tp != null) {
                        Object fwd = tp.getClass().getField("forward").get(tp);
                        if (fwd != null) {
                            float dist = fwd.getClass().getField("distance").getFloat(fwd);
                            desc = desc.replace("{teleport_distance}", formatSpellNum(dist));
                        }
                    }
                }
            }
            desc = replaceSpellTokenList(desc, "damage", damages);
            desc = replaceSpellTokenList(desc, "heal", heals);
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return desc;
    }

    private static double itemSchoolPower(ItemStack stack, Object school) {
        if (school == null) {
            return 0.0;
        }
        try {
            Object attrObj = school.getClass().getField("attribute").get(school);
            if (!(attrObj instanceof net.minecraft.world.entity.ai.attributes.Attribute targetAttr)) {
                return 0.0;
            }
            double total = "attribute.name.generic.attack_damage".equals(targetAttr.getDescriptionId()) ? 1.0 : 0.0;
            for (net.minecraft.world.entity.EquipmentSlot slot : new net.minecraft.world.entity.EquipmentSlot[] {
                net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.entity.EquipmentSlot.OFFHAND
            }) {
                var mods = stack.getAttributeModifiers(slot);
                if (mods.isEmpty()) {
                    mods = stack.getItem().getDefaultAttributeModifiers(slot);
                }
                for (var entry : mods.get(targetAttr)) {
                    if (entry.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION) {
                        total += entry.getAmount();
                    }
                }
                if (total > 0.0 && slot == net.minecraft.world.entity.EquipmentSlot.MAINHAND) {
                    break;
                }
            }
            return total;
        } catch (Throwable ignored) {
            return 0.0;
        }
    }

    private static String replaceSpellTokenList(String desc, String token, List<Double> values) {
        if (values.isEmpty()) {
            return desc;
        }
        boolean indexed = values.size() > 1;
        for (int i = 0; i < values.size(); i++) {
            String key = indexed ? "{" + token + "_" + (i + 1) + "}" : "{" + token + "}";
            desc = desc.replace(key, formatSpellNum(values.get(i).floatValue()));
        }
        return desc;
    }

    private static String formatSpellNum(float value) {
        if (Math.abs(value - Math.round(value)) < 0.001f) {
            return Integer.toString(Math.round(value));
        }
        return ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(value);
    }

    private static String formatAePower(double value) {
        String[] units = {"k", "M", "G", "T", "P", "E", "Z", "Y"};
        String unit = "";
        int idx = 0;
        while (value > 1000.0 && idx < units.length) {
            value /= 1000.0;
            unit = units[idx++];
        }
        return new java.text.DecimalFormat("#.##").format(value) + unit;
    }

    static List<List<TooltipText.Segment>> ae2Fallback(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"ae2".equals(id.getNamespace())) {
            return List.of();
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            var item = stack.getItem();
            Class<?> poweredClass = Class.forName("appeng.items.tools.powered.powersink.AEBasePoweredItem",
                false, item.getClass().getClassLoader());
            if (poweredClass.isInstance(item)) {
                double cur = ((Number) poweredClass.getMethod("getAECurrentPower", ItemStack.class).invoke(item, stack)).doubleValue();
                double max = ((Number) poweredClass.getMethod("getAEMaxPower", ItemStack.class).invoke(item, stack)).doubleValue();
                if (max > 0.0) {
                    int pct = (int) Math.round(100.0 * cur / max);
                    out.add(List.of(
                        new TooltipText.Segment("Stored Energy: ", 0xAAAAAA),
                        new TooltipText.Segment(formatAePower(cur) + "/" + formatAePower(max) + " AE (" + pct + "%)", 0x55FFFF)
                    ));
                }
            }
            Class<?> wirelessClass = Class.forName("appeng.items.tools.powered.WirelessTerminalItem",
                false, item.getClass().getClassLoader());
            if (wirelessClass.isInstance(item)) {
                Object linkedPos = wirelessClass.getMethod("getLinkedPosition", ItemStack.class).invoke(item, stack);
                boolean linked = linkedPos != null;
                out.add(List.of(new TooltipText.Segment(linked ? "Linked" : "Unlinked", linked ? 0x55FF55 : 0xFF5555)));
            }
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    static List<List<TooltipText.Segment>> createTooltipFallback(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"create".equals(id.getNamespace())) {
            return List.of();
        }
        var lang = net.minecraft.locale.Language.getInstance();
        String base = "item." + id.getNamespace() + "." + id.getPath() + ".tooltip";
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        if (lang.has(base + ".summary")) {
            out.add(List.of(new TooltipText.Segment(
                Component.translatable(base + ".summary").getString().replace("_", ""), 0xAAAAAA)));
        }
        for (int i = 1; i <= 4; i++) {
            if (lang.has(base + ".condition" + i)) {
                out.add(List.of(new TooltipText.Segment(
                    Component.translatable(base + ".condition" + i).getString().replace("_", ""), 0xAAAAAA)));
            }
            if (lang.has(base + ".behaviour" + i)) {
                out.add(List.of(new TooltipText.Segment(
                    " " + Component.translatable(base + ".behaviour" + i).getString().replace("_", ""), 0xFFAA00)));
            }
        }
        return out;
    }

    static List<List<TooltipText.Segment>> spellBookFallback(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !id.getPath().endsWith("_spell_book")) {
            return List.of();
        }
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag != null && tag.contains("spell_container", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return List.of();
        }
        return List.of(
            List.of(new TooltipText.Segment("Slot: ", 0xAAAAAA), new TooltipText.Segment("Spell Book", 0x5555FF)),
            List.of(new TooltipText.Segment("Spells:", 0xAAAAAA)),
            List.of(new TooltipText.Segment("(Use Spell Binding Table to add spells)", 0xAAAAAA))
        );
    }

    static String zenithRarityPath(ItemStack stack) {
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("affix_data", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return null;
        }
        String rarity = tag.getCompound("affix_data").getString("rarity");
        return rarity.isBlank() ? null : rarity;
    }

    static List<List<TooltipText.Segment>> containerSummary(ItemStack stack) {
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("BlockEntityTag", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return List.of();
        }
        net.minecraft.nbt.CompoundTag blockEntity = tag.getCompound("BlockEntityTag");
        if (!blockEntity.contains("Items", net.minecraft.nbt.Tag.TAG_LIST)) {
            return List.of();
        }
        net.minecraft.nbt.ListTag items = blockEntity.getList("Items", net.minecraft.nbt.Tag.TAG_COMPOUND);
        java.util.Map<String, String> names = new java.util.LinkedHashMap<>();
        java.util.Map<String, Long> counts = new java.util.LinkedHashMap<>();
        for (int index = 0; index < Math.min(items.size(), 64); index++) {
            ItemStack contained = ItemStack.of(items.getCompound(index));
            if (contained.isEmpty()) {
                continue;
            }
            String id = String.valueOf(BuiltInRegistries.ITEM.getKey(contained.getItem()));
            String itemName = contained.getHoverName().getString().strip();
            if (itemName.isBlank()) {
                itemName = id;
            }
            names.putIfAbsent(id, itemName.length() > 48 ? itemName.substring(0, 48) : itemName);
            counts.merge(id, (long) contained.getCount(), Long::sum);
        }
        if (counts.isEmpty()) {
            return List.of();
        }
        StringBuilder summary = new StringBuilder();
        int displayed = 0;
        for (var entry : counts.entrySet()) {
            if (displayed >= 6) {
                summary.append(", …");
                break;
            }
            String part = entry.getValue() + " × " + names.get(entry.getKey());
            if (summary.length() + part.length() + (summary.isEmpty() ? 0 : 2) > 440) {
                summary.append(", …");
                break;
            }
            if (!summary.isEmpty()) {
                summary.append(", ");
            }
            summary.append(part);
            displayed++;
        }
        return List.of(List.of(new TooltipText.Segment(summary.toString(), 0xFFFFFF)));
    }

    private static final java.util.UUID BASE_ATTACK_DAMAGE_UUID =
        java.util.UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final java.util.UUID BASE_ATTACK_SPEED_UUID =
        java.util.UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");

    private static int attributeSortOrder(String descriptionId) {
        return switch (descriptionId) {
            case "attribute.name.generic.attack_speed", "attribute.name.generic.armor" -> 0;
            case "attribute.name.generic.attack_damage", "attribute.name.generic.armor_toughness" -> 1;
            case "attribute.name.generic.attack_range", "attribute.name.generic.knockback_resistance" -> 2;
            default -> 10;
        };
    }

    private static double betterCombatAttackRange(ItemStack stack) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("bettercombat")) {
            return 0.0;
        }
        try {
            Class<?> registry = Class.forName("net.bettercombat.logic.WeaponRegistry", false, NativeChat.class.getClassLoader());
            Object attrs = registry.getMethod("getAttributes", ItemStack.class).invoke(null, stack);
            if (attrs != null) {
                return ((Number) attrs.getClass().getMethod("attackRange").invoke(attrs)).doubleValue();
            }
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return 0.0;
    }

    static List<List<TooltipText.Segment>> attributeLines(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        try {
            for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                var modifiers = stack.getAttributeModifiers(slot);
                if (modifiers.isEmpty()) {
                    modifiers = stack.getItem().getDefaultAttributeModifiers(slot);
                }
                if (modifiers.isEmpty()) {
                    continue;
                }
                List<java.util.Map.Entry<net.minecraft.world.entity.ai.attributes.Attribute,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier>> sorted = new ArrayList<>(modifiers.entries());
                sorted.sort(java.util.Comparator.comparingInt(e -> attributeSortOrder(e.getKey().getDescriptionId())));
                List<List<TooltipText.Segment>> slotLines = formatModifierEntries(sorted, stack);
                if (!slotLines.isEmpty()) {
                    if (slot == net.minecraft.world.entity.EquipmentSlot.MAINHAND) {
                        double bcRange = betterCombatAttackRange(stack);
                        if (bcRange > 0.0) {
                            int insertAt = 0;
                            while (insertAt < slotLines.size() && (
                                TooltipText.plain(List.of(slotLines.get(insertAt))).contains("Attack Speed")
                                    || TooltipText.plain(List.of(slotLines.get(insertAt))).contains("Attack Damage"))) {
                                insertAt++;
                            }
                            String rangeLabel = net.minecraft.locale.Language.getInstance().getOrDefault("attribute.name.generic.attack_range");
                            slotLines.add(insertAt, List.of(new TooltipText.Segment(
                                " " + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(bcRange) + " " + rangeLabel, 0x00AA00)));
                        }
                        if (stack.getItem() instanceof net.minecraft.world.item.DiggerItem digger
                            && digger.getTier().getSpeed() > 0.0f) {
                            slotLines.add(List.of(new TooltipText.Segment(
                                " " + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(digger.getTier().getSpeed()) + " Mining Speed", 0x00AA00)));
                        }
                    }
                    lines.add(List.of(new TooltipText.Segment(slotHeader(slot), 0xAAAAAA)));
                    lines.addAll(slotLines);
                }
            }
        } catch (Throwable exception) {
            if (exception instanceof VirtualMachineError vme) {
                throw vme;
            }
            warn("attributes", stack, exception);
        }
        return lines;
    }

    private static boolean isZenithPercentAttribute(net.minecraft.world.entity.ai.attributes.Attribute attribute) {
        String descId = attribute.getDescriptionId();
        if ("attribute.name.generic.knockback_resistance".equals(descId)
            || "attribute.name.generic.movement_speed".equals(descId)
            || descId.endsWith("swim_speed")) {
            return true;
        }
        try {
            Class<?> percentClass = Class.forName("dev.shadowsoffire.attributeslib.impl.PercentBasedAttribute",
                false, NativeChat.class.getClassLoader());
            return percentClass.isInstance(attribute);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean isZenithBooleanAttribute(net.minecraft.world.entity.ai.attributes.Attribute attribute) {
        try {
            Class<?> boolClass = Class.forName("dev.shadowsoffire.attributeslib.impl.BooleanAttribute",
                false, NativeChat.class.getClassLoader());
            return boolClass.isInstance(attribute);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private static String resolveAttributeName(net.minecraft.world.entity.ai.attributes.Attribute attribute) {
        String descId = attribute.getDescriptionId();
        if ("attribute.name.spell_power.healing".equals(descId)
            && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("prominent")) {
            return "Holy Power";
        }
        return net.minecraft.locale.Language.getInstance().getOrDefault(descId);
    }

    static List<List<TooltipText.Segment>> formatModifierEntries(
        java.util.Collection<java.util.Map.Entry<net.minecraft.world.entity.ai.attributes.Attribute,
            net.minecraft.world.entity.ai.attributes.AttributeModifier>> entries,
        ItemStack stack
    ) {
        java.util.Map<net.minecraft.world.entity.ai.attributes.Attribute,
            List<net.minecraft.world.entity.ai.attributes.AttributeModifier>> grouped = new java.util.LinkedHashMap<>();
        for (var entry : entries) {
            if (entry.getValue().getAmount() != 0.0) {
                grouped.computeIfAbsent(entry.getKey(), ignored -> new ArrayList<>()).add(entry.getValue());
            }
        }
        List<List<TooltipText.Segment>> slotLines = new ArrayList<>();
        for (var group : grouped.entrySet()) {
            var attribute = group.getKey();
            var mods = group.getValue();
            net.minecraft.world.entity.ai.attributes.AttributeModifier baseMod = null;
            for (var mod : mods) {
                if (mod.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION
                    && (BASE_ATTACK_DAMAGE_UUID.equals(mod.getId()) || BASE_ATTACK_SPEED_UUID.equals(mod.getId()))) {
                    baseMod = mod;
                    break;
                }
            }
            String attrName = resolveAttributeName(attribute);
            if (baseMod != null) {
                boolean isAttackDamage = BASE_ATTACK_DAMAGE_UUID.equals(baseMod.getId());
                double baseVal = isAttackDamage ? 1.0 : 4.0;
                boolean modified = false;
                for (var mod : mods) {
                    if (mod.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION) {
                        baseVal += mod.getAmount();
                        if (mod != baseMod) {
                            modified = true;
                        }
                    }
                }
                double total = baseVal;
                for (var mod : mods) {
                    if (mod.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_BASE) {
                        total += mod.getAmount() * baseVal;
                        modified = true;
                    }
                }
                for (var mod : mods) {
                    if (mod.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL) {
                        total *= (1.0 + mod.getAmount());
                        modified = true;
                    }
                }
                if (isAttackDamage) {
                    int sharpness = EnchantmentHelper.getItemEnchantmentLevel(
                        net.minecraft.world.item.enchantment.Enchantments.SHARPNESS, stack);
                    if (sharpness > 0) {
                        total += 0.5 * sharpness + 0.5;
                        modified = true;
                    }
                }
                int color = modified ? 0xFFAA00 : 0x00AA00;
                slotLines.add(List.of(new TooltipText.Segment(
                    " " + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(total) + " " + attrName, color)));
                continue;
            }
            for (var modifier : mods) {
                double displayed = modifier.getAmount();
                if (isZenithBooleanAttribute(attribute)) {
                    String verb = displayed > 0.0 ? "Enables " : "Forcibly Disables ";
                    int color = displayed > 0.0 ? 0x5555FF : 0xFF5555;
                    slotLines.add(List.of(new TooltipText.Segment(verb + attrName, color)));
                } else {
                    boolean isAddition = modifier.getOperation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION;
                    boolean percent = !isAddition || isZenithPercentAttribute(attribute);
                    double scaled = percent ? displayed * 100.0 : displayed;
                    String suffix = percent ? "%" : "";
                    String sign = scaled > 0.0 ? "+" : "";
                    int color = scaled > 0.0 ? 0x5555FF : 0xFF5555;
                    slotLines.add(List.of(new TooltipText.Segment(
                        sign + ItemStack.ATTRIBUTE_MODIFIER_FORMAT.format(scaled) + suffix + " " + attrName, color)));
                }
            }
        }
        return slotLines;
    }

    private static String slotHeader(net.minecraft.world.entity.EquipmentSlot slot) {
        return switch (slot) {
            case MAINHAND -> "When in Main Hand:";
            case OFFHAND -> "When in Off Hand:";
            case HEAD -> "When on Head:";
            case CHEST -> "When on Body:";
            case LEGS -> "When on Legs:";
            case FEET -> "When on Feet:";
        };
    }

    static List<List<TooltipText.Segment>> enchantments(ItemStack stack) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        for (var entry : EnchantmentHelper.getEnchantments(stack).entrySet()) {
            Component display = entry.getKey().getFullname(entry.getValue());
            lines.add(List.of(new TooltipText.Segment(display.getString(), 0xAAAAAA)));
        }
        return lines;
    }

    static List<List<TooltipText.Segment>> zenithFallback(ItemStack stack) {
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("affix_data", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return List.of();
        }
        List<List<TooltipText.Segment>> out = new ArrayList<>();
        try {
            Class<?> affixHelper = Class.forName("dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper",
                false, NativeChat.class.getClassLoader());
            @SuppressWarnings("unchecked")
            java.util.Map<?, ?> affixes = (java.util.Map<?, ?>) affixHelper.getMethod("getAffixes", ItemStack.class).invoke(null, stack);
            if (affixes != null) {
                for (Object inst : affixes.values()) {
                    if (inst != null && Boolean.TRUE.equals(inst.getClass().getMethod("isValid").invoke(inst))) {
                        Object comp = inst.getClass().getMethod("getDescription").invoke(inst);
                        if (comp instanceof Component c && !c.getString().isBlank()) {
                            out.addAll(segments(c));
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        try {
            Class<?> socketHelper = Class.forName("dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper",
                false, NativeChat.class.getClassLoader());
            int sockets = ((Number) socketHelper.getMethod("getSockets", ItemStack.class).invoke(null, stack)).intValue();
            if (sockets > 0) {
                @SuppressWarnings("unchecked")
                List<?> gems = (List<?>) socketHelper.getMethod("getGems", ItemStack.class).invoke(null, stack);
                int filled = 0;
                if (gems != null) {
                    for (Object gem : gems) {
                        if (gem != null && Boolean.TRUE.equals(gem.getClass().getMethod("isValid").invoke(gem))) {
                            Object comp = gem.getClass().getMethod("getSocketBonusTooltip").invoke(gem);
                            if (comp instanceof Component c && !c.getString().isBlank()) {
                                out.addAll(segments(c));
                            }
                            filled++;
                        }
                    }
                }
                for (int i = filled; i < sockets; i++) {
                    out.add(List.of(new TooltipText.Segment("○ Empty Socket", 0xAAAAAA)));
                }
            }
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return out;
    }

    static List<List<TooltipText.Segment>> deepItemData(ItemStack stack, boolean suppressAffixData) {
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null) {
            return List.of();
        }
        net.minecraft.nbt.CompoundTag filtered = tag.copy();
        for (String key : List.of("display", "Enchantments", "AttributeModifiers", "Unbreakable", "Damage",
            "RepairCost", "HideFlags", "BlockEntityTag", "spell_container",
            "internalCurrentPower", "internalMaxPower", "gridKey", "CustomModelData")) {
            filtered.remove(key);
        }
        if (suppressAffixData) {
            filtered.remove("affix_data");
        }
        return filtered.isEmpty() ? List.of() : com.spunky.chromabridge.DeepItemData.lines(dataValue(filtered, 0, new int[] {512}));
    }

    private static Object dataValue(net.minecraft.nbt.Tag tag, int depth, int[] budget) {
        if (tag == null || depth > 5 || budget[0]-- <= 0) {
            return com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
        }
        if (tag instanceof net.minecraft.nbt.CompoundTag compound) {
            java.util.Map<String, Object> values = new java.util.LinkedHashMap<>();
            for (String key : compound.getAllKeys().stream().limit(128).toList()) {
                values.put(key, dataValue(compound.get(key), depth + 1, budget));
            }
            return values;
        }
        if (tag instanceof net.minecraft.nbt.ListTag list) {
            List<Object> values = new ArrayList<>();
            for (int index = 0; index < Math.min(list.size(), 32); index++) {
                values.add(dataValue(list.get(index), depth + 1, budget));
            }
            return values;
        }
        if (tag instanceof net.minecraft.nbt.NumericTag number) {
            return number.getAsNumber();
        }
        if (tag.getId() == 7 || tag.getId() == 11 || tag.getId() == 12) {
            return com.spunky.chromabridge.DeepItemData.Blob.INSTANCE;
        }
        return tag.getAsString();
    }

    static List<List<TooltipText.Segment>> segments(Component component) {
        List<List<TooltipText.Segment>> lines = new ArrayList<>();
        List<TooltipText.Segment> current = new ArrayList<>();
        lines.add(current);
        component.visit((style, text) -> {
            TextColor color = style.getColor();
            int rgb = color == null ? -1 : color.getValue() & 0xFFFFFF;
            String[] parts = text.split("\n", -1);
            for (int index = 0; index < parts.length; index++) {
                if (index > 0) {
                    lines.add(new ArrayList<>());
                }
                if (!parts[index].isEmpty()) {
                    lines.get(lines.size() - 1).add(new TooltipText.Segment(parts[index], rgb));
                }
            }
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return lines;
    }

    static List<String> dumpRaw(ItemStack stack, net.minecraft.server.level.ServerPlayer player) {
        String itemId = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        String payload = (stack.getTag() == null ? "{}" : stack.getTag().toString());
        String full = com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "nbt", payload);
        java.nio.file.Path gameDir = player.server.getServerDirectory().toPath();
        String saved;
        try {
            saved = com.spunky.chromabridge.ItemDumpFormatter.writeDumpFile(gameDir, itemId, full);
        } catch (java.io.IOException failure) {
            saved = "failed (" + failure.getMessage() + ")";
        }
        return com.spunky.chromabridge.ItemDumpFormatter.formatRawLines(itemId, stack.getCount(), "nbt", payload, saved);
    }

    static String dumpRawFull(ItemStack stack) {
        String itemId = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return com.spunky.chromabridge.ItemDumpFormatter.fullPayload(itemId, stack.getCount(), "nbt", (stack.getTag() == null ? "{}" : stack.getTag().toString()));
    }
}
