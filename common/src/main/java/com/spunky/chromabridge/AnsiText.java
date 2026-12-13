package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.List;

public final class AnsiText {
    private static final String RESET = "\u001b[0m";
    private static final String PREFIX = "```ansi\n";
    private static final String SUFFIX = "\n```";
    private AnsiText() {
    }

    public static String colorCode(int rgb) {
        int color = rgb & 0xFFFFFF;
        int red = (color >> 16) & 255;
        int green = (color >> 8) & 255;
        int blue = color & 255;
        int maximum = Math.max(red, Math.max(green, blue));
        int minimum = Math.min(red, Math.min(green, blue));
        int delta = maximum - minimum;
        if (delta < 18) {
            return "1;37";
        }

        double hue;
        if (maximum == red) {
            hue = 60.0 * (((green - blue) / (double) delta) % 6.0);
        } else if (maximum == green) {
            hue = 60.0 * ((blue - red) / (double) delta + 2.0);
        } else {
            hue = 60.0 * ((red - green) / (double) delta + 4.0);
        }
        if (hue < 0.0) {
            hue += 360.0;
        }
        if (hue < 18.0 || hue >= 345.0) {
            return "1;31";
        }
        if (hue < 70.0) {
            return "1;33";
        }
        if (hue < 160.0) {
            return "1;32";
        }
        if (hue < 200.0) {
            return "1;36";
        }
        if (hue < 270.0) {
            return "1;34";
        }
        return "1;35";
    }

    public static int visibleEmbedColor(int rgb) {
        int color = rgb & 0xFFFFFF;
        if (isDarkRed(color)) {
            return 0xFF5555;
        }
        if (isDarkGray(color) || isDarkBlue(color)) {
            return 0xA0A6B0;
        }
        return color;
    }

    private static boolean isDarkGray(int color) {
        int red = (color >> 16) & 255;
        int green = (color >> 8) & 255;
        int blue = color & 255;
        int maximum = Math.max(red, Math.max(green, blue));
        int minimum = Math.min(red, Math.min(green, blue));
        return maximum <= 0x70 && maximum - minimum <= 0x20;
    }

    private static boolean isDarkBlue(int color) {
        int red = (color >> 16) & 255;
        int green = (color >> 8) & 255;
        int blue = color & 255;
        return red <= 0x40 && green <= 0x50 && blue >= 0x60 && blue <= 0xCC
            && blue - red >= 0x40 && blue - green >= 0x40;
    }

    private static boolean isDarkRed(int color) {
        int red = (color >> 16) & 255;
        int green = (color >> 8) & 255;
        int blue = color & 255;
        return red >= 0x60 && red < 0xE7 && green <= 0x40 && blue <= 0x40
            && red - green >= 0x60 && red - blue >= 0x60;
    }

    public static String colorize(String text, int rgb) {
        return "\u001b[" + colorCode(rgb) + "m" + text + RESET;
    }

    public static String codeBlock(String text, int maximumLength) {
        if (maximumLength < PREFIX.length() + SUFFIX.length()) {
            return "";
        }
        String safe = text == null ? "" : text.replace("```", "``\u200b`");
        int bodyLimit = maximumLength - PREFIX.length() - SUFFIX.length();
        String body = clampAnsi(safe, bodyLimit);
        return PREFIX + body + SUFFIX;
    }

    public static List<String> codeBlocks(String text, int maximumLength) {
        if (maximumLength < PREFIX.length() + SUFFIX.length() + 1) {
            return List.of();
        }
        String safe = text == null ? "" : text.replace("```", "``\u200b`");
        int bodyLimit = maximumLength - PREFIX.length() - SUFFIX.length();
        List<String> blocks = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        for (String line : safe.split("\n", -1)) {
            if (line.length() <= bodyLimit) {
                if (body.length() > 0 && body.length() + 1 + line.length() > bodyLimit) {
                    blocks.add(wrap(body.toString()));
                    body.setLength(0);
                }
                if (body.length() > 0) {
                    body.append('\n');
                }
                body.append(line);
                continue;
            }
            if (body.length() > 0) {
                blocks.add(wrap(body.toString()));
                body.setLength(0);
            }
            for (String fragment : splitAnsiLine(line, bodyLimit)) {
                blocks.add(wrap(fragment));
            }
        }
        if (body.length() > 0 || blocks.isEmpty()) {
            blocks.add(wrap(body.toString()));
        }
        return List.copyOf(blocks);
    }

    private static List<String> splitAnsiLine(String line, int limit) {
        List<String> fragments = new ArrayList<>();
        String active = "";
        StringBuilder fragment = new StringBuilder();
        for (int index = 0; index < line.length();) {
            int end = line.charAt(index) == '\u001b' ? ansiEnd(line, index) : -1;
            String token;
            if (end >= 0) {
                token = line.substring(index, end + 1);
                index = end + 1;
            } else {
                int codePoint = line.codePointAt(index);
                token = new String(Character.toChars(codePoint));
                index += Character.charCount(codePoint);
            }
            String nextActive = active;
            if (token.startsWith("\u001b[")) {
                nextActive = RESET.equals(token) ? "" : token;
            }
            int reserve = nextActive.isEmpty() ? 0 : RESET.length();
            if (fragment.length() + token.length() + reserve > limit && fragment.length() > 0) {
                if (!active.isEmpty()) {
                    fragment.append(RESET);
                }
                fragments.add(fragment.toString());
                fragment = new StringBuilder(active);
            }
            fragment.append(token);
            active = nextActive;
        }
        if (!active.isEmpty()) {
            fragment.append(RESET);
        }
        if (fragment.length() > 0 || fragments.isEmpty()) {
            fragments.add(fragment.toString());
        }
        return fragments;
    }

    private static String wrap(String body) {
        return PREFIX + body + SUFFIX;
    }

    private static String clampAnsi(String value, int limit) {
        StringBuilder result = new StringBuilder(Math.min(value.length(), limit));
        boolean colored = false;
        int index = 0;
        while (index < value.length()) {
            if (value.charAt(index) == '\u001b') {
                int end = ansiEnd(value, index);
                if (end < 0) {
                    break;
                }
                String sequence = value.substring(index, end + 1);
                boolean reset = RESET.equals(sequence);
                int reserve = colored && !reset ? RESET.length() : 0;
                if (result.length() + sequence.length() + reserve > limit) {
                    break;
                }
                result.append(sequence);
                colored = !reset;
                index = end + 1;
                continue;
            }
            int codePoint = value.codePointAt(index);
            int chars = Character.charCount(codePoint);
            int reserve = colored ? RESET.length() : 0;
            if (result.length() + chars + reserve > limit) {
                break;
            }
            result.appendCodePoint(codePoint);
            index += chars;
        }
        if (colored && result.length() + RESET.length() <= limit) {
            result.append(RESET);
        }
        return result.toString();
    }

    private static int ansiEnd(String value, int start) {
        if (start + 2 >= value.length() || value.charAt(start + 1) != '[') {
            return -1;
        }
        for (int index = start + 2; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == 'm') {
                return index;
            }
            if (character != ';' && (character < '0' || character > '9')) {
                return -1;
            }
        }
        return -1;
    }

}
