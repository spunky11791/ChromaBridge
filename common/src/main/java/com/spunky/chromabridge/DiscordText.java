package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.vdurmont.emoji.EmojiManager;
import com.vdurmont.emoji.EmojiParser;

/** Pure text conversion between Discord emoji syntax and loader-renderable Minecraft segments. */
public final class DiscordText {
    public record Segment(String text, String emojiName) {
        public Segment {
            text = text == null ? "" : text;
            emojiName = emojiName == null || emojiName.isBlank() ? null : emojiName;
        }

        public boolean hasEmojiHover() {
            return emojiName != null;
        }
    }

    public record CustomEmoji(String name, String id, boolean animated) {
        public CustomEmoji {
            name = Objects.requireNonNull(name, "name");
            id = Objects.requireNonNull(id, "id");
        }

        public String markup() {
            return "<" + (animated ? "a" : "") + ":" + name + ":" + id + ">";
        }
    }

    private static final Pattern DISCORD_CUSTOM = Pattern.compile("<a?:([A-Za-z0-9_]{2,32}):\\d+>");
    private static final Pattern CUSTOM_MARKER = Pattern.compile("\\uE000([A-Za-z0-9_]{2,32})\\uE001");
    private static final Pattern SHORTCODE = Pattern.compile(":([A-Za-z0-9_+|\\-]{1,64}):");
    private static final Pattern MARKER_OR_SHORTCODE = Pattern.compile(CUSTOM_MARKER.pattern() + "|" + SHORTCODE.pattern());
    private static final int MAX_ALIAS_CACHE_ENTRIES = 32;
    private static final Map<List<CustomEmoji>, AliasIndex> ALIAS_CACHE = Collections.synchronizedMap(
        new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<List<CustomEmoji>, AliasIndex> eldest) {
                return size() > MAX_ALIAS_CACHE_ENTRIES;
            }
        });

    private record AliasIndex(Map<String, CustomEmoji> aliases, List<String> sortedNames) { }

    private DiscordText() { }

    public static String toDiscordUnicode(String text) {
        return EmojiParser.parseToUnicode(text == null ? "" : text);
    }

    public static String replaceCustomAliases(String text, Collection<CustomEmoji> customEmojis) {
        if (text == null || text.isEmpty() || customEmojis == null || customEmojis.isEmpty()) {
            return text == null ? "" : text;
        }
        List<CustomEmoji> key = customEmojis.stream().filter(Objects::nonNull).toList();
        if (key.isEmpty()) {
            return text;
        }
        AliasIndex aliasIndex = aliasIndexFor(key);
        Map<String, CustomEmoji> aliases = aliasIndex.aliases();
        List<String> names = aliasIndex.sortedNames();
        StringBuilder output = new StringBuilder(text.length());
        for (int index = 0; index < text.length();) {
            CustomEmoji match = null;
            String matchedName = null;
            if (text.charAt(index) == ':') {
                for (String name : names) {
                    int end = index + name.length() + 1;
                    if (end < text.length() && text.charAt(end) == ':'
                        && text.regionMatches(true, index + 1, name, 0, name.length())) {
                        match = aliases.get(name);
                        matchedName = name;
                        break;
                    }
                }
            }
            if (match != null) {
                output.append(match.markup());
                index += matchedName.length() + 2;
            } else {
                int codePoint = text.codePointAt(index);
                output.appendCodePoint(codePoint);
                index += Character.charCount(codePoint);
            }
        }
        return output.toString();
    }

    public static List<Segment> fromDiscord(String rawContent) {
        String content = rawContent == null ? "" : rawContent;
        Matcher customMatcher = DISCORD_CUSTOM.matcher(content);
        StringBuffer marked = new StringBuffer();
        while (customMatcher.find()) {
            customMatcher.appendReplacement(marked,
                Matcher.quoteReplacement("\uE000" + customMatcher.group(1) + "\uE001"));
        }
        customMatcher.appendTail(marked);
        String aliased = EmojiParser.parseToAliases(marked.toString());
        List<Segment> segments = new ArrayList<>();
        Matcher matcher = MARKER_OR_SHORTCODE.matcher(aliased);
        int cursor = 0;
        while (matcher.find()) {
            String name = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            boolean custom = matcher.group(1) != null;
            if (!custom && EmojiManager.getForAlias(name) == null) {
                continue;
            }
            addText(segments, aliased.substring(cursor, matcher.start()));
            String shortcode = ":" + name + ":";
            segments.add(new Segment(shortcode, name));
            cursor = matcher.end();
            if (!custom && cursor < aliased.length() && aliased.charAt(cursor) == '\uFE0F') {
                cursor++;
            }
        }
        addText(segments, aliased.substring(cursor));
        return List.copyOf(segments);
    }

    public static String plainText(List<Segment> segments) {
        StringBuilder result = new StringBuilder();
        for (Segment segment : segments) {
            result.append(segment.text());
        }
        return result.toString();
    }

    private static AliasIndex aliasIndexFor(List<CustomEmoji> key) {
        AliasIndex cached = ALIAS_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Map<String, CustomEmoji> aliases = key.stream().collect(java.util.stream.Collectors.toMap(
            emoji -> emoji.name().toLowerCase(Locale.ROOT), emoji -> emoji, (first, ignored) -> first));
        List<String> sortedNames = aliases.keySet().stream()
            .sorted(Comparator.comparingInt(String::length).reversed()).toList();
        AliasIndex built = new AliasIndex(Map.copyOf(aliases), sortedNames);
        ALIAS_CACHE.put(key, built);
        return built;
    }

    private static void addText(List<Segment> segments, String text) {
        if (text.isEmpty()) {
            return;
        }
        if (!segments.isEmpty() && !segments.get(segments.size() - 1).hasEmojiHover()) {
            Segment previous = segments.remove(segments.size() - 1);
            segments.add(new Segment(previous.text() + text, null));
        } else {
            segments.add(new Segment(text, null));
        }
    }
}
