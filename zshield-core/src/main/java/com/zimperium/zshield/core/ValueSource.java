package com.zimperium.zshield.core;

/**
 * Provenance of a resolved configuration setting.
 */
public enum ValueSource {
    /** Explicitly supplied by caller/CLI flag. */
    FLAG,
    /** Resolved from an environment variable. */
    ENV,
    /** Retained from the source {@code .nwproj} file. */
    NWPROJ,
    /** Automatically detected from standard system paths or PATH. */
    DETECTED,
    /** Default value applied by zShield core. */
    DEFAULT
}
