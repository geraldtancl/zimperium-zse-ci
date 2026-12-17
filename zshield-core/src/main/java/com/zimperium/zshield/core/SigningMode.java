package com.zimperium.zshield.core;

/**
 * Controls how Android signing arguments are handled during protection.
 */
public enum SigningMode {
    /** Sign the protected artifact using {@code .nwproj} defaults, convenience flags, or explicit {@code signingArgs}. */
    SIGN,
    /** Clear {@code <signingArgs>} to empty so zShield skips signing. */
    NO_SIGN
}
