package com.zimperium.zshield.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PlatformAndNwprojTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testP1_deriveAndroidPlatform() throws Exception {
        Path nwproj = writeFile("android.nwproj",
                "<nw><platform type=\"android\"><sdk>/ndk</sdk></platform></nw>");
        NwprojDocument doc = NwprojEditor.parse(nwproj);
        assertEquals(Platform.ANDROID, doc.getPlatform());
    }

    @Test
    public void testP1_deriveIosPlatform() throws Exception {
        Path nwproj = writeFile("ios.nwproj",
                "<nw><platform type=\"ios\"><buildTarget>App</buildTarget><buildConfig>Release</buildConfig>"
                        + "<protectedRoot>out</protectedRoot></platform></nw>");
        NwprojDocument doc = NwprojEditor.parse(nwproj);
        assertEquals(Platform.IOS, doc.getPlatform());
    }

    @Test
    public void testP2_invalidXmlAndDtdRejected() throws Exception {
        Path malformed = writeFile("bad.nwproj", "<nw><platform type=\"android\">");
        try {
            NwprojEditor.parse(malformed);
            fail("Expected ZShieldException for malformed XML");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
        }

        Path xxe = writeFile("xxe.nwproj",
                "<?xml version=\"1.0\"?>\n<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>\n"
                        + "<nw><platform type=\"android\">&xxe;</platform></nw>");
        try {
            NwprojEditor.parse(xxe);
            fail("Expected ZShieldException for DOCTYPE/XXE");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
        }
    }

    @Test
    public void testP3_missingNwprojFile() {
        Path missing = temp.getRoot().toPath().resolve("does-not-exist.nwproj");
        try {
            NwprojEditor.parse(missing);
            fail("Expected ZShieldException for missing file");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
        }
    }

    @Test
    public void testP4_unknownPlatform() throws Exception {
        Path unknown = writeFile("unknown.nwproj",
                "<nw><platform type=\"windows\"></platform></nw>");
        try {
            NwprojEditor.parse(unknown);
            fail("Expected ZShieldException for unknown platform");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
        }
    }

    @Test
    public void testP5_iosOnNonMacOsRejected() throws Exception {
        Path nwproj = writeFile("ios.nwproj",
                "<nw><platform type=\"ios\"><buildTarget>App</buildTarget><buildConfig>Release</buildConfig>"
                        + "<protectedRoot>out</protectedRoot></platform></nw>");
        Path fakeScp = createExecutable("scp-tool");
        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Linux", null);
        ZShieldEngine engine = new ZShieldEngine(
                detector, new ScpToolRunner(), new XcarchiveZipper("Linux"), Collections.emptyMap(), "Linux");

        ZShieldRequest request = ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .dryRun(true)
                .build();

        try {
            engine.run(request);
            fail("Expected ZShieldException for iOS on Linux");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
            assertTrue(e.getMessage().toLowerCase().contains("macos"));
        }
    }

    @Test
    public void testF1_sourceNwprojAndSourceApkByteForByteUnchanged() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<nw>\n"
                + "  <platform type=\"android\">\n"
                + "    <sdk>/opt/ndk</sdk>\n"
                + "  </platform>\n"
                + "  <originalInput>orig.apk</originalInput>\n"
                + "  <javaHome>/opt/jdk</javaHome>\n"
                + "  <androidBuildTools>/opt/bt</androidBuildTools>\n"
                + "  <signingArgs>--ks release.jks</signingArgs>\n"
                + "  <protectedOutput>out</protectedOutput>\n"
                + "</nw>\n";
        Path nwproj = writeFile("sample.nwproj", xml);
        Path apk = writeFile("app-release.apk", "FAKE-APK-BINARY-BYTES-123456");
        byte[] origNwprojBytes = Files.readAllBytes(nwproj);
        byte[] origApkBytes = Files.readAllBytes(apk);

        Path fakeScp = createExecutable("scp-tool");
        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Linux", null);
        ZShieldEngine engine = new ZShieldEngine(
                detector, new ScpToolRunner(), new XcarchiveZipper("Linux"), Collections.emptyMap(), "Linux");

        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .apkPath(apk)
                .dryRun(true)
                .build());

        assertArrayEquals(origNwprojBytes, Files.readAllBytes(nwproj));
        assertArrayEquals(origApkBytes, Files.readAllBytes(apk));
        assertFalse(result.getCopiedNwproj().equals(nwproj));
    }

    @Test
    public void testF2_commentsAndUntouchedXmlIdentical() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!-- Top header comment with special formatting -->\n"
                + "<nw attr=\"keep\">\n"
                + "  <!-- Nested platform comment -->\n"
                + "  <platform type=\"android\">\n"
                + "    <nested><sdk>nested-keep</sdk></nested>\n"
                + "    <sdk>/opt/ndk</sdk>\n"
                + "  </platform>\n"
                + "  <originalInput>orig.apk</originalInput>\n"
                + "  <javaHome>/opt/jdk</javaHome>\n"
                + "  <androidBuildTools>/opt/bt</androidBuildTools>\n"
                + "  <signingArgs>--ks release.jks</signingArgs>\n"
                + "  <protectedOutput>out</protectedOutput>\n"
                + "  <!-- Trailing comment -->\n"
                + "</nw>\n";
        Path nwproj = writeFile("comments.nwproj", xml);
        Path apk = writeFile("override.apk", "apk");
        Path fakeScp = createExecutable("scp-tool");

        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Linux", null);
        ZShieldEngine engine = new ZShieldEngine(
                detector, new ScpToolRunner(), new XcarchiveZipper("Linux"), Collections.emptyMap(), "Linux");

        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .apkPath(apk)
                .dryRun(true)
                .build());

        String expected = xml.replace("<originalInput>orig.apk</originalInput>",
                "<originalInput>@ZS_APK_PATH@</originalInput>");
        assertEquals(expected, Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8));
    }

    @Test
    public void testF3_ciCopyWrittenBesideSource() throws Exception {
        Path subDir = temp.newFolder("nested", "project").toPath();
        Path nwproj = subDir.resolve("rootbeer.nwproj");
        Files.writeString(nwproj,
                "<nw><platform type=\"android\"><sdk>/ndk</sdk></platform>"
                        + "<originalInput>app.apk</originalInput><javaHome>/jdk</javaHome>"
                        + "<androidBuildTools>/bt</androidBuildTools>"
                        + "<signingArgs>--ks release.jks</signingArgs>"
                        + "<protectedOutput>out</protectedOutput></nw>",
                StandardCharsets.UTF_8);
        Path fakeScp = createExecutable("scp-tool");

        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Linux", null);
        ZShieldEngine engine = new ZShieldEngine(
                detector, new ScpToolRunner(), new XcarchiveZipper("Linux"), Collections.emptyMap(), "Linux");

        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .dryRun(true)
                .build());

        Path expectedCopy = subDir.resolve("rootbeer-ci.nwproj");
        assertEquals(expectedCopy.toAbsolutePath().normalize(), result.getCopiedNwproj());
        assertTrue(Files.isRegularFile(expectedCopy));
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
