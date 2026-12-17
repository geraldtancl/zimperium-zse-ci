package com.zimperium.zshield.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Orchestrates a complete zShield CI run: parses {@code .nwproj}, resolves tool and override paths,
 * validates signing and environment references, writes the {@code -ci.nwproj} copy, invokes {@code scp-tool},
 * and stages protected outputs.
 */
public final class ZShieldEngine {
    private static final Pattern ENV_VAR_EXPAND = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private final PathDetector pathDetector;
    private final ScpToolRunner scpToolRunner;
    private final XcarchiveZipper xcarchiveZipper;
    private final Map<String, String> env;
    private final String osName;

    /**
     * Creates an engine using the real host environment and default components.
     */
    public ZShieldEngine() {
        this(new PathDetector(), new ScpToolRunner(), new XcarchiveZipper(), System.getenv(),
                System.getProperty("os.name", ""));
    }

    /**
     * Creates an engine with injectable dependencies for testing.
     */
    public ZShieldEngine(
            PathDetector pathDetector,
            ScpToolRunner scpToolRunner,
            XcarchiveZipper xcarchiveZipper,
            Map<String, String> env,
            String osName) {
        this.pathDetector = Objects.requireNonNull(pathDetector, "pathDetector");
        this.scpToolRunner = Objects.requireNonNull(scpToolRunner, "scpToolRunner");
        this.xcarchiveZipper = Objects.requireNonNull(xcarchiveZipper, "xcarchiveZipper");
        this.env = env == null ? Collections.emptyMap() : new LinkedHashMap<>(env);
        this.osName = osName == null ? "" : osName;
    }

    /**
     * Executes the zShield protection workflow for the supplied request.
     *
     * @throws ZShieldException on invalid input, tool failure, or staging failure
     */
    public ZShieldResult run(ZShieldRequest request) throws ZShieldException {
        Objects.requireNonNull(request, "request");

        NwprojDocument doc = NwprojEditor.parse(request.getNwprojPath());
        Platform platform = doc.getPlatform();
        Path projectRoot = doc.getSourcePath().getParent();
        if (projectRoot == null) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Unable to determine project root for " + doc.getSourcePath());
        }

        if (platform == Platform.IOS && !isMacOs()) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "iOS protection requires macOS (detected OS: " + osName + ").");
        }

        List<ResolutionReport.Entry> reportEntries = new ArrayList<>();
        reportEntries.add(new ResolutionReport.Entry("platform", platform.getXmlValue(), ValueSource.NWPROJ, false));
        reportEntries.add(new ResolutionReport.Entry("nwproj", doc.getSourcePath().toString(), ValueSource.FLAG, false));

        PathDetector.ResolvedValue scpTool = pathDetector.resolveScpTool(request.getScpToolPath());
        reportEntries.add(new ResolutionReport.Entry("scpTool", scpTool.getValue(), scpTool.getSource(), false));

        Map<String, String> tagReplacements = new LinkedHashMap<>();
        Map<String, String> toolEnv = new LinkedHashMap<>(env);

        if (platform == Platform.ANDROID) {
            prepareAndroid(request, doc, reportEntries, tagReplacements, toolEnv);
        } else {
            prepareIos(request, doc, reportEntries, tagReplacements, toolEnv);
        }

        Path outputDir;
        ValueSource outputDirSource;
        if (request.getOutputDir() != null) {
            outputDir = request.getOutputDir().toAbsolutePath().normalize();
            outputDirSource = ValueSource.FLAG;
        } else {
            outputDir = projectRoot.resolve("zshield-output").toAbsolutePath().normalize();
            outputDirSource = ValueSource.DEFAULT;
        }
        reportEntries.add(new ResolutionReport.Entry("outputDir", outputDir.toString(), outputDirSource, false));

        Path copiedNwproj = NwprojEditor.writePatchedCopy(doc, tagReplacements);
        reportEntries.add(new ResolutionReport.Entry(
                "workingCopy", copiedNwproj.toAbsolutePath().normalize().toString(), ValueSource.DEFAULT, false));

        Path scpToolPath = Paths.get(scpTool.getValue());
        List<List<String>> scpCommands = ScpToolRunner.buildCommands(platform, scpToolPath, copiedNwproj);
        for (int i = 0; i < scpCommands.size(); i++) {
            reportEntries.add(new ResolutionReport.Entry(
                    "scpTool.step." + (i + 1),
                    String.join(" ", scpCommands.get(i)),
                    ValueSource.DEFAULT,
                    false));
        }

        ResolutionReport report = new ResolutionReport(reportEntries);
        logResolutionReport(request.getLogConsumer(), report);

        if (request.isDryRun()) {
            return new ZShieldResult(platform, doc.getSourcePath(), copiedNwproj, report,
                    Collections.emptyList(), true);
        }

        scpToolRunner.runSequence(
                platform,
                scpToolPath,
                copiedNwproj,
                projectRoot,
                toolEnv,
                request.getLogConsumer());

        List<Path> staged;
        if (platform == Platform.ANDROID) {
            String rawProtectedOutput = requireNonBlank(doc.getProtectedOutput(),
                    "The .nwproj does not define <protectedOutput> or <protectionOutput>.");
            Path protectedOutput = resolveRelative(projectRoot, expandEnv(rawProtectedOutput, toolEnv));
            staged = ArtifactStager.stageAndroid(protectedOutput, outputDir);
        } else {
            String rawProtectedRoot = requireNonBlank(doc.getProtectedRoot(),
                    "The .nwproj does not define <protectedRoot>.");
            Path protectedRoot = resolveRelative(projectRoot, expandEnv(rawProtectedRoot, toolEnv));
            staged = ArtifactStager.stageIos(protectedRoot, outputDir, xcarchiveZipper);
        }

        return new ZShieldResult(platform, doc.getSourcePath(), copiedNwproj, report, staged, false);
    }

    /**
     * Emits the masked resolution report before {@code scp-tool} starts, so a later step failure
     * still leaves the resolved settings in the log.
     */
    private static void logResolutionReport(Consumer<String> logConsumer, ResolutionReport report) {
        if (logConsumer == null) {
            return;
        }
        logConsumer.accept("[zShield] Resolution report:");
        for (ResolutionReport.Entry entry : report.getEntries()) {
            logConsumer.accept("  " + entry);
        }
    }

    private void prepareAndroid(
            ZShieldRequest request,
            NwprojDocument doc,
            List<ResolutionReport.Entry> reportEntries,
            Map<String, String> tagReplacements,
            Map<String, String> toolEnv) throws ZShieldException {

        // 1. APK / AAB input
        PathDetector.ResolvedValue apk = resolveApkInput(request.getApkPath(), doc.getOriginalInput());
        reportEntries.add(new ResolutionReport.Entry("apkPath", apk.getValue(), apk.getSource(), false));
        toolEnv.put("ZS_APK_PATH", apk.getValue());
        if (apk.getSource() != ValueSource.NWPROJ) {
            tagReplacements.put("originalInput", "@ZS_APK_PATH@");
        }

        // 2. Java home
        PathDetector.ResolvedValue javaHome = pathDetector.resolveJavaHome(request.getJavaHome(), doc.getJavaHome());
        reportEntries.add(new ResolutionReport.Entry("javaHome", javaHome.getValue(), javaHome.getSource(), false));
        toolEnv.put("ZS_JAVA_HOME", javaHome.getValue());
        if (javaHome.getSource() != ValueSource.NWPROJ) {
            tagReplacements.put("javaHome", "@ZS_JAVA_HOME@");
        }

        // 3. Android build-tools
        PathDetector.ResolvedValue buildTools = pathDetector.resolveAndroidBuildTools(
                request.getAndroidBuildTools(), doc.getAndroidBuildTools());
        reportEntries.add(new ResolutionReport.Entry(
                "androidBuildTools", buildTools.getValue(), buildTools.getSource(), false));
        toolEnv.put("ZS_ANDROID_BUILD_TOOLS", buildTools.getValue());
        if (buildTools.getSource() != ValueSource.NWPROJ) {
            tagReplacements.put("androidBuildTools", "@ZS_ANDROID_BUILD_TOOLS@");
        }

        // 4. Android NDK
        PathDetector.ResolvedValue ndk = pathDetector.resolveAndroidNdk(
                request.getAndroidNdk(), doc.getPlatformSdk());
        reportEntries.add(new ResolutionReport.Entry("androidNdk", ndk.getValue(), ndk.getSource(), false));
        toolEnv.put("ZS_ANDROID_NDK", ndk.getValue());
        if (ndk.getSource() != ValueSource.NWPROJ) {
            tagReplacements.put(NwprojEditor.DIRECT_PLATFORM_SDK_KEY, "@ZS_ANDROID_NDK@");
        }

        // 5. Keystore & convenience password env injection
        PathDetector.ResolvedValue keystore = pathDetector.resolveExplicitKeystore(request.getKeystorePath());
        Path resolvedKeystorePath = null;
        if (keystore != null) {
            resolvedKeystorePath = Paths.get(keystore.getValue());
            reportEntries.add(new ResolutionReport.Entry("keystore", keystore.getValue(), keystore.getSource(), false));
            toolEnv.put("ZS_KEYSTORE", keystore.getValue());
        }
        if (hasText(request.getKeystorePass())) {
            toolEnv.put(SigningArgsResolver.ENV_KEYSTORE_PASS, request.getKeystorePass());
            reportEntries.add(new ResolutionReport.Entry("keystorePass", request.getKeystorePass(), ValueSource.FLAG, true));
        }
        if (hasText(request.getKeyAlias())) {
            reportEntries.add(new ResolutionReport.Entry("keyAlias", request.getKeyAlias().trim(), ValueSource.FLAG, false));
        }
        if (hasText(request.getKeyPass())) {
            toolEnv.put(SigningArgsResolver.ENV_KEY_PASS, request.getKeyPass());
            reportEntries.add(new ResolutionReport.Entry("keyPass", request.getKeyPass(), ValueSource.FLAG, true));
        }

        // 6. Signing mode & signingArgs
        SigningMode mode = request.getSigningMode();
        ValueSource modeSource = mode == SigningMode.NO_SIGN ? ValueSource.FLAG : ValueSource.DEFAULT;
        reportEntries.add(new ResolutionReport.Entry("signingMode", mode.name(), modeSource, false));

        SigningArgsResolver.ResolvedSigning signing = SigningArgsResolver.resolve(
                mode,
                request.getSigningArgs(),
                resolvedKeystorePath,
                request.getKeystorePass(),
                request.getKeyAlias(),
                request.getKeyPass(),
                doc.getSigningArgs(),
                apk.getValue(),
                toolEnv);

        reportEntries.add(new ResolutionReport.Entry("signingArgs", signing.signingArgs, signing.source, false));
        for (String envRef : SigningArgsResolver.extractEnvReferences(signing.signingArgs)) {
            if (!SigningArgsResolver.ENV_KEYSTORE_PASS.equals(envRef)
                    && !SigningArgsResolver.ENV_KEY_PASS.equals(envRef)) {
                reportEntries.add(new ResolutionReport.Entry("env:" + envRef, toolEnv.get(envRef), ValueSource.ENV, true));
            }
        }
        if (signing.overridden) {
            tagReplacements.put("signingArgs", signing.signingArgs);
        }
    }

    private void prepareIos(
            ZShieldRequest request,
            NwprojDocument doc,
            List<ResolutionReport.Entry> reportEntries,
            Map<String, String> tagReplacements,
            Map<String, String> toolEnv) throws ZShieldException {

        PathDetector.ResolvedValue scheme = resolveStringSetting(
                request.getIosScheme(), env.get("ZS_IOS_BUILD_SCHEME"), doc.getBuildTarget(), "iosScheme / <buildTarget>");
        reportEntries.add(new ResolutionReport.Entry("iosScheme", scheme.getValue(), scheme.getSource(), false));
        toolEnv.put("ZS_IOS_BUILD_SCHEME", scheme.getValue());
        if (scheme.getSource() != ValueSource.NWPROJ) {
            tagReplacements.put("buildTarget", scheme.getValue());
        }

        PathDetector.ResolvedValue config = resolveStringSetting(
                request.getIosConfig(), env.get("ZS_IOS_BUILD_CONFIG"), doc.getBuildConfig(), "iosConfig / <buildConfig>");
        reportEntries.add(new ResolutionReport.Entry("iosConfig", config.getValue(), config.getSource(), false));
        toolEnv.put("ZS_IOS_BUILD_CONFIG", config.getValue());
        if (config.getSource() != ValueSource.NWPROJ) {
            tagReplacements.put("buildConfig", config.getValue());
        }
    }

    private PathDetector.ResolvedValue resolveApkInput(Path explicitApk, String nwprojOriginalInput)
            throws ZShieldException {
        if (explicitApk != null) {
            Path normalized = explicitApk.toAbsolutePath().normalize();
            validateAndroidInputFile(normalized);
            return new PathDetector.ResolvedValue(normalized.toString(), ValueSource.FLAG);
        }
        String envApk = trimToNull(env.get("ZS_APK_PATH"));
        if (envApk != null) {
            Path normalized = Paths.get(envApk).toAbsolutePath().normalize();
            validateAndroidInputFile(normalized);
            return new PathDetector.ResolvedValue(normalized.toString(), ValueSource.ENV);
        }
        String fromNwproj = trimToNull(nwprojOriginalInput);
        if (fromNwproj != null) {
            return new PathDetector.ResolvedValue(fromNwproj, ValueSource.NWPROJ);
        }
        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "Android input (.apk or .aab) is not specified in flags, ZS_APK_PATH, or <originalInput>.");
    }

    private static void validateAndroidInputFile(Path path) throws ZShieldException {
        String name = path.getFileName().toString().toLowerCase(Locale.ENGLISH);
        if (!Files.isRegularFile(path) || !(name.endsWith(".apk") || name.endsWith(".aab"))) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Android input does not exist or is not a .apk/.aab file: " + path);
        }
    }

    private static PathDetector.ResolvedValue resolveStringSetting(
            String flagValue, String envValue, String nwprojValue, String label) throws ZShieldException {
        if (hasText(flagValue)) {
            return new PathDetector.ResolvedValue(flagValue.trim(), ValueSource.FLAG);
        }
        if (hasText(envValue)) {
            return new PathDetector.ResolvedValue(envValue.trim(), ValueSource.ENV);
        }
        if (hasText(nwprojValue)) {
            return new PathDetector.ResolvedValue(nwprojValue.trim(), ValueSource.NWPROJ);
        }
        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "Required setting " + label + " is not defined.");
    }

    private boolean isMacOs() {
        return osName.toLowerCase(Locale.ENGLISH).contains("mac");
    }

    private static Path resolveRelative(Path base, String value) {
        Path p = Paths.get(value);
        return p.isAbsolute() ? p.normalize() : base.resolve(p).toAbsolutePath().normalize();
    }

    private static String expandEnv(String input, Map<String, String> env) {
        Matcher matcher = ENV_VAR_EXPAND.matcher(input);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String key = matcher.group(1);
            String val = env.get(key);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(val != null ? val : matcher.group(0)));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String requireNonBlank(String value, String message) throws ZShieldException {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT, message);
        }
        return trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
