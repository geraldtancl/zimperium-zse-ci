package com.zimperium.zshield.core;

import java.util.Objects;

/**
 * Checked exception thrown by zShield core operations, carrying a structured exit code category.
 */
public class ZShieldException extends Exception {
    private static final long serialVersionUID = 1L;

    /**
     * Categorized exit codes for zShield failures.
     */
    public enum Category {
        /** Command-line usage or argument error (reserved for CLI layer). */
        USAGE(2),
        /** Invalid input, configuration, or missing required tool/environment variable. */
        INVALID_INPUT(3),
        /** Non-zero exit or execution failure from scp-tool. */
        TOOL_FAILURE(4),
        /** Failure while staging or packaging protected output artifacts. */
        STAGING_FAILURE(5);

        private final int exitCode;

        Category(int exitCode) {
            this.exitCode = exitCode;
        }

        /**
         * Returns the numeric exit code associated with this category.
         */
        public int getExitCode() {
            return exitCode;
        }
    }

    private final Category category;

    /**
     * Creates a new exception with the given category and message.
     */
    public ZShieldException(Category category, String message) {
        super(message);
        this.category = Objects.requireNonNull(category, "category");
    }

    /**
     * Creates a new exception with the given category, message, and cause.
     */
    public ZShieldException(Category category, String message, Throwable cause) {
        super(message, cause);
        this.category = Objects.requireNonNull(category, "category");
    }

    /**
     * Returns the failure category.
     */
    public Category getCategory() {
        return category;
    }

    /**
     * Returns the exit code associated with the failure category.
     */
    public int getExitCode() {
        return category.getExitCode();
    }
}
