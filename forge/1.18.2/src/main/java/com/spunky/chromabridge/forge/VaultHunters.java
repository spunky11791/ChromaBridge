package com.spunky.chromabridge.forge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
        Api api = api(stack);
        return api != null && api.cardDeckItem().isInstance(stack.getItem());
    }

    static boolean isCardItem(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && "iskallia.vault.item.CardItem".equals(stack.getItem().getClass().getName());
    }

    static List<Component> cardTooltip(ItemStack stack) {
        Api api = api(stack);
        if (api == null || !isCardItem(stack)) {
            return List.of();
        }
        try {
            Object card = api.cardItem().getMethod("getCard", ItemStack.class).invoke(null, stack);
            if (card == null) {
                return List.of();
            }
            int tier = ((Number) card.getClass().getMethod("getTier").invoke(card)).intValue();
            Object rawEntries = card.getClass().getMethod("getEntries").invoke(card);
            if (!(rawEntries instanceof Iterable<?> entries)) {
                return List.of();
            }
            List<Component> lines = new ArrayList<>();
            Object prefix = api.affixType().getMethod("valueOf", String.class).invoke(null, "PREFIX");
            for (Object entry : entries) {
                Object modifier = entry.getClass().getMethod("getModifier").invoke(entry);
                if (modifier != null) {
                    if (api.taskLootModifier().isInstance(modifier)) {
                        Component taskLootLine = taskLootLine(entry, modifier, tier);
                        if (taskLootLine != null) {
                            lines.add(taskLootLine);
                        }
                    }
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
                Object scaler = entry.getClass().getMethod("getScaler").invoke(entry);
                if (scaler != null) {
                    Object description = api.cardScaler().getMethod("describeSingleTarget", int.class)
                        .invoke(scaler, tier);
                    Object component = optionalValue(description);
                    if (component instanceof Component text && !text.getString().isBlank()) {
                        lines.add(text);
                    }
                }
            }

            List<Component> summaryParts = new ArrayList<>();
            if (Boolean.TRUE.equals(card.getClass().getMethod("isUpgradableWithJuice").invoke(card))) {
                summaryParts.add(new net.minecraft.network.chat.TextComponent("Tier " + tier)
                    .withStyle(style -> style.withColor(net.minecraft.network.chat.TextColor.fromRgb(0xB0C0FA))));
            }
            Object rawColors = card.getClass().getMethod("getColors").invoke(card);
            if (rawColors instanceof Iterable<?> colors) {
                net.minecraft.network.chat.MutableComponent colorLine = new net.minecraft.network.chat.TextComponent("");
                boolean hasColor = false;
                for (Object color : colors) {
                    Object coloredText = api.cardColor().getMethod("getColoredText").invoke(color);
                    if (coloredText instanceof Component component) {
                        if (hasColor) {
                            colorLine.append(new net.minecraft.network.chat.TextComponent("/")
                                .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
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
                summaryParts.add(new net.minecraft.network.chat.TextComponent("Foil")
                    .withStyle(style -> style.withColor(net.minecraft.network.chat.TextColor.fromRgb(13213951))));
            }
            if (Boolean.TRUE.equals(api.deckLinks().getMethod("isLinked", api.card()).invoke(null, card))) {
                summaryParts.add(new net.minecraft.network.chat.TextComponent("Linked")
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            if (!summaryParts.isEmpty()) {
                net.minecraft.network.chat.MutableComponent summaryLine = new net.minecraft.network.chat.TextComponent("");
                for (int index = 0; index < summaryParts.size(); index++) {
                    if (index > 0) {
                        summaryLine.append(new net.minecraft.network.chat.TextComponent(", ")
                            .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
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
            List<Component> lines = new ArrayList<>();
            Object series = api.companionItem().getMethod("getPetSeries", ItemStack.class).invoke(null, stack);
            if (series != null) {
                String seriesText = title(String.valueOf(series));
                String petName = companionPetName(stack);
                if (!petName.isEmpty()) {
                    seriesText += " (" + petName + ")";
                }
                lines.add(new net.minecraft.network.chat.TextComponent("Series: ")
                    .withStyle(style -> style.withColor(0xAAAAAA))
                    .append(new net.minecraft.network.chat.TextComponent(seriesText)
                        .withStyle(style -> style.withColor(0x5555FF))));
            }
            Object temporal = optionalValue(api.companionItem()
                .getMethod("getTemporalModifier", ItemStack.class).invoke(null, stack));
            if (temporal != null) {
                lines.add(new net.minecraft.network.chat.TextComponent("Temporal Modifier")
                    .withStyle(style -> style.withColor(0x55FFFF)));
                addTemporalModifierLines(stack, temporal, lines);
            }
            return lines;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG, "Vault companion details unavailable");
            return List.of();
        }
    }

    private static String companionPetName(ItemStack stack) {
        net.minecraft.nbt.CompoundTag tag = stack.getTag();
        if (tag == null) {
            return "";
        }
        String petName = tag.getString("PetName").strip();
        if (!petName.isEmpty()) {
            return petName;
        }
        String petType = tag.getString("PetType").strip();
        return petType.isEmpty() ? "" : title(petType.replace('_', ' '));
    }

    private static void addTemporalModifierLines(ItemStack stack, Object temporalId, List<Component> lines) {
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> registryClass = Class.forName(
                "iskallia.vault.core.vault.modifier.registry.VaultModifierRegistry", false, loader);
            Object modifier = optionalValue(registryClass.getMethod("getOpt", temporalId.getClass())
                .invoke(null, temporalId));
            if (modifier != null) {
                Object displayName = modifier.getClass().getMethod("getDisplayName").invoke(modifier);
                Object displayColor = modifier.getClass().getMethod("getDisplayTextColor").invoke(modifier);
                if (displayName instanceof String name && !name.isBlank()) {
                    int rgb = displayColor instanceof TextColor color
                        ? com.spunky.chromabridge.PerceptualAnsiColors.nearestVisibleRgb(color.getValue() & 0xFFFFFF)
                        : 0xFF55FF;
                    lines.add(new net.minecraft.network.chat.TextComponent(" " + name)
                        .withStyle(style -> style.withColor(TextColor.fromRgb(rgb))));
                }
                Object rawDesc = modifier.getClass().getMethod("getDisplayDescription").invoke(modifier);
                if (rawDesc instanceof String desc && !desc.isBlank()) {
                    lines.add(new net.minecraft.network.chat.TextComponent(" " + desc)
                        .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
                }
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        String path = String.valueOf(temporalId);
        int separator = path.indexOf(':');
        if (separator >= 0) {
            path = path.substring(separator + 1);
        }
        lines.add(new net.minecraft.network.chat.TextComponent(" " + title(path.replace('_', ' ')))
            .withStyle(style -> style.withColor(0xFF55FF)));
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

    private static void addCompanionRelicLines(ItemStack stack, List<Component> lines) {
        try {
            ClassLoader loader = stack.getItem().getClass().getClassLoader();
            Class<?> relicClass = Class.forName("iskallia.vault.item.CompanionRelicItem", false, loader);
            Class<?> registryClass = Class.forName(
                "iskallia.vault.core.vault.modifier.registry.VaultModifierRegistry", false, loader);
            Object rawModifiers = relicClass.getMethod("getModifiers", ItemStack.class).invoke(null, stack);
            if (!(rawModifiers instanceof Iterable<?> modifierIds)) {
                return;
            }
            for (Object id : modifierIds) {
                if (id == null) {
                    continue;
                }
                Object modifier = optionalValue(registryClass.getMethod("getOpt", id.getClass()).invoke(null, id));
                if (modifier == null) {
                    continue;
                }
                Object displayName = modifier.getClass().getMethod("getDisplayName").invoke(modifier);
                Object displayColor = modifier.getClass().getMethod("getDisplayTextColor").invoke(modifier);
                if (displayName instanceof String name && !name.isBlank()) {
                    net.minecraft.network.chat.MutableComponent line =
                        new net.minecraft.network.chat.TextComponent(name);
                    if (displayColor instanceof TextColor color) {
                        line = line.withStyle(style -> style.withColor(color));
                    }
                    lines.add(line);
                }
                Object rawDesc = modifier.getClass().getMethod("getDisplayDescription").invoke(modifier);
                if (rawDesc instanceof String desc && !desc.isBlank()) {
                    lines.add(new net.minecraft.network.chat.TextComponent(desc)
                        .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Vault companion relic modifiers unavailable");
        }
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
}
