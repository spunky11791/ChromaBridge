package com.spunky.chromabridge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Resolves plain @names only against trusted cached members and returns an explicit user allowlist. */
public final class SafeMentionResolver {
    public record Member(String id, List<String> names) {
        public Member {
            id = Objects.requireNonNull(id, "id");
            names = List.copyOf(names == null ? List.of() : names.stream()
                .filter(name -> name != null && !name.isBlank()).distinct().toList());
        }
    }

    public record Result(String content, List<String> allowedUserIds) {
        public Result {
            content = content == null ? "" : content;
            allowedUserIds = List.copyOf(allowedUserIds == null ? List.of() : allowedUserIds);
        }
    }

    private SafeMentionResolver() { }

    public static Result resolve(String input, Collection<Member> members, Collection<String> roleNames) {
        String safe = MentionSanitizer.sanitize(input);
        if (safe.isEmpty() || members == null || members.isEmpty()) {
            return new Result(safe, List.of());
        }
        Set<String> roles = new LinkedHashSet<>();
        if (roleNames != null) {
            roleNames.stream().filter(Objects::nonNull).map(SafeMentionResolver::key).forEach(roles::add);
        }
        List<NameMatch> names = new ArrayList<>();
        for (Member member : members) {
            for (String name : member.names()) {
                if (!roles.contains(key(name))) {
                    names.add(new NameMatch(name, member.id()));
                }
            }
        }
        names.sort(Comparator.comparingInt((NameMatch match) -> match.name().length()).reversed());
        StringBuilder output = new StringBuilder(safe.length());
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (int index = 0; index < safe.length();) {
            if (safe.charAt(index) != '@' || (index > 0 && isNameCharacter(safe.charAt(index - 1)))) {
                int codePoint = safe.codePointAt(index);
                output.appendCodePoint(codePoint);
                index += Character.charCount(codePoint);
                continue;
            }
            NameMatch selected = null;
            for (NameMatch candidate : names) {
                int start = index + 1;
                int end = start + candidate.name().length();
                if (end <= safe.length() && safe.regionMatches(true, start, candidate.name(), 0,
                    candidate.name().length()) && (end == safe.length() || !isNameCharacter(safe.charAt(end)))) {
                    selected = candidate;
                    break;
                }
            }
            if (selected == null) {
                output.append('@');
                index++;
            } else {
                output.append("<@").append(selected.id()).append('>');
                ids.add(selected.id());
                index += selected.name().length() + 1;
            }
        }
        return new Result(output.toString(), List.copyOf(ids));
    }

    private static String key(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static boolean isNameCharacter(char value) {
        return Character.isLetterOrDigit(value) || value == '_';
    }

    private record NameMatch(String name, String id) { }
}
