package com.zimperium.zshield.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class SigningArgsTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testSG1_defaultSignModeLeavesNwprojSigningArgsUntouched() throws Exception {
        Path nwproj = writeAndroidNwproj("app.apk", "--ks orig.jks --ks-pass env:ORIG_PASS");
        Path fakeScp = createExecutable("scp-tool");
        Map<String, String> env = Collections.singletonMap("ORIG_PASS", "super-secret-orig");

        ZShieldResult result = runDry(nwproj, fakeScp, env, ZShieldRequest.builder(nwproj).scpToolPath(fakeScp));
        String xml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(xml.contains("<signingArgs>--ks orig.jks --ks-pass env:ORIG_PASS</signingArgs>"));
    }

    @Test
    public void testSG2_noSignClearsSigningArgsAndRequiresNoPassword() throws Exception {
        Path nwproj = writeAndroidNwproj("app.apk", "--ks orig.jks --ks-pass env:MISSING_PASS");
        Path fakeScp = createExecutable("scp-tool");

        ZShieldResult result = runDry(nwproj, fakeScp, Collections.emptyMap(),
                ZShieldRequest.builder(nwproj).scpToolPath(fakeScp).signingMode(SigningMode.NO_SIGN));
        String xml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(xml.contains("<signingArgs></signingArgs>"));
    }

    @Test
    public void testSG3_emptySigningArgsInSignModeFails() throws Exception {
        Path nwproj = writeAndroidNwproj("app.apk", "");
        Path fakeScp = createExecutable("scp-tool");

        try {
            runDry(nwproj, fakeScp, Collections.emptyMap(), ZShieldRequest.builder(nwproj).scpToolPath(fakeScp));
            fail("Expected INVALID_INPUT for empty signingArgs in SIGN mode");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
        }
    }

    @Test
    public void testSG4_convenienceInputsGenerateApksignerStringForApk() throws Exception {
        Path nwproj = writeAndroidNwproj("app.apk", "--ks orig.jks");
        Path ks = writeFile("release.jks", "ks");
        Path fakeScp = createExecutable("scp-tool");

        ZShieldResult result = runDry(nwproj, fakeScp, Collections.emptyMap(),
                ZShieldRequest.builder(nwproj)
                        .scpToolPath(fakeScp)
                        .keystorePath(ks)
                        .keystorePass("store-secret")
                        .keyAlias("myalias")
                        .keyPass("key-secret"));

        String expected = "--ks " + ks.toAbsolutePath().normalize()
                + " --ks-pass env:ZS_KEYSTORE_PASS --ks-key-alias myalias --key-pass env:ZS_KEY_PASS";
        String xml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(xml.contains("<signingArgs>" + expected + "</signingArgs>"));
        assertFalse(xml.contains("store-secret"));
        assertFalse(xml.contains("key-secret"));
    }

    @Test
    public void testSG5_convenienceInputsGenerateJarsignerStringForAab() throws Exception {
        Path nwproj = writeAndroidNwproj("app.aab", "-keystore orig.jks");
        Path ks = writeFile("release.jks", "ks");
        Path fakeScp = createExecutable("scp-tool");

        ZShieldResult result = runDry(nwproj, fakeScp, Collections.emptyMap(),
                ZShieldRequest.builder(nwproj)
                        .scpToolPath(fakeScp)
                        .keystorePath(ks)
                        .keystorePass("store-secret")
                        .keyAlias("myalias")
                        .keyPass("key-secret"));

        String expected = "-keystore " + ks.toAbsolutePath().normalize()
                + " -storepass:env ZS_KEYSTORE_PASS myalias -keypass:env ZS_KEY_PASS";
        String xml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(xml.contains("<signingArgs>" + expected + "</signingArgs>"));
        assertFalse(xml.contains("store-secret"));
        assertFalse(xml.contains("key-secret"));
    }

    @Test
    public void testSG6_rawSigningArgsOverrideWinsOverConvenienceInputs() throws Exception {
        Path nwproj = writeAndroidNwproj("app.apk", "--ks orig.jks");
        Path ks = writeFile("ignored.jks", "ks");
        Path fakeScp = createExecutable("scp-tool");
        Map<String, String> env = Collections.singletonMap("CUSTOM_PASS", "val");

        ZShieldResult result = runDry(nwproj, fakeScp, env,
                ZShieldRequest.builder(nwproj)
                        .scpToolPath(fakeScp)
                        .keystorePath(ks)
                        .keystorePass("ignored-pass")
                        .keyAlias("ignored-alias")
                        .signingArgs("--ks /custom/raw.jks --ks-pass env:CUSTOM_PASS"));

        String xml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(xml.contains("<signingArgs>--ks /custom/raw.jks --ks-pass env:CUSTOM_PASS</signingArgs>"));
    }

    @Test
    public void testSG7_syntaxMismatchRejectedBothDirections() throws Exception {
        Path fakeScp = createExecutable("scp-tool");

        // apksigner syntax with .aab input -> rejected
        Path aabNwproj = writeAndroidNwproj("app.aab", "--ks release.jks");
        try {
            runDry(aabNwproj, fakeScp, Collections.emptyMap(),
                    ZShieldRequest.builder(aabNwproj).scpToolPath(fakeScp));
            fail("Expected INVALID_INPUT for apksigner syntax on .aab");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
        }

        // jarsigner syntax with .apk input -> rejected
        Path apkNwproj = writeAndroidNwproj("app.apk", "-keystore release.jks");
        try {
            runDry(apkNwproj, fakeScp, Collections.emptyMap(),
                    ZShieldRequest.builder(apkNwproj).scpToolPath(fakeScp));
            fail("Expected INVALID_INPUT for jarsigner syntax on .apk");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
        }
    }

    @Test
    public void testSG8_missingEnvVarNamedAndValueNeverPrinted() throws Exception {
        Path fakeScp = createExecutable("scp-tool");
        Map<String, String> env = new HashMap<>();
        env.put("PRESENT_SECRET", "top-secret-value-999");

        Path apkNwproj = writeAndroidNwproj("app.apk",
                "--ks release.jks --ks-pass env:PRESENT_SECRET --key-pass env:MISSING_KEY_PASS");
        try {
            runDry(apkNwproj, fakeScp, env, ZShieldRequest.builder(apkNwproj).scpToolPath(fakeScp));
            fail("Expected INVALID_INPUT for missing env var");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
            assertTrue(e.getMessage().contains("MISSING_KEY_PASS"));
            assertFalse(e.getMessage().contains("top-secret-value-999"));
        }

        // Also verify jarsigner -storepass:env form
        Path aabNwproj = writeAndroidNwproj("app.aab", "-keystore release.jks -storepass:env MISSING_AAB_PASS alias");
        try {
            runDry(aabNwproj, fakeScp, env, ZShieldRequest.builder(aabNwproj).scpToolPath(fakeScp));
            fail("Expected INVALID_INPUT for missing jarsigner env var");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
            assertTrue(e.getMessage().contains("MISSING_AAB_PASS"));
        }
    }

    @Test
    public void testSG9_secretsMaskedInReportAndCopy() throws Exception {
        Path nwproj = writeAndroidNwproj("app.apk", "--ks orig.jks");
        Path ks = writeFile("release.jks", "ks");
        Path fakeScp = createExecutable("scp-tool");

        ZShieldResult result = runDry(nwproj, fakeScp, Collections.emptyMap(),
                ZShieldRequest.builder(nwproj)
                        .scpToolPath(fakeScp)
                        .keystorePath(ks)
                        .keystorePass("ultra-secret-store-pw")
                        .keyAlias("release")
                        .keyPass("ultra-secret-key-pw"));

        String reportText = result.getResolutionReport().toString();
        String copyXml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);

        assertFalse(reportText.contains("ultra-secret-store-pw"));
        assertFalse(reportText.contains("ultra-secret-key-pw"));
        assertEquals(ResolutionReport.MASK, result.getResolutionReport().find("keystorePass").get().getValue());
        assertEquals(ResolutionReport.MASK, result.getResolutionReport().find("keyPass").get().getValue());
        assertFalse(copyXml.contains("ultra-secret-store-pw"));
        assertFalse(copyXml.contains("ultra-secret-key-pw"));
    }

    @Test
    public void testSG10_keystoreWithoutExtensionAccepted() throws Exception {
        Path nwproj = writeAndroidNwproj("app.apk", "--ks orig.jks");
        Path ksNoExt = writeFile("my_release_keystore", "ks");
        Path fakeScp = createExecutable("scp-tool");

        ZShieldResult result = runDry(nwproj, fakeScp, Collections.emptyMap(),
                ZShieldRequest.builder(nwproj)
                        .scpToolPath(fakeScp)
                        .keystorePath(ksNoExt));

        String xml = Files.readString(result.getCopiedNwproj(), StandardCharsets.UTF_8);
        assertTrue(xml.contains("--ks " + ksNoExt.toAbsolutePath().normalize()));
    }

    private ZShieldResult runDry(Path nwproj, Path fakeScp, Map<String, String> env, ZShieldRequest.Builder builder)
            throws Exception {
        PathDetector detector = new PathDetector(
                env, Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Linux", null);
        ZShieldEngine engine = new ZShieldEngine(
                detector, new ScpToolRunner(), new XcarchiveZipper("Linux"), env, "Linux");
        return engine.run(builder.dryRun(true).build());
    }

    private Path writeAndroidNwproj(String inputName, String signingArgs) throws Exception {
        String xml = "<nw><platform type=\"android\"><sdk>/ndk</sdk></platform>"
                + "<originalInput>" + inputName + "</originalInput>"
                + "<javaHome>/jdk</javaHome>"
                + "<androidBuildTools>/bt</androidBuildTools>"
                + "<signingArgs>" + signingArgs + "</signingArgs>"
                + "<protectedOutput>out</protectedOutput></nw>";
        return writeFile("proj-" + System.nanoTime() + ".nwproj", xml);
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
