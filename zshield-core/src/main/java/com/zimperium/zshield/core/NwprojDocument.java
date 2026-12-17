package com.zimperium.zshield.core;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable parsed view of an {@code .nwproj} file.
 */
public final class NwprojDocument {
    private final Path sourcePath;
    private final String rawXml;
    private final Platform platform;
    private final String originalInput;
    private final String javaHome;
    private final String androidBuildTools;
    private final String platformSdk;
    private final String signingArgs;
    private final String protectedOutput;
    private final String buildTarget;
    private final String buildConfig;
    private final String protectedRoot;

    NwprojDocument(
            Path sourcePath,
            String rawXml,
            Platform platform,
            String originalInput,
            String javaHome,
            String androidBuildTools,
            String platformSdk,
            String signingArgs,
            String protectedOutput,
            String buildTarget,
            String buildConfig,
            String protectedRoot) {
        this.sourcePath = Objects.requireNonNull(sourcePath, "sourcePath");
        this.rawXml = Objects.requireNonNull(rawXml, "rawXml");
        this.platform = Objects.requireNonNull(platform, "platform");
        this.originalInput = originalInput;
        this.javaHome = javaHome;
        this.androidBuildTools = androidBuildTools;
        this.platformSdk = platformSdk;
        this.signingArgs = signingArgs;
        this.protectedOutput = protectedOutput;
        this.buildTarget = buildTarget;
        this.buildConfig = buildConfig;
        this.protectedRoot = protectedRoot;
    }

    public Path getSourcePath() {
        return sourcePath;
    }

    public String getRawXml() {
        return rawXml;
    }

    public Platform getPlatform() {
        return platform;
    }

    public String getOriginalInput() {
        return originalInput;
    }

    public String getJavaHome() {
        return javaHome;
    }

    public String getAndroidBuildTools() {
        return androidBuildTools;
    }

    /**
     * Returns the direct child {@code <platform><sdk>} value, or {@code null} if absent.
     */
    public String getPlatformSdk() {
        return platformSdk;
    }

    public String getSigningArgs() {
        return signingArgs;
    }

    /**
     * Returns {@code <protectedOutput>} or {@code <protectionOutput>}, or {@code null} if absent.
     */
    public String getProtectedOutput() {
        return protectedOutput;
    }

    public String getBuildTarget() {
        return buildTarget;
    }

    public String getBuildConfig() {
        return buildConfig;
    }

    public String getProtectedRoot() {
        return protectedRoot;
    }
}
