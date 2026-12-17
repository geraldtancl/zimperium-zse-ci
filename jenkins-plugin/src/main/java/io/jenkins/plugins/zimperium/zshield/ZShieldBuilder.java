package io.jenkins.plugins.zimperium.zshield;

import com.zimperium.zshield.core.NwprojEditor;
import com.zimperium.zshield.core.Platform;
import com.zimperium.zshield.core.PathDetector;
import com.zimperium.zshield.core.ResolutionReport;
import com.zimperium.zshield.core.ScpToolRunner;
import com.zimperium.zshield.core.SigningMode;
import com.zimperium.zshield.core.XcarchiveZipper;
import com.zimperium.zshield.core.ZShieldEngine;
import com.zimperium.zshield.core.ZShieldException;
import com.zimperium.zshield.core.ZShieldRequest;
import com.zimperium.zshield.core.ZShieldResult;
import hudson.AbortException;
import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.tasks.ArtifactArchiver;
import hudson.tasks.BuildStepDescriptor;
import hudson.tasks.Builder;
import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Serializable;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import jenkins.MasterToSlaveFileCallable;
import jenkins.tasks.SimpleBuildStep;
import org.jenkinsci.Symbol;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.interceptor.RequirePOST;

/**
 * Jenkins build step for Zimperium zShield protection.
 *
 * <p>The protection workflow (nwproj patching, scp-tool sequence, staging) is delegated to
 * {@code zshield-core}, which runs on the agent next to the workspace. Console lines are streamed
 * back to the build log as they are produced. Secret values are masked by the core report and are
 * never printed by this plugin.
 */
public class ZShieldBuilder extends Builder implements SimpleBuildStep {
    static final String ANDROID_STAGING_DIRECTORY = "zshield-android-artifacts";
    static final String IOS_STAGING_DIRECTORY = "zshield-ios-artifacts";

    private String platform;
    private String apkPath;
    private String nwprojPath;
    private String javaHome;
    private String androidBuildTools;
    private String androidNdk;
    private String scpToolPath;
    private String keystorePath;
    private String iosBuildScheme;
    private String iosBuildConfiguration;
    private boolean noSign;
    private String signingArgs;
    private String keyAlias;
    private String keystorePassEnvVar;
    private String keyPassEnvVar;

    /** Kept only so existing job configurations still load. It is no longer used. */
    private String artifactPattern;

    @DataBoundConstructor
    public ZShieldBuilder() {
    }

    public String getPlatform() {
        return firstNonBlank(platform, "android").toLowerCase(Locale.ENGLISH);
    }

    @DataBoundSetter
    public void setPlatform(String platform) {
        this.platform = blankToNull(platform);
    }

    public String getApkPath() {
        return apkPath;
    }

    @DataBoundSetter
    public void setApkPath(String apkPath) {
        this.apkPath = blankToNull(apkPath);
    }

    public String getNwprojPath() {
        return nwprojPath;
    }

    @DataBoundSetter
    public void setNwprojPath(String nwprojPath) {
        this.nwprojPath = blankToNull(nwprojPath);
    }

    public String getJavaHome() {
        return javaHome;
    }

    @DataBoundSetter
    public void setJavaHome(String javaHome) {
        this.javaHome = blankToNull(javaHome);
    }

    public String getAndroidBuildTools() {
        return androidBuildTools;
    }

    @DataBoundSetter
    public void setAndroidBuildTools(String androidBuildTools) {
        this.androidBuildTools = blankToNull(androidBuildTools);
    }

    public String getAndroidNdk() {
        return androidNdk;
    }

    @DataBoundSetter
    public void setAndroidNdk(String androidNdk) {
        this.androidNdk = blankToNull(androidNdk);
    }

    public String getScpToolPath() {
        return scpToolPath;
    }

    @DataBoundSetter
    public void setScpToolPath(String scpToolPath) {
        this.scpToolPath = blankToNull(scpToolPath);
    }

    public String getKeystorePath() {
        return keystorePath;
    }

    @DataBoundSetter
    public void setKeystorePath(String keystorePath) {
        this.keystorePath = blankToNull(keystorePath);
    }

    public String getIosBuildScheme() {
        return iosBuildScheme;
    }

    @DataBoundSetter
    public void setIosBuildScheme(String iosBuildScheme) {
        this.iosBuildScheme = blankToNull(iosBuildScheme);
    }

    public String getIosBuildConfiguration() {
        return iosBuildConfiguration;
    }

    @DataBoundSetter
    public void setIosBuildConfiguration(String iosBuildConfiguration) {
        this.iosBuildConfiguration = blankToNull(iosBuildConfiguration);
    }

    public boolean isNoSign() {
        return noSign;
    }

    @DataBoundSetter
    public void setNoSign(boolean noSign) {
        this.noSign = noSign;
    }

    public String getSigningArgs() {
        return signingArgs;
    }

    @DataBoundSetter
    public void setSigningArgs(String signingArgs) {
        this.signingArgs = blankToNull(signingArgs);
    }

    public String getKeyAlias() {
        return keyAlias;
    }

    @DataBoundSetter
    public void setKeyAlias(String keyAlias) {
        this.keyAlias = blankToNull(keyAlias);
    }

    /** Name of a build environment variable holding the keystore password (for example, bound by withCredentials). */
    public String getKeystorePassEnvVar() {
        return keystorePassEnvVar;
    }

    @DataBoundSetter
    public void setKeystorePassEnvVar(String keystorePassEnvVar) {
        this.keystorePassEnvVar = blankToNull(keystorePassEnvVar);
    }

    /** Name of a build environment variable holding the key password (for example, bound by withCredentials). */
    public String getKeyPassEnvVar() {
        return keyPassEnvVar;
    }

    @DataBoundSetter
    public void setKeyPassEnvVar(String keyPassEnvVar) {
        this.keyPassEnvVar = blankToNull(keyPassEnvVar);
    }

    public String getArtifactPattern() {
        return artifactPattern;
    }

    @DataBoundSetter
    public void setArtifactPattern(String artifactPattern) {
        this.artifactPattern = blankToNull(artifactPattern);
    }

    @Override
    public void perform(Run<?, ?> run, FilePath workspace, EnvVars env, Launcher launcher, TaskListener listener)
            throws InterruptedException, IOException {
        if (workspace == null) {
            throw new AbortException("zShield protection requires a workspace.");
        }
        PrintStream log = listener.getLogger();
        log.println("[zShield] Running zshield-core on the agent.");

        ProtectionSettings settings = buildSettings(env);
        ProtectionOutcome outcome = workspace.act(new ProtectionTask(settings, listener));

        for (String line : outcome.reportLines) {
            log.println(line);
        }
        log.println("[zShield] Archiving " + outcome.stagedArtifacts.size() + " staged artifact(s) matching: "
                + outcome.archivePattern);
        ArtifactArchiver archiver = new ArtifactArchiver(outcome.archivePattern);
        archiver.setOnlyIfSuccessful(true);
        archiver.setAllowEmptyArchive(false);
        archiver.setFingerprint(true);
        archiver.perform(run, workspace, env, launcher, listener);
    }

    private ProtectionSettings buildSettings(EnvVars env) throws AbortException {
        if (nwprojPath == null) {
            throw new AbortException("zShield: the .nwproj path is required (nwprojPath).");
        }
        ProtectionSettings s = new ProtectionSettings();
        s.nwprojPath = env.expand(nwprojPath);
        s.apkPath = expand(apkPath, env);
        s.javaHome = expand(javaHome, env);
        s.androidBuildTools = expand(androidBuildTools, env);
        s.androidNdk = expand(androidNdk, env);
        s.scpToolPath = expand(scpToolPath, env);
        s.keystorePath = expand(keystorePath, env);
        s.iosBuildScheme = expand(iosBuildScheme, env);
        s.iosBuildConfiguration = expand(iosBuildConfiguration, env);
        s.noSign = noSign;
        s.signingArgs = expand(signingArgs, env);
        s.keyAlias = expand(keyAlias, env);
        s.keystorePass = readSecretFromEnv(keystorePassEnvVar, env, "keystorePassEnvVar");
        s.keyPass = readSecretFromEnv(keyPassEnvVar, env, "keyPassEnvVar");
        s.env = new HashMap<>(env);
        return s;
    }

    /** Reads a secret from the build environment. Error messages name the variable but never its value. */
    private static String readSecretFromEnv(String variableName, EnvVars env, String setting)
            throws AbortException {
        if (variableName == null) {
            return null;
        }
        String value = env.get(variableName);
        if (value == null || value.isEmpty()) {
            throw new AbortException("zShield: " + setting + " refers to environment variable '" + variableName
                    + "', which is not set in this build.");
        }
        return value;
    }

    private static String expand(String value, EnvVars env) {
        return value == null ? null : env.expand(value);
    }

    private static String blankToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    /**
     * Settings sent to the agent. Passwords travel only in this remoting hop and are never logged by the plugin.
     */
    static final class ProtectionSettings implements Serializable {
        private static final long serialVersionUID = 1L;
        String nwprojPath;
        String apkPath;
        String javaHome;
        String androidBuildTools;
        String androidNdk;
        String scpToolPath;
        String keystorePath;
        String iosBuildScheme;
        String iosBuildConfiguration;
        boolean noSign;
        String signingArgs;
        String keyAlias;
        String keystorePass;
        String keyPass;
        HashMap<String, String> env;
    }

    /**
     * Result returned from the agent: report lines (already masked by zshield-core) and the archive pattern.
     */
    static final class ProtectionOutcome implements Serializable {
        private static final long serialVersionUID = 1L;
        final List<String> reportLines;
        final List<String> stagedArtifacts;
        final String archivePattern;

        ProtectionOutcome(List<String> reportLines, List<String> stagedArtifacts, String archivePattern) {
            this.reportLines = reportLines;
            this.stagedArtifacts = stagedArtifacts;
            this.archivePattern = archivePattern;
        }
    }

    @Symbol("zShieldProtection")
    @Extension
    public static final class DescriptorImpl extends BuildStepDescriptor<Builder> {
        @Override
        public boolean isApplicable(Class jobType) {
            return true;
        }

        @Override
        public String getDisplayName() {
            return "Zimperium zShield Protection";
        }

        public ListBoxModel doFillPlatformItems() {
            ListBoxModel items = new ListBoxModel();
            items.add("Android", "android");
            items.add("iOS", "ios");
            return items;
        }

        @RequirePOST
        public FormValidation doCheckNwprojPath(@QueryParameter String value) {
            if (value == null || value.trim().isEmpty()) {
                return FormValidation.warning(".nwproj path is required");
            }
            return FormValidation.ok();
        }
    }

    /**
     * Runs on the agent: builds a zshield-core engine from the build environment and performs protection.
     */
    static final class ProtectionTask extends MasterToSlaveFileCallable<ProtectionOutcome> {
        private static final long serialVersionUID = 1L;
        private final ProtectionSettings settings;
        private final TaskListener listener;

        ProtectionTask(ProtectionSettings settings, TaskListener listener) {
            this.settings = settings;
            this.listener = listener;
        }

        @Override
        public ProtectionOutcome invoke(File workspaceDir, hudson.remoting.VirtualChannel channel)
                throws IOException {
            Path workspace = workspaceDir.toPath().toAbsolutePath().normalize();
            Path nwproj = resolve(workspace, settings.nwprojPath);
            try {
                Platform platform = NwprojEditor.parse(nwproj).getPlatform();
                String stagingDirectory = platform == Platform.IOS
                        ? IOS_STAGING_DIRECTORY
                        : ANDROID_STAGING_DIRECTORY;

                ZShieldRequest request = ZShieldRequest.builder(nwproj)
                        .outputDir(workspace.resolve(stagingDirectory))
                        .scpToolPath(optionalPath(workspace, settings.scpToolPath))
                        .apkPath(optionalPath(workspace, settings.apkPath))
                        .javaHome(optionalPath(workspace, settings.javaHome))
                        .androidBuildTools(optionalPath(workspace, settings.androidBuildTools))
                        .androidNdk(optionalPath(workspace, settings.androidNdk))
                        .iosScheme(settings.iosBuildScheme)
                        .iosConfig(settings.iosBuildConfiguration)
                        .signingMode(settings.noSign ? SigningMode.NO_SIGN : SigningMode.SIGN)
                        .signingArgs(settings.signingArgs)
                        .keystorePath(optionalPath(workspace, settings.keystorePath))
                        .keystorePass(settings.keystorePass)
                        .keyAlias(settings.keyAlias)
                        .keyPass(settings.keyPass)
                        .logConsumer(line -> listener.getLogger().println(line))
                        .build();

                ZShieldResult result = buildEngine(settings.env).run(request);

                List<String> report = new ArrayList<>();
                report.add("[zShield] Resolution report:");
                for (ResolutionReport.Entry entry : result.getResolutionReport().getEntries()) {
                    report.add("  " + entry);
                }
                List<String> staged = new ArrayList<>();
                for (Path artifact : result.getStagedArtifacts()) {
                    staged.add(workspace.relativize(artifact).toString().replace('\\', '/'));
                }
                String pattern = platform == Platform.IOS
                        ? IOS_STAGING_DIRECTORY + "/**"
                        : ANDROID_STAGING_DIRECTORY + "/**/*.apk," + ANDROID_STAGING_DIRECTORY + "/**/*.aab";
                return new ProtectionOutcome(report, staged, pattern);
            } catch (ZShieldException e) {
                throw new AbortException("zShield " + e.getCategory() + " failure (exit " + e.getExitCode()
                        + "): " + e.getMessage());
            }
        }

        private static ZShieldEngine buildEngine(Map<String, String> env) {
            String osName = System.getProperty("os.name", "");
            PathDetector detector = new PathDetector(
                    env,
                    PathDetector.parsePathEnv(env.get("PATH")),
                    Paths.get("/Volumes"),
                    PathDetector.defaultStandardScpRoots(),
                    PathDetector.defaultStandardSdkRoots(),
                    osName,
                    System.getProperty("java.home"));
            return new ZShieldEngine(detector, new ScpToolRunner(), new XcarchiveZipper(osName), env, osName);
        }

        private static Path resolve(Path workspace, String value) {
            Path path = Paths.get(value);
            return (path.isAbsolute() ? path : workspace.resolve(path)).toAbsolutePath().normalize();
        }

        private static Path optionalPath(Path workspace, String value) {
            return value == null ? null : resolve(workspace, value);
        }
    }
}
