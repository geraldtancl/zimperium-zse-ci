package com.zimperium.zshield.core;

import static org.junit.Assert.assertEquals;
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

public class PathDetectorTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testS1_scpToolExplicitFlag() throws Exception {
        Path tool = createExecutable(temp.newFolder("explicit").toPath().resolve("scp-tool"));
        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Mac OS X", null);

        PathDetector.ResolvedValue resolved = detector.resolveScpTool(tool);
        assertEquals(tool.toAbsolutePath().normalize().toString(), resolved.getValue());
        assertEquals(ValueSource.FLAG, resolved.getSource());
    }

    @Test
    public void testS2_scpToolFromEnvVar() throws Exception {
        Path tool = createExecutable(temp.newFolder("envtool").toPath().resolve("scp-tool"));
        Map<String, String> env = new HashMap<>();
        env.put("ZSHIELD_SCP_TOOL", tool.toString());

        PathDetector detector = new PathDetector(
                env, Collections.emptyList(), null,
                Collections.emptyList(), Collections.emptyList(), "Mac OS X", null);

        PathDetector.ResolvedValue resolved = detector.resolveScpTool(null);
        assertEquals(tool.toAbsolutePath().normalize().toString(), resolved.getValue());
        assertEquals(ValueSource.ENV, resolved.getSource());
    }

    @Test
    public void testS3_scpToolFromPath() throws Exception {
        Path pathDir = temp.newFolder("bin").toPath();
        Path tool = createExecutable(pathDir.resolve("scp-tool"));

        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.singletonList(pathDir), null,
                Collections.emptyList(), Collections.emptyList(), "Mac OS X", null);

        PathDetector.ResolvedValue resolved = detector.resolveScpTool(null);
        assertEquals(tool.toAbsolutePath().normalize().toString(), resolved.getValue());
        assertEquals(ValueSource.DETECTED, resolved.getSource());
    }

    @Test
    public void testS4_scpToolFromMountedVolume() throws Exception {
        Path volumes = temp.newFolder("Volumes").toPath();
        Path tool = createExecutable(volumes
                .resolve("zShield-5.10")
                .resolve("zShield 5.10.app")
                .resolve("Contents")
                .resolve("MacOS")
                .resolve("scp-tool"));

        PathDetector detector = new PathDetector(
                Collections.emptyMap(), Collections.emptyList(), volumes,
                Collections.emptyList(), Collections.emptyList(), "Mac OS X", null);

        PathDetector.ResolvedValue resolved = detector.resolveScpTool(null);
        assertEquals(tool.toAbsolutePath().normalize().toString(), resolved.getValue());
        assertEquals(ValueSource.DETECTED, resolved.getSource());
    }

    @Test
    public void testS5_scpToolNotFoundListsSearchedLocations() throws Exception {
        Path emptyPath = temp.newFolder("empty-path").toPath();
        Path emptyStd = temp.newFolder("empty-std").toPath();
        Path missingVolumes = temp.getRoot().toPath().resolve("missing-volumes");

        PathDetector detector = new PathDetector(
                Collections.emptyMap(),
                Collections.singletonList(emptyPath),
                missingVolumes,
                Collections.singletonList(emptyStd),
                Collections.emptyList(),
                "Mac OS X",
                null);

        try {
            detector.resolveScpTool(null);
            fail("Expected ZShieldException when scp-tool is not found");
        } catch (ZShieldException e) {
            assertEquals(ZShieldException.Category.INVALID_INPUT, e.getCategory());
            assertTrue(e.getMessage().contains(emptyPath.toString()));
            assertTrue(e.getMessage().contains(emptyStd.toString()));
            assertTrue(e.getMessage().contains(missingVolumes.toString()));
        }
    }

    private Path createExecutable(Path path) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, "#!/bin/sh\nexit 0\n", StandardCharsets.UTF_8);
        path.toFile().setExecutable(true);
        return path;
    }
}
