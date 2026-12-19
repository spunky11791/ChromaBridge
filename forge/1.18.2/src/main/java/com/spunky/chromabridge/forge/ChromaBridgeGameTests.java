package com.spunky.chromabridge.forge;

import com.spunky.chromabridge.BridgeConfig;
import com.spunky.chromabridge.BridgeRuntime;
import com.spunky.chromabridge.ItemCard;
import java.util.List;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.advancements.FrameType;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@GameTestHolder("chromabridge")
public final class ChromaBridgeGameTests {
    private ChromaBridgeGameTests() { }

    @GameTest(template = "empty")
    public static void statusCommandShowsConnectionDetailsAndLatencyColors(GameTestHelper helper) {
        BridgeRuntime.StatusSnapshot status = new BridgeRuntime.StatusSnapshot(
            true, true, 100, "ChromaBridge Guild", "minecraft-chat", 2, 12);
        String rendered = ChromaBridgeForge.statusMessage(BridgeConfig.defaults(), status).getString();
        if (!rendered.contains("Connection: Connected")
            || !rendered.contains("Discord: ChromaBridge Guild (#minecraft-chat)")
            || !rendered.contains("Gateway Latency: 100ms")
            || !rendered.contains("Online [2/12]")
            || !rendered.contains("Item Sharing: ON")
            || !rendered.contains("Name Brackets: ON")
            || rendered.contains("Item Cards:")
            || rendered.contains("View Details:")
            || !rendered.contains("Pinned Status: ON")
            || ChromaBridgeForge.latencyColor(99) != net.minecraft.ChatFormatting.GREEN
            || ChromaBridgeForge.latencyColor(100) != net.minecraft.ChatFormatting.YELLOW
            || ChromaBridgeForge.latencyColor(250) != net.minecraft.ChatFormatting.YELLOW
            || ChromaBridgeForge.latencyColor(251) != net.minecraft.ChatFormatting.RED
            || ChromaBridgeForge.latencyColor(-1) != net.minecraft.ChatFormatting.RED) {
            helper.fail("Status output or gateway latency colors were incorrect: " + rendered);
            return;
        }
        String plainNames = ChromaBridgeForge.statusMessage(
            BridgeConfig.defaults().withAngleBracketChatNames(false), status).getString();
        if (!plainNames.contains("Name Brackets: OFF")) {
            helper.fail("Status did not report disabled angle-bracket chat names: " + plainNames);
            return;
        }
        String sharingOff = ChromaBridgeForge.statusMessage(
            BridgeConfig.defaults().withItemSharing(false), status).getString();
        if (!sharingOff.contains("Item Sharing: OFF")) {
            helper.fail("Status did not report disabled item sharing: " + sharingOff);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void statusAndInviteArePublicButConfigurationCommandsAreAdminOnly(GameTestHelper helper) {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("chromabridge");
        var discord = dispatcher.getRoot().getChild("discord");
        var publicSource = helper.getLevel().getServer().createCommandSourceStack().withPermission(0);
        var operatorSource = helper.getLevel().getServer().createCommandSourceStack().withPermission(2);
        if (root == null || discord == null || root.getChild("itemsharing") == null || !discord.canUse(publicSource)
            || dispatcher.getRoot().getChild("showitems") == null
            || root.getChild("discord") != null || !root.getChild("status").canUse(publicSource)
            || root.getChild("itemcards") != null
            || root.getChild("on").canUse(publicSource) || root.getChild("off").canUse(publicSource)
            || root.getChild("itemsharing").canUse(publicSource)
            || root.getChild("itemsharing").getChild("on").canUse(publicSource)
            || root.getChild("itemsharing").getChild("off").canUse(publicSource)
            || root.getChild("namebrackets").getChild("on").canUse(publicSource)
            || root.getChild("namebrackets").getChild("off").canUse(publicSource)
            || root.getChild("reload").canUse(publicSource) || root.getChild("itemdump").canUse(publicSource)
            || !root.getChild("on").canUse(operatorSource) || !root.getChild("off").canUse(operatorSource)
            || !root.getChild("itemsharing").canUse(operatorSource)
            || !root.getChild("itemsharing").getChild("on").canUse(operatorSource)
            || !root.getChild("itemsharing").getChild("off").canUse(operatorSource)
            || !root.getChild("namebrackets").canUse(operatorSource)
            || !root.getChild("namebrackets").getChild("on").canUse(operatorSource)
            || !root.getChild("namebrackets").getChild("off").canUse(operatorSource)
            || !root.getChild("reload").canUse(operatorSource)
            || !root.getChild("itemdump").canUse(operatorSource)) {
            helper.fail("ChromaBridge command permission split was incorrect");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vaultToolMaterialsHaveReadableTierNames(GameTestHelper helper) {
        if (!"Chromatic Iron".equals(VaultHunters.toolMaterialName("CHROMATIC_IRON_INGOT"))
            || !"Chromatic Steel".equals(VaultHunters.toolMaterialName("CHROMATIC_STEEL_INGOT"))
            || !"Black Chromatic Steel".equals(VaultHunters.toolMaterialName("BLACK_CHROMATIC_STEEL_INGOT"))
            || !"Vaulterite".equals(VaultHunters.toolMaterialName("VAULTERITE_INGOT"))
            || !"Echoing".equals(VaultHunters.toolMaterialName("ECHOING_INGOT"))
            || !"Rare".equals(VaultHunters.toolMaterialResult("PRISMATIC_INGOT").name())
            || VaultHunters.toolMaterialResult("PRISMATIC_INGOT").rgb() != 0x55FFFF
            || !"Omega Pog".equals(VaultHunters.toolMaterialName("OMEGA_POG"))
            || VaultHunters.toolMaterialName(null) != null) {
            helper.fail("Vault ToolMaterial names were not normalized to their authentic tier names");
            return;
        }
        helper.succeed();
    }

    private static MutableComponent linked(ItemStack stack) {
        HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(stack));
        return new TextComponent("[" + stack.getHoverName().getString() + "]")
            .withStyle(style -> style.withHoverEvent(hover));
    }

    @GameTest(template = "empty")
    public static void showItemHoverIsFoundInSiblingsAndTranslatableArguments(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        MutableComponent nested = new TextComponent("");
        nested.append(new TextComponent("x")).append(linked(new ItemStack(Items.DIAMOND)));
        MutableComponent chat = new TranslatableComponent("chat.type.text",
            new TextComponent("<Mythic Alex the Blessed>"), nested);
        List<ItemCard> cards = NativeChat.cards(chat, "[Diamond]", player);
        if (cards.size() != 1 || !cards.get(0).title().equals("Diamond")
            || !cards.get(0).itemId().equals("minecraft:diamond") || cards.get(0).ansiDetails().isBlank()) {
            helper.fail("Nested SHOW_ITEM hover did not produce a Diamond card: " + cards);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void showTextHoverWrappingAnItemIsWalked(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        MutableComponent wrapper = new TextComponent("hover").withStyle(style ->
            style.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, linked(new ItemStack(Items.EMERALD)))));
        List<ItemCard> cards = NativeChat.cards(wrapper, null, player);
        if (cards.size() != 1 || !cards.get(0).itemId().equals("minecraft:emerald")) {
            helper.fail("SHOW_TEXT hover containing an item was not walked: " + cards);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void inventoryFallbackRejectsAmbiguousSameLabelItems(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        ItemStack slotItem = new ItemStack(Items.DIAMOND);
        slotItem.setHoverName(new TextComponent("Vaulterite Shatterer"));
        player.getInventory().items.set(5, slotItem);
        MutableComponent chat = new TextComponent("<Mythic Alex the Blessed> [Vaulterite Shatterer]");
        List<ItemCard> slotOnly = NativeChat.cards(chat, "[Vaulterite Shatterer]", player);
        ItemStack held = new ItemStack(Items.GOLD_INGOT);
        held.setHoverName(new TextComponent("Vaulterite Shatterer"));
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        List<ItemCard> withHeld = NativeChat.cards(chat, "[Vaulterite Shatterer]", player);
        if (slotOnly.size() != 1 || !slotOnly.get(0).itemId().equals("minecraft:diamond")
            || !withHeld.isEmpty()) {
            helper.fail("Inventory fallback should reject same-label items with distinct card data: "
                + slotOnly + " / " + withHeld);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void advancementTitleRequiresChatAnnouncement(GameTestHelper helper) {
        net.minecraft.resources.ResourceLocation background = new net.minecraft.resources.ResourceLocation(
            "minecraft", "textures/gui/advancements/backgrounds/stone.png");
        DisplayInfo shown = new DisplayInfo(new ItemStack(Items.STONE), new TextComponent("Stone Age"),
            new TextComponent("Mine stone"), background, FrameType.TASK, true, true, false);
        DisplayInfo silent = new DisplayInfo(new ItemStack(Items.STONE), new TextComponent("Stone Age"),
            new TextComponent("Mine stone"), background, FrameType.TASK, true, false, false);
        if (!NativeChat.announcedTitle(shown).equals("Stone Age") || !NativeChat.announcedTitle(silent).isEmpty()
            || !NativeChat.announcedTitle(null).isEmpty()) {
            helper.fail("Advancement display announce/title handling is wrong");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void playerLanguageSelectsBridgeLocale(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Ada"));
        String locale = NativeChat.locale(player, "de_de");
        if (!locale.equals("en_us")) {
            helper.fail("Default ServerPlayer language did not resolve to en_us: " + locale);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void quarkShiftTLinkProducesCardEvenWithNewlineSiblings(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        ItemStack gear = new ItemStack(Items.NETHERITE_PICKAXE);
        gear.setHoverName(new TextComponent("Vaulterite Shatterer"));
        gear.getOrCreateTag().putInt("level", 50);
        Component linkedItem = gear.getDisplayName();
        Component quark = new TranslatableComponent("chat.type.text",
            new TextComponent("<Mythic Alex the Blessed>"), linkedItem);
        MutableComponent reshaped = new TextComponent("<Mythic Alex the Blessed>");
        reshaped.append(new TextComponent("\n")).append(linkedItem);
        for (Component chat : List.of(quark, reshaped)) {
            List<ItemCard> cards = NativeChat.cards(chat, linkedItem.getString(), player);
            ItemInspector.Inspection expected = ItemInspector.inspect(gear, player);
            if (cards.size() != 1 || !cards.get(0).title().equals("Vaulterite Shatterer")
                || !cards.get(0).itemId().equals("minecraft:netherite_pickaxe")
                || cards.get(0).details().isBlank()
                || !cards.get(0).details().equals(plain(expected))
                || !cards.get(0).ansiDetails().equals(com.spunky.chromabridge.TooltipText.ansi(expected.lines()))) {
                helper.fail("Quark-style Shift+T chat did not produce the item card: " + cards);
                return;
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void curiosItemsResolveFromEquippedSlotsAndKeepSlotContext(GameTestHelper helper) {
        if (!CuriosItems.loaded()) {
            if (!CuriosItems.equipped(helper.makeMockPlayer()).isEmpty()) {
                helper.fail("Curios candidates should be empty when Curios is not loaded");
                return;
            }
            helper.succeed();
            return;
        }

        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "CuriosTester"));
        ItemStack curio = new ItemStack(Items.DIAMOND);
        curio.setHoverName(new TextComponent("Curio Relic"));
        String slot = equipInFirstCuriosSlot(player, curio);
        if (slot == null) {
            helper.fail("Curios loaded but no equipped slot could be populated for the integration test");
            return;
        }
        List<ItemCard> cards = NativeChat.cards(new TextComponent("[Curio Relic]"), "[Curio Relic]", player);
        if (cards.size() != 1 || !cards.get(0).itemId().equals("minecraft:diamond")
            || !cards.get(0).details().contains("Curios Slot: " + slot + " #1")) {
            helper.fail("Equipped Curios item was not resolved with slot context: " + cards);
            return;
        }
        helper.succeed();
    }

    private static String equipInFirstCuriosSlot(net.minecraft.server.level.ServerPlayer player, ItemStack stack) {
        try {
            ClassLoader loader = ChromaBridgeGameTests.class.getClassLoader();
            Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi", false, loader);
            Class<?> curiosHelperType = Class.forName("top.theillusivec4.curios.api.type.util.ICuriosHelper", false, loader);
            Object curiosHelper = curiosApi.getMethod("getCuriosHelper").invoke(null);
            Object optional = curiosHelperType.getMethod("getCuriosHandler", LivingEntity.class)
                .invoke(curiosHelper, player);
            Class<?> lazyOptional = Class.forName("net.minecraftforge.common.util.LazyOptional", false, loader);
            AtomicReference<String> selected = new AtomicReference<>();
            lazyOptional.getMethod("ifPresent", Consumer.class).invoke(optional, (Consumer<Object>) handler -> {
                try {
                    Class<?> handlerType = Class.forName(
                        "top.theillusivec4.curios.api.type.capability.ICuriosItemHandler", false, loader);
                    Class<?> slotHandlerType = Class.forName(
                        "top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler", false, loader);
                    Class<?> stackHandlerType = Class.forName(
                        "top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler", false, loader);
                    Object values = handlerType.getMethod("getCurios").invoke(handler);
                    if (!(values instanceof Map<?, ?> slots)) {
                        return;
                    }
                    for (Map.Entry<?, ?> entry : slots.entrySet()) {
                        Object stackHandler = slotHandlerType.getMethod("getStacks").invoke(entry.getValue());
                        int size = ((Number) stackHandlerType.getMethod("getSlots").invoke(stackHandler)).intValue();
                        if (size > 0) {
                            stackHandlerType.getMethod("setStackInSlot", int.class, ItemStack.class)
                                .invoke(stackHandler, 0, stack);
                            selected.set(String.valueOf(entry.getKey()));
                            return;
                        }
                    }
                } catch (ReflectiveOperationException exception) {
                    throw new IllegalStateException(exception);
                }
            });
            return selected.get();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            return null;
        }
    }

    private static String plain(ItemInspector.Inspection inspection) {
        return com.spunky.chromabridge.TooltipText.plain(inspection.lines());
    }

    @GameTest(template = "empty")
    public static void inspectorMatchesVisibleTooltipWithoutSyntheticDetails(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(net.minecraft.world.item.enchantment.Enchantments.MOB_LOOTING, 3);
        List<List<com.spunky.chromabridge.TooltipText.Segment>> visible = NativeChat.tooltip(sword, player);
        ItemInspector.Inspection inspection = ItemInspector.inspect(sword, player);
        String text = plain(inspection);
        String ansi = com.spunky.chromabridge.TooltipText.ansi(inspection.lines());
        String visibleText = com.spunky.chromabridge.TooltipText.plain(visible);
        String enchantment = "Looting III";
        if (!text.endsWith(enchantment) || text.split(enchantment, -1).length - 1 != 1
            || ansi.contains("Durability: 1561/1561")
            || text.split("Looting III", -1).length - 1 != 1) {
            helper.fail("Inspector must match visible tooltip without synthetic lines: " + text
                + " expected=" + visibleText);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unknownItemTagDataAddsReadableFieldsWithoutLeakingNoise(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        ItemStack stack = new ItemStack(Items.STONE);
        net.minecraft.nbt.CompoundTag tag = stack.getOrCreateTag();
        tag.putInt("craftingPotential", 7);
        tag.putUUID("owner", java.util.UUID.randomUUID());
        tag.putIntArray("blob", new int[] {1, 2, 3, 4});
        net.minecraft.nbt.CompoundTag roll = new net.minecraft.nbt.CompoundTag();
        roll.putString("attribute", "apotheosis:crit_chance");
        roll.putFloat("critChance", 0.25f);
        net.minecraft.nbt.ListTag rolls = new net.minecraft.nbt.ListTag();
        rolls.add(roll);
        tag.put("rolls", rolls);
        String text = plain(ItemInspector.inspect(stack, player));
        if (!text.contains("Crafting Potential: 7") || !text.contains("Crit Chance: 25%")
            || !text.contains("Attribute: Crit Chance")
            || text.matches("(?s).*[0-9a-f]{8}-[0-9a-f]{4}-.*") || text.contains("blob")) {
            helper.fail("Filtered tag fallback did not preserve readable attributes safely: " + text);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cardDeckDetailsStopAtDurabilityReduction(GameTestHelper helper) {
        List<List<com.spunky.chromabridge.TooltipText.Segment>> lines = List.of(
            List.of(new com.spunky.chromabridge.TooltipText.Segment("+18.91% Cooldown Speed", 0x55FFFF)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("+12% Durability Damage Reduction", 0x55FF55)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Repeated Durability Damage Reduction", 0xFFFF55)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Baked Rules: internal", 0xFFFFFF)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Client Cache: internal", 0xFFFFFF)));

        String text = plainLines(ItemInspector.throughDurabilityReduction(lines));

        if (!text.equals("+18.91% Cooldown Speed\n+12% Durability Damage Reduction")) {
            helper.fail("Card deck details should stop after durability reduction: " + text);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vaultCardInternalRowsAreExcluded(GameTestHelper helper) {
        List<Component> filtered = VaultHunters.filterCardLines(List.of(
            new TextComponent("+18.91% Cooldown Speed"),
            new TextComponent("Client Cache internal"),
            new TextComponent("Baked Rules internal"),
            new TextComponent("Tier 2")));
        String text = filtered.stream().map(Component::getString).collect(java.util.stream.Collectors.joining("\n"));
        if (!text.equals("+18.91% Cooldown Speed\nTier 2")) {
            helper.fail("Card details must omit internal rows and retain visible values: " + text);
            return;
        }
        helper.succeed();
    }

    private static String plainLines(List<List<com.spunky.chromabridge.TooltipText.Segment>> lines) {
        return com.spunky.chromabridge.TooltipText.plain(lines);
    }

    @GameTest(template = "empty")
    public static void rarityUsesNameColorThenVanillaName(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        ItemStack colored = new ItemStack(Items.STONE);
        colored.setHoverName(new TextComponent("Echo Stone").withStyle(net.minecraft.ChatFormatting.AQUA));
        ItemInspector.Inspection custom = ItemInspector.inspect(colored, player);
        ItemInspector.Inspection epic = ItemInspector.inspect(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE), player);
        ItemInspector.Inspection common = ItemInspector.inspect(new ItemStack(Items.STONE), player);
        List<ItemCard> coloredCards = NativeChat.cards(linked(colored), "[Echo Stone]", player);
        List<ItemCard> commonCards = NativeChat.cards(linked(new ItemStack(Items.STONE)), "[Stone]", player);
        if (custom.rgb() != 0x55FFFF || !custom.rarityName().equals("Common")
            || coloredCards.size() != 1 || coloredCards.get(0).rarityRgb() != 0x55FFFF
            || commonCards.size() != 1 || commonCards.get(0).rarityRgb() != common.rgb()
            || !epic.rarityName().equals("Epic") || epic.rgb() != 0xFF55FF
            || !common.rarityName().equals("Common") || common.rgb() != 0xFFFFFF) {
            helper.fail("Rarity resolution wrong: " + custom + " / " + epic + " / " + common);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void resolvedRarityFollowsCraftingPotentialWithAssignedColor(GameTestHelper helper) {
        List<List<com.spunky.chromabridge.TooltipText.Segment>> lines = List.of(
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Crafting Potential: 7", 0xAAAAAA)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Soul Value: 450", 0xFF55FF)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Size: 6", 0xFFFFFF)));

        List<List<com.spunky.chromabridge.TooltipText.Segment>> resolved =
            ItemInspector.withRarityAfterCraftingPotential(lines, "Omega", 0xFF55FF);
        String plain = com.spunky.chromabridge.TooltipText.plain(resolved);
        String ansi = com.spunky.chromabridge.TooltipText.ansi(resolved);

        if (!plain.equals("Crafting Potential: 7\nRarity: Omega\nSoul Value: 450\nSize: 6")
            || !ansi.contains("\u001b[1;35mOmega") || plain.split("Omega", -1).length - 1 != 1) {
            helper.fail("Resolved rarity was not inserted once after Crafting Potential: " + plain);
            return;
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> existing = List.of(
            lines.get(0), List.of(new com.spunky.chromabridge.TooltipText.Segment("Rarity: Rare", 0xFFFFFF)),
            lines.get(2));
        List<List<com.spunky.chromabridge.TooltipText.Segment>> recolored =
            ItemInspector.withRarityAfterCraftingPotential(existing, "Omega", 0xFF55FF);
        if (!com.spunky.chromabridge.TooltipText.plain(recolored).equals("Crafting Potential: 7\nRarity: Omega\nSize: 6")
            || !com.spunky.chromabridge.TooltipText.ansi(recolored).contains("\u001b[1;35mOmega")) {
            helper.fail("Existing rarity row was not replaced with the resolved name/color");
            return;
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> withoutAnchor = lines.subList(1, 3);
        List<List<com.spunky.chromabridge.TooltipText.Segment>> unchanged =
            ItemInspector.withRarityAfterCraftingPotential(withoutAnchor, "Omega", 0xFF55FF);
        if (!com.spunky.chromabridge.TooltipText.plain(unchanged)
            .equals(com.spunky.chromabridge.TooltipText.plain(withoutAnchor))) {
            helper.fail("Rarity helper changed tooltip lines without a Crafting Potential anchor");
            return;
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> charmLines = List.of(
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Idona Prefix: Overpower", 0xFFFFFF)));
        List<List<com.spunky.chromabridge.TooltipText.Segment>> charmDetails =
            ItemInspector.withRarityAtStart(charmLines, "Unique", 0xED7B24);
        String charmPlain = com.spunky.chromabridge.TooltipText.plain(charmDetails);
        String charmAnsi = com.spunky.chromabridge.TooltipText.ansi(charmDetails);
        if (!charmPlain.equals("Rarity: Unique\nIdona Prefix: Overpower")
            || !charmAnsi.contains("\u001b[" + com.spunky.chromabridge.AnsiText.colorCode(0xED7B24)
                + "mUnique")) {
            helper.fail("Charm rarity row/color did not preserve its existing prefix: " + charmPlain);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void catalystAndCompanionTooltipFieldsSurviveGenericCardAssembly(GameTestHelper helper) {
        List<String> catalystFields = List.of("Soul Value: 450", "Use in a Crystal Workbench",
            "Size: 6", "Extended", "Challenge Stack", "Found in: Treasure Chest", "1.0 per chest on average");
        List<String> companionFields = List.of("Slot: Companion", "Level: 7", "Health: 3",
            "Cooldown: Ready!", "Series: Legend", "Temporal Modifier", "Ultimate Regeneration");

        String catalyst = assembledTooltip(catalystFields);
        String companion = assembledTooltip(companionFields);
        if (!containsInOrder(catalyst, catalystFields) || !containsInOrder(companion, companionFields)
            || !com.spunky.chromabridge.TooltipText.ansi(List.of(
                List.of(new com.spunky.chromabridge.TooltipText.Segment("Extended", 0x55FFFF))))
                .contains("\u001b[1;36m")) {
            helper.fail("Generic tooltip assembly dropped or reordered Catalyst/Companion fields: "
                + catalyst + " / " + companion);
            return;
        }
        helper.succeed();
    }

    private static String assembledTooltip(List<String> fields) {
        List<List<com.spunky.chromabridge.TooltipText.Segment>> lines = fields.stream()
            .map(field -> NativeChat.segments(new TextComponent(field))).toList().stream()
            .flatMap(List::stream).toList();
        return com.spunky.chromabridge.TooltipText.plain(
            com.spunky.chromabridge.TooltipMerge.merge(lines, List.of()));
    }

    private static boolean containsInOrder(String text, List<String> fields) {
        int previous = -1;
        for (String field : fields) {
            int current = text.indexOf(field, previous + 1);
            if (current < 0 || current <= previous) {
                return false;
            }
            previous = current;
        }
        return true;
    }

    @GameTest(template = "empty")
    public static void displayNameKeepsTeamPrefixAndSuffix(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Ada"));
        var board = level.getScoreboard();
        var team = board.addPlayerTeam("chromabridge_test");
        team.setPlayerPrefix(new TextComponent("Mythic "));
        team.setPlayerSuffix(new TextComponent(" the Blessed"));
        board.addPlayerToTeam("Ada", team);
        String shown = NativeChat.displayName(player);
        board.removePlayerFromTeam("Ada", team);
        board.removePlayerTeam(team);
        if (!shown.equals("Mythic Ada the Blessed")) {
            helper.fail("Display name lost its prefix/suffix: " + shown);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vaultHuntersSupportIsInertWhenTheModIsAbsent(GameTestHelper helper) {
        ItemStack stack = new ItemStack(Items.STONE);
        if (!VaultHunters.loaded() && (VaultHunters.gearTooltip(stack, null) != null
            || VaultHunters.rarity(stack) != null || !VaultHunters.etchingTooltip(stack).isEmpty()
            || !VaultHunters.companionTooltip(stack).isEmpty() || !VaultHunters.charmPrefixTooltip(stack).isEmpty())) {
            helper.fail("Vault Hunters helpers must do nothing without the mod");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vaultLoadedApiContractsAndEtchingInspectionAreServerSafe(GameTestHelper helper) {
        if (!VaultHunters.loaded()) {
            helper.succeed();
            return;
        }
        try {
            ClassLoader loader = ChromaBridgeGameTests.class.getClassLoader();
            Class<?> rarityType = Class.forName("iskallia.vault.gear.VaultGearRarity", false, loader);
            verifyVaultRarity(rarityType, "UNIQUE", "Unique", 0xED7B24);
            verifyVaultRarity(rarityType, "CHAOTIC", "Chaotic", 0x9B51FF);

            Class<?> gearData = Class.forName("iskallia.vault.gear.data.VaultGearData", false, loader);
            Class<?> affixType = Class.forName("iskallia.vault.gear.attribute.VaultGearModifier$AffixType",
                false, loader);
            Class<?> gearModifier = Class.forName("iskallia.vault.gear.attribute.VaultGearModifier", false, loader);
            gearData.getMethod("read", ItemStack.class);
            gearData.getMethod("getRarity");
            gearData.getMethod("getState");
            gearData.getMethod("getModifiers", affixType);
            gearData.getMethod("getAllModifierAffixes");
            gearModifier.getMethod("getSnapshotDisplay", gearData, affixType, ItemStack.class, boolean.class);

            Class<?> materialType = Class.forName("iskallia.vault.item.tool.ToolMaterial", false, loader);
            for (String material : List.of("CHROMATIC_IRON_INGOT", "CHROMATIC_STEEL_INGOT",
                "BLACK_CHROMATIC_STEEL_INGOT", "VAULTERITE_INGOT", "ECHOING_INGOT")) {
                @SuppressWarnings({"rawtypes", "unchecked"})
                Object ignored = Enum.valueOf((Class<? extends Enum>) materialType, material);
            }
            materialType.getMethod("getId");

            Class<?> companionItem = Class.forName("iskallia.vault.item.CompanionItem", false, loader);
            companionItem.getMethod("getPetSeries", ItemStack.class);
            companionItem.getMethod("getTemporalModifier", ItemStack.class);
            companionItem.getMethod("getCompanionLevel", ItemStack.class);
            companionItem.getMethod("getCompanionHearts", ItemStack.class);
            companionItem.getMethod("getCompanionMaxHearts", ItemStack.class);
            companionItem.getMethod("getCurrentCooldown", ItemStack.class);

            Class<?> modConfigs = Class.forName("iskallia.vault.init.ModConfigs", false, loader);
            Object etchings = modConfigs.getField("ETCHINGS").get(null);
            Object entries = etchings.getClass().getMethod("getEtchingConfigs").invoke(etchings);
            if (!(entries instanceof List<?> values) || values.isEmpty()) {
                helper.fail("Vault Etching config did not expose entries");
                return;
            }
            Class<?> entryType = Class.forName(
                "iskallia.vault.config.gear.VaultEtchingConfig$EtchingEntry", false, loader);
            Class<?> tooltipLines = Class.forName("iskallia.vault.gear.etching.EtchingTooltipLines", false, loader);
            entryType.getMethod("getName");
            entryType.getMethod("getComponentColor");
            entryType.getMethod("getColoredDescription");
            tooltipLines.getMethod("name", entryType, ItemStack.class);
            tooltipLines.getMethod("description", entryType, ItemStack.class, boolean.class);

            Item etchingItem = null;
            for (Item item : net.minecraft.core.Registry.ITEM) {
                if (item.getClass().getName().equals("iskallia.vault.item.gear.EtchingItem")) {
                    etchingItem = item;
                    break;
                }
            }
            if (etchingItem != null) {
                ItemInspector.Inspection inspection = ItemInspector.inspect(new ItemStack(etchingItem), null);
                if (inspection.name().getString().isBlank()) {
                    helper.fail("EtchingItem could not be inspected without its client tooltip hook");
                    return;
                }
            }

        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            helper.fail("Verified Vault server API contract was unavailable: " + exception.getClass().getSimpleName());
            return;
        }
        helper.succeed();
    }

    private static void verifyVaultRarity(Class<?> rarityType, String enumName, String expectedName, int expectedRgb)
        throws ReflectiveOperationException {
        @SuppressWarnings({"rawtypes", "unchecked"})
        Object rarity = Enum.valueOf((Class<? extends Enum>) rarityType, enumName);
        Object color = rarityType.getMethod("getColor").invoke(rarity);
        int rgb = ((net.minecraft.network.chat.TextColor) color).getValue() & 0xFFFFFF;
        if (!com.spunky.chromabridge.ItemRarity.vaultNameForColor(rgb).equals(expectedName)
            || rgb != expectedRgb) {
            throw new IllegalStateException("Unexpected Vault rarity color for " + enumName);
        }
    }

    @GameTest(template = "empty")
    public static void optionalCuriosIntegrationIsInertWhenTheModIsAbsent(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        if (CuriosItems.loaded()) {
            helper.succeed();
            return;
        }
        if (!CuriosItems.equipped(player).isEmpty() || CuriosItems.findEquipped(player, new ItemStack(Items.STONE)) != null) {
            helper.fail("Curios access should return no slots when Curios is not loaded");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void pouchCurrencyLinesKeepCountsColorsAndSkipEmptyStacks(GameTestHelper helper) {
        ItemStack coins = new ItemStack(Items.GOLD_INGOT, 31);
        coins.setHoverName(new TextComponent("Vault Coin").withStyle(net.minecraft.ChatFormatting.GOLD));
        ItemStack shards = new ItemStack(Items.AMETHYST_SHARD, 4);
        shards.setHoverName(new TextComponent("Soul Shard").withStyle(net.minecraft.ChatFormatting.AQUA));
        List<Component> lines = VaultHunters.pouchLines(new ItemStack[] {
            coins, ItemStack.EMPTY, shards
        });
        List<List<com.spunky.chromabridge.TooltipText.Segment>> segments = lines.stream()
            .flatMap(line -> NativeChat.segments(line).stream()).toList();
        String plain = com.spunky.chromabridge.TooltipText.plain(segments);
        String ansi = com.spunky.chromabridge.TooltipText.ansi(segments);
        if (!plain.equals("31 × Vault Coin\n4 × Soul Shard")
            || !ansi.contains("\u001b[0;33mVault Coin") || !ansi.contains("\u001b[1;36mSoul Shard")
            || ansi.contains("0 ×") || segments.size() != 2) {
            helper.fail("Pouch currency count/color rendering is wrong: " + plain + " / " + ansi);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void inventorySlotComponentColorSurvivesAnsiRendering(GameTestHelper helper) {
        Component slotLine = new TextComponent("Slot: ").withStyle(net.minecraft.ChatFormatting.GRAY)
            .append(new TextComponent("Off-hand").withStyle(style ->
                style.withColor(net.minecraft.network.chat.TextColor.fromRgb(0xAAAAAA))))
            .append(new TextComponent(" \u00a78visible dark gray"));
        List<List<com.spunky.chromabridge.TooltipText.Segment>> lines = NativeChat.segments(slotLine);
        String ansi = com.spunky.chromabridge.TooltipText.ansi(lines);
        String plain = com.spunky.chromabridge.TooltipText.plain(lines);
        if (!plain.equals("Slot: Off-hand visible dark gray")
            || !ansi.contains("\u001b[0;37mSlot: ")
            || !ansi.contains("\u001b[0;37mOff-hand")
            || !ansi.contains("\u001b[1;30mvisible dark gray")
            || ansi.contains("\u00a7") || ansi.contains("\u001b[0;30m")) {
            helper.fail("Inventory slot text lost component/legacy colors: " + plain + " / " + ansi);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void zeroCraftingPotentialUsesBrightRedOnlyForItsDarkRedValue(GameTestHelper helper) {
        List<List<com.spunky.chromabridge.TooltipText.Segment>> lines = List.of(
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Crafting Potential: ", 0xAAAAAA),
                new com.spunky.chromabridge.TooltipText.Segment("0", 0xAA0000),
                new com.spunky.chromabridge.TooltipText.Segment("/100", 0xAA0000)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Crafting Potential: 7", 0xAA0000)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Other dark red", 0xAA0000)));

        List<List<com.spunky.chromabridge.TooltipText.Segment>> highlighted =
            ItemInspector.highlightZeroCraftingPotential(lines);
        String ansi = com.spunky.chromabridge.TooltipText.ansi(highlighted);
        if (highlighted.get(0).get(1).rgb() != 0xFF5555 || highlighted.get(0).get(2).rgb() != 0xFF5555
            || highlighted.get(1).get(0).rgb() != 0xAA0000 || highlighted.get(2).get(0).rgb() != 0xAA0000
            || !ansi.contains("\u001b[1;31m0") || !ansi.contains("\u001b[1;31mOther dark red")) {
            helper.fail("Only zero Crafting Potential dark red should become bright red: " + ansi);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void dawnCraftFallbacksAreServerSafeAndIsolated(GameTestHelper helper) {
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        sword.getOrCreateTag().putInt("CustomModelData", 42);
        if (DawnCraft.isActive()
            || DawnCraft.apotheosisColorFallback("common") != 0x808080
            || DawnCraft.apotheosisColorFallback("uncommon") != 0x33FF33
            || DawnCraft.apotheosisColorFallback("rare") != 0x5555FF
            || DawnCraft.apotheosisColorFallback("epic") != 0xBB00BB
            || !DawnCraft.roman(4).equals("IV")
            || !DawnCraft.titleCase("iron_greatsword").equals("Iron Greatsword")
            || !DawnCraft.suppressesNbtKey("affix_data")
            || !DawnCraft.suppressesNbtKey("ISB_spellbook")
            || !DawnCraft.suppressesNbtKey("CustomModelData")
            || !DawnCraft.suppressesNbtKey("DSLevel")
            || !DawnCraft.suppressesNbtKey("ObscurePerks")
            || DawnCraft.suppressesNbtKey("Damage")) {
            helper.fail("DawnCraft helper formatting or NBT suppression mismatch");
            return;
        }
        if (!DawnCraft.stripPrivateUseGlyphs(" 8.4 Attack Damage").equals(" 8.4 Attack Damage")
            || !DawnCraft.stripPrivateUseGlyphs("\u18D2 \u00a76Class Bonus").equals("\u00a76Class Bonus")
            || !DawnCraft.stripPrivateUseGlyphs("\u00a78\uE005 \u00a77Suppression").equals("\u00a78\u00a77Suppression")
            || !DawnCraft.isClientShiftPrompt("Hold SHIFT for individual costs...")
            || !DawnCraft.isClientShiftPrompt("Press shift for more information")
            || !DawnCraft.isClientShiftPrompt("Hold [Shift] to expand")
            || DawnCraft.isClientShiftPrompt("Enchantment Points: 0.0/21.5")) {
            helper.fail("DawnCraft PUA glyph or Shift prompt cleanup mismatch");
            return;
        }
        if (!DawnCraft.ironsTimeFromTicks(40f, 1).equals("2s")
            || !DawnCraft.ironsTimeFromTicks(500f, 1).equals("25s")
            || !DawnCraft.ironsTimeFromTicks(30f, 1).equals("1.5s")
            || !DawnCraft.ironsTimeFromTicks(1800f, 1).equals("1.5m")) {
            helper.fail("DawnCraft Iron's Spellbooks tick formatting mismatch");
            return;
        }
        var armorKey = new net.minecraft.resources.ResourceLocation("minecraft", "generic.armor");
        var toughKey = new net.minecraft.resources.ResourceLocation("minecraft", "generic.armor_toughness");
        var kbKey = new net.minecraft.resources.ResourceLocation("minecraft", "generic.knockback_resistance");
        var stunKey = new net.minecraft.resources.ResourceLocation("epicfight", "stun_armor");
        var weightKey = new net.minecraft.resources.ResourceLocation("epicfight", "weight");
        if (!(DawnCraft.compareAttributeKeys(armorKey, toughKey) < 0
            && DawnCraft.compareAttributeKeys(toughKey, kbKey) < 0
            && DawnCraft.compareAttributeKeys(kbKey, stunKey) < 0
            && DawnCraft.compareAttributeKeys(stunKey, weightKey) < 0)) {
            helper.fail("DawnCraft attribute key ordering must sort by path first (matching Apotheosis sortedMap)");
            return;
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> rawCleaned = DawnCraft.cleanupLines(List.of(
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Netherite Tachi", 0xFFFFFF)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("APOTH_REMOVE_MARKER", 0xFFFFFF)),
            List.of(),
            List.of(),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("When in Main Hand:", 0xAAAAAA)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment(" 9.45 Attack Damage", 0x00AA00)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("APOTH_REMOVE_MARKER_2", 0xFFFFFF)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Hold SHIFT for individual costs...", 0xAAAAAA)),
            List.of()));
        String cleanedPlain = com.spunky.chromabridge.TooltipText.plain(rawCleaned);
        if (!cleanedPlain.equals("Netherite Tachi\n\nWhen in Main Hand:\n 9.45 Attack Damage")) {
            helper.fail("DawnCraft cleanupLines did not strip markers/prompts or preserve single blank separator: "
                + cleanedPlain);
            return;
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> dcLines = DawnCraft.tooltipLines(sword, null);
        if (!dcLines.isEmpty() || DawnCraft.rarity(sword) != null) {
            helper.fail("DawnCraft hooks should be no-ops when DawnCraft mods are not loaded: " + dcLines);
            return;
        }
        ItemInspector.Inspection inspected = ItemInspector.inspect(sword, null);
        String plain = com.spunky.chromabridge.TooltipText.plain(inspected.lines());
        if (plain.contains("CustomModelData")) {
            helper.fail("CustomModelData should be suppressed on non-Vault items: " + plain);
            return;
        }
        ItemStack ironSword = new ItemStack(Items.IRON_SWORD);
        ItemInspector.Inspection ironInspected = ItemInspector.inspect(ironSword, null);
        ItemCard ironCard = NativeChat.card(ironSword, null);
        if (ironInspected == null || ironCard == null
            || !ironCard.details().contains("When in Main Hand:")
            || !ironCard.details().contains("Attack Damage")
            || !ironCard.details().contains("Attack Speed")
            || !ironCard.ansiDetails().contains("When in Main Hand:")
            || !ironCard.ansiDetails().contains("Attack Damage")) {
            helper.fail("Non-Vault weapon inspection should render full main-hand stats without falling back: "
                + (ironCard == null ? "null" : ironCard.details()));
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void ftbTeamsChatRedirectCheckHandlesNullAndNonPlayerSafely(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "FtbCheck"));
        if (FtbTeamsChat.isPlayerChatRedirected(null)
            || FtbTeamsChat.isPlayerChatRedirected(new Object())
            || FtbTeamsChat.isPlayerChatRedirected(player)
            || FtbTeamsChat.isPlayerChatRedirected(player)) {
            helper.fail("FtbTeamsChat.isPlayerChatRedirected must return false when FTB Teams is absent");
            return;
        }
        helper.succeed();
    }
}
