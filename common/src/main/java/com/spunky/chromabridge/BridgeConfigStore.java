package com.spunky.chromabridge;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;

public final class BridgeConfigStore {
    private static final List<String> SETTING_ORDER = List.of(
        "bot_token", "channel_id", "webhook_url",
        "invite_url", "enable_discord_command", "enable_showitem_command", "debug_item_cards", "enable_item_sharing",
        "use_angle_bracket_chat_names", "message_group_window_seconds", "allow_user_mentions",
        "show_join_leave_messages", "show_death_messages", "show_advancements", "show_server_messages",
        "ignored_chat_prefixes",
        "default_language", "enabled", "announce_connection_status", "enable_pinned_status", "footer_note"
    );
    private static final Map<String, String> SECTIONS = Map.ofEntries(
        Map.entry("bot_token", "Discord Connection"),
        Map.entry("channel_id", "Discord Connection"),
        Map.entry("webhook_url", "Discord Connection"),
        Map.entry("invite_url", "Commands & Item Cards"),
        Map.entry("enable_discord_command", "Commands & Item Cards"),
        Map.entry("enable_showitem_command", "Commands & Item Cards"),
        Map.entry("debug_item_cards", "Commands & Item Cards"),
        Map.entry("enable_item_sharing", "Commands & Item Cards"),
        Map.entry("use_angle_bracket_chat_names", "Chat & Player Events"),
        Map.entry("message_group_window_seconds", "Chat & Player Events"),
        Map.entry("allow_user_mentions", "Chat & Player Events"),
        Map.entry("show_join_leave_messages", "Chat & Player Events"),
        Map.entry("show_death_messages", "Chat & Player Events"),
        Map.entry("show_advancements", "Chat & Player Events"),
        Map.entry("show_server_messages", "Chat & Player Events"),
        Map.entry("ignored_chat_prefixes", "Chat & Player Events"),
        Map.entry("default_language", "Server & Status"),
        Map.entry("enabled", "Server & Status"),
        Map.entry("announce_connection_status", "Server & Status"),
        Map.entry("enable_pinned_status", "Server & Status"),
        Map.entry("footer_note", "Server & Status")
    );
    private static final Pattern SETTING_LINE = Pattern.compile("^\\s*([A-Za-z0-9_.-]+)\\s*=.*$");
    private static final String SECTION_RULE = "# ========================";

    private final Path path;
    private volatile BridgeConfig current;

    public BridgeConfigStore(Path path) {
        this.path = Objects.requireNonNull(path, "path");
        this.current = BridgeConfig.defaults();
    }

    public synchronized BridgeConfig load() throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try {
            CommentedConfig document = loadDocument();
            BridgeConfig loaded = read(document);
            writeDefaultsAndComments(document, loaded);
            saveDocument(document);
            current = loaded;
            return loaded;
        } catch (RuntimeException exception) {
            throw new IOException("Invalid ChromaBridge TOML configuration", exception);
        }
    }

    public BridgeConfig current() {
        return current;
    }

    public synchronized BridgeConfig setEnabled(boolean enabled) throws IOException {
        BridgeConfig updated = current.withEnabled(enabled);
        try {
            CommentedConfig document = loadDocument();
            document.set("enabled", enabled);
            writeDefaultsAndComments(document, updated);
            saveDocument(document);
            current = updated;
            return updated;
        } catch (RuntimeException exception) {
            throw new IOException("Could not persist ChromaBridge enabled state", exception);
        }
    }

    public synchronized BridgeConfig setItemSharing(boolean enabled) throws IOException {
        BridgeConfig updated = current.withItemSharing(enabled);
        return persistSetting("enable_item_sharing", enabled, updated);
    }

    public synchronized BridgeConfig setAngleBracketChatNames(boolean enabled) throws IOException {
        BridgeConfig updated = current.withAngleBracketChatNames(enabled);
        return persistSetting("use_angle_bracket_chat_names", enabled, updated);
    }

    public synchronized BridgeConfig setShowServerMessages(boolean enabled) throws IOException {
        BridgeConfig updated = current.withShowServerMessages(enabled);
        return persistSetting("show_server_messages", enabled, updated);
    }

    public synchronized BridgeConfig setDiscordCommandEnabled(boolean enabled) throws IOException {
        BridgeConfig updated = current.withDiscordCommandEnabled(enabled);
        return persistSetting("enable_discord_command", enabled, updated);
    }

    private BridgeConfig persistSetting(String key, boolean value, BridgeConfig updated) throws IOException {
        try {
            CommentedConfig document = loadDocument();
            document.set(key, value);
            writeDefaultsAndComments(document, updated);
            saveDocument(document);
            current = updated;
            return updated;
        } catch (RuntimeException exception) {
            throw new IOException("Could not persist ChromaBridge setting " + key, exception);
        }
    }

    private CommentedConfig loadDocument() throws IOException {
        if (!Files.exists(path) || Files.size(path) == 0) {
            return TomlFormat.newConfig();
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return new TomlParser().parse(reader);
        }
    }

    private void saveDocument(CommentedConfig document) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        StringWriter serialized = new StringWriter();
        new TomlWriter().write(document, serialized);
        Files.writeString(path, canonicalSectionBody(serialized.toString()), StandardCharsets.UTF_8);
    }

    private static String canonicalSectionBody(String serialized) {
        List<SettingBlock> settings = new ArrayList<>();
        List<String> pendingComments = new ArrayList<>();
        List<String> passthrough = new ArrayList<>();
        int sourceOrder = 0;
        for (String line : serialized.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String trimmed = line.stripLeading();
            if (trimmed.startsWith("#")) {
                if (!isGeneratedSectionLine(trimmed)) {
                    pendingComments.add(trimmed.replaceFirst("^#\\s*", "# "));
                }
                continue;
            }
            Matcher setting = SETTING_LINE.matcher(line);
            if (setting.matches()) {
                settings.add(new SettingBlock(setting.group(1), List.copyOf(pendingComments), line, sourceOrder++));
                pendingComments.clear();
            } else {
                passthrough.addAll(pendingComments);
                pendingComments.clear();
                passthrough.add(line);
            }
        }
        passthrough.addAll(pendingComments);
        settings.sort(Comparator.comparingInt((SettingBlock setting) -> settingRank(setting.key()))
            .thenComparingInt(SettingBlock::sourceOrder));

        StringBuilder output = new StringBuilder();
        String currentSection = null;
        for (SettingBlock setting : settings) {
            String section = SECTIONS.getOrDefault(setting.key(), "Additional Settings");
            if (!section.equals(currentSection)) {
                appendBlankLine(output);
                output.append(SECTION_RULE).append('\n')
                    .append("# ").append(section).append('\n')
                    .append(SECTION_RULE).append("\n\n");
                currentSection = section;
            }
            if (setting.comments().isEmpty()) {
                output.append("# Custom setting retained from the existing configuration.\n");
            } else {
                for (String comment : setting.comments()) {
                    output.append(comment).append('\n');
                }
            }
            output.append(setting.assignment()).append("\n\n");
        }
        if (!passthrough.isEmpty()) {
            appendBlankLine(output);
            passthrough.forEach(line -> output.append(line).append('\n'));
        }
        return output.toString();
    }

    private static boolean isGeneratedSectionLine(String line) {
        return line.equals(SECTION_RULE) || line.equals("# Discord Connection")
            || line.equals("# Commands & Item Cards") || line.equals("# Chat & Player Events")
            || line.equals("# Server & Status") || line.equals("# Additional Settings");
    }

    private static int settingRank(String key) {
        int rank = SETTING_ORDER.indexOf(key);
        return rank < 0 ? Integer.MAX_VALUE : rank;
    }

    private static void appendBlankLine(StringBuilder output) {
        if (output.length() > 0 && output.charAt(output.length() - 1) != '\n') {
            output.append('\n');
        }
        if (output.length() > 1 && output.charAt(output.length() - 2) != '\n') {
            output.append('\n');
        }
    }

    private record SettingBlock(String key, List<String> comments, String assignment, int sourceOrder) { }

    private static BridgeConfig read(CommentedConfig document) {
        BridgeConfig defaults = BridgeConfig.defaults();
        return new BridgeConfig(
            document.getOrElse("bot_token", defaults.botToken()),
            document.getOrElse("channel_id", defaults.channelId()),
            document.getOrElse("webhook_url", defaults.webhookUrl()),
            document.getOrElse("invite_url", defaults.inviteUrl()),
            document.getOrElse("enable_discord_command", defaults.enableDiscordCommand()),
            document.getOrElse("enable_showitem_command",
                document.getOrElse("enable_item_command", defaults.enableShowItemCommand())),
            document.getOrElse("default_language", defaults.defaultLanguage()),
            clamp(document.getIntOrElse("message_group_window_seconds", defaults.messageGroupWindowSeconds()), 0, 30),
            document.getOrElse("enabled", defaults.enabled()),
            document.getOrElse("allow_user_mentions", defaults.allowUserMentions()),
            document.getOrElse("announce_connection_status", defaults.announceConnectionStatus()),
            document.getOrElse("enable_pinned_status", defaults.enablePinnedStatus()),
            document.getOrElse("show_join_leave_messages", defaults.showJoinLeaveMessages()),
            document.getOrElse("show_death_messages", defaults.showDeathMessages()),
            document.getOrElse("show_advancements", defaults.showAdvancements()),
            document.getOrElse("debug_item_cards", defaults.debugItemCards()),
            document.getOrElse("enable_item_sharing", defaults.enableItemSharing()),
            document.getOrElse("footer_note", defaults.footerNote()),
            document.getOrElse("use_angle_bracket_chat_names", defaults.useAngleBracketChatNames()),
            document.getOrElse("show_server_messages", defaults.showServerMessages()),
            readStringList(document, "ignored_chat_prefixes")
        );
    }

    private static List<String> readStringList(CommentedConfig document, String key) {
        Object raw = document.get(key);
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<String> values = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof String text) {
                String trimmed = text.strip();
                if (!trimmed.isEmpty()) {
                    values.add(trimmed);
                }
            }
        }
        return List.copyOf(values);
    }

    private static void writeDefaultsAndComments(CommentedConfig document, BridgeConfig config) {
        document.remove("enable_item_cards");
        document.remove("enable_item_command");
        set(document, "bot_token", config.botToken(),
            "Paste the bot token from the Discord Developer Portal so Minecraft can connect to Discord. Keep it private.");
        set(document, "channel_id", config.channelId(),
            "Paste the numeric Discord channel ID copied with Developer Mode. Minecraft chat and item cards go there, and messages from that channel appear in Minecraft.");
        set(document, "webhook_url", config.webhookUrl(),
            "Optional: lets Discord chat show each player's Minecraft name and avatar. It does not change Minecraft chat.");
        set(document, "invite_url", config.inviteUrl(),
            "Optional Discord invite link shown in Minecraft to players who run /discord when enable_discord_command is true.");
        set(document, "enable_discord_command", config.enableDiscordCommand(),
            "When true, players can run /discord in Minecraft to see invite_url. This command does not post to Discord.");
        set(document, "enable_showitem_command", config.enableShowItemCommand(),
            "When true, /showitem shares the item in your main hand as a hoverable Minecraft chat link and matching Discord item card.");
        set(document, "default_language", config.defaultLanguage(),
            "Fallback language for ChromaBridge messages shown in Minecraft and sent to Discord when a player's language is unavailable.");
        set(document, "message_group_window_seconds", config.messageGroupWindowSeconds(),
            "Choose 0 to 30 seconds for combining a player's lines in Discord; 0 sends every line right away. Minecraft chat is unchanged.");
        set(document, "enabled", config.enabled(),
            "Turn messages between Minecraft and Discord on or off. Minecraft chat itself keeps working either way.");
        document.remove("use_view_details_button");
        set(document, "allow_user_mentions", config.allowUserMentions(),
            "Allow relayed Minecraft chat to mention individual users in Discord. Everyone and role mentions stay blocked; Minecraft chat is unchanged.");
        set(document, "announce_connection_status", config.announceConnectionStatus(),
            "Show Discord connection lost or restored notices in the server console and to online operators in Minecraft; no notice is posted to Discord.");
        set(document, "enable_pinned_status", config.enablePinnedStatus(),
            "Keep a pinned Discord list of online Minecraft players up to date. This does not add a message to Minecraft chat.");
        set(document, "show_join_leave_messages", config.showJoinLeaveMessages(),
            "Send Minecraft player join and leave notices to Discord; Minecraft's own join and leave messages are unchanged.");
        set(document, "show_death_messages", config.showDeathMessages(),
            "Send Minecraft player death notices to Discord; Minecraft's own death messages are unchanged.");
        set(document, "show_advancements", config.showAdvancements(),
            "Send Minecraft player advancement notices to Discord; Minecraft's own advancement messages are unchanged.");
        set(document, "show_server_messages", config.showServerMessages(),
            "When true, forwards /say ([Server]) announcements to Discord without changing Minecraft chat.");
        set(document, "ignored_chat_prefixes", config.ignoredChatPrefixes(),
            "Optional list of chat header prefixes or tags (such as \"[Admin]\" or \"[Squad]\") that will never be forwarded to Discord; Minecraft chat is unchanged.");
        set(document, "debug_item_cards", config.debugItemCards(),
            "Log extra item-sharing details to the server console/log for troubleshooting. Leave false for normal play; Minecraft and Discord messages are unchanged.");
        set(document, "enable_item_sharing", config.enableItemSharing(),
            "Allow item sharing to Discord through /showitem and inventory chat-link hotkeys, including Quark or Apotheosis hotkeys; players see a hoverable link in Minecraft chat and a matching card in Discord.");
        set(document, "footer_note", config.footerNote(),
            "Optional note shown at the bottom of ChromaBridge messages in Discord. It does not appear in Minecraft chat.");
        set(document, "use_angle_bracket_chat_names", config.useAngleBracketChatNames(),
            "Format relayed Minecraft player names in Discord as <Player Name> message instead of Player: message; Minecraft chat is unchanged.");
    }

    private static void set(CommentedConfig document, String key, Object value, String comment) {
        if (!document.contains(key)) {
            document.set(key, value);
        }
        document.setComment(key, comment);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
