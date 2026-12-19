package com.spunky.chromabridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class PublicChatFilterTest {
    @Test
    void allowsStandardPublicChatAndBracketsInBody() {
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Alex> hello everyone", "hello everyone"));
        assertTrue(PublicChatFilter.isPublicChat(null, "[Player] hey guys", "hey guys"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Alex> wanna join my [Party]?", "wanna join my [Party]?"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Alex> [WTS] diamond pick", "[WTS] diamond pick"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Alex> [Colony] recruiting builders!", "[Colony] recruiting builders!"));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Sam> [Soulrender]", "[Soulrender]"));
    }

    @Test
    void blocksTeamAndWhisperTranslationKeys() {
        assertFalse(PublicChatFilter.isPublicChat("chat.type.team.text", "-> [Team] <Sam> privet", "privet"));
        assertFalse(PublicChatFilter.isPublicChat("chat.type.team.sent", "-> [Team] <Sam> privet", "privet"));
        assertFalse(PublicChatFilter.isPublicChat("commands.message.display.incoming", "Sam whispers to you: hi", "hi"));
        assertFalse(PublicChatFilter.isPublicChat("commands.message.display.outgoing", "You whisper to Taylor: hi", "hi"));
        assertFalse(PublicChatFilter.isPublicChat("ftbteams.message.party", "[Party] Sam: hi", "hi"));
        assertFalse(PublicChatFilter.isPublicChat("com.minecolonies.coremod.chat.colony", "[Colony] Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat("minecolonies.chat.colony", "[Colony] Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat("towntalk.chat.local", "(Local) <Alex> hey", "hey"));
    }

    @Test
    void blocksModdedPartyTeamColonyAndWhisperHeaders() {
        assertFalse(PublicChatFilter.isPublicChat(null, "[Party] <Sam> секрет", "секрет"));
        assertFalse(PublicChatFilter.isPublicChat("chat.type.text", "[Team] <Taylor> secret", "secret"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Colony] Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat(null, "(Colony) Mayor: build wall", "build wall"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Town] Mayor: [WTS] stone", "[WTS] stone"));
        assertFalse(PublicChatFilter.isPublicChat(null, "(Local) <Alex> nearby?", "nearby?"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Proximity] <Alex> nearby?", "nearby?"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Guild] Officer: raid at 8", "raid at 8"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Staff] Admin: check player", "check player"));
        assertFalse(PublicChatFilter.isPublicChat(null, "[Whisper] Sam -> Taylor: yo", "yo"));
        assertFalse(PublicChatFilter.isPublicChat("chat.type.text", "<Alex @party> meet at base", "meet at base"));
    }

    @Test
    void customIgnoredPrefixesBlockMatchingHeadersWithoutBlockingPublicBodies() {
        var custom = java.util.List.of("[Squad]", "(VIP)", "  ");
        assertFalse(PublicChatFilter.isPublicChat("chat.type.text", "[squad] <Alex> flank left", "flank left", custom));
        assertFalse(PublicChatFilter.isPublicChat(null, "(VIP) Alex: lounge", "lounge", custom));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Alex> join my [Squad]?", "join my [Squad]?", custom));
        assertTrue(PublicChatFilter.isPublicChat("chat.type.text", "<Alex> (VIP) pass", "(VIP) pass", custom));
    }
}
