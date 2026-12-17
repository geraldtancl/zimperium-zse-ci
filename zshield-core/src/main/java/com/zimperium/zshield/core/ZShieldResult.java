package com.zimperium.zshield.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable result returned by {@link ZShieldEngine#run(ZShieldRequest)}.
 */
public final class ZShieldResult {
    private final Platform platform;
    private final Path sourceNwproj;
    private final Path copiedNwproj;
    private final ResolutionReport resolutionReport;
    private final List<Path> stagedArtifacts;
    private final boolean dryRun;

    public ZShieldResult(
            Platform platform,
            Path sourceNwproj,
            Path copiedNwproj,
            ResolutionReport resolutionReport,
            List<Path> stagedArtifacts,
            boolean dryRun) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.sourceNwproj = Objects.requireNonNull(sourceNwproj, "sourceNwproj");
        this.copiedNwproj = Objects.requireNonNull(copiedNwproj, "copiedNwproj");
        this.resolutionReport = Objects.requireNonNull(resolutionReport, "resolutionReport");
        this.stagedArtifacts = Collections.unmodifiableList(
                new ArrayList<>(Objects.requireNonNull(stagedArtifacts, "stagedArtifacts")));
        this.dryRun = dryRun;
    }

    public Platform getPlatform() {
        return platform;
    }

    public Path getSourceNwproj() {
        return sourceNwproj;
    }

    public Path getCopiedNwproj() {
        return copiedNwproj;
    }

    public ResolutionReport getResolutionReport() {
        return resolutionReport;
    }

    public List<Path> getStagedArtifacts() {
        return stagedArtifacts;
    }

    public boolean isDryRun() {
        return dryRun;
    }
}
