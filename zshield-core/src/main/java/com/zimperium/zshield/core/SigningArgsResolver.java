package com.zimperium.zshield.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves, generates, and validates Android signing arguments and environment variable references.
 */
final class SigningArgsResolver {
    /** Environment variable name injected when convenience keystore password is supplied. */
    static final String ENV_KEYSTORE_PASS = "ZS_KEYSTORE_PASS";
    /** Environment variable name injected when convenience key password is supplied. */
    static final String ENV_KEY_PASS = "ZS_KEY_PASS";

    private static final Pattern APKSIGNER_SYNTAX = Pattern.compile(
            "(?:^|\\s)(?:--ks(?:=|\\s|$)|--ks-pass(?:=|\\s|$)|--ks-key-alias(?:=|\\s|$)|--key-pass(?:=|\\s|$))");
    private static final Pattern JARSIGNER_SYNTAX = Pattern.compile(
            "(?:^|\\s)(?:-keystore(?:\\s|$)|-storepass(?::env)?(?:\\s|$)|-keypass(?::env)?(?:\\s|$)|-storetype(?:\\s|$))");

    private static final Pattern ENV_COLON_REF = Pattern.compile("(?:^|[\\s=])env:([A-Za-z_][A-Za-z0-9_]*)");
    private static final Pattern JARSIGNER_ENV_REF = Pattern.compile(
            "(?:^|\\s)-(?:storepass|keypass):env\\s+([A-Za-z_][A-Za-z0-9_]*)");

    private SigningArgsResolver() {
    }

    static final class ResolvedSigning {
        final String signingArgs;
        final ValueSource source;
        final boolean overridden;

        ResolvedSigning(String signingArgs, ValueSource source, boolean overridden) {
            this.signingArgs = signingArgs;
            this.source = source;
            this.overridden = overridden;
        }
    }

    static ResolvedSigning resolve(
            SigningMode mode,
            String rawSigningArgsOverride,
            Path keystorePath,
            String keystorePass,
            String keyAlias,
            String keyPass,
            String nwprojSigningArgs,
            String effectiveInputPath,
            Map<String, String> effectiveEnv) throws ZShieldException {

        SigningMode effectiveMode = mode == null ? SigningMode.SIGN : mode;
        if (effectiveMode == SigningMode.NO_SIGN) {
            return new ResolvedSigning("", ValueSource.FLAG, true);
        }

        boolean hasRawOverride = rawSigningArgsOverride != null && !rawSigningArgsOverride.trim().isEmpty();
        boolean hasConvenience = keystorePath != null
                || hasText(keystorePass)
                || hasText(keyAlias)
                || hasText(keyPass);

        String resolved;
        ValueSource source;
        boolean overridden;

        if (hasRawOverride) {
            resolved = rawSigningArgsOverride.trim();
            source = ValueSource.FLAG;
            overridden = true;
        } else if (hasConvenience) {
            resolved = buildConvenienceSigningArgs(effectiveInputPath, keystorePath, keystorePass, keyAlias, keyPass);
            source = ValueSource.FLAG;
            overridden = true;
        } else {
            resolved = nwprojSigningArgs == null ? "" : nwprojSigningArgs.trim();
            source = ValueSource.NWPROJ;
            overridden = false;
        }

        if (resolved.isEmpty()) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Signing mode is SIGN, but resulting <signingArgs> is empty. "
                            + "Provide signing configuration or use NO_SIGN mode.");
        }

        validateSyntaxForInputType(effectiveInputPath, resolved);
        validateEnvReferences(resolved, effectiveEnv);

        return new ResolvedSigning(resolved, source, overridden);
    }

    static String buildConvenienceSigningArgs(
            String inputPath,
            Path keystorePath,
            String keystorePass,
            String keyAlias,
            String keyPass) throws ZShieldException {
        boolean isAab = isAab(inputPath);
        List<String> parts = new ArrayList<>();
        if (isAab) {
            if (keystorePath != null) {
                parts.add("-keystore");
                parts.add(keystorePath.toString());
            }
            if (hasText(keystorePass)) {
                parts.add("-storepass:env");
                parts.add(ENV_KEYSTORE_PASS);
            }
            if (hasText(keyAlias)) {
                parts.add(keyAlias.trim());
            }
            if (hasText(keyPass)) {
                parts.add("-keypass:env");
                parts.add(ENV_KEY_PASS);
            }
        } else {
            if (keystorePath != null) {
                parts.add("--ks");
                parts.add(keystorePath.toString());
            }
            if (hasText(keystorePass)) {
                parts.add("--ks-pass");
                parts.add("env:" + ENV_KEYSTORE_PASS);
            }
            if (hasText(keyAlias)) {
                parts.add("--ks-key-alias");
                parts.add(keyAlias.trim());
            }
            if (hasText(keyPass)) {
                parts.add("--key-pass");
                parts.add("env:" + ENV_KEY_PASS);
            }
        }
        return String.join(" ", parts);
    }

    static void validateSyntaxForInputType(String inputPath, String signingArgs) throws ZShieldException {
        if (inputPath == null || inputPath.trim().isEmpty()) {
            return;
        }
        String lower = inputPath.trim().toLowerCase(Locale.ENGLISH);
        if (lower.endsWith(".aab") && APKSIGNER_SYNTAX.matcher(signingArgs).find()) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Signing arguments use apksigner syntax (--ks/--ks-pass) for an .aab input; "
                            + "use jarsigner syntax (-keystore/-storepass) for .aab.");
        }
        if (lower.endsWith(".apk") && JARSIGNER_SYNTAX.matcher(signingArgs).find()) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Signing arguments use jarsigner syntax (-keystore/-storepass) for an .apk input; "
                            + "use apksigner syntax (--ks/--ks-pass) for .apk.");
        }
    }

    static Set<String> extractEnvReferences(String signingArgs) {
        Set<String> vars = new LinkedHashSet<>();
        Matcher colonMatcher = ENV_COLON_REF.matcher(signingArgs);
        while (colonMatcher.find()) {
            vars.add(colonMatcher.group(1));
        }
        Matcher jarsignerMatcher = JARSIGNER_ENV_REF.matcher(signingArgs);
        while (jarsignerMatcher.find()) {
            vars.add(jarsignerMatcher.group(1));
        }
        return vars;
    }

    static void validateEnvReferences(String signingArgs, Map<String, String> effectiveEnv) throws ZShieldException {
        Set<String> refs = extractEnvReferences(signingArgs);
        for (String varName : refs) {
            String value = effectiveEnv == null ? null : effectiveEnv.get(varName);
            if (value == null || value.isEmpty()) {
                throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                        "Signing arguments reference environment variable '" + varName
                                + "', which is not set or is empty.");
            }
        }
    }

    private static boolean isAab(String inputPath) {
        return inputPath != null && inputPath.trim().toLowerCase(Locale.ENGLISH).endsWith(".aab");
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
