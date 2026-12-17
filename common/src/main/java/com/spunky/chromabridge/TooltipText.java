package com.spunky.chromabridge;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Renders loader-extracted tooltip lines as plain text or Discord ANSI. */
public final class TooltipText {
    public record Segment(String text, int rgb) { }
    public record Line(List<Segment> segments) {
        public Line {
            segments = List.copyOf(segments == null ? List.of() : segments);
        }
    }
    private static final String ANSI_RESET = "\u001b[0m";
    private static final Pattern RAW_TRANSLATION_KEY = Pattern.compile(
        "(?<![A-Za-z0-9_])(?:[a-z0-9_-]+:[a-z0-9_./-]+|(?:[a-z0-9_-]+\\.){2,}[a-z0-9_-]+)(?![A-Za-z0-9_])");

    private TooltipText() {
    }

    public static String plain(List<List<Segment>> lines) {
        StringBuilder text = new StringBuilder();
        for (List<Segment> line : lines) {
            if (text.length() > 0) {
                text.append('\n');
            }
            line.forEach(segment -> text.append(stripFormatting(humanizeTranslationKeys(segment.text()))));
        }
        return text.toString();
    }

    /** Segments without a colour (negative rgb) use Minecraft's default tooltip white. */
    public static String ansi(List<List<Segment>> lines) {
        StringBuilder text = new StringBuilder();
        for (List<Segment> line : lines) {
            if (text.length() > 0) {
                text.append('\n');
            }
            String activeCode = null;
            for (Segment segment : line) {
                if (!segment.text().isEmpty()) {
                    activeCode = appendAnsi(text, segment, activeCode);
                }
            }
            if (activeCode != null) {
                text.append(ANSI_RESET);
            }
        }
        return text.toString();
    }

    public static String plainLines(List<Line> lines) {
        return plain(lines == null ? List.of() : lines.stream().map(Line::segments).toList());
    }

    public static String ansiLines(List<Line> lines) {
        return ansi(lines == null ? List.of() : lines.stream().map(Line::segments).toList());
    }

    private static String appendAnsi(StringBuilder output, Segment segment, String activeCode) {
        String value = humanizeTranslationKeys(segment.text());
        int baseRgb = segment.rgb() < 0 ? 0xFFFFFF : PerceptualAnsiColors.nearestVisibleRgb(segment.rgb());
        String baseCode = AnsiText.colorCode(baseRgb);
        if (!baseCode.equals(activeCode)) {
            if (activeCode != null) {
                output.append(ANSI_RESET);
            }
            output.append("\u001b[").append(baseCode).append('m');
            activeCode = baseCode;
        }
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '\u00a7' && index + 1 < value.length()) {
                char code = Character.toLowerCase(value.charAt(index + 1));
                HexColor hexColor = hexColor(value, index);
                if (hexColor != null) {
                    activeCode = AnsiText.colorCode(PerceptualAnsiColors.nearestVisibleRgb(hexColor.rgb()));
                    output.append("\u001b[").append(activeCode).append('m');
                    index = hexColor.endIndex();
                    continue;
                }
                Integer legacyRgb = legacyColor(code);
                if (legacyRgb != null) {
                    activeCode = AnsiText.colorCode(PerceptualAnsiColors.nearestVisibleRgb(legacyRgb));
                    output.append("\u001b[").append(activeCode).append('m');
                    index++;
                    continue;
                }
                if (code == 'r') {
                    activeCode = baseCode;
                    output.append("\u001b[").append(activeCode).append('m');
                    index++;
                    continue;
                }
                if (isLegacyFormat(code)) {
                    index++;
                    continue;
                }
            }
            output.append(current);
        }
        return activeCode;
    }

    private static String stripFormatting(String value) {
        StringBuilder plain = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            HexColor hexColor = current == '\u00a7' ? hexColor(value, index) : null;
            if (hexColor != null) {
                index = hexColor.endIndex();
                continue;
            }
            if (current == '\u00a7' && index + 1 < value.length()
                && isLegacyFormat(Character.toLowerCase(value.charAt(index + 1)))) {
                index++;
            } else {
                plain.append(current);
            }
        }
        return plain.toString();
    }

    private static String humanizeTranslationKeys(String value) {
        Matcher matcher = RAW_TRANSLATION_KEY.matcher(value);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String key = matcher.group();
            String suffix;
            int namespaceSeparator = key.indexOf(':');
            if (namespaceSeparator >= 0) {
                suffix = key.substring(namespaceSeparator + 1);
            } else {
                String[] parts = key.split("\\.");
                int firstPart = 1;
                if (parts.length > 2 && parts[1].equals("gear_attribute")) {
                    firstPart = 2;
                }
                suffix = String.join(".", java.util.Arrays.copyOfRange(parts, firstPart, parts.length));
            }
            if (suffix.contains("/")) {
                suffix = suffix.substring(suffix.lastIndexOf('/') + 1);
            }
            StringBuilder label = new StringBuilder();
            String previousWord = "";
            for (String part : suffix.split("[._-]+")) {
                String word = part.toLowerCase(java.util.Locale.ROOT);
                if (word.isEmpty() || word.equals(previousWord)) {
                    continue;
                }
                if (label.length() > 0) {
                    label.append(' ');
                }
                label.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
                previousWord = word;
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(label.toString()));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static HexColor hexColor(String value, int start) {
        if (start + 13 >= value.length() || value.charAt(start) != '\u00a7'
            || Character.toLowerCase(value.charAt(start + 1)) != 'x') {
            return null;
        }
        int rgb = 0;
        for (int digit = 0; digit < 6; digit++) {
            int marker = start + 2 + digit * 2;
            if (value.charAt(marker) != '\u00a7') {
                return null;
            }
            int hex = Character.digit(value.charAt(marker + 1), 16);
            if (hex < 0) {
                return null;
            }
            rgb = (rgb << 4) | hex;
        }
        return new HexColor(rgb, start + 13);
    }

    private static Integer legacyColor(char code) {
        return switch (code) {
            case '0' -> 0x000000;
            case '1' -> 0x0000AA;
            case '2' -> 0x00AA00;
            case '3' -> 0x00AAAA;
            case '4' -> 0xAA0000;
            case '5' -> 0xAA00AA;
            case '6' -> 0xFFAA00;
            case '7' -> 0xAAAAAA;
            case '8' -> 0x555555;
            case '9' -> 0x5555FF;
            case 'a' -> 0x55FF55;
            case 'b' -> 0x55FFFF;
            case 'c' -> 0xFF5555;
            case 'd' -> 0xFF55FF;
            case 'e' -> 0xFFFF55;
            case 'f' -> 0xFFFFFF;
            default -> null;
        };
    }

    private static boolean isLegacyFormat(char code) {
        return code >= '0' && code <= '9' || code >= 'a' && code <= 'f'
            || code >= 'k' && code <= 'o' || code == 'r';
    }

    private record HexColor(int rgb, int endIndex) { }
}
