package com.spunky.chromabridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class PublicChatFilterTest {
    @Test
    void allowsStandardPublicChatAndBracketsInBody() {
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Spunky117> hello everyone", "hello everyone"));
        assertTrue(PublicChatFilter.isPublicChat(null, "[Player] hey guys", "hey guys"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Spunky117> wanna join my [Party]?", "wanna join my [Party]?"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Spunky117> [WTS] diamond pick", "[WTS] diamond pick"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Spunky117> [Colony] recruiting builders!", "[Colony] recruiting builders!"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<RomikMEGA> [Soulrender]", "[Soulrender]"));
    }

    @Test
    void blocksTeamAndWhisperTranslationKeys() {
        assertFalse(PublicChatFilter.isPublicChat("chat.type.team.text", "-> [Team] <RomikMEGA> privet", "privet"));
        assertFalse(PublicChatFilter.isPublicChat("chat.type.team.sent", "-> [Team] <RomikMEGA> privet", "privet"));
        assertFalse(PublicChatFilter.isPublicChat("commands.message.display.incoming", "RomikMEGA whispers to you: hi", "hi"));
        assertFalse(PublicChatFilter.isPublicChat("commands.message.display.outgoing", "You whisper to toner250z27: hi", "hi"));
        assertFalse(PublicChatFilter.isPublicChat("ftbteams.message.party", "[Party] RomikMEGA: hi", "hi"));
        assertFalse(PublicChatFilter.isPublicChat("com.minecolonies.coremod.chat.colony", "[Colony] Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat("minecolonies.chat.colony", "[Colony] Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat("towntalk.chat.local", "(Local) <Spunky117> hey", "hey"));
    }

    @Test
    void blocksModdedPartyTeamColonyAndWhisperHeaders() {
        assertFalse(PublicChatFilter.isPublicChat(null, "[Party] <RomikMEGA> секрет", "секрет"));
        assertFalse(PublicChatFilter.isPublicChat("chat.type.text", "[Team] <toner250z27> secret", "secret"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Colony] Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat(null, "(Colony) Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Town] Mayor: [WTS] stone", "[WTS] stone"));
        assertFalse(PublicChatFilter.isPublicChat(null, "(Local) <Spunky117> nearby?", "nearby?"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Proximity] <Spunky117> nearby?", "nearby?"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Guild] Officer: raid at 8", "raid at 8"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Staff] Admin: check player", "check player"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Whisper] RomikMEGA -> toner250z27: yo", "yo"));
        assertFalse(PublicChatFilter.isPublicChat("chat.type.text", "<Spunky11791 @test> oh man it really still sends to discord?", "oh man it really still sends to discord?"));
    }

    @Test
    void customIgnoredPrefixesBlockMatchingHeadersWithoutBlockingPublicBodies() {
        var custom = java.util.List.of("[Squad]", "(VIP)", "  ");
        assertFalse(PublicChatFilter.isPublicChat("chat.type.text", "[squad] <Spunky117> flank left", "flank left", custom));
        assertFalse(PublicChatFilter.isPublicChat(null, "(VIP) Spunky117: lounge", "lounge", custom));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Spunky117> join my [Squad]?", "join my [Squad]?", custom));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Spunky117> (VIP) pass", "(VIP) pass", custom));
    }
}
