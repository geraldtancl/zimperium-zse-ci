package io.jenkins.plugins.zimperium.zshield;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.Run;
import hudson.model.Slave;
import hudson.tasks.Builder;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.jvnet.hudson.test.JenkinsRule;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/**
 * Jenkins-level tests for {@link ZShieldBuilder}. These use a fake POSIX {@code scp-tool} script, so no
 * zShield installation or license is required.
 */
public class ZShieldBuilderTest {
    @Rule
    public JenkinsRule jenkins = new JenkinsRule();

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static final String PROTECTED_RELATIVE_APK = "release/app-protected.apk";

    @Test
    public void testI3_freestyleBuildDelegatesToCoreAndArchivesStagedArtifacts() throws Exception {
        assumePosix();
        Fixture fixture = new Fixture("i3");

        FreeStyleProject project = jenkins.createFreeStyleProject("zshield-i3");
        project.getBuildersList().add(fixture.builder());

        FreeStyleBuild build = jenkins.buildAndAssertSuccess(project);
        assertBuildLogAndArtifacts(build);
    }

    @Test
    public void testI3_configRoundTripKeepsNewAndLegacyFields() throws Exception {
        ZShieldBuilder original = new ZShieldBuilder();
        original.setPlatform("android");
        original.setNwprojPath("/work/app.nwproj");
        original.setApkPath("/work/app.apk");
        original.setScpToolPath("/opt/zshield/scp-tool");
        original.setNoSign(true);
        original.setKeystorePassEnvVar("ZS_KEYSTORE_PASS");
        original.setKeyPassEnvVar("ZS_KEY_PASS");

        FreeStyleProject project = jenkins.createFreeStyleProject("zshield-roundtrip");
        project.getBuildersList().add(original);
        project = jenkins.configRoundtrip(project);

        ZShieldBuilder restored = (ZShieldBuilder) project.getBuildersList().get(0);
        assertEquals("/work/app.nwproj", restored.getNwprojPath());
        assertEquals("/opt/zshield/scp-tool", restored.getScpToolPath());
        assertTrue(restored.isNoSign());
        assertEquals("ZS_KEYSTORE_PASS", restored.getKeystorePassEnvVar());
        assertEquals("ZS_KEY_PASS", restored.getKeyPassEnvVar());
    }

    @Test
    public void testI4_pipelineStepCompatibilityAndArtifacts() throws Exception {
        assumePosix();
        Fixture fixture = new Fixture("i4");

        WorkflowJob job = jenkins.createProject(WorkflowJob.class, "zshield-i4");
        job.setDefinition(new CpsFlowDefinition(
                "node {\n"
                        + "  zShieldProtection(platform: 'android',"
                        + " nwprojPath: '" + fixture.nwproj + "',"
                        + " apkPath: '" + fixture.apk + "',"
                        + " scpToolPath: '" + fixture.scpTool + "')\n"
                        + "}\n", true));

        WorkflowRun run = job.scheduleBuild2(0).get();
        jenkins.assertBuildStatusSuccess(run);
        assertBuildLogAndArtifacts(run);
    }

    @Test
    public void testI4b_remoteAgentExecutionStreamsLogsAndArchives() throws Exception {
        assumePosix();
        Fixture fixture = new Fixture("i4b");
        Slave agent = jenkins.createOnlineSlave();

        FreeStyleProject project = jenkins.createFreeStyleProject("zshield-i4b");
        project.setAssignedLabel(agent.getSelfLabel());
        project.getBuildersList().add(fixture.builder());

        FreeStyleBuild build = jenkins.buildAndAssertSuccess(project);
        assertBuildLogAndArtifacts(build);
    }

    private void assertBuildLogAndArtifacts(Run<?, ?> run) throws Exception {
        String log = JenkinsRule.getLog(run);
        assertTrue("core resolution report missing from log", log.contains("[zShield] Resolution report:"));
        assertTrue("streamed scp-tool step missing", log.contains("fake-scp:--upgrade"));
        assertTrue("streamed scp-tool step missing", log.contains("fake-scp:--protect"));

        List<String> artifacts = new ArrayList<>();
        for (Run.Artifact artifact : run.getArtifacts()) {
            artifacts.add(artifact.relativePath);
        }
        String expected = "zshield-android-artifacts/" + PROTECTED_RELATIVE_APK;
        assertTrue("expected archived artifact " + expected + " but got " + artifacts,
                artifacts.contains(expected));
        assertFalse("raw protectedOutput must not be archived directly",
                artifacts.stream().anyMatch(a -> a.startsWith("out/")));
    }

    private static void assumePosix() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH);
        Assume.assumeFalse("Skipping POSIX shell script test on Windows", os.contains("win"));
    }

    /**
     * Creates a project folder with an .nwproj, an .apk, and a fake scp-tool. The fake tool records each
     * step and creates the protected output at --protect, mirroring the real tool's layout.
     */
    private final class Fixture {
        final Path projectDir;
        final Path nwproj;
        final Path apk;
        final Path scpTool;

        Fixture(String name) throws Exception {
            projectDir = temp.newFolder(name).toPath();
            nwproj = projectDir.resolve("app.nwproj");
            apk = projectDir.resolve("app.apk");
            scpTool = projectDir.resolve("fake-scp");
            Files.write(apk, "unprotected".getBytes(StandardCharsets.UTF_8));
            Files.writeString(nwproj,
                    "<nw><platform type=\"android\"><sdk>/opt/ndk</sdk></platform>"
                            + "<originalInput>app.apk</originalInput>"
                            + "<javaHome>/opt/jdk</javaHome>"
                            + "<androidBuildTools>/opt/build-tools</androidBuildTools>"
                            + "<signingArgs>--ks release.jks</signingArgs>"
                            + "<protectedOutput>out</protectedOutput></nw>",
                    StandardCharsets.UTF_8);
            Files.writeString(scpTool,
                    "#!/bin/sh\n"
                            + "echo \"fake-scp:$1\"\n"
                            + "if [ \"$1\" = \"--protect\" ]; then\n"
                            + "  mkdir -p out/release\n"
                            + "  echo protected > out/" + PROTECTED_RELATIVE_APK + "\n"
                            + "fi\n"
                            + "exit 0\n",
                    StandardCharsets.UTF_8);
            File tool = scpTool.toFile();
            tool.setExecutable(true);
        }

        Builder builder() {
            ZShieldBuilder b = new ZShieldBuilder();
            b.setPlatform("android");
            b.setNwprojPath(nwproj.toString());
            b.setApkPath(apk.toString());
            b.setScpToolPath(scpTool.toString());
            return b;
        }
    }
}
