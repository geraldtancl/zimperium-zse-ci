package com.zimperium.zshield.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Invokes {@code scp-tool} steps sequentially via {@link ProcessBuilder} and streams output line-by-line.
 */
public final class ScpToolRunner {
    /** Android protection command sequence. */
    public static final List<String> ANDROID_STEPS = Collections.unmodifiableList(
            Arrays.asList("--upgrade", "--prepare", "--analyze", "--protect"));

    /** iOS protection command sequence. */
    public static final List<String> IOS_STEPS = Collections.unmodifiableList(
            Arrays.asList("--upgrade", "--analyze", "--protect"));

    /**
     * Abstraction for launching a process so unit tests can intercept or customize execution.
     */
    @FunctionalInterface
    public interface ProcessLauncher {
        /**
         * Launches the given command in {@code workingDirectory} with {@code env}, streaming output lines
         * to {@code lineConsumer}, and returns the process exit code.
         */
        int execute(List<String> command, Path workingDirectory, Map<String, String> env,
                Consumer<String> lineConsumer) throws IOException, InterruptedException;
    }

    private final ProcessLauncher launcher;

    /**
     * Creates a runner using the default {@link ProcessBuilder} launcher.
     */
    public ScpToolRunner() {
        this(ScpToolRunner::defaultExecute);
    }

    /**
     * Creates a runner with a custom {@link ProcessLauncher}.
     */
    public ScpToolRunner(ProcessLauncher launcher) {
        this.launcher = Objects.requireNonNull(launcher, "launcher");
    }

    /**
     * Builds the ordered list of {@code scp-tool} commands for the given platform.
     * Each command contains only the {@code scp-tool} path, step flag, and {@code -ci.nwproj} path.
     */
    public static List<List<String>> buildCommands(Platform platform, Path scpTool, Path nwprojCopy) {
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(scpTool, "scpTool");
        Objects.requireNonNull(nwprojCopy, "nwprojCopy");

        List<String> steps = platform == Platform.IOS ? IOS_STEPS : ANDROID_STEPS;
        List<List<String>> commands = new ArrayList<>(steps.size());
        for (String step : steps) {
            commands.add(Collections.unmodifiableList(
                    Arrays.asList(scpTool.toString(), step, nwprojCopy.toString())));
        }
        return Collections.unmodifiableList(commands);
    }

    /**
     * Runs the full platform-specific {@code scp-tool} step sequence, stopping on the first non-zero exit code.
     *
     * @throws ZShieldException with {@link ZShieldException.Category#TOOL_FAILURE} on non-zero exit or I/O error
     */
    public void runSequence(
            Platform platform,
            Path scpTool,
            Path nwprojCopy,
            Path workingDirectory,
            Map<String, String> env,
            Consumer<String> lineConsumer) throws ZShieldException {
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(scpTool, "scpTool");
        Objects.requireNonNull(nwprojCopy, "nwprojCopy");
        Objects.requireNonNull(workingDirectory, "workingDirectory");

        Consumer<String> sink = lineConsumer != null ? lineConsumer : line -> { };
        List<List<String>> commands = buildCommands(platform, scpTool, nwprojCopy);
        Map<String, String> safeEnv = env == null ? Collections.emptyMap() : env;

        for (List<String> command : commands) {
            String step = command.get(1);
            sink.accept("[zShield] Running: " + String.join(" ", command));
            int exitCode;
            try {
                exitCode = launcher.execute(command, workingDirectory, safeEnv, sink);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ZShieldException(ZShieldException.Category.TOOL_FAILURE,
                        "scp-tool " + step + " was interrupted.", e);
            } catch (IOException e) {
                throw new ZShieldException(ZShieldException.Category.TOOL_FAILURE,
                        "Failed to launch scp-tool " + step + ": " + e.getMessage(), e);
            }
            if (exitCode != 0) {
                throw new ZShieldException(ZShieldException.Category.TOOL_FAILURE,
                        "scp-tool " + step + " failed with exit code " + exitCode + ".");
            }
        }
    }

    private static int defaultExecute(
            List<String> command,
            Path workingDirectory,
            Map<String, String> env,
            Consumer<String> lineConsumer) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workingDirectory.toFile());
        pb.redirectErrorStream(true);
        Map<String, String> processEnv = pb.environment();
        for (Map.Entry<String, String> entry : env.entrySet()) {
            if (entry.getValue() != null) {
                processEnv.put(entry.getKey(), entry.getValue());
            }
        }

        Process process = pb.start();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineConsumer.accept(line);
            }
        }
        return process.waitFor();
    }
}
