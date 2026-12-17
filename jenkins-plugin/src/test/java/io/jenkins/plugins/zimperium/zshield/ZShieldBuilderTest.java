package io.jenkins.plugins.zimperium.zshield;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.Slave;
import hudson.tasks.Builder;
import java.io.ByteArrayInputStream;
import java.io.File;
import javax.xml.transform.stream.StreamSource;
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

    @Test
    public void testI3_legacyV1JobXmlLoadsWithoutError() throws Exception {
        String legacyXml = "<?xml version='1.1' encoding='UTF-8'?>\n"
                + "<project>\n"
                + "  <builders>\n"
                + "    <io.jenkins.plugins.zimperium.zshield.ZShieldBuilder>\n"
                + "      <platform>android</platform>\n"
                + "      <apkPath>app/build/app.apk</apkPath>\n"
                + "      <nwprojPath>rootbeer.nwproj</nwprojPath>\n"
                + "      <scpToolPath>/opt/zshield/scp-tool</scpToolPath>\n"
                + "      <artifactPattern>shielding/**/*.apk</artifactPattern>\n"
                + "    </io.jenkins.plugins.zimperium.zshield.ZShieldBuilder>\n"
                + "  </builders>\n"
                + "</project>\n";

        FreeStyleProject project = jenkins.createFreeStyleProject("zshield-legacy-v1");
        project.updateByXml(new StreamSource(new ByteArrayInputStream(legacyXml.getBytes(StandardCharsets.UTF_8))));

        ZShieldBuilder loaded = (ZShieldBuilder) project.getBuildersList().get(0);
        assertEquals("android", loaded.getPlatform());
        assertEquals("app/build/app.apk", loaded.getApkPath());
        assertEquals("rootbeer.nwproj", loaded.getNwprojPath());
        assertEquals("/opt/zshield/scp-tool", loaded.getScpToolPath());
        assertEquals("shielding/**/*.apk", loaded.getArtifactPattern());
    }

    @Test
    public void testI3_signingPasswordsFromEnvAreMaskedInConsoleAndXml() throws Exception {
        assumePosix();
        Fixture fixture = new Fixture("i3-secrets");
        Path ks = fixture.projectDir.resolve("release_keystore");
        Files.writeString(ks, "keystore-bytes", StandardCharsets.UTF_8);

        WorkflowJob job = jenkins.createProject(WorkflowJob.class, "zshield-secrets");
        job.setDefinition(new CpsFlowDefinition(
                "node {\n"
                        + "  withEnv(['MY_STORE_PASS=ultra-secret-store-99', 'MY_KEY_PASS=ultra-secret-key-88']) {\n"
                        + "    zShieldProtection(platform: 'android',"
                        + " nwprojPath: '" + fixture.nwproj + "',"
                        + " apkPath: '" + fixture.apk + "',"
                        + " scpToolPath: '" + fixture.scpTool + "',"
                        + " keystorePath: '" + ks + "',"
                        + " keyAlias: 'release',"
                        + " keystorePassEnvVar: 'MY_STORE_PASS',"
                        + " keyPassEnvVar: 'MY_KEY_PASS')\n"
                        + "  }\n"
                        + "}\n", true));

        WorkflowRun run = job.scheduleBuild2(0).get();
        jenkins.assertBuildStatusSuccess(run);
        String log = JenkinsRule.getLog(run);
        assertFalse("keystore password leaked to console", log.contains("ultra-secret-store-99"));
        assertFalse("key password leaked to console", log.contains("ultra-secret-key-88"));
        assertTrue(log.contains("keystorePass = *** [FLAG]"));
        assertTrue(log.contains("keyPass = *** [FLAG]"));

        String ciXml = Files.readString(fixture.projectDir.resolve("app-ci.nwproj"), StandardCharsets.UTF_8);
        assertFalse("keystore password leaked to -ci.nwproj", ciXml.contains("ultra-secret-store-99"));
        assertFalse("key password leaked to -ci.nwproj", ciXml.contains("ultra-secret-key-88"));
        assertTrue(ciXml.contains("env:ZS_KEYSTORE_PASS"));
        assertTrue(ciXml.contains("env:ZS_KEY_PASS"));
    }

    @Test
    public void testI3_toolFailureAbortsBuildWithClearMessage() throws Exception {
        assumePosix();
        Fixture fixture = new Fixture("i3-fail");
        Files.writeString(fixture.scpTool,
                "#!/bin/sh\necho \"failing-step:$1\"\nif [ \"$1\" = \"--analyze\" ]; then exit 1; fi\nexit 0\n",
                StandardCharsets.UTF_8);
        fixture.scpTool.toFile().setExecutable(true);

        FreeStyleProject project = jenkins.createFreeStyleProject("zshield-fail");
        project.getBuildersList().add(fixture.builder());

        FreeStyleBuild build = jenkins.assertBuildStatus(Result.FAILURE, project.scheduleBuild2(0));
        String log = JenkinsRule.getLog(build);
        assertTrue(log.contains("TOOL_FAILURE"));
        assertTrue(log.contains("exit 4"));
        int reportAt = log.indexOf("[zShield] Resolution report:");
        int firstStepAt = log.indexOf("failing-step:--upgrade");
        assertTrue("resolution report must be logged before scp-tool starts", reportAt >= 0 && reportAt < firstStepAt);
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
