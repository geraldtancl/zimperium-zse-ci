package com.zimperium.zshield.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Ordered report of resolved configuration entries and their sources.
 * Secret values are always masked as {@code ***}.
 */
public final class ResolutionReport {
    /** Mask string used for all secret values in the report. */
    public static final String MASK = "***";

    /**
     * A single resolved setting in a {@link ResolutionReport}.
     */
    public static final class Entry {
        private final String name;
        private final String value;
        private final ValueSource source;
        private final boolean secret;

        /**
         * Creates a report entry. If {@code secret} is {@code true}, the stored value is masked as {@code ***}.
         */
        public Entry(String name, String value, ValueSource source, boolean secret) {
            this.name = Objects.requireNonNull(name, "name");
            this.source = Objects.requireNonNull(source, "source");
            this.secret = secret;
            this.value = secret ? MASK : (value == null ? "" : value);
        }

        public String getName() {
            return name;
        }

        /**
         * Returns the resolved value, or {@code ***} if this entry is secret.
         */
        public String getValue() {
            return value;
        }

        public ValueSource getSource() {
            return source;
        }

        public boolean isSecret() {
            return secret;
        }

        @Override
        public String toString() {
            return name + " = " + value + " [" + source + "]";
        }
    }

    private final List<Entry> entries;

    /**
     * Creates an immutable report from the supplied ordered entries.
     */
    public ResolutionReport(List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /**
     * Returns all entries in resolution order.
     */
    public List<Entry> getEntries() {
        return entries;
    }

    /**
     * Finds the first entry matching the given setting name.
     */
    public Optional<Entry> find(String name) {
        for (Entry entry : entries) {
            if (entry.getName().equals(name)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                sb.append(System.lineSeparator());
            }
            sb.append(entries.get(i).toString());
        }
        return sb.toString();
    }
}
