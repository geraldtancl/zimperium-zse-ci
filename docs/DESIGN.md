# zShield CI Design Considerations and Requirements

This document captures the architecture, design decisions, and functional/security requirements for `zimperium-zse-ci`.

## 1. Architecture and Module Boundaries

The project is a Maven multi-module build targeting Java 17:

| Module | Artifact | Role |
| --- | --- | --- |
| `zshield-core` | `zshield-core-0.1.0-SNAPSHOT.jar` | Pure JDK 17 engine. Zero third-party runtime dependencies (JUnit 4 in test scope only). |
| `zshield-cli` | `zshield-cli-0.1.0-SNAPSHOT.jar` | Shaded fat JAR + `zshield-cli/bin/zshield` wrapper for standalone/CI use. |
| `jenkins-plugin` | `zimperium-zshield.hpi` | Thin Jenkins wrapper (`ZShieldBuilder`) delegating execution to `zshield-core` on the agent. |

**Key boundary rule:** All protection logic (XML parsing/patching, path discovery, signing validation, `scp-tool` execution, and artifact staging) lives in `zshield-core`. Both `zshield-cli` and `jenkins-plugin` are thin adapters that translate inputs, stream logs, and surface exit codes or build failures.

## 2. Requirements and Design Decisions

### 2.1 Non-Destructive `.nwproj` Handling
- The source `.nwproj` is never modified.
- `NwprojEditor` writes a patched copy named `<name>-ci.nwproj` beside the source file.
- XML parsing disables `DOCTYPE`/DTDs and external entities (XXE protection).
- Patching uses targeted text replacement rather than DOM re-serialization so untouched elements, formatting, and comments remain byte-identical.
- Platform (`android` or `ios`) is read from `<platform type="...">`. iOS protection is rejected on non-macOS hosts with `INVALID_INPUT`.

### 2.2 Resolution Precedence and Tool Discovery
- Every configurable setting follows strict precedence:
  `FLAG > ENV > NWPROJ > DETECTED`
- `scp-tool` discovery order:
  1. Explicit flag (`--scp-tool` / `scpToolPath`)
  2. `ZSHIELD_SCP_TOOL`
  3. `PATH`
  4. `ZSHIELD_HOME`
  5. `ZSHIELD_APP`
  6. Standard installation roots
  7. macOS mounted volumes (`/Volumes/<vol>/zShield*.app/Contents/MacOS`)
- No automatic workspace scanning for keystores (removed from v1.x to avoid accidentally picking up unintended files).

### 2.3 Signing and Secret Handling
- Android signing supports three modes:
  - **No-sign** (`--no-sign` / `noSign: true`): clears `<signingArgs>`. Cannot be combined with signing options.
  - **Raw signing args** (`--signing-args`): full replacement for `<signingArgs>`, taking precedence over convenience flags.
  - **Convenience flags** (`--keystore`, `--keystore-pass`, `--key-alias`, `--key-pass`): builds `apksigner` arguments for `.apk` (`--ks`, `--ks-pass env:ZS_KEYSTORE_PASS`, `--ks-key-alias`, `--key-pass env:ZS_KEY_PASS`) or `jarsigner` arguments for `.aab` (`-keystore`, `-storepass:env ZS_KEYSTORE_PASS`, `-keypass:env ZS_KEY_PASS`).
- Signing syntax is validated against the input type (`.apk` vs `.aab`) before `scp-tool` runs.
- Any `env:` / `-storepass:env` / `-keypass:env` reference in `<signingArgs>` is verified to be set in the tool environment before execution.
- Passwords are never written to `-ci.nwproj`, console logs, or error messages. They are passed only via process environment variables and masked as `***` in `ResolutionReport`.

### 2.4 Execution, Failure Semantics, and Logging
- **Report before execution:** `ZShieldEngine` emits the masked `ResolutionReport` through `logConsumer` immediately after resolution and `-ci.nwproj` generation, **before** the first `scp-tool` command runs. This guarantees resolved paths and sources are visible even when a `scp-tool` or staging step fails.
- **Step sequences:**
  - Android: `--upgrade`, `--prepare`, `--analyze`, `--protect`
  - iOS: `--upgrade`, `--analyze`, `--protect`
- **Fail-fast:** `ScpToolRunner` stops at the first non-zero exit code, I/O launch error, or interruption, and throws `ZShieldException(TOOL_FAILURE)`. Remaining steps do not run, and nothing is staged or archived.
- **Live streaming:** `scp-tool` stdout/stderr lines stream live to `logConsumer` (stdout in CLI text mode, stderr in CLI `--json` mode, and `TaskListener` logger in Jenkins).

### 2.5 Artifact Staging
- The output directory is cleared before staging so stale artifacts from prior runs are never mixed in.
- **Android:** stages `.apk` and `.aab` files from `<protectedOutput>` (or `<protectionOutput>`). Empty output fails with `STAGING_FAILURE`.
- **iOS:** zips `.xcarchive` bundles from `<protectedRoot>` using `/usr/bin/ditto -c -k --sequesterRsrc --keepParent` on macOS (preserving symlinks and resource forks), with a non-symlink-following Java ZIP fallback on non-macOS hosts. Top-level `.ipa` files are copied; nested `.ipa` files inside archives are excluded.

### 2.6 Exit Code Contract

| Code | Category | Trigger |
| --- | --- | --- |
| `0` | Success | Protection, `--dry-run`, `--help`, or `--version` succeeded. |
| `1` | Internal | Unexpected runtime error. |
| `2` | `USAGE` | Invalid CLI arguments or conflicting flags. |
| `3` | `INVALID_INPUT` | Missing/invalid `.nwproj`, missing tool/SDK, signing mismatch, unset `env:` secret, or iOS on non-macOS. |
| `4` | `TOOL_FAILURE` | Any `scp-tool` step exited non-zero or failed to launch. |
| `5` | `STAGING_FAILURE` | Protected output missing/empty or `.xcarchive` zipping failed. |

### 2.7 Jenkins Plugin Design
- Targets Jenkins 2.452.4+ on Java 17, using the Jenkins plugin BOM (`bom-2.452.x`).
- Uses `MasterToSlaveFileCallable` so `zshield-core` executes directly on the build agent where `scp-tool` and SDKs reside, while streaming logs back to the controller.
- Supports Freestyle jobs and Pipeline (`zShieldProtection` symbol), including `withCredentials` via `keystorePassEnvVar` and `keyPassEnvVar`.
- Archives staged artifacts from `zshield-android-artifacts/` or `zshield-ios-artifacts/` with fingerprinting enabled.

## 3. Build and Verification Discipline
- Whenever code in `zshield-core`, `zshield-cli`, or `jenkins-plugin` changes, run a full reactor build (`mvn -B clean verify`) so that:
  - All unit and integration tests across all three modules pass.
  - Both runnable artifacts (`zshield-cli/target/zshield-cli-0.1.0-SNAPSHOT.jar` and `jenkins-plugin/target/zimperium-zshield.hpi`) are rebuilt and up to date.
