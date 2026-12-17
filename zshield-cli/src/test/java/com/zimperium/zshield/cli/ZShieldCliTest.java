package com.zimperium.zshield.cli;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.zimperium.zshield.core.PathDetector;
import com.zimperium.zshield.core.ScpToolRunner;
import com.zimperium.zshield.core.XcarchiveZipper;
import com.zimperium.zshield.core.ZShieldEngine;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ZShieldCliTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testE2_usageErrorsReturnExitCode2() {
        ZShieldCli cli = createCli();

        // Missing --nwproj
        RunOutput missing = invoke(cli);
        assertEquals(2, missing.exitCode);
        assertTrue(missing.err.contains("--nwproj"));

        // Unknown flag
        RunOutput unknown = invoke(cli, "--nwproj", "a.nwproj", "--bogus-flag");
        assertEquals(2, unknown.exitCode);
        assertTrue(unknown.err.contains("--bogus-flag"));

        // Missing value for flag
        RunOutput noVal = invoke(cli, "--nwproj");
        assertEquals(2, noVal.exitCode);

        // Conflicting --no-sign and --signing-args
        RunOutput conflict = invoke(cli, "--nwproj", "a.nwproj", "--no-sign", "--signing-args", "--ks a.jks");
        assertEquals(2, conflict.exitCode);
        assertTrue(conflict.err.contains("--no-sign"));
    }

    @Test
    public void testE2_coreExceptionExitCodeMapping() throws Exception {
        assumePosix();
        ZShieldCli cli = createCli();

        // INVALID_INPUT -> exit 3 (missing nwproj file)
        Path missing = temp.getRoot().toPath().resolve("missing.nwproj");
        RunOutput invalid = invoke(cli, "--nwproj", missing.toString());
        assertEquals(3, invalid.exitCode);
        assertTrue(invalid.err.contains("INVALID_INPUT"));

        // TOOL_FAILURE -> exit 4
        Path failingScp = createScript("fail-scp", "#!/bin/sh\necho \"boom\"\nexit 1\n");
        Path nwproj = writeAndroidNwproj("fail.nwproj", temp.newFolder("out-fail").toString());
        RunOutput toolFail = invoke(cli, "--nwproj", nwproj.toString(), "--scp-tool", failingScp.toString());
        assertEquals(4, toolFail.exitCode);
        assertTrue(toolFail.err.contains("TOOL_FAILURE"));
        int reportAt = toolFail.out.indexOf("[zShield] Resolution report:");
        int toolAt = toolFail.out.indexOf("boom");
        assertTrue("resolution report must be printed before scp-tool output", reportAt >= 0 && reportAt < toolAt);

        // STAGING_FAILURE -> exit 5 (scp succeeds, protectedOutput empty)
        Path okScp = createScript("ok-scp", "#!/bin/sh\nexit 0\n");
        Path emptyOut = temp.newFolder("empty-out").toPath();
        Path nwprojEmpty = writeAndroidNwproj("empty.nwproj", emptyOut.toString());
        RunOutput stageFail = invoke(cli,
                "--nwproj", nwprojEmpty.toString(),
                "--scp-tool", okScp.toString(),
                "--output-dir", temp.newFolder("stage-empty").toString());
        assertEquals(5, stageFail.exitCode);
        assertTrue(stageFail.err.contains("STAGING_FAILURE"));
        assertTrue(stageFail.out.contains("[zShield] Resolution report:"));
    }

    @Test
    public void testE2_helpAndVersionReturnExitCode0() {
        ZShieldCli cli = createCli();

        RunOutput help = invoke(cli, "--help");
        assertEquals(0, help.exitCode);
        assertTrue(help.out.contains("Usage: zshield"));

        RunOutput version = invoke(cli, "--version");
        assertEquals(0, version.exitCode);
        assertTrue(version.out.contains(ZShieldCli.VERSION));
    }

    @Test
    public void testE3_streamingOutputAndResolutionReport() throws Exception {
        assumePosix();
        Path protectedOut = temp.newFolder("protected-e3").toPath();
        Path stagedOut = temp.newFolder("staged-e3").toPath();
        Path fakeScp = createScript("scp-e3",
                "#!/bin/sh\n"
                        + "echo \"STREAM_LINE:$1\"\n"
                        + "if [ \"$1\" = \"--protect\" ]; then\n"
                        + "  mkdir -p \"" + protectedOut.toAbsolutePath() + "\"\n"
                        + "  echo \"protected-apk\" > \"" + protectedOut.resolve("app-protected.apk").toAbsolutePath() + "\"\n"
                        + "fi\n"
                        + "exit 0\n");
        Path nwproj = writeAndroidNwproj("stream.nwproj", protectedOut.toString());

        ZShieldCli cli = createCli();
        RunOutput res = invoke(cli,
                "protect",
                "--nwproj=" + nwproj,
                "--scp-tool=" + fakeScp,
                "--output-dir=" + stagedOut);

        assertEquals(0, res.exitCode);
        assertTrue(res.out.contains("STREAM_LINE:--prepare"));
        assertTrue(res.out.contains("STREAM_LINE:--analyze"));
        assertTrue(res.out.contains("STREAM_LINE:--protect"));
        int reportAt = res.out.indexOf("[zShield] Resolution report:");
        int firstStepAt = res.out.indexOf("STREAM_LINE:--upgrade");
        assertTrue("resolution report must precede the first scp-tool step", reportAt >= 0 && reportAt < firstStepAt);
        assertTrue(res.out.contains("[NWPROJ]"));
        assertTrue(res.out.contains("[FLAG]"));
    }

    @Test
    public void testE3_secretsNeverAppearInCliOutput() throws Exception {
        Path ks = temp.newFile("release.jks").toPath();
        Path fakeScp = createScript("scp-sec", "#!/bin/sh\nexit 0\n");
        Path nwproj = writeAndroidNwproj("sec.nwproj", "out");

        ZShieldCli cli = createCli();
        RunOutput res = invoke(cli,
                "--nwproj", nwproj.toString(),
                "--scp-tool", fakeScp.toString(),
                "--keystore", ks.toString(),
                "--keystore-pass", "cli-super-secret-store",
                "--key-alias", "release",
                "--key-pass", "cli-super-secret-key",
                "--dry-run");

        assertEquals(0, res.exitCode);
        assertFalse(res.out.contains("cli-super-secret-store"));
        assertFalse(res.out.contains("cli-super-secret-key"));
        assertFalse(res.err.contains("cli-super-secret-store"));
        assertFalse(res.err.contains("cli-super-secret-key"));
        assertTrue(res.out.contains("keystorePass = *** [FLAG]"));
        assertTrue(res.out.contains("keyPass = *** [FLAG]"));
    }

    @Test
    public void testA5_outputDirFlagAndArtifactSummary() throws Exception {
        assumePosix();
        Path protectedOut = temp.newFolder("protected-a5").toPath();
        Path customOut = temp.newFolder("custom-artifacts").toPath();
        Path fakeScp = createScript("scp-a5",
                "#!/bin/sh\n"
                        + "if [ \"$1\" = \"--protect\" ]; then\n"
                        + "  mkdir -p \"" + protectedOut.resolve("release").toAbsolutePath() + "\"\n"
                        + "  echo \"apk\" > \"" + protectedOut.resolve("release/demo-protected.apk").toAbsolutePath() + "\"\n"
                        + "fi\n"
                        + "exit 0\n");
        Path nwproj = writeAndroidNwproj("a5.nwproj", protectedOut.toString());

        ZShieldCli cli = createCli();
        RunOutput textRes = invoke(cli,
                "--nwproj", nwproj.toString(),
                "--scp-tool", fakeScp.toString(),
                "-o", customOut.toString());

        assertEquals(0, textRes.exitCode);
        Path expectedStaged = customOut.resolve("release/demo-protected.apk").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(expectedStaged));
        assertTrue(textRes.out.contains("Staged artifacts (1):"));
        assertTrue(textRes.out.contains(expectedStaged.toString()));

        // Verify --json output mode as well
        RunOutput jsonRes = invoke(cli,
                "--nwproj", nwproj.toString(),
                "--scp-tool", fakeScp.toString(),
                "--output-dir", customOut.toString(),
                "--json");
        assertEquals(0, jsonRes.exitCode);
        assertTrue(jsonRes.out.contains("\"platform\": \"android\""));
        assertTrue(jsonRes.out.contains("\"stagedArtifacts\""));
        assertTrue(jsonRes.out.contains("demo-protected.apk"));
    }

    private ZShieldCli createCli() {
        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Linux", null);
        ZShieldEngine engine = new ZShieldEngine(
                detector, new ScpToolRunner(), new XcarchiveZipper("Linux"), Collections.emptyMap(), "Linux");
        return new ZShieldCli(engine);
    }

    private RunOutput invoke(ZShieldCli cli, String... args) {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int code = cli.run(
                args,
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8));
        return new RunOutput(
                code,
                outBuf.toString(StandardCharsets.UTF_8),
                errBuf.toString(StandardCharsets.UTF_8));
    }

    private Path writeAndroidNwproj(String name, String protectedOutput) throws Exception {
        Path path = temp.getRoot().toPath().resolve(name);
        Files.writeString(path,
                "<nw><platform type=\"android\"><sdk>/ndk</sdk></platform>"
                        + "<originalInput>app.apk</originalInput><javaHome>/jdk</javaHome>"
                        + "<androidBuildTools>/bt</androidBuildTools>"
                        + "<signingArgs>--ks release.jks</signingArgs>"
                        + "<protectedOutput>" + protectedOutput + "</protectedOutput></nw>",
                StandardCharsets.UTF_8);
        return path;
    }

    private Path createScript(String name, String body) throws Exception {
        Path path = temp.getRoot().toPath().resolve(name);
        Files.writeString(path, body, StandardCharsets.UTF_8);
        path.toFile().setExecutable(true);
        return path;
    }

    private static void assumePosix() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH);
        Assume.assumeFalse("Skipping POSIX shell script test on Windows", os.contains("win"));
    }

    private static final class RunOutput {
        final int exitCode;
        final String out;
        final String err;

        RunOutput(int exitCode, String out, String err) {
            this.exitCode = exitCode;
            this.out = out;
            this.err = err;
        }
    }
}
