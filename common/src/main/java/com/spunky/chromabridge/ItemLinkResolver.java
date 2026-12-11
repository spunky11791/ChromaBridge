package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-Java item-link resolution over data the loader modules already extracted natively. */
public final class ItemLinkResolver {
    public static final int MAX_CARDS = 3;
    private static final Pattern LABEL = Pattern.compile("\\[([^\\]]{1,96})\\]");
    private static final Pattern FORMATTING = Pattern.compile("\u00a7[0-9A-FK-ORa-fk-or]");

    public record Candidate(List<String> names, List<String> tooltipLines, Supplier<ItemCard> card) {
        public Candidate {
            names = List.copyOf(names == null ? List.of() : names);
            tooltipLines = List.copyOf(tooltipLines == null ? List.of() : tooltipLines);
        }

        public Candidate(List<String> names, Supplier<ItemCard> card) {
            this(names, List.of(), card);
        }
    }

    private ItemLinkResolver() {
    }

    /**
     * Hover-linked cards win. Otherwise each distinct [label] in the text is matched against the
    * candidates by name, then by exact tooltip line. A priority tier is accepted only when all
    * matching candidates resolve to the same card; ambiguous matches are not guessed.
     */
    public static List<ItemCard> resolve(List<ItemCard> linked, List<String> texts,
                                         List<Candidate> candidates, List<ItemCard> hoverTextCards) {
        List<ItemCard> result = distinct(linked);
        if (!result.isEmpty()) {
            return result;
        }
        Set<String> seenLabels = new HashSet<>();
        for (String text : texts) {
            if (text == null) {
                continue;
            }
            Matcher matcher = LABEL.matcher(text);
            while (matcher.find() && result.size() < MAX_CARDS) {
                String key = normalize(matcher.group(1));
                if (key.isEmpty() || key.equals("item") || !seenLabels.add(key)) {
                    continue;
                }
                List<Candidate> nameMatches = matches(candidates, key, false);
                List<Candidate> matches = nameMatches.isEmpty() ? matches(candidates, key, true) : nameMatches;
                ItemCard card = uniqueCard(matches);
                if (card != null) {
                    result.add(card);
                }
            }
        }
        return result.isEmpty() ? distinct(hoverTextCards) : List.copyOf(distinct(result));
    }

    public static boolean hasLabel(List<String> texts) {
        return texts.stream().anyMatch(text -> text != null && LABEL.matcher(text).find());
    }

    private static List<Candidate> matches(List<Candidate> candidates, String key, boolean tooltipLines) {
        return candidates.stream().filter(candidate -> (tooltipLines ? candidate.tooltipLines() : candidate.names())
            .stream().anyMatch(value -> normalize(value).equals(key))).toList();
    }

    private static ItemCard uniqueCard(List<Candidate> candidates) {
        ItemCard selected = null;
        for (Candidate candidate : candidates) {
            ItemCard card = candidate.card().get();
            if (card == null) {
                continue;
            }
            if (selected == null) {
                selected = card;
            } else if (!selected.equals(card)) {
                return null;
            }
        }
        return selected;
    }

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String text = FORMATTING.matcher(value).replaceAll("").strip();
        if (text.length() >= 2 && text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1);
        }
        return text.replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
    }

    private static List<ItemCard> distinct(List<ItemCard> cards) {
        List<ItemCard> result = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (ItemCard card : cards == null ? List.<ItemCard>of() : cards) {
            if (result.size() >= MAX_CARDS) {
                break;
            }
            if (keys.add(card.title() + '\n' + card.itemId() + '\n' + card.details())) {
                result.add(card);
            }
        }
        return result;
    }
}
