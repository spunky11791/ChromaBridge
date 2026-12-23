package com.spunky.chromabridge.forge;

import com.spunky.chromabridge.PerceptualAnsiColors;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.fml.ModList;

/**
 * Reads Vault Hunters gear through the mod's own server-safe API. Only the_vault classes are reached by
 * reflection (their names are not obfuscated); every Minecraft type is used through compiled code.
 */
final class VaultHunters {
    record Result(String name, int rgb) { }

    private record Api(Class<?> tooltipItem, Class<?> gearTooltip, Class<?> viewer, Class<?> attributeData,
                       Class<?> vaultGearData, Class<?> charm, Class<?> charmEffectItem,
                       Class<?> trinketItem, Class<?> usesItem, Class<?> vaultCharmItem, Class<?> coinPouchItem,
                       Class<?> cardDeckItem, Class<?> cardItem, Class<?> card, Class<?> cardModifier,
                       Class<?> cardColor, Class<?> cardAttributeInstance, Class<?> cardScaler,
                       Class<?> taskLootModifier, Class<?> deckCardValues, Class<?> deckLinks, Class<?> etchingRoll,
                       Class<?> etchingTooltipLines, Class<?> modConfigs, Class<?> etchingConfig,
                       Class<?> companionItem, Class<?> affixType) { }

    private static final String MOD_ID = "the_vault";
    private static final int SERIES_BLUE = 0xB0C0FA;
    private static final int ABILITY_GOLD = 0xD6C796;
    private static final int DECK_PERK_GOLD = 0xF4C55C;
    private static final int FOIL_RGB = 0xC9A0FF;
    private static final int CLARITY_RGB = 0x4BE385;
    private static final int EXOTIC_RGB = 0xF2C84C;
    private static final int UNMODIFIABLE_RGB = 11027010;
    private static final int BINGO_BUST_RGB = 2727666;
    private static final int CHALLENGE_EMBER_RGB = 16757575;
    private static final Map<String, Class<?>> OPTIONAL_CLASSES = new ConcurrentHashMap<>();
    private static volatile Api api;
    private static volatile boolean resolved;

    private VaultHunters() {
    }

    static boolean loaded() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(MOD_ID);
    }

    static boolean isVaultItem(ItemStack stack) {
        return MOD_ID.equals(ItemInspector.namespace(stack));
    }

    static boolean isCardDeck(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Api api = api(stack);
        return (api != null && api.cardDeckItem().isInstance(stack.getItem()))
            || "iskallia.vault.item.CardDeckItem".equals(stack.getItem().getClass().getName());
    }

    static boolean isCardItem(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && "iskallia.vault.item.CardItem".equals(stack.getItem().getClass().getName());
    }

    static boolean isDeckSocketItem(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && "iskallia.vault.item.DeckSocketItem".equals(stack.getItem().getClass().getName());
    }

    static boolean isCompanionItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Api api = api(stack);
        return (api != null && api.companionItem().isInstance(stack.getItem()))
            || "iskallia.vault.item.CompanionItem".equals(stack.getItem().getClass().getName());
    }

    static boolean isCompanionRelic(ItemStack stack) {
        return stack != null && !stack.isEmpty() && isCompanionRelic(stack.getItem());
    }

    static boolean isVaultCrystal(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && "iskallia.vault.item.crystal.VaultCrystalItem".equals(stack.getItem().getClass().getName());
    }

    static List<Component> cardTooltip(ItemStack stack) {
        return cardTooltip(stack, null);
    }

    static List<Component> cardTooltip(ItemStack stack, Player player) {
        Api api = api(stack);
        if (api == null || !isCardItem(stack)) {
            return List.of();
        }
        try {
            Object card = api.cardItem().getMethod("getCard", ItemStack.class).invoke(null, stack);
            if (card == null) {
                return List.of();
            }
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            int tier = ((Number) card.getClass().getMethod("getTier").invoke(card)).intValue();
            List<Component> lines = new ArrayList<>();

            Class<?> deckRowKeyClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.DeckRowKey");
            Object rowKey = deckRowKeyClass == null ? null
                : optionalValue(deckRowKeyClass.getMethod("of", api.card()).invoke(null, card));
            boolean isStatCard = rowKey != null
                && Boolean.TRUE.equals(deckRowKeyClass.getMethod("isStat").invoke(rowKey));

            if (isStatCard) {
                String keyId = String.valueOf(deckRowKeyClass.getMethod("id").invoke(rowKey));
                int levelCap = deckCardLevelCap(api);
                int level = resolveVaultLevel(loader, api, player, levelCap);
                double base = ((Number) api.deckCardValues()
                    .getMethod("cardBase", String.class, int.class, int.class)
                    .invoke(null, keyId, tier, level)).doubleValue();
                Object display = api.deckCardValues()
                    .getMethod("cardDisplayOf", api.card(), double.class)
                    .invoke(null, card, base);
                if (display instanceof Component comp && !comp.getString().isBlank()) {
                    lines.add(comp);
                }
                if (Boolean.TRUE.equals(api.deckCardValues()
                    .getMethod("growsWithLevel", String.class).invoke(null, keyId))
                    && level < levelCap) {
                    lines.add(new TextComponent("Grows with your level").withStyle(ChatFormatting.DARK_GRAY));
                }
            } else {
                Object rawEntries = card.getClass().getMethod("getEntries").invoke(card);
                if (rawEntries instanceof Iterable<?> entries) {
                    for (Object entry : entries) {
                        if (entry == null) {
                            continue;
                        }
                        List<Component> entryLines = new ArrayList<>();
                        boolean invokedNatively = false;
                        try {
                            entry.getClass()
                                .getMethod("addText", List.class, int.class, TooltipFlag.class, float.class, int.class)
                                .invoke(entry, entryLines, 0, TooltipFlag.Default.NORMAL, 0.0f, tier);
                            invokedNatively = true;
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                        }
                        if (!invokedNatively || entryLines.isEmpty()) {
                            addCardEntryFallback(api, entry, tier, entryLines);
                        }
                        lines.addAll(entryLines);
                    }
                }
            }

            boolean linked = Boolean.TRUE.equals(api.deckLinks().getMethod("isLinked", api.card()).invoke(null, card));
            if (linked) {
                Component linkLine = resolveCardLinkLine(loader, api, card, tier);
                if (linkLine != null && !linkLine.getString().isBlank()) {
                    lines.add(linkLine);
                }
            }

            List<Component> summaryParts = new ArrayList<>();
            if (Boolean.TRUE.equals(card.getClass().getMethod("isUpgradableWithJuice").invoke(card))) {
                summaryParts.add(new TextComponent("Tier " + tier)
                    .withStyle(style -> style.withColor(TextColor.fromRgb(SERIES_BLUE))));
            }
            Object rawColors = card.getClass().getMethod("getColors").invoke(card);
            if (rawColors instanceof Iterable<?> colors) {
                MutableComponent colorLine = new TextComponent("");
                boolean hasColor = false;
                for (Object color : colors) {
                    Object coloredText = api.cardColor().getMethod("getColoredText").invoke(color);
                    if (coloredText instanceof Component component) {
                        if (hasColor) {
                            colorLine.append(new TextComponent("/").withStyle(ChatFormatting.DARK_GRAY));
                        }
                        colorLine.append(component);
                        hasColor = true;
                    }
                }
                if (hasColor) {
                    summaryParts.add(colorLine);
                }
            }
            if (Boolean.TRUE.equals(api.deckCardValues().getMethod("isFoil", api.card()).invoke(null, card))) {
                summaryParts.add(new TextComponent("Foil")
                    .withStyle(style -> style.withColor(TextColor.fromRgb(FOIL_RGB))));
            }
            if (linked) {
                summaryParts.add(new TextComponent("Linked").withStyle(ChatFormatting.GRAY));
            }
            if (!summaryParts.isEmpty()) {
                MutableComponent summaryLine = new TextComponent("");
                for (int index = 0; index < summaryParts.size(); index++) {
                    if (index > 0) {
                        summaryLine.append(new TextComponent(", ").withStyle(ChatFormatting.DARK_GRAY));
                    }
                    summaryLine.append(summaryParts.get(index));
                }
                lines.add(summaryLine);
            }
            return filterCardLines(lines);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault CardItem snapshot unavailable; avoiding client tooltip hook");
            return List.of();
        }
    }

    private static void addCardEntryFallback(Api api, Object entry, int tier, List<Component> lines) {
        try {
            Object modifier = entry.getClass().getMethod("getModifier").invoke(entry);
            if (modifier != null) {
                if (api.taskLootModifier().isInstance(modifier)) {
                    Component taskLootLine = taskLootLine(entry, modifier, tier);
                    if (taskLootLine != null && !taskLootLine.getString().isBlank()) {
                        lines.add(taskLootLine);
                    }
                }
                Object prefix = api.affixType().getMethod("valueOf", String.class).invoke(null, "PREFIX");
                Object rawAttributes = api.cardModifier().getMethod("getSnapshotAttributes", int.class)
                    .invoke(modifier, tier);
                if (rawAttributes instanceof Iterable<?> attributes) {
                    for (Object attributeInstance : attributes) {
                        Object attribute = attributeInstance.getClass().getMethod("getAttribute")
                            .invoke(attributeInstance);
                        Object reader = attribute.getClass().getMethod("getReader").invoke(attribute);
                        Object display = reader.getClass().getMethod("getDisplay", api.cardAttributeInstance(),
                            api.affixType()).invoke(reader, attributeInstance, prefix);
                        if (display instanceof Component component && !component.getString().isBlank()) {
                            lines.add(component);
                        }
                    }
                }
            }
            Object condition = entry.getClass().getMethod("getCondition").invoke(entry);
            if (condition != null) {
                condition.getClass()
                    .getMethod("addText", List.class, int.class, TooltipFlag.class, float.class, int.class)
                    .invoke(condition, lines, lines.size(), TooltipFlag.Default.NORMAL, 0.0f, tier);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
    }

    private static Component resolveCardLinkLine(ClassLoader loader, Api api, Object card, int tier) {
        try {
            Class<?> deckCardTextClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.DeckCardText");
            boolean rainbow = Boolean.TRUE.equals(api.deckLinks().getMethod("isRainbow", api.card()).invoke(null, card));
            if (rainbow && deckCardTextClass != null) {
                Method rainbowLine = deckCardTextClass.getDeclaredMethod("rainbowLine", api.card());
                rainbowLine.setAccessible(true);
                Object line = rainbowLine.invoke(null, card);
                if (line instanceof Component comp) {
                    return comp;
                }
            }
            Object scaler = optionalValue(api.deckLinks().getMethod("linkOf", api.card()).invoke(null, card));
            if (scaler == null && deckCardTextClass != null) {
                try {
                    Method linkOf = deckCardTextClass.getDeclaredMethod("linkOf", api.card());
                    linkOf.setAccessible(true);
                    scaler = optionalValue(linkOf.invoke(null, card));
                } catch (ReflectiveOperationException ignored) {
                }
            }
            if (scaler != null) {
                if (deckCardTextClass != null) {
                    try {
                        Method linkLine = deckCardTextClass.getDeclaredMethod("linkLine", api.card(), api.cardScaler());
                        linkLine.setAccessible(true);
                        Object line = linkLine.invoke(null, card, scaler);
                        if (line instanceof Component comp) {
                            return comp;
                        }
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    }
                }
                Object desc = optionalValue(api.cardScaler().getMethod("describeSingleTarget", int.class)
                    .invoke(scaler, tier));
                if (desc instanceof Component comp) {
                    return comp;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return null;
    }

    static List<Component> cardDeckTooltip(ItemStack stack) {
        return cardDeckTooltip(stack, null);
    }

    static List<Component> cardDeckTooltip(ItemStack stack, Player player) {
        Api api = api(stack);
        if (api == null || !isCardDeck(stack)) {
            return List.of();
        }
        try {
            Object deck = optionalValue(api.cardDeckItem().getMethod("getCardDeck", ItemStack.class)
                .invoke(null, stack));
            if (deck == null) {
                return List.of();
            }
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            int level = resolveVaultLevel(loader, api, player, deckCardLevelCap(api));
            List<Component> lines = new ArrayList<>();
Class<?> deckRowsClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.DeckRows");
            Class<?> deckShapeClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.DeckShape");
            Class<?> deckIncomeClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.DeckIncome");
            Class<?> coreLineTextClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.CoreLineText");
            Class<?> coreLineKindClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.CoreLine$Kind");

            boolean shaped = deckRowsClass != null && invokeBooleanNoArg(deck, "isShaped", true);
            if (shaped) {
                Object rawRows = deckRowsClass.getMethod("rows", deck.getClass(), int.class)
                    .invoke(null, deck, level);
                if (rawRows instanceof Iterable<?> rows) {
                    for (Object row : rows) {
                        if (row == null) {
                            continue;
                        }
                        Object key = row.getClass().getMethod("key").invoke(row);
                        Object sample = row.getClass().getMethod("sample").invoke(row);
                        if (key == null || sample == null) {
                            continue;
                        }
                        if (Boolean.TRUE.equals(key.getClass().getMethod("isStat").invoke(key))) {
                            double total = ((Number) row.getClass().getMethod("total").invoke(row)).doubleValue();
                            Object display = api.deckCardValues()
                                .getMethod("cardDisplayOf", api.card(), double.class)
                                .invoke(null, sample, total);
                            if (display instanceof Component statComp && !statComp.getString().isBlank()) {
                                Object rank = row.getClass().getMethod("rank").invoke(row);
                                if (rank != null && coreLineTextClass != null && coreLineKindClass != null) {
                                    String mark = safeString(coreLineTextClass
                                        .getMethod("rankMark", coreLineKindClass).invoke(null, rank));
                                    int ink = ((Number) coreLineTextClass
                                        .getMethod("rankInk", coreLineKindClass).invoke(null, rank))
                                        .intValue() & 0xFFFFFF;
                                    lines.add(new TextComponent(mark + " ")
                                        .withStyle(style -> style.withColor(TextColor.fromRgb(ink)))
                                        .append(statComp));
                                } else {
                                    lines.add(statComp);
                                }
                            }
                        } else if (Boolean.TRUE.equals(key.getClass().getMethod("isAbility").invoke(key))) {
                            int cardCount = ((Number) row.getClass().getMethod("cardCount").invoke(row)).intValue();
                            String displayName = safeString(key.getClass().getMethod("displayName").invoke(key));
                            if (!displayName.isBlank()) {
                                lines.add(new TextComponent("+" + cardCount + " " + displayName)
                                    .withStyle(style -> style.withColor(TextColor.fromRgb(ABILITY_GOLD))));
                            }
                        }
                    }
                }

                float reqMult = 1.0f;
                if (deckIncomeClass != null) {
                    try {
                        reqMult = ((Number) deckIncomeClass
                            .getMethod("requirementMultiplier", deck.getClass()).invoke(null, deck)).floatValue();
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    }
                }
                Object rawResourceCards = deckRowsClass.getMethod("resourceCards", deck.getClass()).invoke(null, deck);
                if (rawResourceCards instanceof Iterable<?> resourceCards) {
                    for (Object rc : resourceCards) {
                        if (rc == null) {
                            continue;
                        }
                        Object income = rc.getClass().getMethod("incomeLine", float.class).invoke(rc, reqMult);
                        if (income instanceof Component comp && !comp.getString().isBlank()) {
                            lines.add(comp);
                        }
                    }
                }

                Object shape = optionalValue(deckRowsClass.getMethod("shapeOf", deck.getClass()).invoke(null, deck));
                if (shape != null) {
                    Object perk = optionalValue(shape.getClass().getMethod("deckPerk").invoke(shape));
                    if (perk != null) {
                        float strength = ((Number) perk.getClass()
                            .getMethod("strength", deck.getClass()).invoke(perk, deck)).floatValue();
                        String perkText = safeString(perk.getClass()
                            .getMethod("text", float.class).invoke(perk, strength));
                        if (!perkText.isBlank()) {
                            lines.add(new TextComponent(perkText)
                                .withStyle(style -> style.withColor(TextColor.fromRgb(DECK_PERK_GOLD))));
                        }
                    }
                }

                Object core = optionalValue(invokeDeclaredNoArg(deck, "getCore"));
                if (core != null) {
                    String coreName = safeString(invokeDeclaredNoArg(core, "name"));
                    int coreRgb = 0x7FD6FF;
                    try {
                        Object rawColour = invokeDeclaredNoArg(core, "nameColour");
                        if (rawColour instanceof Number n) {
                            coreRgb = n.intValue() & 0xFFFFFF;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!coreName.isBlank()) {
                        if (!lines.isEmpty()) {
                            lines.add(TextComponent.EMPTY);
                        }
                        final int resolvedCoreRgb = coreRgb;
                        lines.add(new TextComponent(coreName)
                            .withStyle(style -> style.withColor(TextColor.fromRgb(resolvedCoreRgb))));
                    }
                } else {
                    addLegacyDeckModifiers(deck, lines);
                }

                if (shape == null && deckShapeClass != null) {
                    Object rawShapeId = invokeNoArg(deck, "getShape");
                    if (rawShapeId instanceof String shapeId && !shapeId.isBlank()) {
                        shape = optionalValue(deckShapeClass.getMethod("of", String.class).invoke(null, shapeId));
                    }
                }
                if (shape != null) {
                    Object rawSlots = invokeNoArg(shape, "slotCount");
                    String rowsText = safeString(invokeNoArg(shape, "rowsText"));
                    if (rawSlots instanceof Number slotCount) {
                        if (!lines.isEmpty()) {
                            lines.add(TextComponent.EMPTY);
                        }
                        String slotSummary = rowsText.isBlank()
                            ? slotCount.intValue() + " card slots"
                            : slotCount.intValue() + " card slots: " + rowsText;
                        lines.add(new TextComponent(slotSummary).withStyle(ChatFormatting.GRAY));
                    }
                }

                String deckId = safeString(invokeStatic(api.cardDeckItem(), "getId", ItemStack.class, stack));
                String defaultLook = resolveDefaultDeckLook(api, shape);
                if (!deckId.isBlank() && !deckId.equals(defaultLook)) {
                    String customName = resolveCustomDeckName(api, deckId);
                    if (!customName.isBlank()) {
                        lines.add(new TextComponent("Look: " + customName).withStyle(ChatFormatting.DARK_GRAY));
                    }
                }

                Object waitingObj = invokeStatic(api.cardDeckItem(), "getWaiting", ItemStack.class, stack);
                if (waitingObj instanceof Collection<?> waiting && !waiting.isEmpty()) {
                    if (!lines.isEmpty()) {
                        lines.add(TextComponent.EMPTY);
                    }
                    int count = waiting.size();
                    String noun = count == 1 ? " item" : " items";
                    lines.add(new TextComponent("Open it to take out " + count + noun + " from your old deck")
                        .withStyle(ChatFormatting.YELLOW));
                }
            } else {
                try {
                    deck.getClass()
                        .getMethod("addText", List.class, int.class, TooltipFlag.class, float.class)
                        .invoke(deck, lines, lines.size(), TooltipFlag.Default.NORMAL, 0.0f);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                }
                addLegacyDeckModifiers(deck, lines);
            }

            return filterCardLines(lines);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault CardDeckItem snapshot unavailable; avoiding client tooltip hook");
            return List.of();
        }
    }

    private static void addLegacyDeckModifiers(Object deck, List<Component> lines) {
        for (String methodName : List.of("getLegacyCores", "getModifiers")) {
            Object raw = invokeNoArg(deck, methodName);
            if (!(raw instanceof Iterable<?> modifiers)) {
                continue;
            }
            boolean addedAny = false;
            for (Object mod : modifiers) {
                if (mod == null) {
                    continue;
                }
                List<Component> modLines = new ArrayList<>();
                try {
                    mod.getClass()
                        .getMethod("addText", List.class, int.class, TooltipFlag.class, float.class)
                        .invoke(mod, modLines, 0, TooltipFlag.Default.NORMAL, 0.0f);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                }
                if (!modLines.isEmpty()) {
                    if (!addedAny && !lines.isEmpty()) {
                        lines.add(TextComponent.EMPTY);
                    }
                    lines.addAll(modLines);
                    addedAny = true;
                }
            }
            if (addedAny) {
                return;
            }
        }
    }

    private static String resolveDefaultDeckLook(Api api, Object shape) {
        if (shape != null) {
            String shapeLook = safeString(invokeNoArg(shape, "look"));
            if (!shapeLook.isBlank()) {
                return shapeLook;
            }
        }
        try {
            Object rules = api.modConfigs().getField("DECK_RULES").get(null);
            if (rules != null) {
                return safeString(invokeNoArg(rules, "getStarterLook"));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return "";
    }

    private static String resolveCustomDeckName(Api api, String deckId) {
        try {
            Object config = api.modConfigs().getField("CARD_DECK").get(null);
            if (config != null) {
                Object name = optionalValue(config.getClass().getMethod("getName", String.class)
                    .invoke(config, deckId));
                return safeString(name);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return "";
    }

    static List<Component> deckSocketTooltip(ItemStack stack) {
        if (!isDeckSocketItem(stack)) {
            return List.of();
        }
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> socketClass = stack.getItem().getClass();
            List<Component> lines = new ArrayList<>();
            Object core = optionalValue(invokeStatic(socketClass, "getCore", ItemStack.class, stack));
            if (core != null) {
                Class<?> coreLineTextClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.CoreLineText");
                Class<?> coreLineClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.CoreLine");
                Class<?> coreLineKindClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.CoreLine$Kind");
                Class<?> progressClass = tryLoadClass(loader, "iskallia.vault.core.card.deck.CoreRequirement$Progress");
                Api api = api(stack);
                Object rawLines = invokeNoArg(core, "lines");
                if (rawLines instanceof Iterable<?> coreLines) {
                    for (Object coreLine : coreLines) {
                        if (coreLine == null) {
                            continue;
                        }
                        Component headline = buildCoreLineHeadline(
                            api, coreLine, coreLineTextClass, coreLineClass, coreLineKindClass);
                        if (headline != null && !headline.getString().isBlank()) {
                            lines.add(headline);
                        }
                        Object kind = invokeNoArg(coreLine, "kind");
                        if (kind != null && invokeBooleanNoArg(kind, "isStat", false)
                            && coreLineTextClass != null && coreLineClass != null && progressClass != null) {
                            try {
                                Object req = coreLineTextClass
                                    .getMethod("requirement", coreLineClass, progressClass)
                                    .invoke(null, coreLine, null);
                                if (req instanceof Component comp && !comp.getString().isBlank()) {
                                    lines.add(comp);
                                }
                            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                            }
                        }
                    }
                }
                return lines;
            }
            Object legacyMod = optionalValue(invokeStatic(socketClass, "getDeckModifier", ItemStack.class, stack));
            if (legacyMod != null) {
                try {
                    legacyMod.getClass()
                        .getMethod("addText", List.class, int.class, TooltipFlag.class, float.class)
                        .invoke(legacyMod, lines, 0, TooltipFlag.Default.NORMAL, 0.0f);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                }
                if (!lines.isEmpty()) {
                    return lines;
                }
            }
            lines.add(new TextComponent("Rolls its lines when you pick it up").withStyle(ChatFormatting.GRAY));
            return lines;
        } catch (RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault DeckSocketItem snapshot unavailable");
            return List.of();
        }
    }

    private static Component buildCoreLineHeadline(
        Api api, Object coreLine, Class<?> coreLineTextClass, Class<?> coreLineClass, Class<?> coreLineKindClass
    ) {
        if (coreLineTextClass == null || coreLineClass == null) {
            return null;
        }
        try {
            Object kind = invokeNoArg(coreLine, "kind");
            if (kind == null) {
                return null;
            }
            if (invokeBooleanNoArg(kind, "isColour", false)) {
                String text = safeString(coreLineTextClass.getMethod("colourText", coreLineClass)
                    .invoke(null, coreLine));
                int ink = ((Number) coreLineTextClass.getMethod("lineInk", coreLineClass)
                    .invoke(null, coreLine)).intValue() & 0xFFFFFF;
                return new TextComponent(text).withStyle(style -> style.withColor(TextColor.fromRgb(ink)));
            }
            if (invokeBooleanNoArg(kind, "isIncome", false)) {
                String text = safeString(coreLineTextClass.getMethod("incomeText", coreLineClass)
                    .invoke(null, coreLine));
                return new TextComponent(text).withStyle(style -> style.withColor(TextColor.fromRgb(0xAAAAAA)));
            }
            String attr = safeString(invokeNoArg(coreLine, "attribute"));
            String statName = api != null
                ? safeString(api.deckCardValues().getMethod("statName", String.class).invoke(null, attr))
                : title(attr.replace('_', ' '));
            int statRgb = api != null
                ? ((Number) api.deckCardValues().getMethod("statColour", String.class).invoke(null, attr))
                    .intValue() & 0xFFFFFF
                : 0xFFFFFF;
            if (coreLineKindClass != null) {
                String mark = safeString(coreLineTextClass.getMethod("rankMark", coreLineKindClass)
                    .invoke(null, kind));
                int markInk = ((Number) coreLineTextClass.getMethod("rankInk", coreLineKindClass)
                    .invoke(null, kind)).intValue() & 0xFFFFFF;
                return new TextComponent(mark + " ")
                    .withStyle(style -> style.withColor(TextColor.fromRgb(markInk)))
                    .append(new TextComponent(statName)
                        .withStyle(style -> style.withColor(TextColor.fromRgb(statRgb))));
            }
            return new TextComponent(statName).withStyle(style -> style.withColor(TextColor.fromRgb(statRgb)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    static List<Component> crystalTooltip(ItemStack stack) {
        return crystalTooltip(stack, null);
    }

    static List<Component> crystalTooltip(ItemStack stack, Player player) {
        if (!isVaultCrystal(stack)) {
            return List.of();
        }
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> crystalDataClass = tryLoadClass(loader, "iskallia.vault.item.crystal.CrystalData");
            if (crystalDataClass == null) {
                return List.of();
            }
            Object data = crystalDataClass.getMethod("read", ItemStack.class).invoke(null, stack);
            if (data == null) {
                return List.of();
            }
            Api api = api(stack);
            Object props = invokeNoArg(data, "getProperties");
            Object rawLevel = props == null ? null : optionalValue(invokeNoArg(props, "getLevel"));
            Integer levelObj = rawLevel instanceof Number n ? n.intValue() : null;
            int level = levelObj != null ? levelObj : 0;

            List<Component> lines = new ArrayList<>();

            Object rawChallengeId = optionalValue(invokeStatic(crystalDataClass, "readChallengeId", ItemStack.class, stack));
            if (rawChallengeId == null && props != null) {
                rawChallengeId = optionalValue(invokeNoArg(props, "getChallengeId"));
            }
            String challengeId = rawChallengeId instanceof String s && !s.isBlank() ? s : null;
            boolean isChallenge = challengeId != null;

            if (isChallenge) {
                lines.add(new TextComponent("Challenge Crystal").withStyle(ChatFormatting.DARK_GRAY));
                Object entry = resolveChallengeEntry(api, challengeId);
                if (entry != null) {
                    String flavour = safeString(invokeNoArg(entry, "getFlavour"));
                    if (!flavour.isBlank()) {
                        lines.add(new TextComponent(flavour).withStyle(ChatFormatting.GRAY));
                    }
                }
                if (levelObj != null) {
                    lines.add(new TextComponent("Level: ").withStyle(ChatFormatting.GRAY)
                        .append(new TextComponent(String.valueOf(levelObj))
                            .withStyle(style -> style.withColor(TextColor.fromRgb(SERIES_BLUE)))));
                }
            } else if (levelObj != null) {
                lines.add(new TextComponent("Level: ").withStyle(ChatFormatting.GRAY)
                    .append(new TextComponent(String.valueOf(levelObj))
                        .withStyle(style -> style.withColor(TextColor.fromRgb(SERIES_BLUE)))));
            } else {
                lines.add(new TextComponent("Level: ???").withStyle(ChatFormatting.GRAY));
            }

            addCrystalObjectiveLines(invokeNoArg(data, "getObjective"), level, lines);
            addCrystalThemeLines(invokeNoArg(data, "getTheme"), level, lines);
            List<Component> layoutLines = new ArrayList<>();
            addCrystalEntryText(invokeNoArg(data, "getLayout"), level, layoutLines);
            for (Component layoutLine : layoutLines) {
                if ("Layout: ???".equals(layoutLine.getString().trim())) {
                    lines.add(new TextComponent("Layout:").withStyle(ChatFormatting.GRAY));
                } else {
                    lines.add(layoutLine);
                }
            }
            addCrystalTimeLines(invokeNoArg(data, "getTime"), level, lines);
            addCrystalSigilLines(api, loader, data, player, level, lines);
            addCrystalPropertyLines(loader, props, isChallenge, lines);
            addCrystalModifierLines(api, loader, invokeNoArg(data, "getModifiers"), lines);
            addCrystalHazardLines(invokeNoArg(data, "getHazards"), lines);

            if (isChallenge && props != null) {
                Object rawEmbers = invokeNoArg(props, "getChallengeEmbers");
                if (rawEmbers instanceof Number embers && embers.intValue() > 0) {
                    lines.add(new TextComponent("Reward: ").withStyle(ChatFormatting.GRAY)
                        .append(new TextComponent(embers.intValue() + " Embers")
                            .withStyle(style -> style.withColor(TextColor.fromRgb(CHALLENGE_EMBER_RGB)))));
                }
            }

            return lines;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault VaultCrystalItem snapshot unavailable; avoiding client tooltip hook");
            return List.of();
        }
    }

    private static Object resolveChallengeEntry(Api api, String challengeId) {
        if (api == null || challengeId == null || challengeId.isBlank()) {
            return null;
        }
        try {
            Object challenges = api.modConfigs().getField("CHALLENGE_CRYSTALS").get(null);
            if (challenges != null) {
                return optionalValue(challenges.getClass().getMethod("getChallenge", String.class)
                    .invoke(challenges, challengeId));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return null;
    }

    private static void addCrystalObjectiveLines(Object objective, int level, List<Component> lines) {
        if (objective == null) {
            return;
        }
        if ("iskallia.vault.item.crystal.objective.BingoCrystalObjective".equals(objective.getClass().getName())) {
            try {
                boolean blackout = Boolean.TRUE.equals(readField(objective, "blackout"));
                Object w = readField(objective, "width");
                Object h = readField(objective, "height");
                int rgb = resolveCrystalObjectiveColor(objective, 0xFFFFFF);
                MutableComponent line = new TextComponent("Objective: ")
                    .append(new TextComponent(blackout ? "Blackout Bingo" : "Bingo")
                        .withStyle(style -> style.withColor(TextColor.fromRgb(rgb))));
                if (w instanceof Number width && h instanceof Number height && width.intValue() > 0 && height.intValue() > 0) {
                    line.append(new TextComponent(" (" + width.intValue() + "x" + height.intValue() + ")")
                        .withStyle(style -> style.withColor(TextColor.fromRgb(0xAAAAAA))));
                }
                lines.add(line);
                return;
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        List<Component> objLines = new ArrayList<>();
        if (addCrystalEntryText(objective, level, objLines) && !objLines.isEmpty()) {
            lines.addAll(objLines);
            return;
        }
        if (!objLines.isEmpty()) {
            lines.addAll(objLines);
            return;
        }
        String simple = objective.getClass().getSimpleName();
        if (simple.endsWith("CrystalObjective")) {
            simple = simple.substring(0, simple.length() - "CrystalObjective".length());
        }
        if (!simple.isBlank() && !"Null".equals(simple) && !"Empty".equals(simple)) {
            int rgb = resolveCrystalObjectiveColor(objective, 0xFFFFFF);
            String formatted = simple.replaceAll("(?<=[a-z])(?=[A-Z])", " ");
            lines.add(new TextComponent("Objective: ")
                .append(new TextComponent(formatted).withStyle(style -> style.withColor(TextColor.fromRgb(rgb)))));
        }
    }

    private static int resolveCrystalObjectiveColor(Object objective, int fallback) {
        try {
            Object color = optionalValue(objective.getClass().getMethod("getColor", float.class)
                .invoke(objective, 0.0f));
            if (color instanceof Number rgb) {
                return rgb.intValue() & 0xFFFFFF;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return fallback;
    }

    private static void addCrystalThemeLines(Object theme, int level, List<Component> lines) {
        if (theme == null) {
            return;
        }
        if ("iskallia.vault.item.crystal.theme.SeriesCrystalTheme".equals(theme.getClass().getName())) {
            try {
                Object series = optionalValue(invokeNoArg(theme, "resolveSeries"));
                if (series == null) {
                    Object seriesId = readField(theme, "id");
                    if (seriesId instanceof String id && !id.isBlank()) {
                        Class<?> seriesClass = tryLoadClass(theme.getClass().getClassLoader(),
                            "iskallia.vault.world.theme.ThemeSeries");
                        if (seriesClass != null) {
                            series = optionalValue(invokeStatic(seriesClass, "of", String.class, id));
                        }
                    }
                }
                if (series != null) {
                    String displayName = safeString(invokeNoArg(series, "displayName"));
                    Object rawColor = invokeNoArg(series, "readableColor");
                    int rgb = rawColor instanceof Number n ? (n.intValue() & 0xFFFFFF) : 0xFFFFFF;
                    if (!displayName.isBlank()) {
                        lines.add(new TextComponent("Theme: ")
                            .append(new TextComponent(displayName)
                                .withStyle(style -> style.withColor(TextColor.fromRgb(rgb)))));
                    }
                    Object rawBiomes = invokeNoArg(series, "biomeNames");
                    if (rawBiomes instanceof Iterable<?> biomes) {
                        List<String> names = new ArrayList<>();
                        for (Object biome : biomes) {
                            String b = safeString(biome);
                            if (!b.isBlank()) {
                                names.add(b);
                            }
                        }
                        if (!names.isEmpty()) {
                            lines.add(new TextComponent("  " + String.join(", ", names))
                                .withStyle(ChatFormatting.DARK_GRAY));
                        }
                    }
                    return;
                }
            } catch (RuntimeException | LinkageError ignored) {
            }
        }
        addCrystalEntryText(theme, level, lines);
    }

    private static void addCrystalTimeLines(Object time, int level, List<Component> lines) {
        if (time == null) {
            return;
        }
        List<Component> timeLines = new ArrayList<>();
        if (addCrystalEntryText(time, level, timeLines) && !timeLines.isEmpty()) {
            lines.addAll(timeLines);
            return;
        }
        if (!timeLines.isEmpty()) {
            lines.addAll(timeLines);
            return;
        }
        if ("iskallia.vault.item.crystal.time.ValueCrystalTime".equals(time.getClass().getName())) {
            try {
                Object roll = readField(time, "roll");
                if (roll != null) {
                    int min = ((Number) roll.getClass().getMethod("getMin").invoke(roll)).intValue();
                    int max = ((Number) roll.getClass().getMethod("getMax").invoke(roll)).intValue();
                    String formatted = min == max
                        ? formatTicks(min)
                        : formatTicks(min) + " - " + formatTicks(max);
                    lines.add(new TextComponent("Time: ")
                        .append(new TextComponent(formatted).withStyle(ChatFormatting.GRAY)));
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
    }

    private static boolean addCrystalEntryText(Object entry, int level, List<Component> lines) {
        if (entry == null) {
            return false;
        }
        try {
            entry.getClass()
                .getMethod("addText", List.class, int.class, TooltipFlag.class, float.class, int.class)
                .invoke(entry, lines, lines.size(), TooltipFlag.Default.NORMAL, 0.0f, level);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static void addCrystalSigilLines(
        Api api, ClassLoader loader, Object data, Player player, int crystalLevel, List<Component> lines
    ) {
        if (!invokeBooleanNoArg(data, "hasSigil", false)) {
            return;
        }
        String sigil = safeString(invokeNoArg(data, "getSigil"));
        if (sigil.isBlank()) {
            return;
        }
        String displayName = title(sigil.replace('_', ' '));
        TextColor color = TextColor.fromRgb(0xFFFFFF);
        Object def = null;
        if (api != null) {
            try {
                Object defs = api.modConfigs().getField("SIGIL_DEFINITIONS").get(null);
                if (defs != null) {
                    def = optionalValue(defs.getClass().getMethod("get", String.class).invoke(defs, sigil));
                    if (def != null) {
                        String configuredName = safeString(invokeNoArg(def, "getDisplayName"));
                        if (!configuredName.isBlank()) {
                            displayName = configuredName;
                        }
                        Object configuredColor = invokeNoArg(def, "getColor");
                        if (configuredColor instanceof TextColor tc) {
                            color = tc;
                        }
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
        final TextColor sigilColor = color;
        lines.add(new TextComponent("Sigil: ")
            .append(new TextComponent(displayName).withStyle(Style.EMPTY.withColor(sigilColor))));

        if (def != null) {
            Object rawDifficulty = invokeNoArg(def, "getDifficulty");
            if (rawDifficulty instanceof Number diff && diff.floatValue() != 0.0f) {
                String diffText = new java.text.DecimalFormat("0.##",
                    java.text.DecimalFormatSymbols.getInstance(Locale.ROOT)).format(diff.doubleValue());
                lines.add(new TextComponent("    +").withStyle(ChatFormatting.GRAY)
                    .append(new TextComponent(diffText).withStyle(ChatFormatting.WHITE))
                    .append(new TextComponent(" Difficulty").withStyle(ChatFormatting.GRAY)));
            }
            if (api != null) {
                try {
                    Object sigilMapObj = api.modConfigs().getField("SIGIL").get(null);
                    String defId = safeString(invokeNoArg(def, "getId"));
                    if (sigilMapObj instanceof Map<?, ?> sigilMap && !defId.isBlank()) {
                        Object sigilConfig = sigilMap.get(defId);
                        if (sigilConfig != null) {
                            int vaultLevel = player != null
                                ? resolveVaultLevel(loader, api, player, crystalLevel)
                                : crystalLevel;
                            Object levelEntry = sigilConfig.getClass().getMethod("getLevel", int.class)
                                .invoke(sigilConfig, vaultLevel);
                            if (levelEntry != null) {
                                Object extraTiers = invokeNoArg(levelEntry, "getExtraCrateTiers");
                                if (extraTiers instanceof Number tiers && tiers.intValue() > 0) {
                                    lines.add(new TextComponent("    +").withStyle(ChatFormatting.GRAY)
                                        .append(new TextComponent(String.valueOf(tiers.intValue()))
                                            .withStyle(ChatFormatting.WHITE))
                                        .append(new TextComponent(" Crate Tiers").withStyle(ChatFormatting.GRAY)));
                                }
                            }
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                }
            }
        }
    }

    private static void addCrystalPropertyLines(
        ClassLoader loader, Object props, boolean isChallenge, List<Component> lines
    ) {
        if (props == null) {
            return;
        }
        Class<?> capacityClass = tryLoadClass(loader,
            "iskallia.vault.item.crystal.properties.CapacityCrystalProperties");
        if (capacityClass != null && capacityClass.isInstance(props)) {
            Object capLine = optionalValue(invokeNoArg(props, "getCapacityLine"));
            if (capLine instanceof Component comp && !comp.getString().isBlank()) {
                lines.add(comp);
            } else if (!isChallenge && optionalValue(invokeNoArg(props, "getVolume")) == null) {
                lines.add(new TextComponent("Capacity: ???").withStyle(ChatFormatting.GRAY));
            }
        }
        Class<?> instabilityClass = tryLoadClass(loader,
            "iskallia.vault.item.crystal.properties.InstabilityCrystalProperties");
        if (instabilityClass != null && instabilityClass.isInstance(props)) {
            Object rawInstability = invokeNoArg(props, "getInstability");
            if (rawInstability instanceof Number inst && inst.floatValue() > 0.0f) {
                String pct = String.format(Locale.ROOT, "%.1f%%", inst.floatValue() * 100.0f);
                lines.add(new TextComponent("Instability: ")
                    .append(new TextComponent(pct).withStyle(ChatFormatting.RED)));
            }
        }
        Object rawExotic = invokeNoArg(props, "getExoticPillarCount");
        if (rawExotic instanceof Number exotic && exotic.intValue() > 0) {
            lines.add(new TextComponent("Exotic")
                .withStyle(style -> style.withColor(TextColor.fromRgb(EXOTIC_RGB))));
            lines.add(new TextComponent("  Higher chance of Exotic modifiers, higher capacity and more time!")
                .withStyle(ChatFormatting.DARK_GRAY));
        }
        if (invokeBooleanNoArg(props, "isUnmodifiable", false)) {
            lines.add(new TextComponent("Unmodifiable")
                .withStyle(style -> style.withColor(TextColor.fromRgb(UNMODIFIABLE_RGB))));
        }
        if (invokeBooleanNoArg(props, "isBingoBustCompatible", false)) {
            lines.add(new TextComponent("Bingo Bust Compatible")
                .withStyle(style -> style.withColor(TextColor.fromRgb(BINGO_BUST_RGB))));
        }
    }

    private static void addCrystalModifierLines(
        Api api, ClassLoader loader, Object modifiers, List<Component> lines
    ) {
        if (modifiers == null) {
            return;
        }
        try {
            Object rottenMethod = invokeNoArg(modifiers, "getRottenChancePercent");
            if (rottenMethod instanceof Number rotten && rotten.intValue() > 0) {
                modifiers.getClass().getMethod("addRottenChanceText", List.class).invoke(modifiers, lines);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }

        boolean hasClarity = invokeBooleanNoArg(modifiers, "hasClarity", false);
        if (hasClarity) {
            lines.add(new TextComponent("Clarity")
                .withStyle(style -> style.withColor(TextColor.fromRgb(CLARITY_RGB))));
            lines.add(new TextComponent("  All curses on this crystal are revealed.")
                .withStyle(ChatFormatting.DARK_GRAY));
        }

        int curseCount = 0;
        Object rawCurseCount = invokeNoArg(modifiers, "getCurseCount");
        if (rawCurseCount instanceof Number n) {
            curseCount = n.intValue();
        }
        TextColor curseColor = resolveCrystalCurseColor(api);
        if (curseCount > 0 && !hasClarity) {
            lines.add(new TextComponent("Cursed " + "\u2620".repeat(curseCount))
                .withStyle(Style.EMPTY.withColor(curseColor)));
            lines.add(new TextComponent("  Each curse shortens the vault by 2.5 minutes and adds 10% Rotten chance")
                .withStyle(ChatFormatting.DARK_GRAY));
        }

        Object rawList = invokeNoArg(modifiers, "getList");
        if (!(rawList instanceof Iterable<?> modStacks)) {
            return;
        }

        Object catalystConfig = null;
        if (api != null) {
            try {
                catalystConfig = api.modConfigs().getField("VAULT_CRYSTAL_CATALYST").get(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }

        List<Object> cursed = new ArrayList<>();
        List<Object> positive = new ArrayList<>();
        List<Object> negative = new ArrayList<>();
        List<Object> other = new ArrayList<>();

        for (Object modStack : modStacks) {
            if (modStack == null) {
                continue;
            }
            Object modId = invokeNoArg(modStack, "getModifierId");
            if (catalystConfig != null && modId != null) {
                boolean isCurse = invokeCatalystPredicate(catalystConfig, "isCurse", modId);
                boolean isGood = invokeCatalystPredicate(catalystConfig, "isGood", modId);
                boolean isBad = invokeCatalystPredicate(catalystConfig, "isBad", modId);
                boolean isUnlisted = invokeCatalystPredicate(catalystConfig, "isUnlisted", modId);
                if (isCurse) {
                    if (hasClarity) {
                        cursed.add(modStack);
                    }
                }
                if (isGood) {
                    positive.add(modStack);
                }
                if (isBad) {
                    negative.add(modStack);
                }
                if (isUnlisted) {
                    other.add(modStack);
                }
            } else {
                other.add(modStack);
            }
        }

        if (hasClarity && !cursed.isEmpty()) {
            addCrystalModifierGroup(new TextComponent("Cursed").withStyle(Style.EMPTY.withColor(curseColor)),
                cursed, lines);
        }
        if (!positive.isEmpty()) {
            addCrystalModifierGroup(new TextComponent("Positive Modifiers").withStyle(ChatFormatting.GREEN),
                positive, lines);
        }
        if (!negative.isEmpty()) {
            addCrystalModifierGroup(new TextComponent("Negative Modifiers").withStyle(ChatFormatting.RED),
                negative, lines);
        }
        if (!other.isEmpty()) {
            addCrystalModifierGroup(new TextComponent("Other Modifiers").withStyle(ChatFormatting.WHITE),
                other, lines);
        }
    }

    private static void addCrystalModifierGroup(
        Component header, List<Object> modStacks, List<Component> lines
    ) {
        lines.add(header);
        for (Object modStack : modStacks) {
            Object modifier = invokeNoArg(modStack, "getModifier");
            if (modifier == null) {
                continue;
            }
            Object rawSize = invokeNoArg(modStack, "getSize");
            int size = rawSize instanceof Number n ? n.intValue() : 1;
            String displayName = modifierDisplayName(modifier, size);
            if (displayName.isBlank()) {
                continue;
            }
            int rgb = modifierVisibleRgb(modifier, 0xFFFFFF);
            MutableComponent modLine = new TextComponent("  ");
            if (size > 1) {
                modLine.append(new TextComponent(size + "x ").withStyle(ChatFormatting.GRAY));
            }
            modLine.append(new TextComponent(displayName)
                .withStyle(style -> style.withColor(TextColor.fromRgb(rgb))));
            lines.add(modLine);

            String desc = modifierDisplayDescription(modifier, size);
            if (!desc.isBlank()) {
                lines.add(new TextComponent("    " + desc).withStyle(ChatFormatting.DARK_GRAY));
            }
        }
    }

    private static boolean invokeCatalystPredicate(Object catalystConfig, String methodName, Object modId) {
        try {
            Object result = catalystConfig.getClass().getMethod(methodName, modId.getClass())
                .invoke(catalystConfig, modId);
            return Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static TextColor resolveCrystalCurseColor(Api api) {
        if (api != null) {
            try {
                Object crystalConfig = api.modConfigs().getField("VAULT_CRYSTAL").get(null);
                if (crystalConfig != null) {
                    Object stability = crystalConfig.getClass().getField("MODIFIER_STABILITY").get(crystalConfig);
                    if (stability != null) {
                        Object color = stability.getClass().getField("curseColor").get(stability);
                        if (color instanceof TextColor tc) {
                            return tc;
                        }
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
        return TextColor.fromRgb(0x9B51FF);
    }

    private static void addCrystalHazardLines(Object hazardsObj, List<Component> lines) {
        if (hazardsObj == null) {
            return;
        }
        Object rawHazards = invokeNoArg(hazardsObj, "getHazards");
        if (!(rawHazards instanceof Collection<?> hazards) || hazards.isEmpty()) {
            return;
        }
        lines.add(new TextComponent("Hazards:").withStyle(ChatFormatting.RED));
        for (Object hazard : hazards) {
            if (hazard == null) {
                continue;
            }
            String name = safeString(invokeNoArg(hazard, "getName"));
            if (!name.isBlank()) {
                Object rawColor = invokeNoArg(hazard, "getTextColor");
                MutableComponent hLine = new TextComponent("  " + name);
                if (rawColor instanceof TextColor tc) {
                    int rgb = PerceptualAnsiColors.nearestVisibleRgb(tc.getValue() & 0xFFFFFF);
                    hLine = hLine.withStyle(style -> style.withColor(TextColor.fromRgb(rgb)));
                } else {
                    hLine = hLine.withStyle(ChatFormatting.DARK_RED);
                }
                lines.add(hLine);
            }
            String desc = safeString(invokeNoArg(hazard, "getDescription"));
            if (!desc.isBlank()) {
                lines.add(new TextComponent("    " + desc).withStyle(ChatFormatting.DARK_GRAY));
            }
        }
    }

    private static String formatTicks(long ticks) {
        long seconds = (ticks / 20L) % 60L;
        long minutes = (ticks / 20L / 60L) % 60L;
        long hours = ticks / 20L / 60L / 60L;
        return hours > 0L
            ? String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
            : String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    private static int deckCardLevelCap(Api api) {
        if (api != null) {
            try {
                Object cap = api.deckCardValues().getMethod("levelCap").invoke(null);
                if (cap instanceof Number n && n.intValue() > 0) {
                    return n.intValue();
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
        return 100;
    }

    private static int resolveVaultLevel(ClassLoader loader, Api api, Player player, int fallbackLevel) {
        if (player instanceof ServerPlayer serverPlayer) {
            try {
                Class<?> statsDataClass = tryLoadClass(loader, "iskallia.vault.world.data.PlayerVaultStatsData");
                if (statsDataClass != null) {
                    Object data = statsDataClass.getMethod("get", ServerLevel.class)
                        .invoke(null, serverPlayer.getLevel());
                    if (data != null) {
                        Object stats = statsDataClass.getMethod("getVaultStats", Player.class)
                            .invoke(data, serverPlayer);
                        if (stats != null) {
                            Object raw = stats.getClass().getMethod("getVaultLevel").invoke(stats);
                            if (raw instanceof Number n) {
                                int level = n.intValue();
                                if (api != null) {
                                    try {
                                        Object clamped = api.deckCardValues()
                                            .getMethod("clampLevel", int.class).invoke(null, level);
                                        if (clamped instanceof Number c) {
                                            return c.intValue();
                                        }
                                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                                    }
                                }
                                return Math.max(0, Math.min(level, fallbackLevel));
                            }
                        }
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
        return fallbackLevel;
    }

    private static Component taskLootLine(Object entry, Object modifier, int tier) {
        try {
            Object rawCounts = modifier.getClass().getMethod("getCounts").invoke(modifier);
            if (!(rawCounts instanceof java.util.Map<?, ?> counts)) {
                return null;
            }
            Object selected = entry.getClass().getMethod("getForTier", java.util.Map.class, int.class)
                .invoke(null, counts, tier);
            if (!(selected instanceof java.util.Optional<?> optional)) {
                return null;
            }
            Object selectedCount = optional.orElse(null);
            if (!(selectedCount instanceof Number count)) {
                return null;
            }
            Object result = modifier.getClass().getMethod("incomeLine", int.class, float.class)
                .invoke(modifier, count.intValue(), 1.0f);
            return result instanceof Component component ? component : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return null;
        }
    }

    static List<Component> filterCardLines(List<Component> lines) {
        return lines.stream().filter(Objects::nonNull).filter(line -> {
            String text = line.getString().stripLeading().toLowerCase(java.util.Locale.ROOT);
            return !text.startsWith("client cache") && !text.startsWith("baked rules");
        }).toList();
    }

    static boolean isVaultCharm(ItemStack stack) {
        Api api = api(stack);
        return api != null && api.vaultCharmItem().isInstance(stack.getItem());
    }

    /** The full gear tooltip Vault Hunters builds for its own server snapshots, or null when not applicable. */
    static List<Component> gearTooltip(ItemStack stack, Player player) {
        Api api = api(stack);
        if (api == null) {
            return null;
        }
        Item item = stack.getItem();
        try {
            if (!api.tooltipItem().isInstance(item) || api.charm().isInstance(item)) {
                return null;
            }
            Object data = readAttributeData(api, stack);
            if (!api.vaultGearData().isInstance(data)) {
                return null;
            }
            Object tooltip = api.gearTooltip().getConstructor(boolean.class, boolean.class, boolean.class)
                .newInstance(true, true, true);
            Object result;
            if (player instanceof ServerPlayer serverPlayer) {
                Object viewer = api.viewer().getMethod("forSnapshot", ServerPlayer.class, boolean.class)
                    .invoke(null, serverPlayer, false);
                result = api.tooltipItem().getMethod("createTooltip", ItemStack.class, api.gearTooltip(), api.viewer())
                    .invoke(item, stack, tooltip, viewer);
            } else {
                result = api.tooltipItem().getMethod("createTooltip", ItemStack.class, api.gearTooltip())
                    .invoke(item, stack, tooltip);
            }
            List<Component> lines = new ArrayList<>();
            if (result instanceof List<?> values) {
                for (Object value : values) {
                    if (value instanceof Component component) {
                        lines.add(component);
                    }
                }
            }
            return lines;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            NativeChat.warn("vault tooltip", stack, exception);
            return List.of();
        }
    }

    /** Native Vault attribute lines also cover charms and other non-VaultGearData gear. */
    static List<Component> attributeTooltip(ItemStack stack) {
        Api api = api(stack);
        if (api == null) {
            return List.of();
        }
        try {
            Object data = readAttributeData(api, stack);
            if (data == null) {
                return List.of();
            }
            Object values = api.attributeData().getMethod("getAttributes").invoke(data);
            if (!(values instanceof Iterable<?> attributes)) {
                return List.of();
            }
            List<Component> lines = new ArrayList<>();
            for (Object instance : attributes) {
                Object attribute = instance.getClass().getMethod("getAttribute").invoke(instance);
                Object reader = attribute.getClass().getMethod("getReader").invoke(attribute);
                Object value = instance.getClass().getMethod("getValue").invoke(instance);
                Object label = reader.getClass().getMethod("getModifierName").invoke(reader);
                Object display = reader.getClass().getMethod("getValueDisplay", Object.class).invoke(reader, value);
                if (label instanceof String name && !name.isBlank() && display instanceof Component component) {
                    lines.add(new net.minecraft.network.chat.TextComponent(name + ": ").append(component));
                }
            }
            return lines;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault attribute details unavailable for " + stack.getItem());
            return List.of();
        }
    }

    /** Server-safe category details for Vault curios whose ordinary tooltip can touch client-only state. */
    static List<Component> specialTooltip(ItemStack stack) {
        return specialTooltip(stack, null);
    }

    static List<Component> specialTooltip(ItemStack stack, Player player) {
        Api api = api(stack);
        if (api == null) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>();
        Item item = stack.getItem();
        try {
            addUsesLine(api, stack, lines);
            if (api.vaultCharmItem().isInstance(item)) {
                Object god = optionalValue(api.vaultCharmItem().getMethod("getGod", ItemStack.class).invoke(null, stack));
                if (god != null) {
                    Object godName = god.getClass().getMethod("getName").invoke(god);
                    Object godColor = god.getClass().getMethod("getColor").invoke(god);
                    addLine(lines, "God", godName, godColor);
                    Object reputation = optionalValue(api.vaultCharmItem()
                        .getMethod("getGodReputation", ItemStack.class).invoke(null, stack));
                    addLine(lines, "Reputation", charmReputationDisplay(stack, player, god, reputation), godColor);
                }
            } else if (api.charmEffectItem().isInstance(item)) {
                Object effect = optionalValue(api.charmEffectItem().getMethod("getCharm", ItemStack.class)
                    .invoke(null, stack));
                addConfiguredEffect(lines, effect, "getCharmConfig", "Charm");
            } else if (api.trinketItem().isInstance(item)) {
                Object effect = optionalValue(api.trinketItem().getMethod("getTrinket", ItemStack.class)
                    .invoke(null, stack));
                addConfiguredEffect(lines, effect, "getTrinketConfig", "Trinket");
            } else if (isCompanionRelic(item)) {
                addCompanionRelicLines(stack, lines);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault Curios data unavailable for " + stack.getItem());
        }
        return lines;
    }

    private static Object charmReputationDisplay(ItemStack stack, Player player, Object god, Object itemReputation) {
        Integer value = itemReputation instanceof Number number ? number.intValue() : null;
        if ((value == null || value == 0) && player != null && god != null) {
            Integer playerRep = playerGodReputation(stack, player, god);
            if (playerRep != null) {
                value = playerRep;
            }
        }
        if ((value == null || value == 0) && stack.hasTag()) {
            Integer tagRep = findReputationInTag(stack.getTag());
            if (tagRep != null) {
                value = tagRep;
            }
        }
        if (value == null) {
            return itemReputation;
        }
        return value + " / 50";
    }

    private static Integer playerGodReputation(ItemStack stack, Player player, Object god) {
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> repDataClass = Class.forName("iskallia.vault.world.data.PlayerReputationData", false, loader);
            Object data = null;
            if (player instanceof ServerPlayer serverPlayer && serverPlayer.getServer() != null) {
                for (java.lang.reflect.Method method : repDataClass.getMethods()) {
                    if (!java.lang.reflect.Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 1) {
                        continue;
                    }
                    Class<?> param = method.getParameterTypes()[0];
                    if (param.isInstance(serverPlayer.getServer())) {
                        data = method.invoke(null, serverPlayer.getServer());
                        break;
                    }
                    if (param.isInstance(serverPlayer.getLevel())) {
                        data = method.invoke(null, serverPlayer.getLevel());
                        break;
                    }
                }
            }
            if (data == null) {
                for (java.lang.reflect.Method method : repDataClass.getMethods()) {
                    if (java.lang.reflect.Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
                        && repDataClass.isAssignableFrom(method.getReturnType())) {
                        data = method.invoke(null);
                        break;
                    }
                }
            }
            if (data == null) {
                return null;
            }
            for (java.lang.reflect.Method method : repDataClass.getMethods()) {
                if (method.getParameterCount() != 2 || !method.getName().toLowerCase(java.util.Locale.ROOT).contains("rep")) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                Object first = params[0].isInstance(player.getUUID()) ? player.getUUID()
                    : params[0].isInstance(player) ? player : null;
                Object second = params[1].isInstance(god) ? god : null;
                if (first != null && second != null) {
                    Object result = optionalValue(method.invoke(data, first, second));
                    if (result instanceof Number number) {
                        return number.intValue();
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return null;
    }

    private static Integer findReputationInTag(net.minecraft.nbt.CompoundTag tag) {
        if (tag == null) {
            return null;
        }
        for (String key : tag.getAllKeys()) {
            String lower = key.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("reputation") && tag.contains(key, net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)) {
                int candidate = tag.getInt(key);
                if (candidate != 0) {
                    return candidate;
                }
            }
            if (tag.contains(key, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                Integer nested = findReputationInTag(tag.getCompound(key));
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    static boolean isEtchingItem(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && "iskallia.vault.item.gear.EtchingItem".equals(stack.getItem().getClass().getName());
    }

    static List<Component> etchingTooltip(ItemStack stack) {
        Api api = api(stack);
        if (api == null) {
            return List.of();
        }
        try {
            Object entry = optionalValue(stack.getItem().getClass()
                .getMethod("findEtchingEntry", ItemStack.class).invoke(null, stack));
            Object roll = optionalValue(api.etchingRoll().getMethod("of", ItemStack.class).invoke(null, stack));
            if (entry == null && roll != null) {
                Object modifier = roll.getClass().getMethod("getModifier").invoke(roll);
                Object identifier = modifier == null ? null
                    : modifier.getClass().getMethod("getModifierIdentifier").invoke(modifier);
                Object config = api.modConfigs().getField("ETCHINGS").get(null);
                if (identifier != null && config != null) {
                    entry = api.etchingConfig().getMethod("getEtchingConfig", identifier.getClass())
                        .invoke(config, identifier);
                }
            }
            if (entry == null) {
                return List.of();
            }
            List<Component> lines = new ArrayList<>();
            Object rawName = entry.getClass().getMethod("getName").invoke(entry);
            int nameRgb = 0xFFFFFF;
            try {
                Object nameColors = api.etchingRoll().getMethod("nameColorsOf", ItemStack.class).invoke(null, stack);
                if (nameColors != null
                    && nameColors.getClass().getMethod("baseRgb").invoke(nameColors) instanceof Number number) {
                    nameRgb = number.intValue() & 0xFFFFFF;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                Object color = entry.getClass().getMethod("getComponentColor").invoke(entry);
                if (color instanceof TextColor textColor) {
                    nameRgb = textColor.getValue() & 0xFFFFFF;
                }
            }
            if (rawName != null && !String.valueOf(rawName).isBlank()) {
                final int titleRgb = nameRgb;
                lines.add(new net.minecraft.network.chat.TextComponent(String.valueOf(rawName))
                    .withStyle(style -> style.withColor(TextColor.fromRgb(titleRgb))));
            }
            if (roll != null) {
                int greedTier = ((Number) roll.getClass().getMethod("getGreedTier").invoke(roll)).intValue();
                Object tierLine = api.etchingTooltipLines().getMethod("tier", int.class).invoke(null, greedTier);
                if (tierLine instanceof Component tierComponent && !tierComponent.getString().isBlank()) {
                    lines.add(tierComponent);
                }
            }
            Class<?> helper = Class.forName("iskallia.vault.gear.etching.EtchingHelper", false,
                stack.getItem().getClass().getClassLoader());
            Object etching = helper.getMethod("getEtching", ItemStack.class).invoke(null, stack);
            String rawDesc = String.valueOf(entry.getClass().getMethod("getDescription").invoke(entry));
            Object formatted = helper.getMethod("formatDescription", String.class, java.util.Optional.class)
                .invoke(null, rawDesc, etching);
            if (formatted != null && !String.valueOf(formatted).isBlank()) {
                net.minecraft.network.chat.MutableComponent desc =
                    new net.minecraft.network.chat.TextComponent("");
                int currentRgb = 0xAAAAAA;
                java.util.regex.Matcher matcher =
                    java.util.regex.Pattern.compile("<([^>]+)>").matcher(String.valueOf(formatted));
                int cursor = 0;
                while (matcher.find()) {
                    if (matcher.start() > cursor) {
                        final int spanRgb = currentRgb;
                        desc.append(new net.minecraft.network.chat.TextComponent(
                            String.valueOf(formatted).substring(cursor, matcher.start()))
                            .withStyle(style -> style.withColor(TextColor.fromRgb(spanRgb))));
                    }
                    String tag = matcher.group(1).strip().toLowerCase(java.util.Locale.ROOT);
                    net.minecraft.ChatFormatting named = net.minecraft.ChatFormatting.getByName(tag);
                    if (named != null && named.getColor() != null) {
                        currentRgb = named.getColor() & 0xFFFFFF;
                    } else if (tag.startsWith("#") && tag.length() == 7) {
                        try {
                            currentRgb = Integer.parseInt(tag.substring(1), 16) & 0xFFFFFF;
                        } catch (NumberFormatException ignored) {
                        }
                    } else if (tag.equals("reset") || tag.startsWith("/")) {
                        currentRgb = 0xAAAAAA;
                    }
                    cursor = matcher.end();
                }
                if (cursor < String.valueOf(formatted).length()) {
                    final int spanRgb = currentRgb;
                    desc.append(new net.minecraft.network.chat.TextComponent(
                        String.valueOf(formatted).substring(cursor))
                        .withStyle(style -> style.withColor(TextColor.fromRgb(spanRgb))));
                }
                lines.add(desc);
            }
            if (lines.size() <= (roll != null ? 2 : 1)) {
                Object coloredDescription = entry.getClass().getMethod("getColoredDescription").invoke(entry);
                if (coloredDescription instanceof Component descComponent && !descComponent.getString().isBlank()) {
                    lines.add(descComponent);
                }
            }
            Object groups = entry.getClass().getMethod("getAllowedTypeGroups").invoke(entry);
            if (!(groups instanceof List<?> groupList) || groupList.isEmpty()) {
                groups = entry.getClass().getMethod("getTypeGroups").invoke(entry);
            }
            if (groups instanceof List<?> values && !values.isEmpty()) {
                List<String> names = values.stream().map(String::valueOf).toList();
                String target = names.contains("Offensive") && names.contains("Defensive")
                    && names.contains("Utility") ? "Any gear" : String.join(", ", names);
                lines.add(new net.minecraft.network.chat.TextComponent("Goes on: ")
                    .withStyle(style -> style.withColor(TextColor.fromRgb(0xAAAAAA)))
                    .append(new net.minecraft.network.chat.TextComponent(target)
                        .withStyle(style -> style.withColor(TextColor.fromRgb(0xFFFFFF)))));
                lines.add(new net.minecraft.network.chat.TextComponent("Apply at the Etching Table")
                    .withStyle(style -> style.withColor(TextColor.fromRgb(0x555555))));
            }
            return lines.stream().filter(Objects::nonNull).toList();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault etching tooltip unavailable; skipping client tooltip hook");
            return List.of();
        }
    }

    static List<Component> companionTooltip(ItemStack stack) {
        Api api = api(stack);
        if (api == null || !api.companionItem().isInstance(stack.getItem())) {
            return List.of();
        }
        try {
            if (!Boolean.TRUE.equals(api.companionItem().getMethod("hasCompanionData", ItemStack.class)
                .invoke(null, stack))) {
                return List.of();
            }
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            List<Component> lines = new ArrayList<>();

            Object series = api.companionItem().getMethod("getPetSeries", ItemStack.class).invoke(null, stack);
            if (series != null) {
                String seriesName = series instanceof Enum<?> e
                    ? title(e.name())
                    : title(String.valueOf(series));
                String petType = safeString(invokeStatic(api.companionItem(), "getPetType", ItemStack.class, stack));
                if (petType.isBlank() && stack.getTag() != null) {
                    petType = stack.getTag().getString("PetType").strip();
                }
                String typeTitle = petType.isBlank() ? "" : title(petType.replace('_', ' '));
                String customPetName = stack.getTag() == null ? "" : stack.getTag().getString("PetName").strip();

                String seriesValue = seriesName;
                if (!typeTitle.isBlank() && !customPetName.isBlank()
                    && !customPetName.equalsIgnoreCase(typeTitle)
                    && !customPetName.equalsIgnoreCase(petType)) {
                    seriesValue += " (" + typeTitle + " - " + customPetName + ")";
                } else if (!typeTitle.isBlank()) {
                    seriesValue += " (" + typeTitle + ")";
                } else if (!customPetName.isBlank()) {
                    seriesValue += " (" + customPetName + ")";
                }
                lines.add(new TextComponent("Series: ").withStyle(ChatFormatting.WHITE)
                    .append(new TextComponent(seriesValue)
                        .withStyle(style -> style.withColor(TextColor.fromRgb(SERIES_BLUE)))));

                boolean isLegend = (series instanceof Enum<?> e && "LEGEND".equals(e.name()))
                    || "LEGEND".equalsIgnoreCase(String.valueOf(series));
                if (isLegend) {
                    String skin = safeString(invokeStatic(api.companionItem(), "getSkinName", ItemStack.class, stack));
                    if (!skin.isBlank()) {
                        lines.add(new TextComponent("Skin: ").withStyle(ChatFormatting.WHITE)
                            .append(new TextComponent(skin)
                                .withStyle(style -> style.withColor(TextColor.fromRgb(SERIES_BLUE)))));
                    }
                }
            }

            Object temporal = optionalValue(api.companionItem()
                .getMethod("getTemporalModifier", ItemStack.class).invoke(null, stack));
            if (temporal != null) {
                lines.add(new TextComponent("Temporal Modifier").withStyle(ChatFormatting.AQUA));
                addTemporalModifierLines(loader, temporal, lines);
            }

            addCompanionPassiveModifiers(api, loader, stack, lines);
            return lines;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG, "Vault companion details unavailable");
            return List.of();
        }
    }

    private static void addTemporalModifierLines(ClassLoader loader, Object temporalId, List<Component> lines) {
        Object modifier = lookupVaultModifier(loader, temporalId);
        if (modifier != null) {
            String displayName = safeString(invokeNoArg(modifier, "getDisplayName"));
            if (!displayName.isBlank()) {
                int rgb = modifierVisibleRgb(modifier, 0xFF55FF);
                lines.add(new TextComponent(" " + displayName)
                    .withStyle(style -> style.withColor(TextColor.fromRgb(rgb))));
            }
            String desc = modifierDisplayDescription(modifier, 1);
            if (!desc.isBlank()) {
                lines.add(new TextComponent(" " + desc).withStyle(ChatFormatting.DARK_GRAY));
            }
            return;
        }
        String path = String.valueOf(temporalId);
        int separator = path.indexOf(':');
        if (separator >= 0) {
            path = path.substring(separator + 1);
        }
        lines.add(new TextComponent(" " + title(path.replace('_', ' ')))
            .withStyle(style -> style.withColor(TextColor.fromRgb(0xFF55FF))));
    }

    private static void addCompanionPassiveModifiers(
        Api api, ClassLoader loader, ItemStack stack, List<Component> lines
    ) {
        Object rawAllRelics = invokeStatic(api.companionItem(), "getAllRelics", ItemStack.class, stack);
        Object rawAncientRelic = optionalValue(invokeStatic(api.companionItem(), "getAncientRelic", ItemStack.class, stack));

        Map<Object, Integer> modifierCounts = new LinkedHashMap<>();
        if (rawAllRelics instanceof Map<?, ?> relicsMap) {
            for (Object pair : relicsMap.values()) {
                collectRelicPairModifiers(pair, modifierCounts);
            }
        }
        if (rawAncientRelic != null) {
            collectRelicPairModifiers(rawAncientRelic, modifierCounts);
        }
        if (modifierCounts.isEmpty()) {
            return;
        }

        if (!lines.isEmpty()) {
            lines.add(TextComponent.EMPTY);
        }
        lines.add(new TextComponent("Relics").withStyle(ChatFormatting.GREEN));
        for (Map.Entry<Object, Integer> entry : modifierCounts.entrySet()) {
            Object modId = entry.getKey();
            int count = entry.getValue();
            Object modifier = lookupVaultModifier(loader, modId);
            if (modifier != null) {
                String name = modifierDisplayName(modifier, count);
                int rgb = modifierVisibleRgb(modifier, 0xFFFFFF);
                MutableComponent modLine = new TextComponent(" ");
                if (count > 1) {
                    modLine.append(new TextComponent(count + "x ").withStyle(ChatFormatting.GRAY));
                }
                modLine.append(new TextComponent(name)
                    .withStyle(style -> style.withColor(TextColor.fromRgb(rgb))));
                lines.add(modLine);

                String desc = modifierDisplayDescription(modifier, count);
                if (!desc.isBlank()) {
                    lines.add(new TextComponent(" " + desc).withStyle(ChatFormatting.DARK_GRAY));
                }
            } else {
                lines.add(new TextComponent(" " + modId).withStyle(ChatFormatting.GRAY));
            }
        }
    }

    private static void collectRelicPairModifiers(Object pair, Map<Object, Integer> counts) {
        if (pair == null) {
            return;
        }
        Object second = invokeNoArg(pair, "getSecond");
        if (second instanceof Iterable<?> modIds) {
            for (Object modId : modIds) {
                if (modId != null) {
                    counts.merge(modId, 1, Integer::sum);
                }
            }
        }
    }

    static List<Component> charmPrefixTooltip(ItemStack stack) {
        Api api = api(stack);
        if (api == null || !api.charm().isInstance(stack.getItem())) {
            return List.of();
        }
        try {
            Object data = readAttributeData(api, stack);
            if (!api.vaultGearData().isInstance(data)) {
                return List.of();
            }
            Object prefix = api.affixType().getMethod("valueOf", String.class).invoke(null, "PREFIX");
            Object modifiers = api.vaultGearData().getMethod("getModifiers", api.affixType()).invoke(data, prefix);
            if (!(modifiers instanceof Iterable<?> values)) {
                return List.of();
            }
            List<Component> lines = new ArrayList<>();
            for (Object modifier : values) {
                Object display = modifier.getClass().getMethod("getSnapshotDisplay", api.vaultGearData(), api.affixType(),
                    ItemStack.class, boolean.class).invoke(modifier, data, prefix, stack, false);
                Object component = optionalValue(display);
                if (component instanceof Component text) {
                    lines.add(text);
                }
            }
            return List.copyOf(lines);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG, "Vault charm prefixes unavailable");
            return List.of();
        }
    }

    static List<Component> pouchTooltip(ItemStack stack) {
        Api api = api(stack);
        if (api == null || !api.coinPouchItem().isInstance(stack.getItem())) {
            return List.of();
        }
        try {
            Object contained = api.coinPouchItem().getMethod("getContainedStacks", ItemStack.class).invoke(null, stack);
            return contained instanceof ItemStack[] stacks ? pouchLines(stacks) : List.of();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault pouch contents unavailable for " + stack.getItem());
            return List.of();
        }
    }

    static List<Component> pouchLines(ItemStack[] contents) {
        if (contents == null || contents.length == 0) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>();
        for (ItemStack content : contents) {
            if (content == null || content.isEmpty() || content.getCount() <= 0) {
                continue;
            }
            Component name = content.getHoverName();
            net.minecraft.network.chat.MutableComponent count = new net.minecraft.network.chat.TextComponent(
                Integer.toString(content.getCount()))
                .withStyle(style -> style.withColor(0xFFFFFF));
            lines.add(count.append(new net.minecraft.network.chat.TextComponent(" × ")
                .withStyle(style -> style.withColor(0xAAAAAA))).append(name));
        }
        return List.copyOf(lines);
    }

    private static void addConfiguredEffect(List<Component> lines, Object effect, String configGetter, String label)
        throws ReflectiveOperationException {
        if (effect == null) {
            return;
        }
        Object config = effect.getClass().getMethod(configGetter).invoke(effect);
        if (config == null) {
            return;
        }
        Object name = config.getClass().getMethod("getName").invoke(config);
        Object color = config.getClass().getMethod("getComponentColor").invoke(config);
        addLine(lines, label, name, color);
        if (configGetter.equals("getTrinketConfig")) {
            Object effectText = config.getClass().getMethod("getEffectText").invoke(config);
            addLine(lines, "Effect", effectText, color);
        } else {
            Object god = config.getClass().getMethod("getGod").invoke(config);
            if (god != null) {
                Object godName = god.getClass().getMethod("getName").invoke(god);
                addLine(lines, "God", godName, color);
            }
        }
    }

    private static void addUsesLine(Api api, ItemStack stack, List<Component> lines) throws ReflectiveOperationException {
        if (api.usesItem().isInstance(stack.getItem())) {
            Object line = api.vaultCharmItem().getMethod("usesLine", ItemStack.class, boolean.class)
                .invoke(null, stack, false);
            if (line instanceof Component component) {
                lines.add(component);
            }
        }
    }

    private static Object optionalValue(Object value) {
        return value instanceof java.util.Optional<?> optional ? optional.orElse(null) : value;
    }

    private static void addLine(List<Component> lines, String label, Object value, Object color) {
        if (value == null || String.valueOf(value).isBlank()) {
            return;
        }
        Component rendered = value instanceof Component component
            ? component : new net.minecraft.network.chat.TextComponent(String.valueOf(value));
        if (color instanceof TextColor textColor) {
            rendered = rendered.copy().withStyle(style -> style.withColor(textColor));
        } else if (color instanceof Number rgb) {
            rendered = rendered.copy().withStyle(style -> style.withColor(rgb.intValue() & 0xFFFFFF));
        }
        lines.add(new net.minecraft.network.chat.TextComponent(label + ": ").withStyle(style -> style.withColor(0xAAAAAA))
            .append(rendered));
    }

    private static void addLine(List<Component> lines, String label, Object value, int rgb) {
        addLine(lines, label, value, TextColor.fromRgb(rgb));
    }

    /** The gear's real Vault Hunters rarity (Scrappy, Common, Rare, Epic, Omega, ...) and its colour. */
    static Result rarity(ItemStack stack) {
        if (isCompanionRelic(stack.getItem())) {
            return companionRelicRarity(stack);
        }

        if (isToolItem(stack)) {
            Result titleRarity = titleColorRarity(stack);
            if (titleRarity != null) {
                return titleRarity;
            }
            Result materialRarity = toolMaterialResult(stack);
            return materialRarity == null ? rareResult() : materialRarity;
        }

        Api api = api(stack);
        if (api == null) {
            return null;
        }
        try {
            Object data = readAttributeData(api, stack);
            if (api.vaultGearData().isInstance(data)) {
                Object rarity = api.vaultGearData().getMethod("getRarity").invoke(data);
                if (rarity instanceof Enum<?> value) {
                    Object color = rarity.getClass().getMethod("getColor").invoke(rarity);
                    int rgb = color instanceof TextColor textColor ? textColor.getValue() & 0xFFFFFF : -1;
                    if (!value.name().equals("SCRAPPY")) {
                        return new Result(title(value.name()), rgb);
                    }
                }
            }
            Result titleRarity = titleColorRarity(stack);
            return titleRarity;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return titleColorRarity(stack);
        }
    }

    static Result toolMaterialResult(String enumName) {
        if (enumName == null || enumName.isBlank()) {
            return null;
        }
        return rareResult();
    }

    private static boolean isCompanionRelic(Item item) {
        if (item == null) {
            return false;
        }
        try {
            Class<?> relicClass = Class.forName("iskallia.vault.item.CompanionRelicItem", false,
                item.getClass().getClassLoader());
            return relicClass.isInstance(item);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return false;
        }
    }

    private static Result companionRelicRarity(ItemStack stack) {
        try {
            Class<?> relicClass = Class.forName("iskallia.vault.item.CompanionRelicItem", false,
                stack.getItem().getClass().getClassLoader());
            if (Boolean.TRUE.equals(relicClass.getMethod("isAncient", ItemStack.class).invoke(null, stack))) {
                return new Result("Ancient", 0xFFD700);
            }
            if (Boolean.TRUE.equals(relicClass.getMethod("isGreed", ItemStack.class).invoke(null, stack))) {
                return new Result("Greedy", 0x2ECC71);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
        }
        return new Result("Relic", 0xD9CF43);
    }

    static List<Component> companionRelicTooltip(ItemStack stack) {
        if (!isCompanionRelic(stack)) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>();
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> relicClass = tryLoadClass(loader, "iskallia.vault.item.CompanionRelicItem");
            if (relicClass == null) {
                return List.of();
            }
            Object rawModifiers = relicClass.getMethod("getModifiers", ItemStack.class).invoke(null, stack);
            if (!(rawModifiers instanceof Iterable<?> modifierIds)) {
                return List.of();
            }
            for (Object id : modifierIds) {
                if (id == null) {
                    continue;
                }
                Object modifier = lookupVaultModifier(loader, id);
                if (modifier == null) {
                    continue;
                }
                String displayName = safeString(invokeNoArg(modifier, "getDisplayName"));
                if (!displayName.isBlank()) {
                    int rgb = modifierVisibleRgb(modifier, 0xFFFFFF);
                    lines.add(new TextComponent(" " + displayName)
                        .withStyle(style -> style.withColor(TextColor.fromRgb(rgb))));
                }
                String desc = safeString(invokeNoArg(modifier, "getDisplayDescription"));
                if (!desc.isBlank()) {
                    lines.add(new TextComponent(" " + desc).withStyle(ChatFormatting.DARK_GRAY));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault companion relic modifiers unavailable");
        }
        return lines;
    }

    private static void addCompanionRelicLines(ItemStack stack, List<Component> lines) {
        lines.addAll(companionRelicTooltip(stack));
    }

    private static Object lookupVaultModifier(ClassLoader loader, Object modifierId) {
        if (modifierId == null) {
            return null;
        }
        try {
            Class<?> registryClass = tryLoadClass(loader,
                "iskallia.vault.core.vault.modifier.registry.VaultModifierRegistry");
            if (registryClass == null) {
                return null;
            }
            return optionalValue(registryClass.getMethod("getOpt", modifierId.getClass()).invoke(null, modifierId));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static int modifierVisibleRgb(Object modifier, int fallbackRgb) {
        Object displayColor = invokeNoArg(modifier, "getDisplayTextColor");
        if (displayColor instanceof TextColor color) {
            return PerceptualAnsiColors.nearestVisibleRgb(color.getValue() & 0xFFFFFF);
        }
        return fallbackRgb;
    }

    private static String modifierDisplayName(Object modifier, int count) {
        try {
            Object formatted = modifier.getClass().getMethod("getDisplayNameFormatted", int.class)
                .invoke(modifier, count);
            String text = safeString(formatted);
            if (!text.isBlank()) {
                return text;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return safeString(invokeNoArg(modifier, "getDisplayName"));
    }

    private static String modifierDisplayDescription(Object modifier, int count) {
        try {
            Object formatted = modifier.getClass().getMethod("getDisplayDescriptionFormatted", int.class)
                .invoke(modifier, count);
            String text = safeString(formatted);
            if (!text.isBlank()) {
                return text;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        return safeString(invokeNoArg(modifier, "getDisplayDescription"));
    }

    private static Class<?> tryLoadClass(ClassLoader loader, String name) {
        Class<?> cached = OPTIONAL_CLASSES.get(name);
        if (cached != null) {
            return cached == Void.class ? null : cached;
        }
        try {
            Class<?> loaded = Class.forName(name, false, loader);
            OPTIONAL_CLASSES.put(name, loaded);
            return loaded;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            OPTIONAL_CLASSES.put(name, Void.class);
            return null;
        }
    }

    private static Object invokeNoArg(Object target, String methodName) {
        if (target == null) {
            return null;
        }
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static boolean invokeBooleanNoArg(Object target, String methodName, boolean fallback) {
        Object result = invokeNoArg(target, methodName);
        return result instanceof Boolean b ? b : fallback;
    }

    private static Object invokeStatic(Class<?> type, String methodName, Class<?> paramType, Object arg) {
        if (type == null) {
            return null;
        }
        try {
            return type.getMethod(methodName, paramType).invoke(null, arg);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Object readField(Object target, String fieldName) {
        if (target == null) {
            return null;
        }
        Class<?> current = target.getClass();
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (IllegalAccessException | RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String safeString(Object value) {
        return value == null ? "" : String.valueOf(value).strip();
    }

    private static Result titleColorRarity(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        TextColor color = stack.getHoverName().getStyle().getColor();
        if (color == null) {
            return null;
        }
        int rgb = color.getValue() & 0xFFFFFF;
        return switch (rgb) {
            case 0x55FFFF -> new Result("Rare", 0x55FFFF);
            case 0xFF55FF, 0xAA00AA -> new Result("Epic", 0xFF55FF);
            case 0x55FF55 -> new Result("Omega", 0x55FF55);
            case 0xED7B24 -> new Result("Unique", 0xED7B24);
            default -> null;
        };
    }

    private static Result rareResult() {
        return new Result("Rare", 0x55FFFF);
    }

    static String toolMaterialName(String enumName) {
        if (enumName == null || enumName.isBlank()) {
            return null;
        }
        String normalized = enumName.toUpperCase(java.util.Locale.ROOT)
            .replace("_INGOT", "").replace('_', ' ');
        return title(normalized);
    }

    private static String title(String value) {
        String normalized = value == null ? "" : value.strip().replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        if (normalized.isEmpty()) {
            return normalized;
        }
        StringBuilder titled = new StringBuilder(normalized.length());
        boolean capitalize = true;
        for (int index = 0; index < normalized.length(); index++) {
            char character = normalized.charAt(index);
            titled.append(capitalize ? Character.toUpperCase(character) : character);
            capitalize = character == ' ';
        }
        return titled.toString();
    }

    private static boolean isToolItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            Class<?> toolItem = Class.forName("iskallia.vault.item.tool.ToolItem", false,
                VaultHunters.class.getClassLoader());
            return toolItem.isInstance(stack.getItem());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return false;
        }
    }

    private static Result toolMaterialResult(ItemStack stack) {
        try {
            Class<?> toolItem = Class.forName("iskallia.vault.item.tool.ToolItem", false,
                VaultHunters.class.getClassLoader());
            Object material = toolItem.getMethod("getMaterial", ItemStack.class).invoke(null, stack);
            return material instanceof Enum<?> value ? toolMaterialResult(value.name()) : rareResult();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return rareResult();
        }
    }

    private static Object readAttributeData(Api api, ItemStack stack) throws ReflectiveOperationException {
        return api.attributeData().getMethod("read", ItemStack.class).invoke(null, stack);
    }

    private static Api api(ItemStack stack) {
        if (!resolved) {
            synchronized (VaultHunters.class) {
                if (!resolved) {
                    resolved = true;
                    if (loaded()) {
                        api = load(stack.getItem().getClass().getClassLoader());
                    }
                }
            }
        }
        return api;
    }

    private static Api load(ClassLoader loader) {
        try {
            return new Api(
                Class.forName("iskallia.vault.gear.tooltip.VaultGearTooltipItem", false, loader),
                Class.forName("iskallia.vault.gear.tooltip.GearTooltip", false, loader),
                Class.forName("iskallia.vault.gear.tooltip.GearTooltipViewer", false, loader),
                Class.forName("iskallia.vault.gear.data.AttributeGearData", false, loader),
                Class.forName("iskallia.vault.gear.data.VaultGearData", false, loader),
                Class.forName("iskallia.vault.item.gear.VaultCharmItem", false, loader),
                Class.forName("iskallia.vault.item.gear.CharmItem", false, loader),
                Class.forName("iskallia.vault.item.gear.TrinketItem", false, loader),
                Class.forName("iskallia.vault.item.gear.IVaultUsesItem", false, loader),
                Class.forName("iskallia.vault.item.gear.VaultCharmItem", false, loader),
                Class.forName("iskallia.vault.item.CoinPouchItem", false, loader),
                Class.forName("iskallia.vault.item.CardDeckItem", false, loader),
                Class.forName("iskallia.vault.item.CardItem", false, loader),
                Class.forName("iskallia.vault.core.card.Card", false, loader),
                Class.forName("iskallia.vault.core.card.modifier.card.CardModifier", false, loader),
                Class.forName("iskallia.vault.core.card.CardEntry$Color", false, loader),
                Class.forName("iskallia.vault.gear.attribute.VaultGearAttributeInstance", false, loader),
                Class.forName("iskallia.vault.core.card.CardScaler", false, loader),
                Class.forName("iskallia.vault.core.card.modifier.card.TaskLootCardModifier", false, loader),
                Class.forName("iskallia.vault.core.card.deck.DeckCardValues", false, loader),
                Class.forName("iskallia.vault.core.card.deck.DeckLinks", false, loader),
                Class.forName("iskallia.vault.gear.etching.EtchingRoll", false, loader),
                Class.forName("iskallia.vault.gear.etching.EtchingTooltipLines", false, loader),
                Class.forName("iskallia.vault.init.ModConfigs", false, loader),
                Class.forName("iskallia.vault.config.gear.VaultEtchingConfig", false, loader),
                Class.forName("iskallia.vault.item.CompanionItem", false, loader),
                Class.forName("iskallia.vault.gear.attribute.VaultGearModifier$AffixType", false, loader));
        } catch (ReflectiveOperationException | LinkageError exception) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.WARNING,
                "Vault Hunters is loaded but its gear API was not found; using generic item data", exception);
            return null;
        }
    }

    private static Object invokeDeclaredNoArg(Object target, String methodName) {
        if (target == null) {
            return null;
        }
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                var m = c.getDeclaredMethod(methodName);
                m.setAccessible(true);
                return m.invoke(target);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
        return invokeNoArg(target, methodName);
    }
}
