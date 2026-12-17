package com.zimperium.zshield.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class OverridesAndReportTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static final String ANDROID_NWPROJ = "<?xml version=\"1.0\"?>\n"
            + "<nw>\n"
            + "  <platform type=\"android\">\n"
            + "    <nested><sdk>nested-sdk</sdk></nested>\n"
            + "    <sdk>/nwproj/ndk</sdk>\n"
            + "  </platform>\n"
            + "  <originalInput>/nwproj/app.apk</originalInput>\n"
            + "  <javaHome>/nwproj/jdk</javaHome>\n"
            + "  <androidBuildTools>/nwproj/build-tools</androidBuildTools>\n"
            + "  <signingArgs>--ks /nwproj/release.jks</signingArgs>\n"
            + "  <protectedOutput>out</protectedOutput>\n"
            + "</nw>\n";

    @Test
    public void testO1_noOverridesKeepsNwprojValuesUnchanged() throws Exception {
        Path nwproj = writeFile("app.nwproj", ANDROID_NWPROJ);
        Path fakeScp = createExecutable("scp-tool");

        ZShieldEngine engine = createEngine(Collections.emptyMap(), "Linux");
        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .dryRun(true)
                .build());

        String copyXml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertEquals(ANDROID_NWPROJ, copyXml);
        assertTrue(copyXml.contains("<originalInput>/nwproj/app.apk</originalInput>"));
        assertTrue(copyXml.contains("<javaHome>/nwproj/jdk</javaHome>"));
        assertTrue(copyXml.contains("<androidBuildTools>/nwproj/build-tools</androidBuildTools>"));
        assertTrue(copyXml.contains("<sdk>/nwproj/ndk</sdk>"));
        assertTrue(copyXml.contains("<signingArgs>--ks /nwproj/release.jks</signingArgs>"));
    }

    @Test
    public void testO2_apkOverrideOnlyChangesOriginalInput() throws Exception {
        Path nwproj = writeFile("app.nwproj", ANDROID_NWPROJ);
        Path apk = writeFile("new.apk", "apk");
        Path fakeScp = createExecutable("scp-tool");

        ZShieldEngine engine = createEngine(Collections.emptyMap(), "Linux");
        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .apkPath(apk)
                .dryRun(true)
                .build());

        String copyXml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(copyXml.contains("<originalInput>@ZS_APK_PATH@</originalInput>"));
        assertTrue(copyXml.contains("<javaHome>/nwproj/jdk</javaHome>"));
        assertTrue(copyXml.contains("<androidBuildTools>/nwproj/build-tools</androidBuildTools>"));
        assertTrue(copyXml.contains("<sdk>/nwproj/ndk</sdk>"));
        assertTrue(copyXml.contains("<signingArgs>--ks /nwproj/release.jks</signingArgs>"));
    }

    @Test
    public void testO3_allAndroidOverrides() throws Exception {
        Path nwproj = writeFile("app.nwproj", ANDROID_NWPROJ);
        Path apk = writeFile("override.apk", "apk");
        Path fakeJdk = createFakeJdk("jdk17");
        Path fakeBt = temp.newFolder("bt-35").toPath();
        Path fakeNdk = temp.newFolder("ndk-27").toPath();
        Path fakeScp = createExecutable("scp-tool");

        ZShieldEngine engine = createEngine(Collections.emptyMap(), "Linux");
        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .apkPath(apk)
                .javaHome(fakeJdk)
                .androidBuildTools(fakeBt)
                .androidNdk(fakeNdk)
                .signingArgs("--ks /override/key.jks")
                .dryRun(true)
                .build());

        String copyXml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(copyXml.contains("<originalInput>@ZS_APK_PATH@</originalInput>"));
        assertTrue(copyXml.contains("<javaHome>@ZS_JAVA_HOME@</javaHome>"));
        assertTrue(copyXml.contains("<androidBuildTools>@ZS_ANDROID_BUILD_TOOLS@</androidBuildTools>"));
        assertTrue(copyXml.contains("<sdk>@ZS_ANDROID_NDK@</sdk>"));
        assertTrue(copyXml.contains("<nested><sdk>nested-sdk</sdk></nested>"));
        assertTrue(copyXml.contains("<signingArgs>--ks /override/key.jks</signingArgs>"));
    }

    @Test
    public void testO4_iosSchemeAndConfigOverrideAndOmittedKeepsValue() throws Exception {
        String iosXml = "<nw><platform type=\"ios\">"
                + "<buildTarget>DefaultScheme</buildTarget>"
                + "<buildConfig>Debug</buildConfig>"
                + "<protectedRoot>out</protectedRoot>"
                + "</platform></nw>";
        Path nwproj = writeFile("ios.nwproj", iosXml);
        Path fakeScp = createExecutable("scp-tool");

        ZShieldEngine engine = createEngine(Collections.emptyMap(), "Mac OS X");
        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .iosScheme("ProductionScheme")
                .dryRun(true)
                .build());

        String copyXml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(copyXml.contains("<buildTarget>ProductionScheme</buildTarget>"));
        assertTrue(copyXml.contains("<buildConfig>Debug</buildConfig>"));
        assertEquals(ValueSource.FLAG, result.getResolutionReport().find("iosScheme").get().getSource());
        assertEquals(ValueSource.NWPROJ, result.getResolutionReport().find("iosConfig").get().getSource());
    }

    @Test
    public void testO5_precedenceFlagOverEnvOverNwproj() throws Exception {
        Path nwproj = writeFile("app.nwproj", ANDROID_NWPROJ);
        Path envJdk = createFakeJdk("env-jdk");
        Path flagJdk = createFakeJdk("flag-jdk");
        Path fakeScp = createExecutable("scp-tool");

        Map<String, String> env = new HashMap<>();
        env.put("JAVA_HOME", envJdk.toString());

        ZShieldEngine engine = createEngine(env, "Linux");

        // Env beats nwproj
        ZShieldResult envResult = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .dryRun(true)
                .build());
        ResolutionReport.Entry envEntry = envResult.getResolutionReport().find("javaHome").get();
        assertEquals(envJdk.toAbsolutePath().normalize().toString(), envEntry.getValue());
        assertEquals(ValueSource.ENV, envEntry.getSource());

        // Flag beats env
        ZShieldResult flagResult = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .javaHome(flagJdk)
                .dryRun(true)
                .build());
        ResolutionReport.Entry flagEntry = flagResult.getResolutionReport().find("javaHome").get();
        assertEquals(flagJdk.toAbsolutePath().normalize().toString(), flagEntry.getValue());
        assertEquals(ValueSource.FLAG, flagEntry.getSource());
    }

    @Test
    public void testO6_resolutionReportContainsEverySettingWithSource() throws Exception {
        Path nwproj = writeFile("app.nwproj", ANDROID_NWPROJ);
        Path fakeScp = createExecutable("scp-tool");
        Path keystore = writeFile("release.jks", "ks");

        ZShieldEngine engine = createEngine(Collections.emptyMap(), "Linux");
        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .keystorePath(keystore)
                .keystorePass("super-secret-store-pass")
                .keyAlias("release")
                .keyPass("super-secret-key-pass")
                .dryRun(true)
                .build());

        ResolutionReport report = result.getResolutionReport();
        String[] expectedKeys = {
                "platform", "nwproj", "scpTool", "apkPath", "javaHome",
                "androidBuildTools", "androidNdk", "keystore", "keystorePass",
                "keyAlias", "keyPass", "signingMode", "signingArgs",
                "outputDir", "workingCopy",
                "scpTool.step.1", "scpTool.step.2", "scpTool.step.3", "scpTool.step.4"
        };
        for (String key : expectedKeys) {
            assertTrue("Missing report entry: " + key, report.find(key).isPresent());
            assertTrue("Entry missing source: " + key, report.find(key).get().getSource() != null);
        }

        Path expectedDefaultOut = nwproj.getParent().resolve("zshield-output").toAbsolutePath().normalize();
        ResolutionReport.Entry outputDirEntry = report.find("outputDir").get();
        assertEquals(expectedDefaultOut.toString(), outputDirEntry.getValue());
        assertEquals(ValueSource.DEFAULT, outputDirEntry.getSource());

        ResolutionReport.Entry workingCopyEntry = report.find("workingCopy").get();
        assertEquals(result.getCopiedNwproj().toAbsolutePath().normalize().toString(), workingCopyEntry.getValue());
        assertEquals(ValueSource.DEFAULT, workingCopyEntry.getSource());

        String copiedPath = result.getCopiedNwproj().toString();
        String scpPath = fakeScp.toAbsolutePath().normalize().toString();
        assertEquals(scpPath + " --upgrade " + copiedPath, report.find("scpTool.step.1").get().getValue());
        assertEquals(scpPath + " --prepare " + copiedPath, report.find("scpTool.step.2").get().getValue());
        assertEquals(scpPath + " --analyze " + copiedPath, report.find("scpTool.step.3").get().getValue());
        assertEquals(scpPath + " --protect " + copiedPath, report.find("scpTool.step.4").get().getValue());

        String reportText = report.toString();
        assertTrue(reportText.contains("[NWPROJ]"));
        assertTrue(reportText.contains("[FLAG]"));
        assertTrue(reportText.contains("[DEFAULT]"));
        assertTrue("Secret must never appear in report", !reportText.contains("super-secret-store-pass"));
        assertTrue("Secret must never appear in report", !reportText.contains("super-secret-key-pass"));
    }

    @Test
    public void testO6_outputDirFlagAndDefaultSources() throws Exception {
        Path nwproj = writeFile("app.nwproj", ANDROID_NWPROJ);
        Path fakeScp = createExecutable("scp-tool");
        Path customOut = temp.getRoot().toPath().resolve("custom-out");

        ZShieldEngine engine = createEngine(Collections.emptyMap(), "Linux");

        ZShieldResult defaultResult = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .dryRun(true)
                .build());
        ResolutionReport.Entry defaultOut = defaultResult.getResolutionReport().find("outputDir").get();
        assertEquals(
                nwproj.getParent().resolve("zshield-output").toAbsolutePath().normalize().toString(),
                defaultOut.getValue());
        assertEquals(ValueSource.DEFAULT, defaultOut.getSource());

        ZShieldResult flagResult = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .outputDir(customOut)
                .dryRun(true)
                .build());
        ResolutionReport.Entry flagOut = flagResult.getResolutionReport().find("outputDir").get();
        assertEquals(customOut.toAbsolutePath().normalize().toString(), flagOut.getValue());
        assertEquals(ValueSource.FLAG, flagOut.getSource());
    }

    private ZShieldEngine createEngine(Map<String, String> env, String osName) {
        PathDetector detector = new PathDetector(
                env, Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), osName, null);
        return new ZShieldEngine(detector, new ScpToolRunner(), new XcarchiveZipper(osName), env, osName);
    }

    private Path createFakeJdk(String name) throws Exception {
        Path jdk = temp.newFolder(name).toPath();
        Path javaBin = jdk.resolve("bin").resolve("java");
        Files.createDirectories(javaBin.getParent());
        Files.writeString(javaBin, "#!/bin/sh\n", StandardCharsets.UTF_8);
        return jdk;
    }

    private Path writeFile(String name, String content) throws Exception {
        Path path = temp.getRoot().toPath().resolve(name);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }

    private Path createExecutable(String name) throws Exception {
        Path path = writeFile(name, "#!/bin/sh\nexit 0\n");
        path.toFile().setExecutable(true);
        return path;
    }
}
