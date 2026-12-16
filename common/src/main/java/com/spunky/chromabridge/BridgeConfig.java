package com.spunky.chromabridge;

import java.util.List;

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
    boolean showServerMessages,
    List<String> ignoredChatPrefixes
) {
    public BridgeConfig {
        ignoredChatPrefixes = List.copyOf(ignoredChatPrefixes == null ? List.of() : ignoredChatPrefixes);
    }

    public static BridgeConfig defaults() {
        return new BridgeConfig(
            "", "", "", "", true, true, "en_us", 0, true,
            true, true, true, true, false, false, false, true, "", true, false, List.of()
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
            showServerMessages, ignoredChatPrefixes
        );
    }

    public BridgeConfig withAngleBracketChatNames(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled,
            allowUserMentions, announceConnectionStatus, enablePinnedStatus,
            showJoinLeaveMessages, showDeathMessages, showAdvancements, debugItemCards, enableItemSharing,
            footerNote, value, showServerMessages, ignoredChatPrefixes
        );
    }

    public BridgeConfig withDiscordCommandEnabled(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, value, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions,
            announceConnectionStatus, enablePinnedStatus, showJoinLeaveMessages,
            showDeathMessages, showAdvancements, debugItemCards, enableItemSharing, footerNote, useAngleBracketChatNames,
            showServerMessages, ignoredChatPrefixes
        );
    }

    public BridgeConfig withShowItemCommandEnabled(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, value, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions,
            announceConnectionStatus, enablePinnedStatus, showJoinLeaveMessages,
            showDeathMessages, showAdvancements, debugItemCards, enableItemSharing, footerNote, useAngleBracketChatNames,
            showServerMessages, ignoredChatPrefixes
        );
    }

    public BridgeConfig withItemSharing(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions,
            announceConnectionStatus, enablePinnedStatus, showJoinLeaveMessages, showDeathMessages,
            showAdvancements, debugItemCards, value, footerNote, useAngleBracketChatNames, showServerMessages,
            ignoredChatPrefixes
        );
    }

    public BridgeConfig withShowServerMessages(boolean value) {
        return new BridgeConfig(
            botToken, channelId, webhookUrl, inviteUrl, enableDiscordCommand, enableShowItemCommand, defaultLanguage,
            messageGroupWindowSeconds, enabled, allowUserMentions, announceConnectionStatus,
            enablePinnedStatus, showJoinLeaveMessages, showDeathMessages, showAdvancements, debugItemCards,
            enableItemSharing, footerNote, useAngleBracketChatNames, value, ignoredChatPrefixes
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
