package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PerceptualAnsiColors {
    private static final int VISIBLE_GRAY = 0xAAAAAA;
    private static final int MAX_CACHE_ENTRIES = 2048;
    private static final int[] PALETTE = {
        0xFF5555, 0x55FF55, 0xFFFF55, 0x5555FF, 0xFF55FF, 0x55FFFF, VISIBLE_GRAY, 0xFFFFFF
    };
    private static final Lab[] PALETTE_LAB = new Lab[PALETTE.length];
    private static final Map<Integer, Integer> CACHE = Collections.synchronizedMap(
        new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, Integer> eldest) {
                return size() > MAX_CACHE_ENTRIES;
            }
        });

    static {
        for (int i = 0; i < PALETTE.length; i++) {
            PALETTE_LAB[i] = toLab(PALETTE[i]);
        }
    }

    private PerceptualAnsiColors() {
    }

    public static int nearestVisibleRgb(int rgb) {
        int color = rgb & 0xFFFFFF;
        Integer cached = CACHE.get(color);
        if (cached != null) {
            return cached;
        }
        int nearest = computeNearestVisibleRgb(color);
        CACHE.put(color, nearest);
        return nearest;
    }

    static int computeNearestVisibleRgb(int color) {
        Lab source = toLab(color);
        double chroma = Math.hypot(source.redGreen(), source.yellowBlue());
        if (chroma < 16.0 && source.lightness() < 28.0) {
            return VISIBLE_GRAY;
        }
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        if (chroma >= 16.0 && g > r + 12 && g > b + 20) {
            return 0x55FF55;
        }
        int nearest = VISIBLE_GRAY;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < PALETTE.length; i++) {
            int candidate = PALETTE[i];
            boolean neutralCandidate = candidate == VISIBLE_GRAY || candidate == 0xFFFFFF;
            if (chroma >= 16.0 && neutralCandidate) {
                continue;
            }
            Lab target = PALETTE_LAB[i];
            double lightness = (source.lightness() - target.lightness()) * 0.45;
            double redGreen = source.redGreen() - target.redGreen();
            double yellowBlue = source.yellowBlue() - target.yellowBlue();
            double distance = lightness * lightness + redGreen * redGreen + yellowBlue * yellowBlue;
            if (distance < nearestDistance) {
                nearest = candidate;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    public static List<List<TooltipText.Segment>> mapSegments(List<List<TooltipText.Segment>> lines) {
        List<List<TooltipText.Segment>> mapped = new ArrayList<>(lines.size());
        for (List<TooltipText.Segment> line : lines) {
            List<TooltipText.Segment> mappedLine = new ArrayList<>(line.size());
            for (TooltipText.Segment segment : line) {
                int rgb = segment.rgb() < 0 ? segment.rgb() : nearestVisibleRgb(segment.rgb());
                mappedLine.add(new TooltipText.Segment(segment.text(), rgb));
            }
            mapped.add(List.copyOf(mappedLine));
        }
        return List.copyOf(mapped);
    }

    private static Lab toLab(int rgb) {
        double red = linear((rgb >> 16) & 0xFF);
        double green = linear((rgb >> 8) & 0xFF);
        double blue = linear(rgb & 0xFF);
        double x = (red * 0.4124564 + green * 0.3575761 + blue * 0.1804375) / 0.95047;
        double y = red * 0.2126729 + green * 0.7151522 + blue * 0.0721750;
        double z = (red * 0.0193339 + green * 0.1191920 + blue * 0.9503041) / 1.08883;
        double fx = labCurve(x);
        double fy = labCurve(y);
        double fz = labCurve(z);
        return new Lab(116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz));
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static double labCurve(double value) {
        return value > 0.008856451679 ? Math.cbrt(value) : 7.787037037 * value + 16.0 / 116.0;
    }

    private record Lab(double lightness, double redGreen, double yellowBlue) { }
}
