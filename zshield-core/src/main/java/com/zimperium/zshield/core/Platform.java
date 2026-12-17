package com.zimperium.zshield.core;

import java.util.Locale;

/**
 * Target mobile platform derived from an {@code .nwproj} file.
 */
public enum Platform {
    ANDROID("android"),
    IOS("ios");

    private final String xmlValue;

    Platform(String xmlValue) {
        this.xmlValue = xmlValue;
    }

    /**
     * Returns the lowercase platform string as used in {@code <platform type="...">}.
     */
    public String getXmlValue() {
        return xmlValue;
    }

    /**
     * Parses a platform attribute value from {@code <platform type="...">}.
     *
     * @throws ZShieldException with {@link ZShieldException.Category#INVALID_INPUT} if missing or unknown
     */
    public static Platform fromXmlValue(String value) throws ZShieldException {
        if (value == null || value.trim().isEmpty()) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "The .nwproj file does not specify a <platform type=\"android|ios\"> attribute.");
        }
        String normalized = value.trim().toLowerCase(Locale.ENGLISH);
        for (Platform platform : values()) {
            if (platform.xmlValue.equals(normalized)) {
                return platform;
            }
        }
        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "Unsupported platform in .nwproj: '" + value.trim() + "'. Expected 'android' or 'ios'.");
    }
}
