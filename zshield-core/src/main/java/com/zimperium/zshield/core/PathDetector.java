package com.zimperium.zshield.core;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Resolves tool and SDK paths ({@code scp-tool}, Java home, Android build-tools, Android NDK, keystore)
 * while tracking the {@link ValueSource} of each resolved value.
 */
public final class PathDetector {
    /**
     * A resolved value paired with its {@link ValueSource}.
     */
    public static final class ResolvedValue {
        private final String value;
        private final ValueSource source;

        public ResolvedValue(String value, ValueSource source) {
            this.value = value;
            this.source = Objects.requireNonNull(source, "source");
        }

        public String getValue() {
            return value;
        }

        public ValueSource getSource() {
            return source;
        }
    }

    private final Map<String, String> env;
    private final List<Path> pathEntries;
    private final Path volumesDir;
    private final List<Path> standardScpRoots;
    private final List<Path> standardSdkRoots;
    private final String osName;
    private final String javaHomeProperty;

    /**
     * Creates a detector backed by the real host environment and standard search roots.
     */
    public PathDetector() {
        this(
                System.getenv(),
                parsePathEnv(System.getenv("PATH")),
                Paths.get("/Volumes"),
                defaultStandardScpRoots(),
                defaultStandardSdkRoots(),
                System.getProperty("os.name", ""),
                System.getProperty("java.home"));
    }

    /**
     * Creates a detector with injectable environment, PATH entries, volumes directory, and search roots for testing.
     */
    public PathDetector(
            Map<String, String> env,
            List<Path> pathEntries,
            Path volumesDir,
            List<Path> standardScpRoots,
            List<Path> standardSdkRoots,
            String osName,
            String javaHomeProperty) {
        this.env = env == null ? Collections.emptyMap() : env;
        this.pathEntries = pathEntries == null ? Collections.emptyList() : new ArrayList<>(pathEntries);
        this.volumesDir = volumesDir;
        this.standardScpRoots = standardScpRoots == null ? Collections.emptyList() : new ArrayList<>(standardScpRoots);
        this.standardSdkRoots = standardSdkRoots == null ? Collections.emptyList() : new ArrayList<>(standardSdkRoots);
        this.osName = osName == null ? "" : osName;
        this.javaHomeProperty = javaHomeProperty;
    }

    /**
     * Resolves {@code scp-tool} using the documented discovery order:
     * explicit path -> {@code ZSHIELD_SCP_TOOL} -> {@code PATH} -> {@code ZSHIELD_HOME} -> {@code ZSHIELD_APP}
     * -> standard installation roots -> mounted DMG volumes under {@code /Volumes/<vol>/zShield*.app/Contents/MacOS}.
     *
     * @throws ZShieldException with {@link ZShieldException.Category#INVALID_INPUT} listing searched locations if not found
     */
    public ResolvedValue resolveScpTool(Path explicitPath) throws ZShieldException {
        List<String> searched = new ArrayList<>();

        if (explicitPath != null) {
            Path normalized = explicitPath.toAbsolutePath().normalize();
            searched.add("explicit: " + normalized);
            if (isExecutableFile(normalized)) {
                return new ResolvedValue(normalized.toString(), ValueSource.FLAG);
            }
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Explicit scp-tool path does not exist or is not executable: " + normalized);
        }

        String envScpTool = trimToNull(env.get("ZSHIELD_SCP_TOOL"));
        if (envScpTool != null) {
            Path candidate = Paths.get(envScpTool).toAbsolutePath().normalize();
            searched.add("ZSHIELD_SCP_TOOL: " + candidate);
            if (isExecutableFile(candidate)) {
                return new ResolvedValue(candidate.toString(), ValueSource.ENV);
            }
        }

        for (Path entry : pathEntries) {
            Path candidate = entry.resolve("scp-tool").toAbsolutePath().normalize();
            searched.add("PATH: " + candidate);
            if (isExecutableFile(candidate)) {
                return new ResolvedValue(candidate.toString(), ValueSource.DETECTED);
            }
        }

        String zshieldHome = trimToNull(env.get("ZSHIELD_HOME"));
        if (zshieldHome != null) {
            Path found = findInRoot(Paths.get(zshieldHome), "ZSHIELD_HOME", searched);
            if (found != null) {
                return new ResolvedValue(found.toString(), ValueSource.ENV);
            }
        }

        String zshieldApp = trimToNull(env.get("ZSHIELD_APP"));
        if (zshieldApp != null) {
            Path found = findInRoot(Paths.get(zshieldApp), "ZSHIELD_APP", searched);
            if (found != null) {
                return new ResolvedValue(found.toString(), ValueSource.ENV);
            }
        }

        for (Path root : standardScpRoots) {
            Path found = findInRoot(root, "standard", searched);
            if (found != null) {
                return new ResolvedValue(found.toString(), ValueSource.DETECTED);
            }
        }

        if (volumesDir != null) {
            if (Files.isDirectory(volumesDir)) {
                try (DirectoryStream<Path> volumes = Files.newDirectoryStream(volumesDir)) {
                    List<Path> sortedVolumes = new ArrayList<>();
                    for (Path vol : volumes) {
                        if (Files.isDirectory(vol)) {
                            sortedVolumes.add(vol);
                        }
                    }
                    sortedVolumes.sort(Path::compareTo);
                    for (Path vol : sortedVolumes) {
                        try (DirectoryStream<Path> apps = Files.newDirectoryStream(vol, "zShield*.app")) {
                            for (Path app : apps) {
                                Path macOsRoot = app.resolve("Contents").resolve("MacOS");
                                Path found = findInRoot(macOsRoot, "volume", searched);
                                if (found != null) {
                                    return new ResolvedValue(found.toString(), ValueSource.DETECTED);
                                }
                            }
                        } catch (IOException ignored) {
                            // Ignore unreadable mounted volumes.
                        }
                    }
                } catch (IOException ignored) {
                    // Ignore unreadable volumes root.
                }
            } else {
                searched.add("volumes: " + volumesDir + "/*/zShield*.app/Contents/MacOS/scp-tool");
            }
        }

        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "Could not locate scp-tool. Searched locations: " + String.join(", ", searched));
    }

    /**
     * Resolves Java home with precedence: explicit flag -> {@code ZS_JAVA_HOME}/{@code JAVA_HOME}
     * -> {@code .nwproj} value -> {@code java.home} system property.
     * Validates that {@code bin/java} exists for explicit, environment, and detected paths.
     */
    public ResolvedValue resolveJavaHome(Path explicitJavaHome, String nwprojJavaHome) throws ZShieldException {
        if (explicitJavaHome != null) {
            Path normalized = explicitJavaHome.toAbsolutePath().normalize();
            validateJavaHome(normalized, "Explicit javaHome");
            return new ResolvedValue(normalized.toString(), ValueSource.FLAG);
        }

        String envJavaHome = firstNonBlank(env.get("ZS_JAVA_HOME"), env.get("JAVA_HOME"));
        if (envJavaHome != null) {
            Path normalized = Paths.get(envJavaHome).toAbsolutePath().normalize();
            validateJavaHome(normalized, "Environment JAVA_HOME");
            return new ResolvedValue(normalized.toString(), ValueSource.ENV);
        }

        String fromNwproj = trimToNull(nwprojJavaHome);
        if (fromNwproj != null) {
            return new ResolvedValue(fromNwproj, ValueSource.NWPROJ);
        }

        String sysJavaHome = trimToNull(javaHomeProperty);
        if (sysJavaHome != null) {
            Path normalized = Paths.get(sysJavaHome).toAbsolutePath().normalize();
            if (hasJavaBinary(normalized)) {
                return new ResolvedValue(normalized.toString(), ValueSource.DETECTED);
            }
        }

        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "Java home could not be resolved. Set javaHome explicitly or set JAVA_HOME.");
    }

    /**
     * Resolves Android build-tools with precedence: explicit flag -> {@code ZS_ANDROID_BUILD_TOOLS} or
     * newest version under {@code ANDROID_HOME}/{@code ANDROID_SDK_ROOT} -> {@code .nwproj} value
     * -> newest version under standard SDK paths.
     */
    public ResolvedValue resolveAndroidBuildTools(Path explicitBuildTools, String nwprojBuildTools)
            throws ZShieldException {
        if (explicitBuildTools != null) {
            return new ResolvedValue(explicitBuildTools.toAbsolutePath().normalize().toString(), ValueSource.FLAG);
        }

        String directEnv = trimToNull(env.get("ZS_ANDROID_BUILD_TOOLS"));
        if (directEnv != null) {
            return new ResolvedValue(Paths.get(directEnv).toAbsolutePath().normalize().toString(), ValueSource.ENV);
        }

        for (Path sdkRoot : envSdkRoots()) {
            String newest = newestVersionDir(sdkRoot.resolve("build-tools"));
            if (newest != null) {
                return new ResolvedValue(newest, ValueSource.ENV);
            }
        }

        String fromNwproj = trimToNull(nwprojBuildTools);
        if (fromNwproj != null) {
            return new ResolvedValue(fromNwproj, ValueSource.NWPROJ);
        }

        for (Path sdkRoot : standardSdkRoots) {
            String newest = newestVersionDir(sdkRoot.resolve("build-tools"));
            if (newest != null) {
                return new ResolvedValue(newest, ValueSource.DETECTED);
            }
        }

        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "Android build-tools could not be resolved. Set androidBuildTools explicitly or set ANDROID_HOME.");
    }

    /**
     * Resolves Android NDK with precedence: explicit flag -> {@code ZS_ANDROID_NDK} or
     * newest version under {@code ANDROID_HOME}/{@code ANDROID_SDK_ROOT} -> {@code .nwproj} value
     * -> newest version under standard SDK paths.
     */
    public ResolvedValue resolveAndroidNdk(Path explicitNdk, String nwprojNdk) throws ZShieldException {
        if (explicitNdk != null) {
            return new ResolvedValue(explicitNdk.toAbsolutePath().normalize().toString(), ValueSource.FLAG);
        }

        String directEnv = trimToNull(env.get("ZS_ANDROID_NDK"));
        if (directEnv != null) {
            return new ResolvedValue(Paths.get(directEnv).toAbsolutePath().normalize().toString(), ValueSource.ENV);
        }

        for (Path sdkRoot : envSdkRoots()) {
            String newest = findNdkUnderSdk(sdkRoot);
            if (newest != null) {
                return new ResolvedValue(newest, ValueSource.ENV);
            }
        }

        String fromNwproj = trimToNull(nwprojNdk);
        if (fromNwproj != null) {
            return new ResolvedValue(fromNwproj, ValueSource.NWPROJ);
        }

        for (Path sdkRoot : standardSdkRoots) {
            String newest = findNdkUnderSdk(sdkRoot);
            if (newest != null) {
                return new ResolvedValue(newest, ValueSource.DETECTED);
            }
        }

        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "Android NDK could not be resolved. Set androidNdk explicitly or set ANDROID_HOME.");
    }

    /**
     * Validates an explicit keystore path (no file extension restriction).
     */
    public ResolvedValue resolveExplicitKeystore(Path explicitKeystore) throws ZShieldException {
        if (explicitKeystore == null) {
            return null;
        }
        Path normalized = explicitKeystore.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Signing keystore does not exist: " + normalized);
        }
        return new ResolvedValue(normalized.toString(), ValueSource.FLAG);
    }

    private Path findInRoot(Path root, String label, List<String> searched) {
        Path direct = root.resolve("scp-tool").toAbsolutePath().normalize();
        searched.add(label + ": " + direct);
        if (isExecutableFile(direct)) {
            return direct;
        }
        Path bundle = root.resolve("Contents").resolve("MacOS").resolve("scp-tool").toAbsolutePath().normalize();
        searched.add(label + ": " + bundle);
        if (isExecutableFile(bundle)) {
            return bundle;
        }
        return null;
    }

    private boolean isExecutableFile(Path candidate) {
        if (!Files.isRegularFile(candidate)) {
            return false;
        }
        if (isWindows()) {
            return true;
        }
        return Files.isExecutable(candidate);
    }

    private void validateJavaHome(Path dir, String label) throws ZShieldException {
        if (!hasJavaBinary(dir)) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    label + " does not contain bin/java: " + dir);
        }
    }

    private boolean hasJavaBinary(Path javaHome) {
        if (!Files.isDirectory(javaHome)) {
            return false;
        }
        Path unixJava = javaHome.resolve("bin").resolve("java");
        Path winJava = javaHome.resolve("bin").resolve("java.exe");
        return Files.isRegularFile(unixJava) || Files.isRegularFile(winJava);
    }

    private List<Path> envSdkRoots() {
        Set<Path> roots = new LinkedHashSet<>();
        addIfPresent(roots, env.get("ANDROID_HOME"));
        addIfPresent(roots, env.get("ANDROID_SDK_ROOT"));
        return new ArrayList<>(roots);
    }

    private static String findNdkUnderSdk(Path sdkRoot) {
        String newest = newestVersionDir(sdkRoot.resolve("ndk"));
        if (newest != null) {
            return newest;
        }
        Path ndkBundle = sdkRoot.resolve("ndk-bundle");
        if (Files.isDirectory(ndkBundle)) {
            return ndkBundle.toAbsolutePath().normalize().toString();
        }
        return null;
    }

    private static String newestVersionDir(Path parent) {
        if (!Files.isDirectory(parent)) {
            return null;
        }
        try (Stream<Path> stream = Files.list(parent)) {
            return stream.filter(Files::isDirectory)
                    .max((a, b) -> new VersionKey(a.getFileName().toString())
                            .compareTo(new VersionKey(b.getFileName().toString())))
                    .map(p -> p.toAbsolutePath().normalize().toString())
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private boolean isWindows() {
        return osName.toLowerCase(Locale.ENGLISH).contains("win");
    }

    private static void addIfPresent(Set<Path> paths, String value) {
        String trimmed = trimToNull(value);
        if (trimmed != null) {
            paths.add(Paths.get(trimmed).toAbsolutePath().normalize());
        }
    }

    private static String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            String trimmed = trimToNull(v);
            if (trimmed != null) {
                return trimmed;
            }
        }
        return null;
    }

    public static List<Path> parsePathEnv(String pathEnv) {
        if (pathEnv == null || pathEnv.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<Path> result = new ArrayList<>();
        for (String entry : pathEnv.split(Pattern.quote(File.pathSeparator))) {
            String trimmed = trimToNull(entry);
            if (trimmed != null) {
                result.add(Paths.get(trimmed));
            }
        }
        return result;
    }

    public static List<Path> defaultStandardScpRoots() {
        List<Path> roots = new ArrayList<>();
        roots.add(Paths.get("/opt/zshield"));
        roots.add(Paths.get("/usr/local/zshield"));
        roots.add(Paths.get("/Applications/zShield.app/Contents/MacOS"));
        roots.add(Paths.get("/Applications/Zimperium zShield.app/Contents/MacOS"));
        return roots;
    }

    public static List<Path> defaultStandardSdkRoots() {
        List<Path> roots = new ArrayList<>();
        String userHome = System.getProperty("user.home");
        if (userHome != null && !userHome.trim().isEmpty()) {
            roots.add(Paths.get(userHome, "Library", "Android", "sdk"));
            roots.add(Paths.get(userHome, "Android", "Sdk"));
        }
        roots.add(Paths.get("/opt/android-sdk"));
        roots.add(Paths.get("/usr/local/android-sdk"));
        return roots;
    }

    private static final class VersionKey implements Comparable<VersionKey> {
        private final String value;

        private VersionKey(String value) {
            this.value = Objects.requireNonNull(value);
        }

        @Override
        public int compareTo(VersionKey other) {
            String[] left = value.split("[^0-9A-Za-z]+");
            String[] right = other.value.split("[^0-9A-Za-z]+");
            int max = Math.max(left.length, right.length);
            for (int i = 0; i < max; i++) {
                String l = i < left.length ? left[i] : "0";
                String r = i < right.length ? right[i] : "0";
                int cmp = comparePart(l, r);
                if (cmp != 0) {
                    return cmp;
                }
            }
            return value.compareTo(other.value);
        }

        private static int comparePart(String left, String right) {
            boolean leftNum = left.matches("\\d+");
            boolean rightNum = right.matches("\\d+");
            if (leftNum && rightNum) {
                return new BigInteger(left).compareTo(new BigInteger(right));
            }
            return left.compareToIgnoreCase(right);
        }
    }
}
