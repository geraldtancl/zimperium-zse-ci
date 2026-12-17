package com.zimperium.zshield.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class EngineExecutionTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testE1_dryRunWritesCopyAndDoesNotInvokeScpTool() throws Exception {
        assumePosix();
        Path logFile = temp.getRoot().toPath().resolve("invocations.log");
        Path fakeScp = createScript("scp-tool-e1",
                "#!/bin/sh\necho \"$1\" >> \"" + logFile.toAbsolutePath() + "\"\nexit 0\n");
        Path nwproj = writeAndroidNwproj("dry.nwproj", "out");

        ZShieldEngine engine = createEngine();
        ZShieldResult result = engine.run(ZShieldRequest.builder(nwproj)
                .scpToolPath(fakeScp)
                .dryRun(true)
                .build());

        assertTrue(result.isDryRun());
        assertTrue(Files.isRegularFile(result.getCopiedNwproj()));
        assertTrue(result.getStagedArtifacts().isEmpty());
        assertFalse("scp-tool must not be invoked during dry run", Files.exists(logFile));
    }

    @Test
    public void testE4_scpToolNonZeroExitStopsSequence() throws Exception {
        assumePosix();
        Path logFile = temp.getRoot().toPath().resolve("steps.log");
        Path fakeScp = createScript("scp-tool-e4",
                "#!/bin/sh\n"
                        + "echo \"$1\" >> \"" + logFile.toAbsolutePath() + "\"\n"
                        + "echo \"step:$1\"\n"
                        + "if [ \"$1\" = \"--analyze\" ]; then exit 1; fi\n"
                        + "exit 0\n");
        Path nwproj = writeAndroidNwproj("fail.nwproj", "out");

        List<String> streamedLines = new ArrayList<>();
        ZShieldEngine engine = createEngine();

        try {
            engine.run(ZShieldRequest.builder(nwproj)
                    .scpToolPath(fakeScp)
                    .outputDir(temp.newFolder("staged").toPath())
                    .logConsumer(streamedLines::add)
                    .build());
            fail("Expected TOOL_FAILURE when --analyze exits 1");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.TOOL_FAILURE, e.getCategory());
            assertEquals(4, e.getExitCode());
        }

        List<String> ranSteps = Files.readAllLines(logFile, StandardCharsets.UTF_8);
        assertEquals(Arrays.asList("--upgrade", "--prepare", "--analyze"), ranSteps);
        int reportAt = streamedLines.indexOf("[zShield] Resolution report:");
        int upgradeAt = streamedLines.indexOf("step:--upgrade");
        assertTrue("resolution report must be logged before scp-tool starts", reportAt >= 0 && reportAt < upgradeAt);
        assertTrue(streamedLines.contains("step:--prepare"));
        assertTrue(streamedLines.contains("step:--analyze"));
        assertFalse(streamedLines.contains("step:--protect"));
    }

    @Test
    public void testE5_emptyProtectedOutputFailsWithStagingFailure() throws Exception {
        assumePosix();
        Path fakeScp = createScript("scp-tool-e5", "#!/bin/sh\nexit 0\n");
        Path emptyOut = temp.newFolder("empty-protected-out").toPath();
        Path nwproj = writeAndroidNwproj("empty.nwproj", emptyOut.toString());

        ZShieldEngine engine = createEngine();
        try {
            engine.run(ZShieldRequest.builder(nwproj)
                    .scpToolPath(fakeScp)
                    .outputDir(temp.newFolder("staged-e5").toPath())
                    .build());
            fail("Expected STAGING_FAILURE when protectedOutput is empty");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.STAGING_FAILURE, e.getCategory());
            assertEquals(5, e.getExitCode());
        }
    }

    private ZShieldEngine createEngine() {
        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Linux", null);
        return new ZShieldEngine(detector, new ScpToolRunner(), new XcarchiveZipper("Linux"),
                Collections.emptyMap(), "Linux");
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
}
