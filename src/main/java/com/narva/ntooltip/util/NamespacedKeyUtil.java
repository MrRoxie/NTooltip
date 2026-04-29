package com.narva.ntooltip.util;

import org.bukkit.NamespacedKey;

import java.util.Optional;
import java.util.logging.Logger;

/**
 * Utility class for parsing and validating {@link NamespacedKey} values.
 */
public final class NamespacedKeyUtil {

    private NamespacedKeyUtil() {}

    /**
     * Parses a string in "namespace:path" format into a {@link NamespacedKey}.
     *
     * @param raw    the raw string to parse (e.g., "myserver:tooltip/dark")
     * @param logger logger used to warn on invalid format (may be null to suppress)
     * @return an {@link Optional} containing the parsed key, or empty if invalid
     */
    public static Optional<NamespacedKey> parse(String raw, Logger logger) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }

        String trimmed = raw.trim();
        String[] parts = trimmed.split(":", 2);

        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            if (logger != null) {
                logger.warning("[NTooltip] Invalid NamespacedKey format: '" + raw
                        + "' — expected 'namespace:path'");
            }
            return Optional.empty();
        }

        String namespace = parts[0].toLowerCase();
        String path = parts[1].toLowerCase();

        if (!isValidNamespace(namespace)) {
            if (logger != null) {
                logger.warning("[NTooltip] Invalid namespace in key: '" + raw
                        + "' — namespace must match [a-z0-9_.-]");
            }
            return Optional.empty();
        }

        if (!isValidPath(path)) {
            if (logger != null) {
                logger.warning("[NTooltip] Invalid path in key: '" + raw
                        + "' — path must match [a-z0-9_./-]");
            }
            return Optional.empty();
        }

        return Optional.of(new NamespacedKey(namespace, path));
    }

    /**
     * Parses a string into a {@link NamespacedKey}, suppressing warnings.
     *
     * @param raw the raw string to parse
     * @return an {@link Optional} containing the parsed key, or empty if invalid
     */
    public static Optional<NamespacedKey> parse(String raw) {
        return parse(raw, null);
    }

    /**
     * Converts a {@link NamespacedKey} back to its "namespace:key" string form.
     *
     * @param key the key to stringify
     * @return the string representation
     */
    public static String toString(NamespacedKey key) {
        return key.getNamespace() + ":" + key.getKey();
    }

    /**
     * Validates that a namespace string matches [a-z0-9_.-]+.
     *
     * @param namespace the namespace string to validate
     * @return true if valid
     */
    private static boolean isValidNamespace(String namespace) {
        return namespace.matches("[a-z0-9_.\\-]+");
    }

    /**
     * Validates that a path string matches [a-z0-9_./-]+.
     *
     * @param path the path string to validate
     * @return true if valid
     */
    private static boolean isValidPath(String path) {
        return path.matches("[a-z0-9_./\\-]+");
    }
}
