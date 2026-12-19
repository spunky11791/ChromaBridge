package com.spunky.chromabridge.forge;

import java.util.List;

import com.spunky.chromabridge.ItemCard;

import net.minecraft.advancements.DisplayInfo;
import net.minecraft.advancements.FrameType;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;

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
        if (root == null || discord == null || root.getChild("itemsharing") == null || !discord.canUse(publicSource)
            || dispatcher.getRoot().getChild("showitems") == null
            || root.getChild("discord") != null || !root.getChild("status").canUse(publicSource)
            || root.getChild("itemcards") != null
            || root.getChild("on").canUse(publicSource) || root.getChild("off").canUse(publicSource)
            || root.getChild("itemsharing").canUse(publicSource)
            || root.getChild("itemsharing").getChild("on").canUse(publicSource)
            || root.getChild("itemsharing").getChild("off").canUse(publicSource)
            || root.getChild("reload").canUse(publicSource) || root.getChild("itemdump").canUse(publicSource)
            || root.getChild("namebrackets").getChild("on").canUse(publicSource)
            || root.getChild("namebrackets").getChild("off").canUse(publicSource)
            || !root.getChild("namebrackets").canUse(operatorSource) || !root.getChild("reload").canUse(operatorSource)
            || !root.getChild("itemdump").canUse(operatorSource)
            || !root.getChild("itemsharing").canUse(operatorSource)
            || !root.getChild("itemsharing").getChild("on").canUse(operatorSource)
            || !root.getChild("itemsharing").getChild("off").canUse(operatorSource)
            || !root.getChild("namebrackets").getChild("on").canUse(operatorSource)
            || !root.getChild("namebrackets").getChild("off").canUse(operatorSource)) {
            helper.fail("Forge 1.20.1 command permission/mode tree differs from shared policy");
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
        Player player = helper.makeMockPlayer();
        MutableComponent nested = Component.literal("");
        nested.append(Component.literal("x")).append(linked(new ItemStack(Items.DIAMOND)));
        MutableComponent chat = Component.translatable("chat.type.text",
            Component.literal("<Mythic Alex the Blessed>"), nested);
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
        Player player = helper.makeMockPlayer();
        ItemStack slotItem = new ItemStack(Items.DIAMOND);
        slotItem.setHoverName(Component.literal("Vaulterite Shatterer"));
        player.getInventory().items.set(5, slotItem);
        MutableComponent chat = Component.literal("<Mythic Alex the Blessed> [Vaulterite Shatterer]");
        List<ItemCard> slotOnly = NativeChat.cards(chat, "[Vaulterite Shatterer]", player);
        ItemStack held = new ItemStack(Items.GOLD_INGOT);
        held.setHoverName(Component.literal("Vaulterite Shatterer"));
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
    public static void optionalAccessoryCandidatesAreSafe(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        for (NativeChat.EquippedStack equipped : NativeChat.candidateStacks(player)) {
            if (equipped.stack().isEmpty() || (equipped.location() != null && equipped.location().isBlank())) {
                helper.fail("Accessory candidate contained an empty stack or blank slot label");
                return;
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void advancementTitleRequiresChatAnnouncement(GameTestHelper helper) {
        net.minecraft.resources.ResourceLocation background = new net.minecraft.resources.ResourceLocation("minecraft", "textures/gui/advancements/backgrounds/stone.png");
        DisplayInfo shown = new DisplayInfo(new ItemStack(Items.STONE), Component.literal("Stone Age"),
            Component.literal("Mine stone"), background, FrameType.TASK, true, true, false);
        DisplayInfo silent = new DisplayInfo(new ItemStack(Items.STONE), Component.literal("Stone Age"),
            Component.literal("Mine stone"), background, FrameType.TASK, true, false, false);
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
        gear.setHoverName(Component.literal("Vaulterite Shatterer"));
        gear.getOrCreateTag().putInt("level", 50);
        net.minecraft.network.chat.Component linkedItem = gear.getDisplayName();
        net.minecraft.network.chat.Component quark = Component.translatable("chat.type.text",
            Component.literal("<Mythic Alex the Blessed>"), linkedItem);
        MutableComponent reshaped = Component.literal("<Mythic Alex the Blessed>");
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
        Player player = helper.makeMockPlayer();
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(net.minecraft.world.item.enchantment.Enchantments.MOB_LOOTING, 3);
        var inspection = ItemInspector.inspect(sword, player);
        String text = plain(inspection);
        List<List<com.spunky.chromabridge.TooltipText.Segment>> nativeLines = NativeChat.tooltip(sword, player);
        if (nativeLines.isEmpty()) {
            nativeLines = NativeChat.segments(sword.getHoverName());
        }
        if (!inspection.lines().equals(com.spunky.chromabridge.TooltipMerge.merge(nativeLines, List.of()))) {
            helper.fail("Inspection must preserve the native visible tooltip without synthetic lines: " + text);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unknownModNbtIsWalkedIntoReadableLines(GameTestHelper helper) {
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
        
        ItemInspector.Inspection inspection = ItemInspector.inspect(stack, player);
        String text = plain(inspection);
        List<List<com.spunky.chromabridge.TooltipText.Segment>> nativeLines = NativeChat.tooltip(stack, player);
        if (nativeLines.isEmpty()) {
            nativeLines = NativeChat.segments(stack.getHoverName());
        }
        if (!text.contains("Crafting Potential: 7") || !text.contains("Crit Chance: 25%")
            || !text.contains("Attribute: Crit Chance") || text.matches("(?s).*[0-9a-f]{8}-[0-9a-f]{4}-.*")
            || text.contains("blob")) {
            helper.fail("Filtered NBT fallback did not preserve readable attributes safely: " + text);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void rarityUsesNameColorThenVanillaName(GameTestHelper helper) {
        Player player = helper.makeMockPlayer();
        ItemStack colored = new ItemStack(Items.STONE);
        colored.setHoverName(Component.literal("Echo Stone").withStyle(net.minecraft.ChatFormatting.AQUA));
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
        var player = new net.minecraft.server.level.ServerPlayer(level.getServer(), level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Ada"));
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

    @GameTest(template = "empty")
    public static void deceasedCraftFallbacksAreServerSafeAndIsolated(GameTestHelper helper) {
        if (DeceasedCraft.isActive()) {
            helper.fail("DeceasedCraft must remain inactive when its mods are not loaded");
            return;
        }
        if (!DeceasedCraft.suppressesNbtKey("GunId") || !DeceasedCraft.suppressesNbtKey("GunFireMode")
            || !DeceasedCraft.suppressesNbtKey("AttachmentSCOPE") || !DeceasedCraft.suppressesNbtKey("AttachmentId")
            || !DeceasedCraft.suppressesNbtKey("AmmoId") || !DeceasedCraft.suppressesNbtKey("MeleeWeaponId")
            || !DeceasedCraft.suppressesNbtKey("platearmor") || DeceasedCraft.suppressesNbtKey("Damage")) {
            helper.fail("DeceasedCraft NBT key suppression rules are wrong");
            return;
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> messy = List.of(
            List.of(new com.spunky.chromabridge.TooltipText.Segment("AKM", 0xFFFFFF)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("APOTH_REMOVE_MARKER", 0xFFFFFF)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("<<< Press [Z] in-game for Attachments >>>", 0xAAAAAA)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Hold SHIFT+CTRL for more details", 0xAAAAAA)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("- Deposit Ammo: Pick up the box", 0xAAAAAA)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("- Remove Ammo: Pick up the box", 0xAAAAAA)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("Press [Shift] to see the support guns", 0xAAAAAA)),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("\uE001 Damage: 12", 0x55FFFF)),
            List.of(),
            List.of(),
            List.of(new com.spunky.chromabridge.TooltipText.Segment("APOTH_REMOVE_MARKER_2", 0xFFFFFF)),
            List.of()
        );
        List<List<com.spunky.chromabridge.TooltipText.Segment>> cleaned = DeceasedCraft.cleanupLines(messy);
        String cleanedText = com.spunky.chromabridge.TooltipText.plain(cleaned);
        if (cleaned.size() != 2 || !cleanedText.equals("AKM\nDamage: 12")) {
            helper.fail("DeceasedCraft cleanupLines did not strip markers/prompts/PUA/blanks cleanly: " + cleanedText);
            return;
        }
        if (!DeceasedCraft.formatDcsharpAttachmentDelta("ads", 0.06, 0.16).equals("+0.06s (+38%)")
            || !DeceasedCraft.formatDcsharpAttachmentDelta("effective_range", 5.3, 21.3).equals("+5.3m (+25%)")
            || !DeceasedCraft.formatDcsharpAttachmentDelta("weight", 0.25, 3.7).equals("+0.25kg (+7%)")
            || !DeceasedCraft.formatDcsharpAttachmentDelta("hipfire_inaccuracy", 0.32, 3.2).equals("+0.32 (+10%)")
            || !DeceasedCraft.formatDcsharpAttachmentDelta("rpm", -80.0, 720.0).equals("-80rpm (-11%)")) {
            helper.fail("DeceasedCraft formatDcsharpAttachmentDelta mismatch");
            return;
        }
        if (!DeceasedCraft.cleanArmorSetTitle("Spec Ops Title").equals("Spec Ops")
            || !DeceasedCraft.cleanArmorSetTitle("armors.spec_ops.title").equals("Spec Ops")) {
            helper.fail("DeceasedCraft cleanArmorSetTitle failed: " + DeceasedCraft.cleanArmorSetTitle("Spec Ops Title"));
            return;
        }
        List<com.spunky.chromabridge.TooltipText.Segment> durDamaged = DeceasedCraft.formatDurabilityLine(413, 424);
        List<com.spunky.chromabridge.TooltipText.Segment> durFull = DeceasedCraft.formatDurabilityLine(384, 384);
        List<com.spunky.chromabridge.TooltipText.Segment> durMid = DeceasedCraft.formatDurabilityLine(25, 100);
        List<com.spunky.chromabridge.TooltipText.Segment> durLow = DeceasedCraft.formatDurabilityLine(10, 100);
        if (!com.spunky.chromabridge.TooltipText.plain(List.of(durDamaged)).equals("Durability: 413 / 424")
            || durDamaged.get(1).rgb() != 0x55FF55
            || !com.spunky.chromabridge.TooltipText.plain(List.of(durFull)).equals("Durability: 384")
            || durFull.get(1).rgb() != 0x55FF55
            || durMid.get(1).rgb() != 0xFFFF55
            || durLow.get(1).rgb() != 0xFF5555) {
            helper.fail("DeceasedCraft formatDurabilityLine mismatch");
            return;
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> withDeep = DeceasedCraft.appendUniqueDeepData(
            List.of(
                List.of(new com.spunky.chromabridge.TooltipText.Segment("Iron Pickaxe", 0xFFFFFF)),
                List.of(),
                durFull),
            List.of(List.of(new com.spunky.chromabridge.TooltipText.Segment("Custom Tag: 1", 0xAAAAAA))));
        if (withDeep.size() != 4
            || !com.spunky.chromabridge.TooltipText.plain(List.of(withDeep.get(1))).equals("Custom Tag: 1")
            || !com.spunky.chromabridge.TooltipText.plain(List.of(withDeep.get(3))).equals("Durability: 384")) {
            helper.fail("DeceasedCraft appendUniqueDeepData did not keep Durability footer at the bottom");
            return;
        }
        String strippedJson = DeceasedCraft.stripJsonComments(
            "{\n // line comment\n \"url\": \"https://example.com/a//b\", /* block\ncomment */ \"k\": \"v\"\n}");
        if (!strippedJson.contains("\"https://example.com/a//b\"") || strippedJson.contains("line comment")
            || strippedJson.contains("block")) {
            helper.fail("DeceasedCraft stripJsonComments corrupted JSON or left comments: " + strippedJson);
            return;
        }
        Component legacy = DeceasedCraft.styledComponentFromLegacy("\u00a7e7.62x39mm Bullet");
        List<List<com.spunky.chromabridge.TooltipText.Segment>> legacySegs = NativeChat.segments(legacy);
        if (!legacy.getString().equals("7.62x39mm Bullet") || legacySegs.isEmpty() || legacySegs.get(0).isEmpty()
            || legacySegs.get(0).get(0).rgb() != 0xFFFF55) {
            helper.fail("DeceasedCraft styledComponentFromLegacy failed: " + legacy.getString() + " / " + legacySegs);
            return;
        }
        ItemInspector.Inspection sword = ItemInspector.inspect(new ItemStack(Items.DIAMOND_SWORD), null);
        if (!sword.name().getString().equals("Diamond Sword") || !plain(sword).contains("Attack Damage")) {
            helper.fail("Vanilla ItemInspector path regressed: " + plain(sword));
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
