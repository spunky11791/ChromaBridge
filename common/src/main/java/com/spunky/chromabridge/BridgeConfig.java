package com.spunky.chromabridge;

public record BridgeConfig(
    String botToken,
    String channelId,
    String webhookUrl,
    String inviteUrl,
    boolean enableDiscordCommand,
    String defaultLanguage,
    int messageGroupWindowSeconds,
    boolean enabled,
    boolean useViewDetailsButton,
    boolean allowUserMentions,
    boolean announceConnectionStatus,
    boolean enablePinnedStatus,
    boolean showJoinLeaveMessages,
    boolean showDeathMessages,
    boolean showAdvancements,
    boolean debugItemCards,
    String footerNote,
    boolean useAngleBracketChatNames
) {
    public static BridgeConfig defaults() {
        return new BridgeConfig(
            "", "", "", "", true, "en_us", 3, true, false,
            true, false, false, false, false, false, false, "", true
        );
    }

    public boolean hasDiscordCredentials() {
        return isConfigured(botToken) && isConfigured(channelId);
    }

    public BridgeConfig withEnabled(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, defaultLanguage,
            messageGroupWindowSeconds, value, useViewDetailsButton, allowUserMentions, announceConnectionStatus,
            enablePinnedStatus, showJoinLeaveMessages, showDeathMessages,
            showAdvancements, debugItemCards, footerNote, useAngleBracketChatNames
        );
    }

    public BridgeConfig withViewDetailsButton(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, value,
            allowUserMentions, announceConnectionStatus, enablePinnedStatus,
            showJoinLeaveMessages, showDeathMessages, showAdvancements, debugItemCards, footerNote,
            useAngleBracketChatNames
        );
    }

    public BridgeConfig withAngleBracketChatNames(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, useViewDetailsButton,
            allowUserMentions, announceConnectionStatus, enablePinnedStatus,
            showJoinLeaveMessages, showDeathMessages, showAdvancements, debugItemCards,
            footerNote, value
        );
    }

    public BridgeConfig withDiscordCommandEnabled(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, value, defaultLanguage,
            messageGroupWindowSeconds, enabled, useViewDetailsButton, allowUserMentions,
            announceConnectionStatus, enablePinnedStatus, showJoinLeaveMessages,
            showDeathMessages, showAdvancements, debugItemCards, footerNote, useAngleBracketChatNames
        );
    }

    @Override
    public String toString() {
        return "BridgeConfig[botToken=<redacted>, channelId=<redacted>, enabled="
            + enabled + ", useViewDetailsButton=" + useViewDetailsButton + "]";
    }

    private static boolean isConfigured(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        return !normalized.startsWith("your_")
            && !normalized.contains("change_me")
            && !normalized.contains("placeholder");
    }
}