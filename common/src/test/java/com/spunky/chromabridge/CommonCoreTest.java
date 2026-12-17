package com.spunky.chromabridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class CommonCoreTest {
    @Test
    void mapsSixteenColorsAndKeepsBlackVisible() {
        assertEquals("1;37", AnsiText.colorCode(0x000000));
        assertEquals("1;37", AnsiText.colorCode(0x555555));
        assertEquals("1;37", AnsiText.colorCode(0x202020));
        assertEquals("1;35", AnsiText.colorCode(0x30004A));
        assertEquals("1;31", AnsiText.colorCode(0xAA0000));
        assertEquals("1;34", AnsiText.colorCode(0x0000AA));
        assertEquals("1;34", AnsiText.colorCode(0x000055));
        assertEquals("1;34", AnsiText.colorCode(0x202060));
        assertEquals("1;34", AnsiText.colorCode(0x302080));
        assertEquals("1;31", AnsiText.colorCode(0xE00000));
        assertEquals("1;31", AnsiText.colorCode(0xE60000));
        assertEquals("1;31", AnsiText.colorCode(0xE70000));
        assertEquals("1;32", AnsiText.colorCode(0x00AA00));
        assertEquals("1;33", AnsiText.colorCode(0xAA5500));
        assertEquals("1;34", AnsiText.colorCode(0x000080));
        assertEquals("1;35", AnsiText.colorCode(0xAA00AA));
        assertEquals("1;36", AnsiText.colorCode(0x00AAAA));
        assertEquals("1;37", AnsiText.colorCode(0xAAAAAA));
        assertEquals("1;31", AnsiText.colorCode(0xFF5555));
        assertEquals("1;32", AnsiText.colorCode(0x55FF55));
        assertEquals("1;33", AnsiText.colorCode(0xFFFF55));
        assertEquals("1;34", AnsiText.colorCode(0x5555FF));
        assertEquals("1;35", AnsiText.colorCode(0xFF55FF));
        assertEquals("1;36", AnsiText.colorCode(0x55FFFF));
        assertEquals("1;37", AnsiText.colorCode(0xFFFFFF));
        assertEquals("1;33", AnsiText.colorCode(0xED7014));
        assertEquals("1;33", AnsiText.colorCode(0xFFAA00));
        assertEquals("1;35", AnsiText.colorCode(0xBB55FF));
        assertEquals("1;34", AnsiText.colorCode(0x5555FF));
        assertEquals("1;36", AnsiText.colorCode(0x55FFFF));
        assertEquals("1;32", AnsiText.colorCode(0x55FF55));
        assertEquals("1;35", AnsiText.colorCode(0xAA00AA));
        for (int color : List.of(0x0000AA, 0x000055, 0x202060, 0x302080, 0xAA0000, 0x30004A,
            0xED7014, 0xFFAA00, 0x5555FF, 0x55FFFF, 0x55FF55, 0xAA00AA)) {
            String code = AnsiText.colorCode(color);
            assertTrue(code.startsWith("1;"), Integer.toHexString(color));
        }
        assertEquals("1;31", AnsiText.colorCode(0xAA0000));
    }

    @Test
    void tooltipTextRendersDarkBluePurpleAndDarkGrayWithVisibleColors() {
        List<List<TooltipText.Segment>> lines = List.of(List.of(
            new TooltipText.Segment("Soul Quantity", 0x0000AA),
            new TooltipText.Segment("; Right-click hint", 0x555555)));

        String ansi = TooltipText.ansi(lines);

        assertTrue(ansi.contains("\u001b[1;34mSoul Quantity"));
        assertTrue(ansi.contains("\u001b[1;37m; Right-click hint"));
        assertFalse(ansi.contains("\u001b[0;30m"));
        assertFalse(ansi.contains("\u001b[1;30m"));

        String legacyBlue = TooltipText.ansi(List.of(List.of(new TooltipText.Segment("§1blue", 0xFFFFFF))));
        assertTrue(legacyBlue.contains("\u001b[1;34mblue"));
    }

    @Test
    void tooltipRenderingHumanizesRawModdedTranslationKeys() {
        List<List<TooltipText.Segment>> lines = List.of(List.of(
            new TooltipText.Segment(
                "+67% the_vault.gear_attribute.effect_avoidance.avoidance; "
                    + "the_vault.gear_attribute.critical_chance; apotheosis:critical_damage; minecraft:custom_data",
                0x55FFFF)));

        assertEquals("+67% Effect Avoidance; Critical Chance; Critical Damage; Custom Data", TooltipText.plain(lines));
        String ansi = TooltipText.ansi(lines);
        assertTrue(ansi.contains("\u001b[1;36m+67% Effect Avoidance; Critical Chance; Critical Damage; Custom Data"));
        assertFalse(ansi.contains("the_vault.gear_attribute."));
        assertFalse(ansi.contains("apotheosis:critical_damage"));
        assertFalse(ansi.contains("minecraft:custom_data"));
    }

    @Test
    void itemEmbedAccentsUseVisibleColorsWithoutChangingOtherPaletteColors() {
        assertEquals(0xA0A6B0, AnsiText.visibleEmbedColor(0x555555));
        assertEquals(0xA0A6B0, AnsiText.visibleEmbedColor(0x000000));
        assertEquals(0xA0A6B0, AnsiText.visibleEmbedColor(0x0000AA));
        assertEquals(0xA0A6B0, AnsiText.visibleEmbedColor(0x000080));
        assertEquals(0xFF5555, AnsiText.visibleEmbedColor(0xAA0000));
        assertEquals(0xFF5555, AnsiText.visibleEmbedColor(0xE00000));
        assertEquals(0x5555FF, AnsiText.visibleEmbedColor(0x5555FF));
        assertEquals(0x55FFFF, AnsiText.visibleEmbedColor(0x55FFFF));

        var embed = DiscordRelay.buildItemEmbed("Ada", null,
            new ItemCard("Ore", "minecraft:diamond_ore", 1, "Common", 0x0000AA, List.of(), "details"));
        assertEquals(0xA0A6B0, java.util.Objects.requireNonNull(embed.getColor()).getRGB() & 0xFFFFFF);
    }

    @Test
    void clampsAfterAnsiAndEscapesCodeFences() {
        String block = AnsiText.codeBlock("\u001b[1;35m" + "x".repeat(2000) + "```", 1000);
        assertTrue(block.length() <= 1000);
        assertTrue(block.startsWith("```ansi\n"));
        assertTrue(block.endsWith("\n```"));
        assertFalse(block.substring(8, block.length() - 4).contains("```"));
    }

    @Test
    void splitsLongAnsiDetailsWithoutDroppingTextOrColorState() {
        String longLine = AnsiText.colorize("x".repeat(100), 0xFF55FF);
        List<String> blocks = AnsiText.codeBlocks("first\n" + longLine + "\nlast", 64);

        assertTrue(blocks.size() > 2);
        assertTrue(blocks.stream().allMatch(block -> block.length() <= 64
            && block.startsWith("```ansi\n") && block.endsWith("\n```")));
        String visible = blocks.stream().map(block -> block.substring(8, block.length() - 4))
            .map(body -> body.replaceAll("\\u001b\\[[0-9;]*m", ""))
            .collect(java.util.stream.Collectors.joining());
        assertEquals("first" + "x".repeat(100) + "last", visible);
        assertTrue(blocks.stream().filter(block -> block.contains("x"))
            .allMatch(block -> block.contains("\u001b[1;35m")));
    }

    @Test
    void sanitizesMassMentionsWithoutChangingOrdinaryUserMentions() {
        assertEquals("@\u200beveryone @\u200bHERE @\u200b& @Alice",
            MentionSanitizer.sanitize("@everyone @HERE @& @Alice"));
        assertEquals("<@\u200b&123456789012345>", MentionSanitizer.sanitize("<@&123456789012345>"));
        assertEquals("<@\u200b123456789012345> <@\u200b123456789012345>",
            MentionSanitizer.sanitize("<@123456789012345> <@!123456789012345>"));
        assertEquals("@\u200b&123456789012345", MentionSanitizer.sanitize("@&123456789012345"));
    }

    @Test
    void resolvesOnlyCachedDiscordUsersAndBlocksRoleNameCollisions() {
        SafeMentionResolver.Result result = SafeMentionResolver.resolve(
            "@Emangi @popestar @helpers @everyone <@123456789012345>",
            List.of(
                new SafeMentionResolver.Member("100001", List.of("Emangi", "emangi_global", "Emangi#0001")),
                new SafeMentionResolver.Member("100002", List.of("Popestar", "Pope Star", "pope_user")),
                new SafeMentionResolver.Member("100003", List.of("helpers"))),
            List.of("helpers"));

        assertEquals("<@100001> <@100002> @helpers @\u200beveryone <@\u200b123456789012345>", result.content());
        assertEquals(List.of("100001", "100002"), result.allowedUserIds());
        assertEquals("{\"parse\":[],\"users\":[\"100001\",\"100002\"]}",
            DiscordRelay.allowedMentionsJson(result.allowedUserIds()));
        assertEquals("{\"parse\":[]}",
            DiscordRelay.allowedMentionsJson(List.of("@everyone", "<@&123456789012345>")));
    }

    @Test
    void discordEmojiTranslateBothWaysAndProduceNamedHoverSegments() {
        assertEquals("❤ 🔥 💀 ⭐", DiscordText.toDiscordUnicode(":heart: :fire: :skull: :star:"));
        List<DiscordText.Segment> segments = DiscordText.fromDiscord(
            "hi ❤️ <:Wave:123456789012345> <a:dance:123456789012346> :not_a_known_emoji:");
        assertEquals("hi :heart: :Wave: :dance: :not_a_known_emoji:", DiscordText.plainText(segments));
        assertTrue(segments.stream().anyMatch(segment -> "heart".equals(segment.emojiName())));
        assertTrue(segments.stream().anyMatch(segment -> "Wave".equals(segment.emojiName())));
        assertTrue(segments.stream().anyMatch(segment -> "dance".equals(segment.emojiName())));
        assertTrue(segments.stream().anyMatch(segment -> segment.emojiName() == null
            && segment.text().equals(" :not_a_known_emoji:")));
    }

    @Test
    void customEmojiAliasLookupIsCaseInsensitiveAndKeepsAnimatedForm() {
        List<DiscordText.CustomEmoji> emojis = List.of(
            new DiscordText.CustomEmoji("Wave", "1001", false),
            new DiscordText.CustomEmoji("dance", "1002", true));
        assertEquals("hello <:Wave:1001> <a:dance:1002>",
            DiscordText.replaceCustomAliases("hello :wAvE: :DANCE:", emojis));
    }

    @Test
    void cacheIsLruBoundedAndExpires() {
        AtomicLong clock = new AtomicLong(100);
        ExpiringLruCache<String, String> cache = new ExpiringLruCache<>(2, 20, clock::get);
        cache.put("a", "one");
        cache.put("b", "two");
        assertEquals("one", cache.get("a").orElseThrow());
        cache.put("c", "three");
        assertTrue(cache.get("b").isEmpty());
        clock.addAndGet(21);
        assertTrue(cache.get("a").isEmpty());
        assertEquals(0, cache.size());
    }

    @Test
    void circuitBreakerNotifiesOnlyOnStateTransitions() {
        ConnectionCircuitBreaker breaker = new ConnectionCircuitBreaker();
        assertFalse(breaker.canRelay());
        assertTrue(breaker.markConnected());
        assertFalse(breaker.markConnected());
        assertTrue(breaker.canRelay());
        assertTrue(breaker.markDisconnected());
        assertFalse(breaker.markDisconnected());
    }

    @Test
    void deduplicatorSuppressesRepeatWithinWindow() {
        MessageDeduplicator deduplicator = new MessageDeduplicator(100, 100);
        assertTrue(deduplicator.accept("player:hello", 1_000));
        assertFalse(deduplicator.accept("player:hello", 1_050));
        assertTrue(deduplicator.accept("player:hello", 1_100));
    }

    @Test
    void enabledTogglePersistsAcrossConfigReload(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        BridgeConfigStore store = new BridgeConfigStore(configPath);

        assertTrue(store.load().enabled());
        assertFalse(store.setEnabled(false).enabled());
        String persistedToml = Files.readString(configPath);
        assertTrue(persistedToml.matches("(?s).*enabled\\s*=\\s*false.*"), persistedToml);
        assertFalse(new BridgeConfigStore(configPath).load().enabled(), persistedToml);
    }

    @Test
    void itemSharingDefaultsOnAndPersistsAcrossReload(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        BridgeConfigStore store = new BridgeConfigStore(configPath);

        assertTrue(store.load().enableItemSharing());
        assertFalse(store.setItemSharing(false).enableItemSharing());
        String persistedToml = Files.readString(configPath);
        assertTrue(persistedToml.contains("enable_item_sharing = false"), persistedToml);
        assertFalse(new BridgeConfigStore(configPath).load().enableItemSharing(), persistedToml);
    }

    @Test
    void itemSharingMigrationPreservesExistingFalseValueAndCredentials(@TempDir Path temporaryDirectory)
        throws Exception {
        Path configPath = temporaryDirectory.resolve("chromabridge.toml");
        Files.writeString(configPath, "bot_token = \"preserve-me\"\nchannel_id = \"123456789012345678\"\n"
            + "enable_item_sharing = false\n");

        BridgeConfig loaded = new BridgeConfigStore(configPath).load();
        String migrated = Files.readString(configPath);
        assertFalse(loaded.enableItemSharing());
        assertEquals("preserve-me", loaded.botToken());
        assertEquals("123456789012345678", loaded.channelId());
        assertTrue(migrated.contains("# Allow item sharing to Discord through /showitem and inventory chat-link hotkeys, including Quark or Apotheosis hotkeys; players see a hoverable link in Minecraft chat and a matching card in Discord."));
        assertTrue(migrated.contains("enable_item_sharing = false"));
    }

    @Test
    void generatedTomlKeepsSectionSpacingAndCommentsAfterSaves(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        BridgeConfigStore store = new BridgeConfigStore(configPath);
        BridgeConfig defaults = store.load();
        String generated = Files.readString(configPath);

        assertEquals(BridgeConfig.defaults(), defaults);
        assertReadableConfigLayout(generated);
        assertTrue(generated.contains("# Discord Connection"));
        assertTrue(generated.contains("# Commands & Item Cards"));
        assertTrue(generated.contains("# Chat & Player Events"));
        assertTrue(generated.contains("# Server & Status"));
        assertTrue(generated.contains("bot_token = \"\""));
        assertTrue(generated.contains("invite_url = \"\""));
        assertTrue(generated.contains("enable_discord_command = true"));
        assertTrue(generated.contains("# Allow item sharing to Discord through /showitem and inventory chat-link hotkeys, including Quark or Apotheosis hotkeys; players see a hoverable link in Minecraft chat and a matching card in Discord."));
        assertTrue(generated.contains("enable_item_sharing = true"));
        assertTrue(generated.contains("message_group_window_seconds = 0"));
        assertTrue(generated.contains("show_join_leave_messages = true"));
        assertTrue(generated.contains("announce_connection_status = true"));
        assertTrue(generated.contains("enable_pinned_status = true"));

        store.setEnabled(false);
        String persisted = Files.readString(configPath);
        assertReadableConfigLayout(persisted);
        assertTrue(persisted.contains("enabled = false"));
        assertEquals(defaults.withEnabled(false), new BridgeConfigStore(configPath).load());
        assertReadableConfigLayout(Files.readString(configPath));
    }

    @Test
    void canonicalConfigFormattingPreservesPopulatedSecretAndInviteValues(@TempDir Path temporaryDirectory)
        throws Exception {
        Path configPath = temporaryDirectory.resolve("chromabridge.toml");
        Files.writeString(configPath, "bot_token = \"test-token\"\nchannel_id = \"123456789012345678\"\n"
            + "webhook_url = \"https://example.test/webhook\"\ninvite_url = \"https://example.test/invite\"\n");

        BridgeConfigStore store = new BridgeConfigStore(configPath);
        BridgeConfig loaded = store.load();
        assertEquals("test-token", loaded.botToken());
        assertEquals("123456789012345678", loaded.channelId());
        assertEquals("https://example.test/webhook", loaded.webhookUrl());
        assertEquals("https://example.test/invite", loaded.inviteUrl());

        store.setEnabled(false);
        String saved = Files.readString(configPath);
        assertReadableConfigLayout(saved);
        assertTrue(saved.contains("bot_token = \"test-token\""));
        assertTrue(saved.contains("channel_id = \"123456789012345678\""));
        assertTrue(saved.contains("webhook_url = \"https://example.test/webhook\""));
        assertTrue(saved.contains("invite_url = \"https://example.test/invite\""));
    }

    private static void assertReadableConfigLayout(String toml) {
        String[] lines = toml.split("\\R", -1);
        int settingCount = 0;
        for (int index = 0; index < lines.length; index++) {
            if (!lines[index].matches("\\s*[A-Za-z0-9_.-]+\\s*=.*")) {
                continue;
            }
            settingCount++;
            assertTrue(index > 0 && lines[index - 1].startsWith("# "),
                "Each setting must have a descriptive comment immediately above it: " + lines[index]);
            assertTrue(index + 1 < lines.length && lines[index + 1].isBlank(),
                "Each setting must be followed by a blank line: " + lines[index]);
        }
        assertEquals(21, settingCount, "Generated config must preserve all existing setting keys");
    }

    @Test
    void angleBracketChatNamesDefaultOnAndPersistAcrossReload(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        BridgeConfigStore store = new BridgeConfigStore(configPath);

        assertTrue(store.load().useAngleBracketChatNames());
        store.setAngleBracketChatNames(false);
        String persistedToml = Files.readString(configPath);
        assertTrue(persistedToml.contains("use_angle_bracket_chat_names = false"), persistedToml);
        assertFalse(new BridgeConfigStore(configPath).load().useAngleBracketChatNames());
    }

    @Test
    void playerChatNameFormattingPreservesUnicodeAndEscapesAngleBrackets() {
        assertEquals("`[★ Omega Player of Doom]` nooooo pope!",
            DiscordRelay.formatPlayerChat("★ Omega Player of Doom", "nooooo pope!", true));
        assertEquals("`[⛨ Mythic <Spunky> Blessed]` hello",
            DiscordRelay.formatPlayerChat("⛨ Mythic <Spunky> Blessed", "hello", true));
        assertEquals("``[A ` player]`` hello",
            DiscordRelay.formatPlayerChat("A ` player", "hello", true));
        assertEquals("⛨ Mythic Spunky11791 the Blessed: hello",
            DiscordRelay.formatPlayerChat("⛨ Mythic Spunky11791 the Blessed", "hello", false));
    }

    @Test
    void runtimeStatusRetainsPlayerCountsWhenDiscordRelayIsUnavailable(@TempDir Path temporaryDirectory)
        throws Exception {
        BridgeConfigStore store = new BridgeConfigStore(temporaryDirectory.resolve("chromabridge.toml"));
        store.load();
        try (BridgeRuntime runtime = new BridgeRuntime(store, ignored -> { }, ignored -> { })) {
            runtime.updatePlayerStatus(List.of("Ada", "Grace"), 12);

            BridgeRuntime.StatusSnapshot status = runtime.statusSnapshot();

            assertTrue(status.relayEnabled());
            assertFalse(status.connected());
            assertEquals(-1, status.gatewayPing());
            assertNull(status.guildName());
            assertNull(status.channelName());
            assertEquals(2, status.onlinePlayers());
            assertEquals(12, status.maxPlayers());
        }
    }

    @Test
    void legacyItemCardToggleIsIgnoredAndRemoved(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        Files.createDirectories(configPath.getParent());
        Files.writeString(configPath, "enable_item_cards = false\nuse_view_details_button = true\n");
        BridgeConfigStore store = new BridgeConfigStore(configPath);
        BridgeConfig loaded = store.load();
        BridgeConfig reloaded = new BridgeConfigStore(configPath).load();
        String persistedToml = Files.readString(configPath);
        assertFalse(persistedToml.contains("use_view_details_button"), persistedToml);
        assertFalse(reloaded.debugItemCards());
        assertFalse(persistedToml.contains("enable_item_cards"), persistedToml);
        assertTrue(persistedToml.contains("debug_item_cards = false"), persistedToml);
    }

    @Test
    void connectionNoticeAndFooterSettingsLoadFromConfig(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        Files.createDirectories(configPath.getParent());
        Files.writeString(configPath,
            "announce_connection_status = false\nfooter_note = \"Configured footer\"\n");

        BridgeConfig config = new BridgeConfigStore(configPath).load();

        assertFalse(config.announceConnectionStatus());
        assertEquals("Configured footer", config.footerNote());
    }

    @Test
    void connectionNoticesDefaultOnAndPersistTrue(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        BridgeConfig config = new BridgeConfigStore(configPath).load();
        assertTrue(config.announceConnectionStatus());
        assertTrue(Files.readString(configPath).contains("announce_connection_status = true"));
    }

    @Test
    void discordCommandDefaultsEnabledAndPreservesInviteUrl(@TempDir Path temporaryDirectory) throws Exception {
        Path configPath = temporaryDirectory.resolve("config/chromabridge.toml");
        Files.createDirectories(configPath.getParent());
        Files.writeString(configPath, "invite_url = \"https://example.test/invite\"\n");

        BridgeConfigStore store = new BridgeConfigStore(configPath);
        BridgeConfig loaded = store.load();
        assertTrue(loaded.enableDiscordCommand());
        assertEquals("https://example.test/invite", loaded.inviteUrl());
        assertTrue(Files.readString(configPath).contains("enable_discord_command = true"));

        store.setDiscordCommandEnabled(false);
        BridgeConfig reloaded = new BridgeConfigStore(configPath).load();
        assertFalse(reloaded.enableDiscordCommand());
        assertEquals("https://example.test/invite", reloaded.inviteUrl());
    }

    @Test
    void lifecycleAndStatusEmbedsUseRequestedTextAndColors() {
        var joined = DiscordRelay.buildPlayerEventEmbed("Spunky11791", "join",
            "https://example.test/head.png", "ignored", 0x57F287);
        var left = DiscordRelay.buildPlayerEventEmbed("Spunky11791", "leave",
            "https://example.test/head.png", "ignored", 0xED4245);
        var online = DiscordRelay.buildStatusEmbed(List.of("Ada", "Grace"), 12, true);
        var emptyOnline = DiscordRelay.buildStatusEmbed(List.of(), 12, true);
        var offline = DiscordRelay.buildStatusEmbed(List.of("Ada"), 12, false);
        var item = DiscordRelay.buildItemEmbed("Spunky11791", "https://example.test/head.png",
            new ItemCard("Vaulterite Shatterer", "vault:vaulterite_shatterer", 1,
                "Unique", 0xFF55FF, List.of("Mining Speed: 9"), "full details"));
        var itemWithFooter = DiscordRelay.buildItemEmbed("Ada", null,
            new ItemCard("Pickaxe", "minecraft:diamond_pickaxe", 1, "Rare", 0x55AAFF, List.of(), "details"),
            "Configured footer");
        var onlineWithFooter = DiscordRelay.buildStatusEmbed(List.of("Ada"), 12, true, "Configured footer");
        var eventWithFooter = DiscordRelay.buildPlayerEventEmbed(
            "Ada", "death", null, "fell", 0xED4245, "Configured footer");

        var joinedAuthor = java.util.Objects.requireNonNull(joined.getAuthor());
        var joinedColor = java.util.Objects.requireNonNull(joined.getColor());
        var leftAuthor = java.util.Objects.requireNonNull(left.getAuthor());
        var leftColor = java.util.Objects.requireNonNull(left.getColor());
        var onlineColor = java.util.Objects.requireNonNull(online.getColor());
        var onlineDescription = java.util.Objects.requireNonNull(online.getDescription());
        var offlineColor = java.util.Objects.requireNonNull(offline.getColor());

        assertEquals("Spunky11791 joined the game", joinedAuthor.getName());
        assertEquals("https://example.test/head.png", joinedAuthor.getIconUrl());
        assertEquals(0x57F287, joinedColor.getRGB() & 0xFFFFFF);
        assertNull(joined.getTitle());
        assertNull(joined.getDescription());
        assertEquals("Spunky11791 left the game", leftAuthor.getName());
        assertEquals(0xED4245, leftColor.getRGB() & 0xFFFFFF);
        assertEquals("Online [2/12]", online.getTitle());
        assertEquals("Ada\nGrace", onlineDescription);
        assertEquals(0x57F287, onlineColor.getRGB() & 0xFFFFFF);
        assertEquals("Online [0/12]", emptyOnline.getTitle());
        assertEquals("No players online", emptyOnline.getDescription());
        assertEquals("Offline [0/12]", offline.getTitle());
        assertEquals("Server stopped", offline.getDescription());
        assertEquals(0xED4245, offlineColor.getRGB() & 0xFFFFFF);
        assertEquals("Spunky11791", java.util.Objects.requireNonNull(item.getAuthor()).getName());
        assertEquals("Vaulterite Shatterer • Unique", item.getTitle());
        assertNull(item.getDescription());
        assertEquals(0xFF55FF, java.util.Objects.requireNonNull(item.getColor()).getRGB() & 0xFFFFFF);
        assertTrue(item.getFields().isEmpty());
        assertEquals("Configured footer", java.util.Objects.requireNonNull(itemWithFooter.getFooter()).getText());
        assertEquals("Configured footer", java.util.Objects.requireNonNull(onlineWithFooter.getFooter()).getText());
        assertEquals("Configured footer", java.util.Objects.requireNonNull(eventWithFooter.getFooter()).getText());
    }

    @Test
    void statusTitleMatchingAcceptsOnlyModernStatusTitles() {
        assertTrue(DiscordRelay.isStatusTitle("Online [2/12]"));
        assertTrue(DiscordRelay.isStatusTitle("Offline [0/12]"));
        assertFalse(DiscordRelay.isStatusTitle("Connected"));
        assertFalse(DiscordRelay.isStatusTitle("Disconnected"));
        assertFalse(DiscordRelay.isStatusTitle("Server is unavailable"));
        assertFalse(DiscordRelay.isStatusTitle("Server started"));
        assertFalse(DiscordRelay.isStatusTitle("Server stopped"));
        assertFalse(DiscordRelay.isStatusTitle(null));
    }

    @Test
    void footerIsAppendedWithinTheRequestedMessageLimit() {
        assertEquals("message\n\nnote", DiscordRelay.appendFooter("message", "note", 32));
        assertEquals("note", DiscordRelay.appendFooter("message", "note", 4));
        assertEquals("message", DiscordRelay.appendFooter("message", "", 32));
        assertEquals("", DiscordRelay.appendFooter("message", "note", 0));
    }

    @Test
    void groupedChatKeepsEachMessageOnItsOwnLine() {
        assertEquals("first message\nsecond message",
            DiscordRelay.formatGroupedChat(List.of("first message", "second message")));
    }

    @Test
    void ansiTooltipIncludesVisibleBrightBlackGrayCode() {
        String colored = AnsiText.codeBlock(AnsiText.colorize("tooltip", 0x555555)
            + AnsiText.colorize(" dark RGB", 0x30004A), 1800);

        assertTrue(colored.startsWith("```ansi\n\u001b[1;37m"));
        assertTrue(colored.contains("\u001b[1;35m dark RGB"));
        assertFalse(colored.contains("\u001b[0;30m"));
        assertFalse(colored.contains("\u001b[1;30m"));
    }

    @Test
    void statusAndPresenceShowConfiguredMaximumEvenWithNobodyOnline() {
        var empty = DiscordRelay.buildStatusEmbed(List.of(), 4, true);
        var one = DiscordRelay.buildStatusEmbed(List.of("Ada"), 4, true);
        var stopped = DiscordRelay.buildStatusEmbed(List.of("Ada"), 4, false);

        assertEquals("Online [0/4]", empty.getTitle());
        assertEquals("Online [1/4]", one.getTitle());
        assertEquals("Offline [0/4]", stopped.getTitle());
        assertEquals("Online [0/4]", DiscordRelay.presenceText(List.of(), 4));
        assertEquals("Online [1/4]", DiscordRelay.presenceText(List.of("Ada"), 4));
        assertEquals(4, DiscordRelay.statusMaximum(4, 0));
        assertEquals(5, DiscordRelay.statusMaximum(4, 5));
    }

    @Test
    void playerAvatarUsesMcHeadsUuidAndUsernameUrls() {
        java.util.UUID playerId = java.util.UUID.fromString("12345678-1234-5678-9abc-def012345678");

        assertEquals("https://mc-heads.net/avatar/12345678123456789abcdef012345678/64",
            MojangAvatarCache.resolve(playerId, "Spunky11791").join());
        assertEquals("https://mc-heads.net/avatar/Spunky11791/64",
            MojangAvatarCache.resolve(null, "Spunky11791").join());
        assertNull(MojangAvatarCache.resolve(null, "bad username").join());
    }

    @Test
    void itemDetailsCacheIsBoundedAndExpires() {
        ItemDetailsCache cache = new ItemDetailsCache(1);
        String firstKey = cache.store(new ItemCard("First", "test:first", 1, 0xFFFFFF, List.of(), "details"));
        String secondKey = cache.store(new ItemCard("Second", "test:second", 1, 0xFFFFFF, List.of(), "more"));

        assertTrue(cache.get(firstKey).isEmpty());
        assertEquals("Second", cache.get(secondKey).orElseThrow().title());
        assertTrue(cache.size() <= 1);
    }

    @Test
    void localeCatalogMatchesClientLocaleAndFallback() {
        assertEquals(17, BridgeTranslations.supportedLocales().size());
        assertEquals("Jugadores conectados: Ada",
            BridgeTranslations.text("es_mx", "en_us", "players_online", "Ada"));
        assertEquals("Online players: Ada",
            BridgeTranslations.text("xx_zz", "en_us", "players_online", "Ada"));
        assertEquals("de_de", BridgeTranslations.selectLocale("de-DE", "en_us"));
    }

    private static ItemLinkResolver.Candidate candidate(String card, String... names) {
        return new ItemLinkResolver.Candidate(List.of(names),
            () -> new ItemCard(card, "test:" + card, 1, 0xFFFFFF, List.of(), card));
    }

    @Test
    void linkedHoverCardsWinOverLabelFallback() {
        ItemCard linked = new ItemCard("Linked", "test:linked", 1, 0xFFFFFF, List.of(), "linked");

        List<ItemCard> cards = ItemLinkResolver.resolve(List.of(linked, linked),
            List.of("[Other]"), List.of(candidate("Other", "Other")), List.of());

        assertEquals(List.of(linked), cards);
    }

    @Test
    void bracketLabelRefusesAmbiguousDifferentItems() {
        List<ItemCard> cards = ItemLinkResolver.resolve(List.of(),
            List.of("<Mythic Spunky11791 the Blessed> [Vaulterite Shatterer]", "[Vaulterite Shatterer]"),
            List.of(candidate("OffHand", "Vaulterite Shatterer"), candidate("Slot", "Vaulterite Shatterer")),
            List.of());

        assertTrue(cards.isEmpty());
    }

    @Test
    void bracketLabelCanMatchExactTooltipLinesAfterNames() {
        ItemLinkResolver.Candidate candidate = new ItemLinkResolver.Candidate(
            List.of("Mystery Tool"), List.of("+23% Item Quantity", "Soul Quantity"),
            () -> new ItemCard("Mystery Tool", "mod:mystery_tool", 1, 0xFFFFFF, List.of(), "tooltip"));

        List<ItemCard> cards = ItemLinkResolver.resolve(List.of(), List.of("[+23% Item Quantity]"),
            List.of(candidate), List.of());

        assertEquals(1, cards.size());
        assertEquals("Mystery Tool", cards.get(0).title());
    }

    @Test
    void itemNameMatchesTakePriorityOverTooltipLineMatches() {
        ItemLinkResolver.Candidate nameMatch = candidate("Named Item", "Exact Label");
        ItemLinkResolver.Candidate tooltipMatch = new ItemLinkResolver.Candidate(
            List.of("Other Item"), List.of("Exact Label"),
            () -> new ItemCard("Other Item", "mod:other", 1, 0xFFFFFF, List.of(), "tooltip"));

        List<ItemCard> cards = ItemLinkResolver.resolve(List.of(), List.of("[Exact Label]"),
            List.of(nameMatch, tooltipMatch), List.of());

        assertEquals(1, cards.size());
        assertEquals("Named Item", cards.get(0).title());
    }

    @Test
    void labelNormalizationIgnoresFormattingBracketsCaseAndSpacing() {
        assertEquals("vaulterite shatterer", ItemLinkResolver.normalize("\u00a76[ Vaulterite   Shatterer ]"));
        assertEquals(1, ItemLinkResolver.resolve(List.of(), List.of("[VAULTERITE shatterer]"),
            List.of(candidate("Item", "\u00a7bVaulterite Shatterer")), List.of()).size());
        assertTrue(ItemLinkResolver.resolve(List.of(), List.of("[item]"),
            List.of(candidate("Item", "item")), List.of()).isEmpty());
        assertTrue(ItemLinkResolver.resolve(List.of(), List.of("no brackets"),
            List.of(candidate("Item", "no brackets")), List.of()).isEmpty());
    }

    @Test
    void textOnlyHoverCardsAreUsedOnlyWhenNothingElseMatches() {
        ItemCard textCard = new ItemCard("Etching: Spendthrift", "etching", 1, 0xFF55FF, List.of(), "text");

        assertEquals(List.of(textCard), ItemLinkResolver.resolve(List.of(), List.of("[Etching: Spendthrift]"),
            List.of(), List.of(textCard)));
        assertEquals("Held", ItemLinkResolver.resolve(List.of(), List.of("[Etching: Spendthrift]"),
            List.of(candidate("Held", "Etching: Spendthrift")), List.of(textCard)).get(0).title());
    }

    @Test
    void resolverReturnsAtMostThreeDistinctCards() {
        List<ItemLinkResolver.Candidate> candidates = List.of(candidate("A", "a"), candidate("B", "b"),
            candidate("C", "c"), candidate("D", "d"));

        assertEquals(3, ItemLinkResolver.resolve(List.of(), List.of("[a] [b] [c] [d]"), candidates, List.of()).size());
    }

    @Test
    void tooltipTextKeepsPerSegmentColorsAndVisibleGray() {
        List<List<TooltipText.Segment>> lines = List.of(
            List.of(new TooltipText.Segment("Level: ", 0xFFFFFF), new TooltipText.Segment("50", 0x55FFFF)),
            List.of(new TooltipText.Segment("Repairs", 0x555555)),
            List.of(new TooltipText.Segment("plain", -1)));

        assertEquals("Level: 50\nRepairs\nplain", TooltipText.plain(lines));
        String ansi = TooltipText.ansi(lines);
        assertTrue(ansi.contains("\u001b[1;36m50"));
        assertTrue(ansi.contains("\u001b[1;37mRepairs"));
        assertTrue(ansi.contains("\u001b[1;37mplain"));
    }

    @Test
    void typedTooltipLinesKeepOrderAndIndependentSegmentColors() {
        List<TooltipText.Line> lines = List.of(
            new TooltipText.Line(List.of(new TooltipText.Segment("+3.67% Cooldown Speed", 0x55FFFF))),
            new TooltipText.Line(List.of(new TooltipText.Segment("Grows with your level", 0xAAAAAA))),
            new TooltipText.Line(List.of(new TooltipText.Segment("Tier 2", 0xFFFF55),
                new TooltipText.Segment(" Blue", 0x5555FF))));

        assertEquals("+3.67% Cooldown Speed\nGrows with your level\nTier 2 Blue", TooltipText.plainLines(lines));
        String ansi = TooltipText.ansiLines(lines);
        assertTrue(ansi.indexOf("Cooldown Speed") < ansi.indexOf("Grows with your level"));
        assertTrue(ansi.indexOf("Grows with your level") < ansi.indexOf("Tier 2"));
        assertTrue(ansi.contains("\u001b[1;36m+3.67% Cooldown Speed"));
        assertTrue(ansi.contains("\u001b[1;33mTier 2"));
        assertTrue(ansi.contains("\u001b[1;34m Blue"));
    }

    @Test
    void tooltipTextConvertsLegacyColorsAndStripsCodesFromPlainText() {
        List<List<TooltipText.Segment>> lines = List.of(List.of(
            new TooltipText.Segment("before \u00a70black \u00a78dark \u00a71blue \u00a7baqua \u00a7rreset", 0xFFFFFF)));

        String plain = TooltipText.plain(lines);
        String ansi = TooltipText.ansi(lines);

        assertEquals("before black dark blue aqua reset", plain);
        assertTrue(ansi.contains("\u001b[1;37mblack"));
        assertTrue(ansi.contains("\u001b[1;37mdark"));
        assertTrue(ansi.contains("\u001b[1;34mblue"));
        assertTrue(ansi.contains("\u001b[1;36maqua"));
        assertTrue(ansi.contains("\u001b[1;37mreset"));
        assertFalse(ansi.contains("\u00a7"));
        assertFalse(ansi.contains("\u001b[0;30m"));
    }

    @Test
    void tooltipTextConvertsHexLegacyColorAndResetWithoutLeakingCodes() {
        String hexAqua = "\u00a7x\u00a75\u00a75\u00a7f\u00a7f\u00a7f\u00a7f";
        List<List<TooltipText.Segment>> lines = List.of(List.of(
            new TooltipText.Segment("hex " + hexAqua + "Aqua\u00a7r Base", 0xAA0000)));

        String plain = TooltipText.plain(lines);
        String ansi = TooltipText.ansi(lines);

        assertEquals("hex Aqua Base", plain);
        assertTrue(ansi.contains("\u001b[1;36mAqua"));
        assertTrue(ansi.contains("\u001b[1;31m Base"));
        assertFalse(ansi.contains("\u00a7"));
        assertFalse(ansi.contains("\u001b[0;30m"));
    }

    @Test
    void commonClassesDoNotUseReflection() throws Exception {
        Path classes = Path.of(ItemLinkResolver.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isDirectory(classes)) {
            return;
        }
        try (var files = Files.walk(classes)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String bytecode = new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1);
                assertFalse(bytecode.contains("java/lang/reflect/Method"), file + " uses reflection");
                assertFalse(bytecode.contains("getDeclaredField"), file + " uses reflection");
            }
        }
    }

    private static net.dv8tion.jda.api.utils.messages.MessageCreateData cardPayload(
        String author, String avatar, ItemCard card
    ) {
        return new net.dv8tion.jda.api.utils.messages.MessageCreateBuilder()
            .setEmbeds(DiscordRelay.buildItemEmbed(author, avatar, card, "footer"))
            .setComponents(net.dv8tion.jda.api.interactions.components.ActionRow.of(
                DiscordRelay.detailsButton(java.util.UUID.randomUUID().toString())))
            .build();
    }

    @Test
    void itemCardPayloadBuildsWithThreeLinesAndDetailsButton() {
        ItemCard card = new ItemCard("Vaulterite Shatterer", "the_vault:pickaxe", 1, "Mythic", 0xFFFF55,
            List.of(), "Level: 50", "\u001b[1;37mLevel: 50\u001b[0m");

        var payload = cardPayload("Spunky11791", "https://mc-heads.net/avatar/Spunky11791/64", card);
        var embed = payload.getEmbeds().get(0);

        assertEquals("Spunky11791", java.util.Objects.requireNonNull(embed.getAuthor()).getName());
        assertEquals("Vaulterite Shatterer • Mythic", embed.getTitle());
        assertNull(embed.getDescription());
        assertEquals(0xFFFF55, java.util.Objects.requireNonNull(embed.getColor()).getRGB() & 0xFFFFFF);
        assertEquals(1, payload.getComponents().size());
        assertEquals(net.dv8tion.jda.api.interactions.components.buttons.ButtonStyle.PRIMARY,
            DiscordRelay.detailsButton("test").getStyle());
    }

    @Test
    void itemCardEmbedNeverViolatesJdaValidationForEmptyOrOversizedFields() {
        ItemCard blank = new ItemCard("", "", 0, "", 0, null, null, null);
        ItemCard huge = new ItemCard("T".repeat(500), "x", 1, "R".repeat(9000), 0xFFFFFF, List.of(), "d", "");

        for (String avatar : new String[] {null, "", "not a url", "http://insecure", "https://" + "a".repeat(3000)}) {
            for (String author : new String[] {null, "", "   ", "A".repeat(400)}) {
                var embedBlank = cardPayload(author, avatar, blank).getEmbeds().get(0);
                assertEquals("Unknown item • Common", embedBlank.getTitle());
                assertNull(embedBlank.getDescription());
                assertTrue(java.util.Objects.requireNonNull(embedBlank.getAuthor()).getName().length() <= 256);
                var embedHuge = cardPayload(author, avatar, huge).getEmbeds().get(0);
                assertTrue(java.util.Objects.requireNonNull(embedHuge.getTitle()).length() <= 256);
                assertNull(embedHuge.getDescription());
            }
        }
    }

    @Test
    void barelabelLinesAreSkippedWhenACardEmbedCarriesTheItem() {
        assertTrue(DiscordRelay.onlyItemLabels("[Vaulterite Shatterer]"));
        assertTrue(DiscordRelay.onlyItemLabels("  [A] [B] "));
        assertFalse(DiscordRelay.onlyItemLabels("look at [Vaulterite Shatterer]"));
        assertFalse(DiscordRelay.onlyItemLabels("hello"));
    }

    @Test
    void inlineCardKeepsTooltipColorsWhenAvailable() {
        ItemCard card = new ItemCard("Pick", "x:pick", 1, "Rare", 0x55FFFF, List.of(), "Level: 50",
            "\u001b[1;36mLevel: 50\u001b[0m");

        assertTrue(DiscordRelay.inlineCard(card, 500).startsWith("```ansi\n\u001b[1;36mLevel: 50"));
        assertEquals(DiscordRelay.inlineCardBlocks(card, 500), DiscordRelay.ephemeralCardBlocks(card, 500));
        assertTrue(DiscordRelay.inlineCard(new ItemCard("Pick", "x:pick", 1, "Rare", 0x55FFFF, List.of(), "d"), 500)
            .contains("[Pick"));
    }

    private static net.dv8tion.jda.api.entities.Message pin(long id, long authorId, String title) {
        var author = (net.dv8tion.jda.api.entities.User) java.lang.reflect.Proxy.newProxyInstance(
            CommonCoreTest.class.getClassLoader(), new Class<?>[] {net.dv8tion.jda.api.entities.User.class},
            (proxy, method, arguments) -> method.getName().equals("getIdLong") ? (Object) authorId : null);
        var embeds = title == null ? List.<net.dv8tion.jda.api.entities.MessageEmbed>of()
            : List.of(new net.dv8tion.jda.api.EmbedBuilder().setTitle(title).setDescription("x").build());
        return (net.dv8tion.jda.api.entities.Message) java.lang.reflect.Proxy.newProxyInstance(
            CommonCoreTest.class.getClassLoader(), new Class<?>[] {net.dv8tion.jda.api.entities.Message.class},
            (proxy, method, arguments) -> switch (method.getName()) {
                case "getIdLong" -> (Object) id;
                case "getId" -> Long.toString(id);
                case "getAuthor" -> author;
                case "getEmbeds" -> embeds;
                case "getContentRaw" -> "";
                default -> null;
            });
    }

    @Test
    void pinnedStatusUsesOneBotOwnedPinAndNeverTouchesUserPins() {
        long bot = 7;
        var userPin = pin(1, 99, "Online [1/4]");
        var oldStatus = pin(2, bot, "Online [0/4]");
        var newerStatus = pin(3, bot, "Offline [0/4]");
        var legacyStatus = pin(4, bot, "Server is unavailable");
        var userLegacyPin = pin(5, 99, "Server is unavailable");
        List<net.dv8tion.jda.api.entities.Message> pins = List.of(
            userPin, oldStatus, newerStatus, legacyStatus, userLegacyPin);

        assertEquals(2, DiscordRelay.selectStatusPin(pins, bot, null).getIdLong());
        assertEquals(3, DiscordRelay.selectStatusPin(pins, bot, "3").getIdLong());
        assertEquals(2, DiscordRelay.selectStatusPin(pins, bot, "1").getIdLong());
        assertEquals(List.of(newerStatus), DiscordRelay.duplicateStatusPins(pins, bot, 2));
        assertEquals(List.of(), DiscordRelay.legacyBotPins(pins, bot));
        assertNull(DiscordRelay.selectStatusPin(List.of(userPin, legacyStatus, userLegacyPin), bot, null));
    }

    @Test
    void playerNamesKeepRankPrefixAndSuffixAndStripFormatting() {
        assertEquals("Mythic Spunky11791 the Blessed",
            PlayerNames.display("\u00a76Mythic \u00a7bSpunky11791\u00a7r the\nBlessed", "Spunky11791"));
        assertEquals("Spunky11791", PlayerNames.display("  \u00a7r ", "Spunky11791"));
        assertEquals("Player", PlayerNames.display(null, null));
        assertEquals(80, PlayerNames.display("x".repeat(200), "p").length());
    }

    @Test
    void rarityPrefersModThenNameColorThenVanilla() {
        var mod = ItemRarity.resolve("OMEGA", 0xFF55FF, 0xFFFF55, "COMMON", 0xFFFFFF, true);
        assertEquals("Omega", mod.name());
        assertEquals(0xFF55FF, mod.rgb());

        var vaultYellow = ItemRarity.resolve(null, null, 0xFFFF55, "COMMON", 0xFFFFFF, true);
        assertEquals("Rare", vaultYellow.name());
        assertEquals(0xFFFF55, vaultYellow.rgb());
        assertEquals("Common", ItemRarity.resolve(null, null, 0x55FFFF, "COMMON", 0xFFFFFF, true).name());
        assertEquals("Epic", ItemRarity.resolve(null, null, 0xFF55FF, "COMMON", 0xFFFFFF, true).name());
        assertEquals("Omega", ItemRarity.resolve(null, null, 0x55FF55, "COMMON", 0xFFFFFF, true).name());
        assertEquals("Unique", ItemRarity.resolve(null, null, 0xED7B24, "COMMON", 0xFFFFFF, true).name());
        assertEquals("Special", ItemRarity.resolve(null, null, 0xF48FB1, "COMMON", 0xFFFFFF, true).name());
        assertEquals("Chaotic", ItemRarity.resolve(null, null, 0x9B51FF, "COMMON", 0xFFFFFF, true).name());

        var otherMod = ItemRarity.resolve(null, null, 0xFFFF55, "UNCOMMON", 0xFFFF55, false);
        assertEquals("Uncommon", otherMod.name());
        assertEquals(0xFFFF55, otherMod.rgb());
        var vanilla = ItemRarity.resolve(null, null, null, "RARE", 0x55FFFF, false);
        assertEquals("Rare", vanilla.name());
        assertEquals(0x55FFFF, vanilla.rgb());
    }

    @Test
    void apotheosisTiersUseTheRequestedDiscordPaletteBeforeVanillaRarity() {
        assertEquals(new ItemRarity.Result("Common", 0xAAAAAA),
            ItemRarity.resolveApotheosisFirst("apotheosis:common", "EPIC"));
        assertEquals(new ItemRarity.Result("Uncommon", 0x55FF55),
            ItemRarity.resolveApotheosisFirst("uncommon", "COMMON"));
        assertEquals(new ItemRarity.Result("Rare", 0x5555FF),
            ItemRarity.resolveApotheosisFirst("rare", "COMMON"));
        assertEquals(new ItemRarity.Result("Epic", 0xBB55FF),
            ItemRarity.resolveApotheosisFirst("epic", "COMMON"));
        assertEquals(new ItemRarity.Result("Mythic", 0xFF8C1A),
            ItemRarity.resolveApotheosisFirst("mythic", "COMMON"));
        assertEquals(new ItemRarity.Result("Rare", 0x5555FF),
            ItemRarity.resolveApotheosisFirst("unknown", "RARE"));
        assertEquals(new ItemRarity.Result("Common", 0xAAAAAA),
            ItemRarity.resolveApotheosisFirst(null, null));
    }

    @Test
    void apotheosisRarityPrecedesVanillaAndUsesDiscordAccentPalette() {
        assertEquals(new ItemRarity.Result("Common", 0xAAAAAA),
            ItemRarity.resolveApotheosisFirst("apotheosis:common", "EPIC"));
        assertEquals(new ItemRarity.Result("Uncommon", 0x55FF55),
            ItemRarity.resolveApotheosisFirst("uncommon", "COMMON"));
        assertEquals(new ItemRarity.Result("Rare", 0x5555FF),
            ItemRarity.resolveApotheosisFirst("rare", "COMMON"));
        assertEquals(new ItemRarity.Result("Epic", 0xBB55FF),
            ItemRarity.resolveApotheosisFirst("epic", "COMMON"));
        assertEquals(new ItemRarity.Result("Mythic", 0xFF8C1A),
            ItemRarity.resolveApotheosisFirst("mythic", "COMMON"));
        assertEquals(new ItemRarity.Result("Rare", 0x5555FF),
            ItemRarity.resolveApotheosisFirst("unknown", "RARE"));
        assertEquals(new ItemRarity.Result("Common", 0xAAAAAA),
            ItemRarity.resolveApotheosisFirst(null, null));
    }

    @Test
    void tooltipMergeDropsDuplicateLinesAndRespectsLimits() {
        List<List<TooltipText.Segment>> base = List.of(
            List.of(new TooltipText.Segment("Level: 50", 0x55FFFF)),
            List.of(new TooltipText.Segment("Looting III", 0xAAAAAA)));
        List<List<TooltipText.Segment>> extra = List.of(
            List.of(new TooltipText.Segment("level: 50", 0xFFFFFF)),
            List.of(new TooltipText.Segment("Capacity: 0", 0x55FFFF)));

        var merged = TooltipMerge.merge(base, extra);

        assertEquals(List.of("Level: 50", "Looting III", "Capacity: 0"),
            merged.stream().map(line -> TooltipText.plain(List.of(line))).toList());
        assertTrue(TooltipMerge.hasLineStarting(merged, "capacity"));
        List<List<TooltipText.Segment>> many = new java.util.ArrayList<>();
        for (int index = 0; index < 200; index++) {
            many.add(List.of(new TooltipText.Segment("line " + index, 0xFFFFFF)));
        }
        assertEquals(TooltipMerge.MAX_LINES, TooltipMerge.merge(many, List.of()).size());
    }

    @Test
    void preferredEnchantmentLineRecolorsExistingTooltipWithoutDuplicatingIt() {
        List<List<TooltipText.Segment>> tooltip = List.of(
            List.of(new TooltipText.Segment("Item", 0xFFFFFF)),
            List.of(new TooltipText.Segment("Looting III", 0xAA00AA)));
        List<List<TooltipText.Segment>> enchantments = List.of(
            List.of(new TooltipText.Segment("Looting III", 0xAAAAAA)),
            List.of(new TooltipText.Segment("Fortune III", 0xAAAAAA)));

        List<List<TooltipText.Segment>> merged = TooltipMerge.mergeWithPreferredDuplicates(tooltip, enchantments);
        String ansi = TooltipText.ansi(merged);

        assertEquals(List.of("Item", "Looting III", "Fortune III"),
            merged.stream().map(line -> TooltipText.plain(List.of(line))).toList());
        assertEquals(1, ansi.split("Looting III", -1).length - 1);
        assertTrue(ansi.contains("\u001b[1;37mLooting III"));
    }

    @Test
    void deepItemDataReadsNestedValuesAndSkipsNoise() {
        java.util.Map<String, Object> roll = new java.util.LinkedHashMap<>();
        roll.put("attribute", "apotheosis:crit_chance");
        roll.put("value", 0.25f);
        java.util.Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("craftingPotential", 7);
        root.put("owner_uuid", "12345678-1234-5678-9abc-def012345678");
        root.put("UUID", new int[] {1, 2, 3, 4}.length > 0 ? DeepItemData.Blob.INSTANCE : null);
        root.put("critChance", 0.25f);
        root.put("rolls", List.of(roll));
        root.put("tag", "ignored");
        root.put("Damage", 12);
        root.put("soulbound", true);

        List<String> lines = DeepItemData.lines(root).stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();

        assertTrue(lines.contains("Crafting Potential: 7"));
        assertTrue(lines.contains("Crit Chance: 25%"));
        assertTrue(lines.contains("Soulbound: Yes"));
        assertTrue(lines.contains("Rolls:"));
        assertTrue(lines.contains("  Attribute: Crit Chance"));
        assertTrue(lines.stream().noneMatch(line -> line.contains("12345678") || line.startsWith("Damage")
            || line.startsWith("Tag") || line.startsWith("U")));
    }

    @Test
    void deepItemDataHumanizesDottedTranslationKeysAcrossNamespaces() {
        java.util.Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("the_vault.gear_attribute.effect_avoidance.avoidance", 0.25f);
        root.put("examplemod.combat_attribute.critical_chance", "examplemod.combat_attribute.critical_chance");

        List<String> lines = DeepItemData.lines(root).stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();

        assertTrue(lines.contains("Gear Attribute Effect Avoidance: 0.25"));
        assertTrue(lines.contains("Combat Attribute Critical Chance: Combat Attribute Critical Chance"));
    }

    @org.junit.jupiter.api.Test
    void perceptualAnsiColorsMapsVisiblePalette() {
        assertEquals(0xAAAAAA, PerceptualAnsiColors.nearestVisibleRgb(0x111111));
        int saturated = PerceptualAnsiColors.nearestVisibleRgb(0xE67E22);
        assertTrue(saturated != 0xAAAAAA && saturated != 0xFFFFFF);
        var lines = PerceptualAnsiColors.mapSegments(List.of(List.of(
            new TooltipText.Segment("plain", -1),
            new TooltipText.Segment("dark", 0x111111)
        )));
        assertEquals(-1, lines.get(0).get(0).rgb());
        assertEquals(0xAAAAAA, lines.get(0).get(1).rgb());
    }

    @org.junit.jupiter.api.Test
    void tooltipMergePreservesSlotHeadersAndTrimsEmptyOnes() {
        var primary = List.of(
            List.of(new TooltipText.Segment("Implicits:", 0xFFFFFF)),
            List.of(new TooltipText.Segment("8 Armor", 0x5555FF))
        );
        var extra = List.of(
            List.of(new TooltipText.Segment("When on Body:", 0xAAAAAA)),
            List.of(new TooltipText.Segment("+8 Armor", 0x5555FF)),
            List.of(new TooltipText.Segment("When on Head:", 0xAAAAAA))
        );
        var merged = TooltipMerge.merge(primary, extra);
        var plain = merged.stream().map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of("Implicits:", "8 Armor", "When on Body:", "+8 Armor"), plain);
    }

    @Test
    void deepItemDataFormatsIronsSpellbooksAndArsNouveauSpellContainers() {
        java.util.Map<String, Object> ironsSpell1 = new java.util.LinkedHashMap<>();
        ironsSpell1.put("id", "irons_spellbooks:teleport");
        ironsSpell1.put("index", 2);
        ironsSpell1.put("level", 3);
        ironsSpell1.put("locked", true);
        java.util.Map<String, Object> ironsSpell0 = new java.util.LinkedHashMap<>();
        ironsSpell0.put("id", "irons_spellbooks:fireball");
        ironsSpell0.put("index", 0);
        ironsSpell0.put("level", 5);
        ironsSpell0.put("locked", false);
        java.util.Map<String, Object> ironsContainer = new java.util.LinkedHashMap<>();
        ironsContainer.put("maxSpells", 10);
        ironsContainer.put("spellWheel", true);
        ironsContainer.put("mustEquip", true);
        ironsContainer.put("improved", false);
        ironsContainer.put("data", List.of(ironsSpell1, ironsSpell0));

        java.util.Map<String, Object> arsSlot0 = new java.util.LinkedHashMap<>();
        arsSlot0.put("name", "Miner");
        arsSlot0.put("color", java.util.Map.of("r", 255, "g", 25, "b", 180));
        arsSlot0.put("recipe", List.of("ars_nouveau:glyph_touch", "ars_nouveau:glyph_break", "ars_nouveau:glyph_amplify"));
        java.util.Map<String, Object> arsSlot9 = new java.util.LinkedHashMap<>();
        arsSlot9.put("name", "");
        arsSlot9.put("recipe", List.of("ars_nouveau:glyph_self", "ars_nouveau:glyph_heal"));
        java.util.Map<String, Object> arsSpells = new java.util.LinkedHashMap<>();
        arsSpells.put("9", arsSlot9);
        arsSpells.put("0", arsSlot0);
        java.util.Map<String, Object> arsCaster = new java.util.LinkedHashMap<>();
        arsCaster.put("current_slot", 0);
        arsCaster.put("max_slots", 10);
        arsCaster.put("is_hidden", false);
        arsCaster.put("flavor_text", "");
        arsCaster.put("spells", arsSpells);

        java.util.Map<String, Object> ironsRoot = new java.util.LinkedHashMap<>();
        ironsRoot.put("irons_spellbooks:spell_container", ironsContainer);
        List<String> ironsLines = DeepItemData.lines(ironsRoot).stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(
            "Spells (2/10):",
            "  Slot 1: Fireball (Level 5)",
            "  Slot 3: Teleport (Level 3, Locked)"
        ), ironsLines);

        java.util.Map<String, Object> arsRoot = new java.util.LinkedHashMap<>();
        arsRoot.put("ars_nouveau:spell_caster", arsCaster);
        List<String> arsLines = DeepItemData.lines(arsRoot).stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(
            "Spells (2/10):",
            "  Active Slot: 1",
            "  Slot 1: Miner (Touch, Break, Amplify)",
            "  Slot 10: Self, Heal"
        ), arsLines);
    }

    @Test
    void deepItemDataFormatsSilentGearAndSophisticatedStorageConcise() {
        java.util.Map<String, Object> bladePart = new java.util.LinkedHashMap<>();
        bladePart.put("part", "silentgear:sword_blade");
        bladePart.put("item", java.util.Map.of(
            "id", "silentgear:sword_blade",
            "count", 1,
            "components", java.util.Map.of(
                "silentgear:material_list", List.of(java.util.Map.of("material", "silentgear:diamond")),
                "silentgear:grade", "S")));
        java.util.Map<String, Object> rodPart = new java.util.LinkedHashMap<>();
        rodPart.put("part", "silentgear:rod");
        rodPart.put("item", java.util.Map.of(
            "id", "silentgear:rod",
            "count", 1,
            "components", java.util.Map.of(
                "silentgear:material", java.util.Map.of("material", "silentgear:blaze_rod"))));

        java.util.Map<String, Object> construction = new java.util.LinkedHashMap<>();
        construction.put("parts", List.of(bladePart, rodPart));
        construction.put("example", false);
        construction.put("broken_count", 0);
        construction.put("repairedCount", 2);

        java.util.Map<String, Object> properties = new java.util.LinkedHashMap<>();
        properties.put("silentgear:durability", java.util.Map.of("value", 1561.0f, "operation", "AVERAGE"));
        properties.put("silentgear:attack_damage", 7.5f);
        properties.put("silentgear:traits", List.of(
            java.util.Map.of("trait", "silentgear:malleable", "level", 3),
            java.util.Map.of("trait", "silentgear:jagged", "level", 1)));

        java.util.Map<String, Object> gearRoot = new java.util.LinkedHashMap<>();
        gearRoot.put("silentgear:model_key", "sword:diamond");
        gearRoot.put("silentgear:construction", construction);
        gearRoot.put("silentgear:properties", properties);

        List<String> gearLines = DeepItemData.lines(gearRoot).stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(
            "Parts:",
            "  Sword Blade: Diamond (Grade S)",
            "  Rod: Blaze Rod",
            "Repaired Count: 2",
            "Traits: Malleable 3, Jagged 1",
            "Stats:",
            "  Durability: 1561",
            "  Attack Damage: 7.5"
        ), gearLines);

        java.util.Map<String, Object> backpackRoot = new java.util.LinkedHashMap<>();
        backpackRoot.put("sophisticatedcore:number_of_inventory_slots", 54);
        backpackRoot.put("sophisticatedcore:number_of_upgrade_slots", 3);
        backpackRoot.put("sophisticatedcore:main_color", -16777216);
        backpackRoot.put("sophisticatedcore:accent_color", -1);
        backpackRoot.put("sophisticatedcore:sort_by", "NAME");
        backpackRoot.put("sophisticatedbackpacks:columns_taken", 9);
        backpackRoot.put("sophisticatedstorage:wood_type", "oak");
        backpackRoot.put("sophisticatedstorage:packed", true);

        List<String> backpackLines = DeepItemData.lines(backpackRoot).stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(
            "Inventory Slots: 54",
            "Upgrade Slots: 3",
            "Wood Type: Oak",
            "Packed: Yes"
        ), backpackLines);
    }

    @Test
    void deepItemDataFormatsLegacyNbtTechAndStorageItemsWithoutDuplicates() {
        java.util.Map<String, Object> disassemblerMek = new java.util.LinkedHashMap<>();
        disassemblerMek.put("EnergyContainers", List.of(java.util.Map.of("stored", 2500000.0)));
        List<String> disassemblerLines = DeepItemData.lines(
            java.util.Map.of("mekData", disassemblerMek), "mekanism:atomic_disassembler").stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(), disassemblerLines);

        java.util.Map<String, Object> mekaSuitMek = new java.util.LinkedHashMap<>();
        mekaSuitMek.put("EnergyContainers", List.of(java.util.Map.of("stored", 4000000.0)));
        mekaSuitMek.put("modules", java.util.Map.of("mekanism:energy_unit", java.util.Map.of("amount", 4)));
        List<String> mekaSuitLines = DeepItemData.lines(
            java.util.Map.of("mekData", mekaSuitMek), "mekanism:mekasuit_bodyarmor").stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(
            "Stored energy: 1.60 MFE",
            "Modules: Energy Unit x4"
        ), mekaSuitLines);

        java.util.Map<String, Object> legacyBackpack = new java.util.LinkedHashMap<>();
        legacyBackpack.put("inventorySlots", 54);
        legacyBackpack.put("upgradeSlots", 3);
        legacyBackpack.put("clothColor", 13394234);
        legacyBackpack.put("borderColor", 6434330);
        legacyBackpack.put("openTabId", 1);
        legacyBackpack.put("sortBy", "name");
        legacyBackpack.put("contentsUuid", "12345678-1234-5678-9abc-def012345678");
        legacyBackpack.put("columnsTaken", 9);
        List<String> legacyBackpackLines = DeepItemData.lines(legacyBackpack, "sophisticatedbackpacks:diamond_backpack")
            .stream().map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(
            "Inventory Slots: 54",
            "Upgrade Slots: 3"
        ), legacyBackpackLines);

        java.util.Map<String, Object> routerModule = new java.util.LinkedHashMap<>();
        routerModule.put("Direction", "NORTH");
        routerModule.put("RedstoneMode", "HIGH");
        routerModule.put("Termination", "RAN");
        routerModule.put("RegulatorAmount", 16);
        routerModule.put("MatchAll", true);
        routerModule.put("RoundRobinCounter", 42);
        routerModule.put("Augments", List.of(java.util.Map.of("id", "modularrouters:speed_augment")));
        routerModule.put("ModuleFilter", java.util.Map.of("Items", List.of(java.util.Map.of("id", "minecraft:diamond"))));
        List<String> routerLines = DeepItemData.lines(
            java.util.Map.of("modularrouters", routerModule), "modularrouters:sender_module_1").stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(
            "Module Settings:",
            "  Direction: NORTH",
            "  Redstone: HIGH",
            "  Termination: RAN",
            "  Regulator: 16",
            "  Match All: Yes",
            "  Augments: 1",
            "  Filter Items: 1"
        ), routerLines);

        List<String> rsLines = DeepItemData.lines(java.util.Map.of("Energy", 50000), "refinedstorage:wireless_grid")
            .stream().map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of(), rsLines);
    }

    @Test
    void deepItemDataFormatsPowahEnergyAndMaxIoWithExactColors() {
        var batterySegments = DeepItemData.lines(
            java.util.Map.of("energy_stored_main_energy", 1234567L), "powah:battery_nitro");
        assertEquals(List.of(
            "Stored: 1,234,567/2B FE",
            "Max I/O: 2M FE/t"
        ), batterySegments.stream().map(line -> TooltipText.plain(List.of(line))).toList());
        assertEquals(0xAAAAAA, batterySegments.get(0).get(0).rgb());
        assertEquals(0x555555, batterySegments.get(0).get(1).rgb());
        assertEquals(0xAAAAAA, batterySegments.get(1).get(0).rgb());
        assertEquals(0x555555, batterySegments.get(1).get(1).rgb());

        var cellLines = DeepItemData.lines(
            java.util.Map.of("powah_tile_data", java.util.Map.of("energy_stored_main_energy", 500000L)),
            "powah:energy_cell_spirited").stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of("Stored: 500,000/400M FE", "Max I/O: 400k FE/t"), cellLines);

        var enderCellLines = DeepItemData.lines(null, "powah:ender_cell_blazing").stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of("Max I/O: 40k FE/t"), enderCellLines);

        var enderGateLines = DeepItemData.lines(null, "powah:ender_gate_niotic").stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of("Max I/O: 50k FE/t"), enderGateLines);

        var reactorLines = DeepItemData.lines(null, "powah:reactor_basic").stream()
            .map(line -> TooltipText.plain(List.of(line))).toList();
        assertEquals(List.of("Stored: 0/1M FE", "Max I/O: 4k FE/t"), reactorLines);
    }

    @Test
    void perceptualAnsiColorsCacheMatchesUncachedComputation() {
        int[] samples = {
            0x000000, 0x111111, 0x555555, 0xAAAAAA, 0xFFFFFF,
            0xFF5555, 0x55FF55, 0xFFFF55, 0x5555FF, 0xFF55FF, 0x55FFFF,
            0xE67E22, 0x2ECC71, 0xD9CF43, 0xFF123456
        };
        for (int pass = 0; pass < 2; pass++) {
            for (int sample : samples) {
                assertEquals(
                    PerceptualAnsiColors.computeNearestVisibleRgb(sample & 0xFFFFFF),
                    PerceptualAnsiColors.nearestVisibleRgb(sample));
            }
        }
    }

    @Test
    void discordTextEmojiCachingAndSegmentationRemainIdentical() {
        var emojis = List.of(
            new DiscordText.CustomEmoji("pog", "111", false),
            new DiscordText.CustomEmoji("pogchamp", "222", true)
        );
        assertEquals("<a:pogchamp:222> <:pog:111> :unknown:",
            DiscordText.replaceCustomAliases(":pogchamp: :pog: :unknown:", emojis));
        assertEquals("<:pog:111> <a:pogchamp:222>",
            DiscordText.replaceCustomAliases(":POG: :PogChamp:", emojis));

        var segments = DiscordText.fromDiscord("hi <:pog:111> \uD83D\uDE00");
        assertEquals(List.of(
            new DiscordText.Segment("hi ", null),
            new DiscordText.Segment(":pog:", "pog"),
            new DiscordText.Segment(" ", null),
            new DiscordText.Segment(":grinning:", "grinning")
        ), segments);
    }

    @Test
    void tooltipTextCoalescesSameAnsiColorSegmentsAndPreservesTransitions() {
        String coalesced = TooltipText.ansi(List.of(List.of(
            new TooltipText.Segment("Hello ", 0xFFFFFF),
            new TooltipText.Segment("World", -1),
            new TooltipText.Segment("!", 0x555555)
        )));
        assertEquals("\u001b[1;37mHello World!\u001b[0m", coalesced);

        String transitions = TooltipText.ansi(List.of(List.of(
            new TooltipText.Segment("A", 0xFFFFFF),
            new TooltipText.Segment("§cRed§r", 0xFFFFFF),
            new TooltipText.Segment("B", 0xFFFFFF),
            new TooltipText.Segment("C", 0x55FF55)
        )));
        assertEquals("\u001b[1;37mA\u001b[1;31mRed\u001b[1;37mB\u001b[0m\u001b[1;32mC\u001b[0m", transitions);
    }

    @Test
    void configStoreSerializesAndLoadsIgnoredChatPrefixesInChatSection(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.nio.file.Path configPath = tempDir.resolve("chromabridge.toml");
        BridgeConfigStore store = new BridgeConfigStore(configPath);
        BridgeConfig defaults = store.load();
        assertEquals(List.of(), defaults.ignoredChatPrefixes());

        String toml = java.nio.file.Files.readString(configPath);
        assertTrue(toml.contains("# Chat & Player Events"), toml);
        assertTrue(toml.contains("ignored_chat_prefixes = []\n\n"), toml);
        assertTrue(toml.indexOf("show_server_messages") < toml.indexOf("ignored_chat_prefixes"));
        assertTrue(toml.indexOf("ignored_chat_prefixes") < toml.indexOf("# Server & Status"));

        java.nio.file.Files.writeString(configPath, toml.replace(
            "ignored_chat_prefixes = []",
            "ignored_chat_prefixes = [\"[Squad]\", \"(VIP)\", \"  \"]"));
        BridgeConfig reloaded = new BridgeConfigStore(configPath).load();
        assertEquals(List.of("[Squad]", "(VIP)"), reloaded.ignoredChatPrefixes());
    }

    @Test
    void aetherLootRarityResolvesToAetherLootGreen() {
        ItemRarity.Result vanilla = ItemRarity.vanilla("aether.loot", null);
        assertEquals("Aether Loot", vanilla.name());
        assertEquals(0x55FF55, vanilla.rgb());

        ItemRarity.Result resolved = ItemRarity.resolve(null, null, null, "aether.loot", 0x55FF55, false);
        assertEquals("Aether Loot", resolved.name());
        assertEquals(0x55FF55, resolved.rgb());
    }

    @Test
    void multiLineWeaponTooltipMergesAttributesAndMapsPerceptualAnsi() {
        List<List<TooltipText.Segment>> lore = List.of(
            List.of(new TooltipText.Segment("The Incinerator", 0xFF55FF)),
            List.of(new TooltipText.Segment("Hold right click to charge.", 0x00AA00)),
            List.of(new TooltipText.Segment("Release to summon flame strikes.", 0x00AA00))
        );
        List<List<TooltipText.Segment>> attributes = List.of(
            List.of(new TooltipText.Segment("When in Main Hand:", 0xAAAAAA)),
            List.of(new TooltipText.Segment(" 14 Attack Damage", 0x55FF55)),
            List.of(new TooltipText.Segment(" 1.6 Attack Speed", 0x55FF55))
        );
        List<List<TooltipText.Segment>> merged = PerceptualAnsiColors.mapSegments(TooltipMerge.merge(lore, attributes));
        String plain = TooltipText.plain(merged);
        String ansi = TooltipText.ansi(merged);

        assertTrue(plain.contains("The Incinerator"));
        assertTrue(plain.contains("Hold right click to charge."));
        assertTrue(plain.contains("When in Main Hand:"));
        assertTrue(plain.contains("14 Attack Damage"));
        assertTrue(plain.contains("1.6 Attack Speed"));
        assertTrue(ansi.contains("\u001b[1;32mHold right click to charge.\u001b[0m"));
        assertTrue(ansi.contains("\u001b[1;32mRelease to summon flame strikes.\u001b[0m"));

        ItemRarity.Result artifact = ItemRarity.vanilla("artifact", null);
        assertEquals("Artifact", artifact.name());
        assertEquals(0xE8391F, artifact.rgb());

        ItemCard incineratorCard = new ItemCard(
            "The Incinerator",
            "cataclysm:the_incinerator",
            1,
            "Epic",
            0xFF55FF,
            List.of(),
            plain,
            ansi
        );
        assertTrue(incineratorCard.ansiDetails().contains("\u001b[1;35mThe Incinerator\u001b[0m"));
        assertTrue(incineratorCard.ansiDetails().contains("14 Attack Damage"));
        assertTrue(incineratorCard.ansiDetails().contains("1.6 Attack Speed"));

        List<List<TooltipText.Segment>> advNetherite = PerceptualAnsiColors.mapSegments(TooltipMerge.merge(
            List.of(
                List.of(new TooltipText.Segment("Netherite-Diamond Sword", 0xFFFFFF)),
                List.of(new TooltipText.Segment("+ Chance of dropping additional Gold Ingot on killing Piglin", 0xFFAA00)),
                List.of(new TooltipText.Segment("+ Chance of dropping additional Gold Nugget(s) on killing Zombified Piglin", 0xFFAA00)),
                List.of(new TooltipText.Segment("+ Chance of dropping additional Ender Pearl on killing Enderman", 0x00AA00))
            ),
            List.of(
                List.of(new TooltipText.Segment("When in Main Hand:", 0xAAAAAA)),
                List.of(new TooltipText.Segment(" 11 Attack Damage", 0x00AA00)),
                List.of(new TooltipText.Segment(" 1.6 Attack Speed", 0x00AA00))
            )
        ));
        ItemCard advCard = new ItemCard(
            "Netherite-Diamond Sword",
            "advancednetherite:netherite_diamond_sword",
            1,
            "Common",
            0xAAAAAA,
            List.of(),
            TooltipText.plain(advNetherite),
            TooltipText.ansi(advNetherite)
        );
        assertTrue(advCard.details().contains("+ Chance of dropping additional Gold Ingot on killing Piglin"));
        assertTrue(advCard.details().contains("+ Chance of dropping additional Gold Nugget(s) on killing Zombified Piglin"));
        assertTrue(advCard.details().contains("+ Chance of dropping additional Ender Pearl on killing Enderman"));
        assertTrue(advCard.ansiDetails().contains("\u001b[1;33m+ Chance of dropping additional Gold Ingot on killing Piglin\u001b[0m"));
        assertTrue(advCard.ansiDetails().contains("\u001b[1;32m+ Chance of dropping additional Ender Pearl on killing Enderman\u001b[0m"));
        assertTrue(advCard.ansiDetails().contains("11 Attack Damage"));
        assertTrue(advCard.ansiDetails().contains("1.6 Attack Speed"));
        assertTrue(advCard.details().indexOf("+ Chance of dropping additional Ender Pearl on killing Enderman")
            < advCard.details().indexOf("When in Main Hand:"));

        List<List<TooltipText.Segment>> chestplate = PerceptualAnsiColors.mapSegments(TooltipMerge.merge(
            List.of(
                List.of(new TooltipText.Segment("Netherite-Diamond Chestplate", 0xFFFFFF)),
                List.of(new TooltipText.Segment("+ Pacifies Piglins", 0xFFAA00)),
                List.of(new TooltipText.Segment("+ Pacifies Phantoms", 0xAAAAAA)),
                List.of(new TooltipText.Segment("+ Pacifies Endermen", 0x00AA00))
            ),
            List.of(
                List.of(new TooltipText.Segment("When on Body:", 0xAAAAAA)),
                List.of(new TooltipText.Segment("+8 Armor", 0x5555FF))
            )
        ));
        String chestPlain = TooltipText.plain(chestplate);
        String chestAnsi = TooltipText.ansi(chestplate);
        assertTrue(chestPlain.indexOf("+ Pacifies Endermen") < chestPlain.indexOf("When on Body:"));
        assertTrue(chestAnsi.contains("\u001b[1;33m+ Pacifies Piglins\u001b[0m"));
        assertTrue(chestAnsi.contains("\u001b[1;37m+ Pacifies Phantoms\u001b[0m"));
        assertTrue(chestAnsi.contains("\u001b[1;32m+ Pacifies Endermen\u001b[0m"));

        List<List<TooltipText.Segment>> toolStats = PerceptualAnsiColors.mapSegments(List.of(
            List.of(new TooltipText.Segment("When in Main Hand:", 0xAAAAAA)),
            List.of(new TooltipText.Segment(" 9 Attack Damage", 0x00AA00)),
            List.of(new TooltipText.Segment(" 1 Attack Speed", 0x00AA00)),
            List.of(new TooltipText.Segment(" 6 Mining Speed", 0x00AA00))
        ));
        assertTrue(TooltipText.ansi(toolStats).contains("\u001b[1;32m 6 Mining Speed\u001b[0m"));

        List<List<TooltipText.Segment>> shieldStats = PerceptualAnsiColors.mapSegments(TooltipMerge.merge(
            List.of(List.of(new TooltipText.Segment("Shield", 0xFFFFFF))),
            List.of(
                List.of(new TooltipText.Segment("When used as Shield:", 0xAAAAAA)),
                List.of(new TooltipText.Segment(" 1.5 Cooldown", 0x00AA00)),
                List.of(new TooltipText.Segment(" 0.25 Parry Window", 0x00AA00))
            )
        ));
        String shieldAnsi = TooltipText.ansi(shieldStats);
        assertTrue(shieldAnsi.contains("\u001b[1;37mWhen used as Shield:\u001b[0m"));
        assertTrue(shieldAnsi.contains("\u001b[1;32m 1.5 Cooldown\u001b[0m"));
        assertTrue(shieldAnsi.contains("\u001b[1;32m 0.25 Parry Window\u001b[0m"));

        ItemRarity.Result aetherColon = ItemRarity.vanilla("aether:loot", null);
        assertEquals("Aether Loot", aetherColon.name());
        assertEquals(0x55FF55, aetherColon.rgb());

        ItemRarity.Result aetherEnum = ItemRarity.vanilla("AETHER_LOOT", null);
        assertEquals("Aether Loot", aetherEnum.name());
        assertEquals(0x55FF55, aetherEnum.rgb());

        ItemRarity.Result maledictus = ItemRarity.vanilla("cataclysm:maledictus", null);
        assertEquals("Maledictus", maledictus.name());
        assertEquals(0x55FFFF, maledictus.rgb());

        ItemRarity.Result ignitium = ItemRarity.vanilla("cataclysm:ignitium", null);
        assertEquals("Ignitium", ignitium.name());
        assertEquals(0xFFAA00, ignitium.rgb());

        ItemRarity.Result malgis = ItemRarity.vanilla("cataclysm:malgis", null);
        assertEquals("Malgis", malgis.name());
        assertEquals(0x55FFFF, malgis.rgb());

        ItemRarity.Result vanillaUncommon = ItemRarity.vanilla("UNCOMMON", null);
        assertEquals("Uncommon", vanillaUncommon.name());
        assertEquals(0xFFFF55, vanillaUncommon.rgb());

        ItemRarity.Result zenithAncient = ItemRarity.apotheosis("zenith:ancient");
        assertEquals(new ItemRarity.Result("Ancient", 0xFF55FF), zenithAncient);

        List<List<TooltipText.Segment>> spellEngineLines = DeepItemData.lines(java.util.Map.of(
            "spell_container", java.util.Map.of(
                "pool", "wizards:arcane",
                "max_spell_count", 3,
                "spell_ids", List.of("wizards:fireball", "wizards:arcane_bolt")
            )
        ));
        String spellPlain = TooltipText.plain(spellEngineLines);
        assertTrue(spellPlain.contains("Spell Pool: Arcane"), spellPlain);
        assertTrue(spellPlain.contains("Spell Slots: 3"), spellPlain);
        assertTrue(spellPlain.contains("Spells: Fireball, Arcane Bolt"), spellPlain);

        List<List<TooltipText.Segment>> zenithTieredLines = DeepItemData.lines(java.util.Map.of(
            "affix_data", java.util.Map.of(
                "rarity", "zenith:mythic",
                "sockets", 2,
                "gems", List.of(java.util.Map.of("gem", "zenith:core/brawlers")),
                "affixes", java.util.Map.of("zenith:heavy_weapon/attribute/violent", 0.85)
            ),
            "Tiered", java.util.Map.of("Tier", "tiered:legendary")
        ));
        String zenithPlain = TooltipText.plain(zenithTieredLines);
        assertFalse(zenithPlain.contains("zenith:mythic"), zenithPlain);
        assertTrue(zenithPlain.contains("Gems: Brawlers"), zenithPlain);
        assertTrue(zenithPlain.contains("\u25CB Empty Socket"), zenithPlain);
        assertTrue(zenithPlain.contains("Affixes: Violent"), zenithPlain);
        assertTrue(zenithPlain.contains("Tier: Legendary"), zenithPlain);
    }

    @Test
    void tooltipMergePreservesSharedModifiersAcrossMainHandAndOffHand() {
        List<List<TooltipText.Segment>> attrs = List.of(
            List.of(new TooltipText.Segment("When in Main Hand:", 0xAAAAAA)),
            List.of(new TooltipText.Segment("+2 Fire Power", 0x5555FF)),
            List.of(new TooltipText.Segment("When in Off Hand:", 0xAAAAAA)),
            List.of(new TooltipText.Segment("+2 Fire Power", 0x5555FF))
        );
        List<List<TooltipText.Segment>> merged = TooltipMerge.merge(List.of(), attrs);
        String plain = TooltipText.plain(merged);
        assertTrue(plain.contains("When in Main Hand:\n+2 Fire Power\nWhen in Off Hand:\n+2 Fire Power"), plain);
    }
}
