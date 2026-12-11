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
        "invite_url", "enable_discord_command", "use_view_details_button", "debug_item_cards",
        "use_angle_bracket_chat_names", "message_group_window_seconds", "allow_user_mentions",
        "show_join_leave_messages", "show_death_messages", "show_advancements",
        "default_language", "enabled", "announce_connection_status", "enable_pinned_status", "footer_note"
    );
    private static final Map<String, String> SECTIONS = Map.ofEntries(
        Map.entry("bot_token", "Discord Connection"),
        Map.entry("channel_id", "Discord Connection"),
        Map.entry("webhook_url", "Discord Connection"),
        Map.entry("invite_url", "Commands & Item Cards"),
        Map.entry("enable_discord_command", "Commands & Item Cards"),
        Map.entry("use_view_details_button", "Commands & Item Cards"),
        Map.entry("debug_item_cards", "Commands & Item Cards"),
        Map.entry("use_angle_bracket_chat_names", "Chat & Player Events"),
        Map.entry("message_group_window_seconds", "Chat & Player Events"),
        Map.entry("allow_user_mentions", "Chat & Player Events"),
        Map.entry("show_join_leave_messages", "Chat & Player Events"),
        Map.entry("show_death_messages", "Chat & Player Events"),
        Map.entry("show_advancements", "Chat & Player Events"),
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

    public synchronized BridgeConfig setViewDetailsButton(boolean enabled) throws IOException {
        BridgeConfig updated = current.withViewDetailsButton(enabled);
        return persistSetting("use_view_details_button", enabled, updated);
    }

    public synchronized BridgeConfig setAngleBracketChatNames(boolean enabled) throws IOException {
        BridgeConfig updated = current.withAngleBracketChatNames(enabled);
        return persistSetting("use_angle_bracket_chat_names", enabled, updated);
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
            document.getOrElse("default_language", defaults.defaultLanguage()),
            clamp(document.getIntOrElse("message_group_window_seconds", defaults.messageGroupWindowSeconds()), 0, 30),
            document.getOrElse("enabled", defaults.enabled()),
            document.getOrElse("use_view_details_button", defaults.useViewDetailsButton()),
            document.getOrElse("allow_user_mentions", defaults.allowUserMentions()),
            document.getOrElse("announce_connection_status", defaults.announceConnectionStatus()),
            document.getOrElse("enable_pinned_status", defaults.enablePinnedStatus()),
            document.getOrElse("show_join_leave_messages", defaults.showJoinLeaveMessages()),
            document.getOrElse("show_death_messages", defaults.showDeathMessages()),
            document.getOrElse("show_advancements", defaults.showAdvancements()),
            document.getOrElse("debug_item_cards", defaults.debugItemCards()),
            document.getOrElse("footer_note", defaults.footerNote()),
            document.getOrElse("use_angle_bracket_chat_names", defaults.useAngleBracketChatNames())
        );
    }

    private static void writeDefaultsAndComments(CommentedConfig document, BridgeConfig config) {
        document.remove("enable_item_cards");
        set(document, "bot_token", config.botToken(), "Discord bot token. Keep this secret; do not share the config file.");
        set(document, "channel_id", config.channelId(), "Discord text channel ID for the relay. Enable Message Content and Server Members intents in the Developer Portal.");
        set(document, "webhook_url", config.webhookUrl(), "Optional webhook URL used to preserve Minecraft player names and avatars.");
        set(document, "invite_url", config.inviteUrl(), "Optional Discord invite URL. Create a non-expiring invite in Discord.");
        set(document, "enable_discord_command", config.enableDiscordCommand(),
            "Expose the standalone /discord invite command.");
        set(document, "default_language", config.defaultLanguage(), "Fallback locale for console messages and unsupported client locales.");
        set(document, "message_group_window_seconds", config.messageGroupWindowSeconds(), "Group consecutive messages from one player within this many seconds (0-30).");
        set(document, "enabled", config.enabled(), "Enable or pause all ChromaBridge relay traffic.");
        set(document, "use_view_details_button", config.useViewDetailsButton(), "Use compact embeds with an ephemeral details button instead of full inline cards.");
        set(document, "allow_user_mentions", config.allowUserMentions(), "Resolve individual Discord user mentions; mass mentions remain disabled.");
        set(document, "announce_connection_status", config.announceConnectionStatus(), "Notify online operators and console about Discord relay disconnect and recovery transitions.");
        set(document, "enable_pinned_status", config.enablePinnedStatus(), "Maintain a rate-limited pinned online-player status message.");
        set(document, "show_join_leave_messages", config.showJoinLeaveMessages(), "Relay player join and leave messages.");
        set(document, "show_death_messages", config.showDeathMessages(), "Relay player death messages.");
        set(document, "show_advancements", config.showAdvancements(), "Relay player advancement messages.");
        set(document, "debug_item_cards", config.debugItemCards(), "Log concise item-card extraction diagnostics to the server log.");
        set(document, "footer_note", config.footerNote(), "Optional footer text appended to Discord messages.");
        set(document, "use_angle_bracket_chat_names", config.useAngleBracketChatNames(),
            "Wrap relayed Minecraft player display names in <...> in Discord chat (e.g. <★ Omega Player of Doom> msg) instead of Player:");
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