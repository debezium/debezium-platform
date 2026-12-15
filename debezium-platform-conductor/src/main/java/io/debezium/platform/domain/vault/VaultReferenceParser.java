/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the {@code ${vault::<vault>/<key>}} expressions in configuration values.
 * <p>
 * An expression may be the whole value or sit inside a longer one, such as a Kafka JAAS line.
 * The vault name ends at the first slash; what follows, up to the closing brace, is the key.
 * </p>
 * <p>
 * Two cases are not references. An expression whose dollar sign is escaped with a backslash is
 * text: Debezium Server keeps it as it is written, so it binds nothing. And a value that starts
 * an expression without finishing it (no closing brace, or no key after the vault name) is a
 * mistake: it is reported by {@link #malformed}, so that it is refused when it is saved instead
 * of failing in the pod.
 * </p>
 */
public final class VaultReferenceParser {

    private static final String START = "${vault::";
    private static final Pattern REFERENCE = Pattern.compile("\\$\\{vault::([^/}]+)/([^}]+)}");
    private static final int SHOWN_LENGTH = 60;

    private VaultReferenceParser() {
    }

    /**
     * The references in one text value, in the order they appear.
     */
    public static Set<VaultKey> parse(String value) {
        Set<VaultKey> references = new LinkedHashSet<>();
        collect(value, references, new LinkedHashSet<>());
        return references;
    }

    /**
     * A text value with {@code mark} in place of each reference, for a caller that has to know
     * in which part of the value the references are.
     */
    public static String mark(String value, String mark) {
        return REFERENCE.matcher(value).replaceAll(Matcher.quoteReplacement(mark));
    }

    /**
     * The references in every text value of a configuration, nested maps and lists included.
     */
    public static Set<VaultKey> parse(Map<String, ?> config) {
        Set<VaultKey> references = new LinkedHashSet<>();
        collect(config, references, new LinkedHashSet<>());
        return references;
    }

    /**
     * The places of a configuration where an expression starts and is not a reference, each as
     * the text found there, cut short.
     */
    public static Set<String> malformed(Map<String, ?> config) {
        Set<String> malformed = new LinkedHashSet<>();
        collect(config, new LinkedHashSet<>(), malformed);
        return malformed;
    }

    /**
     * A copy of a configuration in which every reference is replaced by the value given for it,
     * nested maps and lists included. Everything else is kept as it is written: text around a
     * reference, an escaped expression, an expression that is not a complete reference, and any
     * value that is not text.
     *
     * @param values the value of a reference; it must have one for every reference
     *            {@link #parse(Map)} finds
     */
    public static Map<String, Object> substitute(Map<String, ?> config, Function<VaultKey, String> values) {
        Map<String, Object> copy = new LinkedHashMap<>();
        config.forEach((name, value) -> copy.put(name, substituteIn(value, values)));
        return copy;
    }

    private static Object substituteIn(Object value, Function<VaultKey, String> values) {
        if (value instanceof String text) {
            return substituteIn(text, values);
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((name, nested) -> copy.put(name, substituteIn(nested, values)));
            return copy;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> copy = new ArrayList<>();
            collection.forEach(nested -> copy.add(substituteIn(nested, values)));
            return copy;
        }
        return value;
    }

    private static String substituteIn(String text, Function<VaultKey, String> values) {
        Matcher matcher = REFERENCE.matcher(text);
        StringBuilder result = new StringBuilder();
        int copied = 0;
        int from = 0;

        while (true) {
            int start = text.indexOf(START, from);
            if (start < 0) {
                return result.append(text, copied, text.length()).toString();
            }
            if (!escaped(text, start) && matcher.region(start, text.length()).lookingAt()) {
                result.append(text, copied, start)
                        .append(values.apply(new VaultKey(matcher.group(1), matcher.group(2))));
                copied = matcher.end();
                from = matcher.end();
            }
            else {
                from = start + START.length();
            }
        }
    }

    private static void collect(Object value, Set<VaultKey> references, Set<String> malformed) {
        if (value instanceof String text) {
            scan(text, references, malformed);
        }
        else if (value instanceof Map<?, ?> map) {
            map.values().forEach(nested -> collect(nested, references, malformed));
        }
        else if (value instanceof Collection<?> collection) {
            collection.forEach(nested -> collect(nested, references, malformed));
        }
    }

    private static void scan(String text, Set<VaultKey> references, Set<String> malformed) {
        Matcher matcher = REFERENCE.matcher(text);
        int from = 0;

        while (true) {
            int start = text.indexOf(START, from);
            if (start < 0) {
                return;
            }
            if (escaped(text, start)) {
                from = start + START.length();
            }
            else if (matcher.region(start, text.length()).lookingAt()) {
                references.add(new VaultKey(matcher.group(1), matcher.group(2)));
                from = matcher.end();
            }
            else {
                malformed.add(text.substring(start, Math.min(text.length(), start + SHOWN_LENGTH)));
                from = start + START.length();
            }
        }
    }

    /**
     * A dollar sign is escaped when an odd number of backslashes stands before it: one backslash
     * escapes it, two are an escaped backslash followed by a live expression.
     */
    private static boolean escaped(String text, int dollar) {
        int backslashes = 0;
        for (int i = dollar - 1; i >= 0 && text.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return backslashes % 2 == 1;
    }
}
