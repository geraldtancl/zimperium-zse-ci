package com.zimperium.zshield.core;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Immutable request describing inputs and optional overrides for a {@link ZShieldEngine} run.
 */
public final class ZShieldRequest {
    private final Path nwprojPath;
    private final Path outputDir;
    private final boolean dryRun;
    private final Path scpToolPath;
    private final Path apkPath;
    private final Path javaHome;
    private final Path androidBuildTools;
    private final Path androidNdk;
    private final String iosScheme;
    private final String iosConfig;
    private final SigningMode signingMode;
    private final String signingArgs;
    private final Path keystorePath;
    private final String keystorePass;
    private final String keyAlias;
    private final String keyPass;
    private final Consumer<String> logConsumer;

    private ZShieldRequest(Builder builder) {
        this.nwprojPath = Objects.requireNonNull(builder.nwprojPath, "nwprojPath");
        this.outputDir = builder.outputDir;
        this.dryRun = builder.dryRun;
        this.scpToolPath = builder.scpToolPath;
        this.apkPath = builder.apkPath;
        this.javaHome = builder.javaHome;
        this.androidBuildTools = builder.androidBuildTools;
        this.androidNdk = builder.androidNdk;
        this.iosScheme = builder.iosScheme;
        this.iosConfig = builder.iosConfig;
        this.signingMode = builder.signingMode == null ? SigningMode.SIGN : builder.signingMode;
        this.signingArgs = builder.signingArgs;
        this.keystorePath = builder.keystorePath;
        this.keystorePass = builder.keystorePass;
        this.keyAlias = builder.keyAlias;
        this.keyPass = builder.keyPass;
        this.logConsumer = builder.logConsumer;
    }

    public static Builder builder(Path nwprojPath) {
        return new Builder(nwprojPath);
    }

    public Path getNwprojPath() {
        return nwprojPath;
    }

    public Path getOutputDir() {
        return outputDir;
    }

    public boolean isDryRun() {
        return dryRun;
    }

    public Path getScpToolPath() {
        return scpToolPath;
    }

    public Path getApkPath() {
        return apkPath;
    }

    public Path getJavaHome() {
        return javaHome;
    }

    public Path getAndroidBuildTools() {
        return androidBuildTools;
    }

    public Path getAndroidNdk() {
        return androidNdk;
    }

    public String getIosScheme() {
        return iosScheme;
    }

    public String getIosConfig() {
        return iosConfig;
    }

    public SigningMode getSigningMode() {
        return signingMode;
    }

    public String getSigningArgs() {
        return signingArgs;
    }

    public Path getKeystorePath() {
        return keystorePath;
    }

    public String getKeystorePass() {
        return keystorePass;
    }

    public String getKeyAlias() {
        return keyAlias;
    }

    public String getKeyPass() {
        return keyPass;
    }

    public Consumer<String> getLogConsumer() {
        return logConsumer;
    }

    /**
     * Fluent builder for {@link ZShieldRequest}.
     */
    public static final class Builder {
        private final Path nwprojPath;
        private Path outputDir;
        private boolean dryRun;
        private Path scpToolPath;
        private Path apkPath;
        private Path javaHome;
        private Path androidBuildTools;
        private Path androidNdk;
        private String iosScheme;
        private String iosConfig;
        private SigningMode signingMode = SigningMode.SIGN;
        private String signingArgs;
        private Path keystorePath;
        private String keystorePass;
        private String keyAlias;
        private String keyPass;
        private Consumer<String> logConsumer;

        private Builder(Path nwprojPath) {
            this.nwprojPath = Objects.requireNonNull(nwprojPath, "nwprojPath");
        }

        public Builder outputDir(Path outputDir) {
            this.outputDir = outputDir;
            return this;
        }

        public Builder dryRun(boolean dryRun) {
            this.dryRun = dryRun;
            return this;
        }

        public Builder scpToolPath(Path scpToolPath) {
            this.scpToolPath = scpToolPath;
            return this;
        }

        public Builder apkPath(Path apkPath) {
            this.apkPath = apkPath;
            return this;
        }

        public Builder javaHome(Path javaHome) {
            this.javaHome = javaHome;
            return this;
        }

        public Builder androidBuildTools(Path androidBuildTools) {
            this.androidBuildTools = androidBuildTools;
            return this;
        }

        public Builder androidNdk(Path androidNdk) {
            this.androidNdk = androidNdk;
            return this;
        }

        public Builder iosScheme(String iosScheme) {
            this.iosScheme = iosScheme;
            return this;
        }

        public Builder iosConfig(String iosConfig) {
            this.iosConfig = iosConfig;
            return this;
        }

        public Builder signingMode(SigningMode signingMode) {
            this.signingMode = signingMode;
            return this;
        }

        public Builder signingArgs(String signingArgs) {
            this.signingArgs = signingArgs;
            return this;
        }

        public Builder keystorePath(Path keystorePath) {
            this.keystorePath = keystorePath;
            return this;
        }

        public Builder keystorePass(String keystorePass) {
            this.keystorePass = keystorePass;
            return this;
        }

        public Builder keyAlias(String keyAlias) {
            this.keyAlias = keyAlias;
            return this;
        }

        public Builder keyPass(String keyPass) {
            this.keyPass = keyPass;
            return this;
        }

        public Builder logConsumer(Consumer<String> logConsumer) {
            this.logConsumer = logConsumer;
            return this;
        }

        public ZShieldRequest build() {
            return new ZShieldRequest(this);
        }
    }
}
