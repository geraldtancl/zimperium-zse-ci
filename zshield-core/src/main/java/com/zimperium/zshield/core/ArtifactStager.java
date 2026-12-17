package com.zimperium.zshield.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Stages protected Android ({@code .apk}/{@code .aab}) and iOS ({@code .xcarchive.zip}/{@code .ipa})
 * artifacts into a clean output directory.
 */
public final class ArtifactStager {
    private ArtifactStager() {
    }

    /**
     * Stages protected Android {@code .apk} and {@code .aab} files from {@code protectedOutput} (file or directory)
     * into {@code outputDir}, preserving relative layout. Existing contents of {@code outputDir} are cleared first.
     *
     * @return sorted list of staged artifact paths
     * @throws ZShieldException with {@link ZShieldException.Category#STAGING_FAILURE} if no artifacts are found or I/O fails
     */
    public static List<Path> stageAndroid(Path protectedOutput, Path outputDir) throws ZShieldException {
        Objects.requireNonNull(protectedOutput, "protectedOutput");
        Objects.requireNonNull(outputDir, "outputDir");

        Path output = protectedOutput.toAbsolutePath().normalize();
        Path staging = outputDir.toAbsolutePath().normalize();

        try {
            List<Path> artifacts = new ArrayList<>();
            Path relativeBase;
            if (Files.isRegularFile(output) && isAndroidPackage(output)) {
                artifacts.add(output);
                relativeBase = output.getParent();
            } else if (Files.isDirectory(output)) {
                relativeBase = output;
                try (Stream<Path> paths = Files.walk(output)) {
                    paths.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                            .filter(ArtifactStager::isAndroidPackage)
                            .sorted()
                            .forEach(artifacts::add);
                }
            } else {
                throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                        "Android protectedOutput does not exist: " + output);
            }

            if (artifacts.isEmpty()) {
                throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                        "No protected .apk or .aab found at Android protectedOutput: " + output);
            }

            clearAndCreateDirectory(staging);
            List<Path> staged = new ArrayList<>();
            for (Path artifact : artifacts) {
                Path target = staging.resolve(relativeBase.relativize(artifact));
                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                Files.copy(artifact, target, StandardCopyOption.REPLACE_EXISTING);
                staged.add(target);
            }
            Collections.sort(staged);
            return Collections.unmodifiableList(staged);
        } catch (ZShieldException e) {
            throw e;
        } catch (IOException e) {
            throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                    "Failed to stage Android artifacts from " + output + ": " + e.getMessage(), e);
        }
    }

    /**
     * Stages protected iOS artifacts from {@code protectedRoot} into {@code outputDir}:
     * each {@code .xcarchive} is zipped to {@code <name>.xcarchive.zip}, and {@code .ipa} files
     * (excluding any nested inside an {@code .xcarchive}) are copied as-is.
     * Existing contents of {@code outputDir} are cleared first.
     *
     * @return sorted list of staged artifact paths
     * @throws ZShieldException with {@link ZShieldException.Category#STAGING_FAILURE} if no artifacts are found or I/O fails
     */
    public static List<Path> stageIos(Path protectedRoot, Path outputDir, XcarchiveZipper zipper)
            throws ZShieldException {
        Objects.requireNonNull(protectedRoot, "protectedRoot");
        Objects.requireNonNull(outputDir, "outputDir");
        Objects.requireNonNull(zipper, "zipper");

        Path root = protectedRoot.toAbsolutePath().normalize();
        Path staging = outputDir.toAbsolutePath().normalize();

        if (!Files.isDirectory(root)) {
            throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                    "iOS protectedRoot does not exist: " + root);
        }

        try {
            List<Path> xcarchives = new ArrayList<>();
            List<Path> ipas = new ArrayList<>();
            try (Stream<Path> paths = Files.walk(root)) {
                paths.forEach(path -> {
                    if (path.equals(root)) {
                        return;
                    }
                    String name = path.getFileName().toString().toLowerCase(Locale.ENGLISH);
                    if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) && name.endsWith(".xcarchive")) {
                        xcarchives.add(path);
                    } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && name.endsWith(".ipa")) {
                        ipas.add(path);
                    }
                });
            }

            // Exclude nested .xcarchive or .ipa inside another .xcarchive
            xcarchives.removeIf(candidate -> xcarchives.stream()
                    .anyMatch(other -> !other.equals(candidate) && candidate.startsWith(other)));
            ipas.removeIf(ipa -> xcarchives.stream().anyMatch(ipa::startsWith));

            Collections.sort(xcarchives);
            Collections.sort(ipas);

            if (xcarchives.isEmpty() && ipas.isEmpty()) {
                throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                        "No .xcarchive or .ipa artifacts found beneath iOS protectedRoot: " + root);
            }

            clearAndCreateDirectory(staging);
            List<Path> staged = new ArrayList<>();
            for (Path xcarchive : xcarchives) {
                Path relative = root.relativize(xcarchive);
                Path zipTarget = staging.resolve(relative.toString() + ".zip");
                zipper.zip(xcarchive, zipTarget);
                staged.add(zipTarget);
            }
            for (Path ipa : ipas) {
                Path target = staging.resolve(root.relativize(ipa));
                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                Files.copy(ipa, target, StandardCopyOption.REPLACE_EXISTING);
                staged.add(target);
            }
            Collections.sort(staged);
            return Collections.unmodifiableList(staged);
        } catch (ZShieldException e) {
            throw e;
        } catch (IOException e) {
            throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                    "Failed to stage iOS artifacts from " + root + ": " + e.getMessage(), e);
        }
    }

    private static boolean isAndroidPackage(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ENGLISH);
        return name.endsWith(".apk") || name.endsWith(".aab");
    }

    private static void clearAndCreateDirectory(Path directory) throws IOException {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            try (Stream<Path> paths = Files.walk(directory)) {
                try {
                    paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
                } catch (UncheckedIOException e) {
                    throw e.getCause();
                }
            }
        }
        Files.createDirectories(directory);
    }
}
