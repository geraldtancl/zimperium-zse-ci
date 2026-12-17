package com.zimperium.zshield.core;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Compresses {@code .xcarchive} bundles into {@code .zip} archives.
 * Uses {@code /usr/bin/ditto} on macOS to preserve symlinks and resource forks,
 * falling back to {@link ZipOutputStream} on non-macOS systems without following symlinks.
 */
public final class XcarchiveZipper {
    private static final String DITTO_PATH = "/usr/bin/ditto";

    private final String osName;

    /**
     * Creates a zipper using the current host {@code os.name} property.
     */
    public XcarchiveZipper() {
        this(System.getProperty("os.name", ""));
    }

    /**
     * Creates a zipper with an injectable OS name for testing macOS vs fallback behavior.
     */
    public XcarchiveZipper(String osName) {
        this.osName = osName == null ? "" : osName;
    }

    /**
     * Returns {@code true} if this zipper will use macOS {@code /usr/bin/ditto}.
     */
    public boolean isMacOs() {
        return osName.toLowerCase(Locale.ENGLISH).contains("mac");
    }

    /**
     * Zips the {@code sourceDir} {@code .xcarchive} directory to {@code zipTarget}.
     *
     * @throws ZShieldException with {@link ZShieldException.Category#STAGING_FAILURE} on error
     */
    public void zip(Path sourceDir, Path zipTarget) throws ZShieldException {
        Objects.requireNonNull(sourceDir, "sourceDir");
        Objects.requireNonNull(zipTarget, "zipTarget");

        Path src = sourceDir.toAbsolutePath().normalize();
        Path dst = zipTarget.toAbsolutePath().normalize();
        if (!Files.isDirectory(src, LinkOption.NOFOLLOW_LINKS)) {
            throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                    "xcarchive source is not a directory: " + src);
        }

        try {
            if (dst.getParent() != null) {
                Files.createDirectories(dst.getParent());
            }
            if (isMacOs()) {
                zipWithDitto(src, dst);
            } else {
                zipWithJavaFallback(src, dst);
            }
        } catch (ZShieldException e) {
            throw e;
        } catch (IOException e) {
            throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                    "Failed to zip xcarchive " + src + " to " + dst + ": " + e.getMessage(), e);
        }
    }

    private void zipWithDitto(Path src, Path dst) throws ZShieldException, IOException {
        ProcessBuilder pb = new ProcessBuilder(
                DITTO_PATH, "-c", "-k", "--sequesterRsrc", "--keepParent", src.toString(), dst.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output;
        try {
            output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                        "ditto failed with exit code " + exitCode + " while zipping " + src + ": " + output.trim());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ZShieldException(ZShieldException.Category.STAGING_FAILURE,
                    "ditto was interrupted while zipping " + src, e);
        }
    }

    /**
     * Pure-Java ZIP fallback for non-macOS systems.
     *
     * <p>Walks the directory without following symbolic links ({@code Files.walk(src)} does not follow links by
     * default, and {@link Files#isSymbolicLink} is checked before directory/file checks with
     * {@link LinkOption#NOFOLLOW_LINKS}).
     *
     * <p>Limitation: {@link java.util.zip.ZipEntry} does not expose Unix external file attributes (such as
     * {@code S_IFLNK}), so symlink entries are stored with their link target path as UTF-8 content without
     * following the symlink, rather than as native Unix symlink ZIP entries. Full symlink and resource-fork
     * preservation requires macOS {@code ditto}.
     */
    void zipWithJavaFallback(Path src, Path dst) throws IOException {
        String archiveName = src.getFileName().toString();
        try (OutputStream fileOut = Files.newOutputStream(dst);
                ZipOutputStream zipOut = new ZipOutputStream(fileOut);
                Stream<Path> paths = Files.walk(src)) {
            try {
                paths.sorted().forEach(path -> {
                    if (path.equals(src)) {
                        return;
                    }
                    String relative = src.relativize(path).toString().replace('\\', '/');
                    String entryName = archiveName + "/" + relative;
                    try {
                        if (Files.isSymbolicLink(path)) {
                            Path target = Files.readSymbolicLink(path);
                            ZipEntry entry = new ZipEntry(entryName);
                            zipOut.putNextEntry(entry);
                            zipOut.write(target.toString().getBytes(StandardCharsets.UTF_8));
                            zipOut.closeEntry();
                        } else if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                            zipOut.putNextEntry(new ZipEntry(entryName + "/"));
                            zipOut.closeEntry();
                        } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                            zipOut.putNextEntry(new ZipEntry(entryName));
                            Files.copy(path, zipOut);
                            zipOut.closeEntry();
                        }
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
        }
    }
}
