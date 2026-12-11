package com.spunky.chromabridge.neoforge;

import com.spunky.chromabridge.ItemCard;
import java.util.List;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;

@GameTestHolder("chromabridge")
public final class ChromaBridgeGameTests {
    private ChromaBridgeGameTests() { }

    @GameTest(template = "empty")
    public static void commandPermissionsMatchSharedPolicy(GameTestHelper helper) {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("chromabridge");
        var discord = dispatcher.getRoot().getChild("discord");
        var publicSource = helper.getLevel().getServer().createCommandSourceStack().withPermission(0);
        var operatorSource = helper.getLevel().getServer().createCommandSourceStack().withPermission(2);
        if (root == null || discord == null || !discord.canUse(publicSource)
            || root.getChild("discord") != null || !root.getChild("status").canUse(publicSource)
            || root.getChild("itemcards") != null
            || root.getChild("on").canUse(publicSource) || root.getChild("off").canUse(publicSource)
            || root.getChild("viewdetails").canUse(publicSource) || root.getChild("mdchatname").canUse(publicSource)
            || root.getChild("viewdetails").getChild("on").canUse(publicSource)
            || root.getChild("viewdetails").getChild("off").canUse(publicSource)
            || root.getChild("mdchatname").getChild("on").canUse(publicSource)
            || root.getChild("mdchatname").getChild("off").canUse(publicSource)
            || root.getChild("reload").canUse(publicSource) || root.getChild("itemdump").canUse(publicSource)
            || !root.getChild("itemdump").canUse(operatorSource) || !root.getChild("on").canUse(operatorSource)
            || !root.getChild("viewdetails").canUse(operatorSource)
            || !root.getChild("mdchatname").canUse(operatorSource) || !root.getChild("reload").canUse(operatorSource)
            || !root.getChild("viewdetails").getChild("on").canUse(operatorSource)
            || !root.getChild("viewdetails").getChild("off").canUse(operatorSource)
            || !root.getChild("mdchatname").getChild("on").canUse(operatorSource)
            || !root.getChild("mdchatname").getChild("off").canUse(operatorSource)) {
            helper.fail("NeoForge 1.21.1 command permission/mode tree differs from shared policy");
            return;
        }
        helper.succeed();
    }

    private static MutableComponent linked(ItemStack stack) {
        HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(stack));
        return Component.literal("[" + stack.getHoverName().getString() + "]").withStyle(style -> style.withHoverEvent(hover));
    }

    @GameTest(template = "empty")
    public static void showItemHoverIsFoundInSiblingsAndTranslatableArguments(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        MutableComponent nested = Component.literal("");
        nested.append(Component.literal("x")).append(linked(new ItemStack(Items.DIAMOND)));
        MutableComponent chat = Component.translatable("chat.type.text",
            Component.literal("<Mythic Spunky11791 the Blessed>"), nested);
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
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        MutableComponent wrapper = Component.literal("hover").withStyle(style ->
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
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack slotItem = new ItemStack(Items.DIAMOND);
        slotItem.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Vaulterite Shatterer"));
        player.getInventory().items.set(5, slotItem);
        MutableComponent chat = Component.literal("<Mythic Spunky11791 the Blessed> [Vaulterite Shatterer]");
        List<ItemCard> slotOnly = NativeChat.cards(chat, "[Vaulterite Shatterer]", player);
        ItemStack held = new ItemStack(Items.GOLD_INGOT);
        held.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Vaulterite Shatterer"));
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
        net.minecraft.resources.ResourceLocation background = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", "textures/gui/advancements/backgrounds/stone.png");
        DisplayInfo shown = new DisplayInfo(new ItemStack(Items.STONE), Component.literal("Stone Age"),
            Component.literal("Mine stone"), java.util.Optional.of(background), net.minecraft.advancements.AdvancementType.TASK, true, true, false);
        DisplayInfo silent = new DisplayInfo(new ItemStack(Items.STONE), Component.literal("Stone Age"),
            Component.literal("Mine stone"), java.util.Optional.of(background), net.minecraft.advancements.AdvancementType.TASK, true, false, false);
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
        var information = new net.minecraft.server.level.ClientInformation("fr_fr", 8,
            net.minecraft.world.entity.player.ChatVisiblity.FULL, true, 0, net.minecraft.world.entity.HumanoidArm.RIGHT, false, true);
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level,
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Ada"), information);
        String locale = NativeChat.locale(player, "de_de");
        if (!locale.equals("fr_fr")) {
            helper.fail("ServerPlayer client information language did not resolve to fr_fr: " + locale);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void quarkShiftTLinkProducesCardEvenWithNewlineSiblings(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack gear = new ItemStack(Items.NETHERITE_PICKAXE);
        gear.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Vaulterite Shatterer"));
        net.minecraft.network.chat.Component linkedItem = gear.getDisplayName();
        net.minecraft.network.chat.Component quark = Component.translatable("chat.type.text",
            Component.literal("<Mythic Spunky11791 the Blessed>"), linkedItem);
        MutableComponent reshaped = Component.literal("<Mythic Spunky11791 the Blessed>");
        reshaped.append(Component.literal("\n")).append(linkedItem);
        for (net.minecraft.network.chat.Component chat : List.of(quark, reshaped)) {
            List<ItemCard> cards = NativeChat.cards(chat, linkedItem.getString(), player);
            if (cards.size() != 1 || !cards.get(0).title().equals("Vaulterite Shatterer")
                || !cards.get(0).itemId().equals("minecraft:netherite_pickaxe")
                || cards.get(0).rarityName().isBlank() || cards.get(0).details().isBlank()) {
                helper.fail("Quark-style Shift+T chat did not produce the item card: " + cards);
                return;
            }
        }
        helper.succeed();
    }

    private static String plain(ItemInspector.Inspection inspection) {
        return com.spunky.chromabridge.TooltipText.plain(inspection.lines());
    }

    @GameTest(template = "empty")
    public static void tooltipEnchantsAttributesAndDurabilityAreCaptured(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemInspector.Inspection inspection = ItemInspector.inspect(sword, player);
        List<List<com.spunky.chromabridge.TooltipText.Segment>> nativeLines = NativeChat.tooltip(sword, player);
        if (nativeLines.isEmpty()) {
            nativeLines = NativeChat.segments(sword.getHoverName());
        }
        if (!inspection.lines().equals(com.spunky.chromabridge.TooltipMerge.merge(nativeLines, List.of()))) {
            helper.fail("Inspection must preserve the native visible tooltip without synthetic lines: " + plain(inspection));
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unknownModNbtIsWalkedIntoReadableLines(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack stack = new ItemStack(Items.STONE);
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putInt("craftingPotential", 7);
        tag.putUUID("owner", java.util.UUID.randomUUID());
        tag.putIntArray("blob", new int[] {1, 2, 3, 4});
        net.minecraft.nbt.CompoundTag roll = new net.minecraft.nbt.CompoundTag();
        roll.putString("attribute", "apotheosis:crit_chance");
        roll.putFloat("critChance", 0.25f);
        net.minecraft.nbt.ListTag rolls = new net.minecraft.nbt.ListTag();
        rolls.add(roll);
        tag.put("rolls", rolls);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        ItemInspector.Inspection inspection = ItemInspector.inspect(stack, player);
        String text = plain(inspection);
        List<List<com.spunky.chromabridge.TooltipText.Segment>> nativeLines = NativeChat.tooltip(stack, player);
        if (nativeLines.isEmpty()) {
            nativeLines = NativeChat.segments(stack.getHoverName());
        }
        if (!text.contains("Crafting Potential: 7") || !text.contains("Crit Chance: 25%")
            || !text.contains("Attribute: Crit Chance") || text.matches("(?s).*[0-9a-f]{8}-[0-9a-f]{4}-.*")
            || text.contains("blob")) {
            helper.fail("Filtered custom-data fallback did not preserve readable attributes safely: " + text);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaContainerAndBundleComponentsSummarizeContents(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(net.minecraft.core.component.DataComponents.CONTAINER,
            net.minecraft.world.item.component.ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.DIAMOND, 2),
                new ItemStack(Items.EMERALD))));
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS,
            new net.minecraft.world.item.component.BundleContents(List.of(new ItemStack(Items.AMETHYST_SHARD, 4))));

        String shulkerText = plain(ItemInspector.inspect(shulker, player));
        String bundleText = plain(ItemInspector.inspect(bundle, player));
        if (!shulkerText.contains("Container Contents: 5 × Diamond, 1 × Emerald")
            || shulkerText.split("5 × Diamond", -1).length - 1 != 1
            || !bundleText.contains("Bundle Contents: 4 × Amethyst Shard")
            || shulkerText.length() > com.spunky.chromabridge.TooltipMerge.MAX_CHARS
            || bundleText.length() > com.spunky.chromabridge.TooltipMerge.MAX_CHARS) {
            helper.fail("Container component summaries were missing, duplicated, or unbounded: "
                + shulkerText + " / " + bundleText);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void moddedDataDetailsKeepOverLevelEnchantmentsAndHumanizeKeys(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        var looting = helper.getLevel().registryAccess()
            .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
            .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.LOOTING);
        sword.enchant(looting, 10);
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putFloat("the_vault.gear_attribute.effect_avoidance.avoidance", 0.67f);
        sword.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
            net.minecraft.world.item.component.CustomData.of(tag));

        String text = plain(ItemInspector.inspect(sword, player));
        long lootingLines = text.lines().filter(line -> line.contains("Looting")).count();
        if (lootingLines != 1 || text.contains("the_vault.gear_attribute.")
            || !text.contains("Effect Avoidance")) {
            helper.fail("Over-level enchantment or custom-data label was lost/duplicated: " + text);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void rarityUsesNameColorThenVanillaName(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack colored = new ItemStack(Items.STONE);
        colored.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Echo Stone").withStyle(net.minecraft.ChatFormatting.AQUA));
        ItemInspector.Inspection custom = ItemInspector.inspect(colored, player);
        ItemInspector.Inspection epic = ItemInspector.inspect(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE), player);
        ItemInspector.Inspection common = ItemInspector.inspect(new ItemStack(Items.STONE), player);
        if (custom.rgb() != 0x55FFFF || !custom.rarityName().equals("Common")
            || !epic.rarityName().equals("Epic") || epic.rgb() != 0xFF55FF
            || !common.rarityName().equals("Common") || common.rgb() != 0xFFFFFF) {
            helper.fail("Rarity resolution wrong: " + custom + " / " + epic + " / " + common);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void displayNameKeepsTeamPrefixAndSuffix(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Ada"), net.minecraft.server.level.ClientInformation.createDefault());
        var board = level.getScoreboard();
        var team = board.addPlayerTeam("chromabridge_test");
        team.setPlayerPrefix(Component.literal("Mythic "));
        team.setPlayerSuffix(Component.literal(" the Blessed"));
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
}
