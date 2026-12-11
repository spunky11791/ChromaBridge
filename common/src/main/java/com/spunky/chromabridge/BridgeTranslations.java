package com.spunky.chromabridge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BridgeTranslations {
    private static final Pattern ENTRY = Pattern.compile("\\\"((?:\\\\.|[^\\\"\\\\])*)\\\"\\s*:\\s*\\\"((?:\\\\.|[^\\\"\\\\])*)\\\"");
    private static final String BASE = "/assets/chromabridge/lang/";
    private static final Map<String, Map<String, String>> CACHE = new ConcurrentHashMap<>();

    private BridgeTranslations() {
    }

    public static String text(String locale, String fallbackLocale, String key, Object... arguments) {
        String selected = selectLocale(locale, fallbackLocale);
        String pattern = load(selected).getOrDefault(key, load("en_us").getOrDefault(key, key));
        return new MessageFormat(pattern, messageLocale(selected)).format(arguments);
    }

    public static String selectLocale(String locale, String fallbackLocale) {
        String requested = normalize(locale);
        if (hasLocale(requested)) {
            return requested;
        }
        String language = requested.split("_", 2)[0];
        for (String candidate : supportedLocales()) {
            if (candidate.startsWith(language + "_")) {
                return candidate;
            }
        }
        String fallback = normalize(fallbackLocale);
        return hasLocale(fallback) ? fallback : "en_us";
    }

    public static java.util.Set<String> supportedLocales() {
        return java.util.Set.of("en_us", "es_es", "es_mx", "pt_br", "fr_fr", "de_de", "it_it",
            "ru_ru", "uk_ua", "pl_pl", "tr_tr", "ja_jp", "ko_kr", "zh_cn", "zh_tw", "nl_nl", "sv_se");
    }

    private static Map<String, String> load(String locale) {
        return CACHE.computeIfAbsent(locale, BridgeTranslations::read);
    }

    private static Map<String, String> read(String locale) {
        try (InputStream stream = BridgeTranslations.class.getResourceAsStream(BASE + locale + ".json")) {
            if (stream == null) {
                return Map.of();
            }
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            Matcher matcher = ENTRY.matcher(json);
            Map<String, String> values = new LinkedHashMap<>();
            while (matcher.find()) {
                values.put(unescape(matcher.group(1)), unescape(matcher.group(2)));
            }
            return Map.copyOf(values);
        } catch (IOException exception) {
            return Map.of();
        }
    }

    private static String normalize(String locale) {
        if (locale == null || locale.isBlank()) {
            return "en_us";
        }
        return locale.trim().replace('-', '_').toLowerCase(Locale.ROOT);
    }

    private static boolean hasLocale(String locale) {
        return supportedLocales().contains(locale);
    }

    private static Locale messageLocale(String locale) {
        String[] parts = locale.split("_", 2);
        return parts.length == 2 ? Locale.forLanguageTag(parts[0] + "-" + parts[1]) : Locale.forLanguageTag(locale);
    }

    private static String unescape(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current != 92 || index + 1 >= value.length()) {
                result.append(current);
                continue;
            }
            char escaped = value.charAt(++index);
            switch (escaped) {
                case 34 -> result.append((char) 34);
                case 92 -> result.append((char) 92);
                case 'n' -> result.append((char) 10);
                case 'r' -> result.append((char) 13);
                case 't' -> result.append((char) 9);
                default -> result.append(escaped);
            }
        }
        return result.toString();
    }
}
