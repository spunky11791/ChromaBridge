package com.spunky.chromabridge;

public record BridgeConfig(
    String botToken,
    String channelId,
    String webhookUrl,
    String inviteUrl,
    boolean enableDiscordCommand,
    boolean enableShowItemCommand,
    String defaultLanguage,
    int messageGroupWindowSeconds,
    boolean enabled,
    boolean allowUserMentions,
    boolean announceConnectionStatus,
    boolean enablePinnedStatus,
    boolean showJoinLeaveMessages,
    boolean showDeathMessages,
    boolean showAdvancements,
    boolean debugItemCards,
    boolean enableItemSharing,
    String footerNote,
    boolean useAngleBracketChatNames,
    boolean showServerMessages
) {
    public static BridgeConfig defaults() {
        return new BridgeConfig(
            "", "", "", "", true, true, "en_us", 0, true,
            true, true, true, true, false, false, false, true, "", true, false
        );
    }

    public boolean hasDiscordCredentials() {
        return isConfigured(botToken) && isConfigured(channelId);
    }

    public BridgeConfig withEnabled(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, value, allowUserMentions, announceConnectionStatus,
            enablePinnedStatus, showJoinLeaveMessages, showDeathMessages,
            showAdvancements, debugItemCards, enableItemSharing, footerNote, useAngleBracketChatNames,
            showServerMessages
        );
    }

    public BridgeConfig withAngleBracketChatNames(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled,
            allowUserMentions, announceConnectionStatus, enablePinnedStatus,
            showJoinLeaveMessages, showDeathMessages, showAdvancements, debugItemCards, enableItemSharing,
            footerNote, value, showServerMessages
        );
    }

    public BridgeConfig withDiscordCommandEnabled(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, value, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions,
            announceConnectionStatus, enablePinnedStatus, showJoinLeaveMessages,
            showDeathMessages, showAdvancements, debugItemCards, enableItemSharing, footerNote, useAngleBracketChatNames,
            showServerMessages
        );
    }

    public BridgeConfig withShowItemCommandEnabled(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, value, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions,
            announceConnectionStatus, enablePinnedStatus, showJoinLeaveMessages,
            showDeathMessages, showAdvancements, debugItemCards, enableItemSharing, footerNote, useAngleBracketChatNames,
            showServerMessages
        );
    }

    public BridgeConfig withItemSharing(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions,
            announceConnectionStatus, enablePinnedStatus, showJoinLeaveMessages, showDeathMessages,
            showAdvancements, debugItemCards, value, footerNote, useAngleBracketChatNames, showServerMessages
        );
    }

    public BridgeConfig withShowServerMessages(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions, announceConnectionStatus,
            enablePinnedStatus, showJoinLeaveMessages, showDeathMessages, showAdvancements, debugItemCards,
            enableItemSharing, footerNote, useAngleBracketChatNames, value
        );
    }

    @Override
    public String toString() {
        return "BridgeConfig[botToken=<redacted>, channelId=<redacted>, enabled="
            + enabled + "]";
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
