package com.zimperium.zshield.cli;

import com.zimperium.zshield.core.ResolutionReport;
import com.zimperium.zshield.core.SigningMode;
import com.zimperium.zshield.core.ZShieldEngine;
import com.zimperium.zshield.core.ZShieldException;
import com.zimperium.zshield.core.ZShieldRequest;
import com.zimperium.zshield.core.ZShieldResult;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Objects;

/**
 * Standalone command-line interface for running Zimperium zShield protection via {@link ZShieldEngine}.
 *
 * <p>Exit codes:
 * <ul>
 *   <li>{@code 0} — Success (including {@code --help}, {@code --version}, and {@code --dry-run})</li>
 *   <li>{@code 2} — CLI usage or argument error</li>
 *   <li>{@code 3} — Invalid input, configuration, or missing tool/environment variable</li>
 *   <li>{@code 4} — {@code scp-tool} execution failure</li>
 *   <li>{@code 5} — Artifact staging or packaging failure</li>
 *   <li>{@code 1} — Unexpected internal error</li>
 * </ul>
 */
public final class ZShieldCli {
    /** CLI version string. */
    public static final String VERSION = "0.1.0-SNAPSHOT";

    private final ZShieldEngine engine;

    /**
     * Creates a CLI instance backed by the default {@link ZShieldEngine}.
     */
    public ZShieldCli() {
        this(new ZShieldEngine());
    }

    /**
     * Creates a CLI instance backed by a custom {@link ZShieldEngine} (useful for testing).
     */
    public ZShieldCli(ZShieldEngine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /**
     * Process entry point.
     */
    public static void main(String[] args) {
        int exitCode = new ZShieldCli().run(args, System.out, System.err);
        System.exit(exitCode);
    }

    /**
     * Parses arguments, executes protection, writes formatted output to {@code out} and errors to {@code err},
     * and returns the process exit code without calling {@link System#exit(int)}.
     */
    public int run(String[] args, PrintStream out, PrintStream err) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");

        ParsedArgs parsed;
        try {
            parsed = parseArgs(args == null ? new String[0] : args);
        } catch (ZShieldException e) {
            err.println("[zShield] USAGE ERROR (exit " + e.getExitCode() + "): " + e.getMessage());
            err.println("Run with --help for usage.");
            return e.getExitCode();
        }

        if (parsed.help) {
            printUsage(out);
            return 0;
        }
        if (parsed.version) {
            out.println("zshield-cli " + VERSION);
            return 0;
        }

        ZShieldRequest.Builder requestBuilder = ZShieldRequest.builder(parsed.nwprojPath)
                .outputDir(parsed.outputDir)
                .dryRun(parsed.dryRun)
                .scpToolPath(parsed.scpToolPath)
                .apkPath(parsed.apkPath)
                .javaHome(parsed.javaHome)
                .androidBuildTools(parsed.androidBuildTools)
                .androidNdk(parsed.androidNdk)
                .iosScheme(parsed.iosScheme)
                .iosConfig(parsed.iosConfig)
                .signingMode(parsed.noSign ? SigningMode.NO_SIGN : SigningMode.SIGN)
                .signingArgs(parsed.signingArgs)
                .keystorePath(parsed.keystorePath)
                .keystorePass(parsed.keystorePass)
                .keyAlias(parsed.keyAlias)
                .keyPass(parsed.keyPass)
                .logConsumer(parsed.json ? line -> err.println(line) : out::println);

        try {
            ZShieldResult result = engine.run(requestBuilder.build());
            if (parsed.json) {
                printJsonResult(out, result);
            } else {
                printTextResult(out, result);
            }
            return 0;
        } catch (ZShieldException e) {
            err.println("[zShield] ERROR (" + e.getCategory() + ", exit " + e.getExitCode() + "): "
                    + e.getMessage());
            return e.getExitCode();
        } catch (RuntimeException e) {
            err.println("[zShield] UNEXPECTED ERROR (exit 1): " + e.getMessage());
            return 1;
        }
    }

    private static ParsedArgs parseArgs(String[] args) throws ZShieldException {
        ParsedArgs parsed = new ParsedArgs();
        int i = 0;

        // Allow optional leading "protect" subcommand
        if (args.length > 0 && "protect".equals(args[0])) {
            i = 1;
        }

        while (i < args.length) {
            String raw = args[i];
            String flag;
            String inlineValue = null;
            int eq = raw.indexOf('=');
            if (raw.startsWith("--") && eq > 0) {
                flag = raw.substring(0, eq);
                inlineValue = raw.substring(eq + 1);
            } else {
                flag = raw;
            }

            switch (flag) {
                case "-h":
                case "--help":
                    parsed.help = true;
                    return parsed;
                case "-V":
                case "--version":
                    parsed.version = true;
                    return parsed;
                case "--dry-run":
                    parsed.dryRun = true;
                    break;
                case "--no-sign":
                    parsed.noSign = true;
                    break;
                case "--json":
                    parsed.json = true;
                    break;
                case "--nwproj":
                    parsed.nwprojPath = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "-o":
                case "--output-dir":
                    parsed.outputDir = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--scp-tool":
                    parsed.scpToolPath = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--apk":
                case "--input":
                    parsed.apkPath = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--java-home":
                    parsed.javaHome = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--android-build-tools":
                    parsed.androidBuildTools = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--android-ndk":
                    parsed.androidNdk = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--ios-scheme":
                    parsed.iosScheme = requireValue(flag, inlineValue, args, i);
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--ios-config":
                    parsed.iosConfig = requireValue(flag, inlineValue, args, i);
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--signing-args":
                    parsed.signingArgs = requireValue(flag, inlineValue, args, i);
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--keystore":
                    parsed.keystorePath = Paths.get(requireValue(flag, inlineValue, args, i));
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--keystore-pass":
                    parsed.keystorePass = requireValue(flag, inlineValue, args, i);
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--key-alias":
                    parsed.keyAlias = requireValue(flag, inlineValue, args, i);
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                case "--key-pass":
                    parsed.keyPass = requireValue(flag, inlineValue, args, i);
                    if (inlineValue == null) {
                        i++;
                    }
                    break;
                default:
                    throw new ZShieldException(ZShieldException.Category.USAGE,
                            "Unknown argument: " + raw);
            }
            i++;
        }

        if (parsed.nwprojPath == null) {
            throw new ZShieldException(ZShieldException.Category.USAGE,
                    "Missing required option: --nwproj <path>");
        }
        if (parsed.noSign && (parsed.signingArgs != null || parsed.keystorePath != null
                || parsed.keystorePass != null || parsed.keyAlias != null || parsed.keyPass != null)) {
            throw new ZShieldException(ZShieldException.Category.USAGE,
                    "--no-sign cannot be combined with signing options (--signing-args, --keystore, --keystore-pass, --key-alias, --key-pass).");
        }

        return parsed;
    }

    private static String requireValue(String flag, String inlineValue, String[] args, int index)
            throws ZShieldException {
        if (inlineValue != null) {
            if (inlineValue.isEmpty()) {
                throw new ZShieldException(ZShieldException.Category.USAGE,
                        "Option " + flag + " requires a non-empty value.");
            }
            return inlineValue;
        }
        if (index + 1 >= args.length) {
            throw new ZShieldException(ZShieldException.Category.USAGE,
                    "Option " + flag + " requires a value.");
        }
        return args[index + 1];
    }

    private static void printTextResult(PrintStream out, ZShieldResult result) {
        out.println("[zShield] Resolution report:");
        for (ResolutionReport.Entry entry : result.getResolutionReport().getEntries()) {
            out.println("  " + entry);
        }
        out.println("[zShield] CI nwproj copy: " + result.getCopiedNwproj());
        if (result.isDryRun()) {
            out.println("[zShield] Dry run complete; scp-tool was not invoked.");
            return;
        }
        List<Path> artifacts = result.getStagedArtifacts();
        out.println("[zShield] Staged artifacts (" + artifacts.size() + "):");
        for (Path artifact : artifacts) {
            out.println("  " + artifact);
        }
    }

    private static void printJsonResult(PrintStream out, ZShieldResult result) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"platform\": ").append(jsonString(result.getPlatform().getXmlValue())).append(",\n");
        sb.append("  \"dryRun\": ").append(result.isDryRun()).append(",\n");
        sb.append("  \"sourceNwproj\": ").append(jsonString(result.getSourceNwproj().toString())).append(",\n");
        sb.append("  \"copiedNwproj\": ").append(jsonString(result.getCopiedNwproj().toString())).append(",\n");
        sb.append("  \"resolution\": [\n");
        List<ResolutionReport.Entry> entries = result.getResolutionReport().getEntries();
        for (int i = 0; i < entries.size(); i++) {
            ResolutionReport.Entry e = entries.get(i);
            sb.append("    {\"name\": ").append(jsonString(e.getName()))
                    .append(", \"value\": ").append(jsonString(e.getValue()))
                    .append(", \"source\": ").append(jsonString(e.getSource().name()))
                    .append("}");
            if (i + 1 < entries.size()) {
                sb.append(",");
            }
            sb.append("\n");
        }
        sb.append("  ],\n");
        sb.append("  \"stagedArtifacts\": [\n");
        List<Path> artifacts = result.getStagedArtifacts();
        for (int i = 0; i < artifacts.size(); i++) {
            sb.append("    ").append(jsonString(artifacts.get(i).toString()));
            if (i + 1 < artifacts.size()) {
                sb.append(",");
            }
            sb.append("\n");
        }
        sb.append("  ]\n");
        sb.append("}");
        out.println(sb.toString());
    }

    private static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append("\"");
        return sb.toString();
    }

    private static void printUsage(PrintStream out) {
        out.println("Usage: zshield [protect] --nwproj <path> [options]");
        out.println();
        out.println("Required:");
        out.println("  --nwproj <path>               Path to source .nwproj file");
        out.println();
        out.println("Options:");
        out.println("  -o, --output-dir <path>       Directory to stage protected artifacts");
        out.println("  --scp-tool <path>             Explicit path to scp-tool executable");
        out.println("  --apk, --input <path>         Override Android .apk or .aab input");
        out.println("  --java-home <path>            Override JAVA_HOME");
        out.println("  --android-build-tools <path>  Override Android build-tools directory");
        out.println("  --android-ndk <path>          Override Android NDK directory");
        out.println("  --ios-scheme <name>           Override iOS build scheme (<buildTarget>)");
        out.println("  --ios-config <name>           Override iOS build configuration (<buildConfig>)");
        out.println("  --no-sign                     Disable Android signing (clears <signingArgs>)");
        out.println("  --signing-args <args>         Raw replacement for <signingArgs>");
        out.println("  --keystore <path>             Signing keystore path (convenience)");
        out.println("  --keystore-pass <pass>        Keystore password (injected via env:ZS_KEYSTORE_PASS)");
        out.println("  --key-alias <alias>           Signing key alias");
        out.println("  --key-pass <pass>             Key password (injected via env:ZS_KEY_PASS)");
        out.println("  --dry-run                     Write -ci.nwproj and print resolution report without running scp-tool");
        out.println("  --json                        Emit machine-readable JSON result on stdout");
        out.println("  -V, --version                 Print CLI version and exit");
        out.println("  -h, --help                    Print this help message and exit");
    }

    private static final class ParsedArgs {
        boolean help;
        boolean version;
        boolean dryRun;
        boolean noSign;
        boolean json;
        Path nwprojPath;
        Path outputDir;
        Path scpToolPath;
        Path apkPath;
        Path javaHome;
        Path androidBuildTools;
        Path androidNdk;
        String iosScheme;
        String iosConfig;
        String signingArgs;
        Path keystorePath;
        String keystorePass;
        String keyAlias;
        String keyPass;
    }
}
