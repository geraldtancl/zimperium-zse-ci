# Zimperium zShield CI (`zimperium-zse-ci`)

CI-agnostic core library, standalone CLI, and Jenkins plugin for automating [Zimperium zShield](https://www.zimperium.com/) `scp-tool` protection for Android (`.apk` / `.aab`) and iOS (`.xcarchive` / `.ipa`) builds.

## Repository Structure

| Module | Artifact | Runtime Dependencies | Purpose |
| --- | --- | --- | --- |
| `zshield-core` | `com.zimperium.zshield:zshield-core` | Pure JDK 17 (none) | Parses `.nwproj`, resolves paths & signing, patches `<name>-ci.nwproj`, runs `scp-tool`, stages artifacts. |
| `zshield-cli` | `com.zimperium.zshield:zshield-cli` | Pure JDK 17 (shaded JAR) | Standalone CLI for GitHub Actions, GitLab CI, Azure DevOps, Bitbucket, or local runs. |
| `jenkins-plugin` | `io.jenkins.plugins:zimperium-zshield` (`.hpi`) | `zshield-core`, `structs` | Jenkins Freestyle & Pipeline (`zShieldProtection`) wrapper delegating to `zshield-core` on the agent. |

## Prerequisites

- **Java 17** or newer
- **Maven 3.9+** (for building from source)
- **Zimperium zShield (`scp-tool`)** installed on the build agent (macOS required for iOS protection)

## Build & Test

```bash
mvn -B clean verify
```

Outputs:
- Shaded CLI JAR: `zshield-cli/target/zshield-cli-0.1.0-SNAPSHOT.jar`
- Jenkins plugin HPI: `jenkins-plugin/target/zimperium-zshield.hpi`

## Using `zshield-cli`

Run directly with `java -jar` or via the wrapper script `zshield-cli/bin/zshield`:

```bash
java -jar zshield-cli/target/zshield-cli-0.1.0-SNAPSHOT.jar \
  --nwproj path/to/app.nwproj \
  --apk app/build/outputs/apk/release/app-release.apk \
  --output-dir build/zshield-artifacts
```

The masked resolution report is printed before `scp-tool` starts, including when a later step fails. Secrets appear as `***`.

### Common Options

| Flag | Description |
| --- | --- |
| `--nwproj <path>` | **(Required)** Path to source `.nwproj` file (never modified; writes `<name>-ci.nwproj` beside it). |
| `-o, --output-dir <path>` | Directory to stage protected artifacts (cleared before staging). |
| `--scp-tool <path>` | Explicit path to `scp-tool` (otherwise auto-detected). |
| `--apk, --input <path>` | Override Android `.apk` or `.aab` input (`<originalInput>`). |
| `--java-home <path>` | Override Java home (`<javaHome>`). |
| `--android-build-tools <path>` | Override Android build-tools directory (`<androidBuildTools>`). |
| `--android-ndk <path>` | Override Android NDK directory (`<platform><sdk>`). |
| `--ios-scheme <name>` | Override iOS build scheme (`<buildTarget>`). |
| `--ios-config <name>` | Override iOS build configuration (`<buildConfig>`). |
| `--no-sign` | Disable Android signing (clears `<signingArgs>`). |
| `--signing-args <args>` | Raw full replacement for `<signingArgs>` (wins over convenience options). |
| `--keystore <path>` | Signing keystore path (any filename/extension). |
| `--keystore-pass <pass>` | Keystore password (injected via `env:ZS_KEYSTORE_PASS`, never written to XML). |
| `--key-alias <alias>` | Signing key alias. |
| `--key-pass <pass>` | Key password (injected via `env:ZS_KEY_PASS`, never written to XML). |
| `--dry-run` | Write `-ci.nwproj` and print resolution report without invoking `scp-tool`. |
| `--json` | Emit machine-readable JSON summary on stdout (tool logs stream to stderr). |

### Exit Codes

| Code | Category | Meaning |
| --- | --- | --- |
| `0` | Success | Protection (or `--dry-run` / `--help` / `--version`) succeeded. |
| `1` | Internal | Unexpected runtime error. |
| `2` | `USAGE` | Invalid CLI arguments or conflicting flags. |
| `3` | `INVALID_INPUT` | Missing/invalid `.nwproj`, missing tool/SDK, signing syntax mismatch, or unset `env:` secret. |
| `4` | `TOOL_FAILURE` | `scp-tool` exited non-zero on any step (`--upgrade`, `--prepare`, `--analyze`, `--protect`). |
| `5` | `STAGING_FAILURE` | Protected output missing/empty or `.xcarchive` compression failed. |

## Using `jenkins-plugin`

Install `jenkins-plugin/target/zimperium-zshield.hpi` on Jenkins 2.452.x+ (Java 17).

### Pipeline Example (with `withCredentials`)

```groovy
pipeline {
  agent any
  stages {
    stage('Protect with zShield') {
      steps {
        withCredentials([
          string(credentialsId: 'android-keystore-pass', variable: 'MY_KS_PASS'),
          string(credentialsId: 'android-key-pass', variable: 'MY_KEY_PASS')
        ]) {
          zShieldProtection(
            nwprojPath: 'rootbeer.nwproj',
            apkPath: 'app/build/outputs/apk/release/app-release.apk',
            keystorePath: 'signing/release.jks',
            keyAlias: 'release',
            keystorePassEnvVar: 'MY_KS_PASS',
            keyPassEnvVar: 'MY_KEY_PASS'
          )
        }
      }
    }
  }
}
```

## Resolution Precedence & Security

- **Precedence**: `FLAG > ENV > NWPROJ > DETECTED`. Only overridden tags are patched in `<name>-ci.nwproj`; comments and untouched XML stay byte-identical.
- **XXE protection**: `.nwproj` parsing disables DOCTYPE/DTDs and external entities.
- **Secret handling**: Passwords are always referenced via `env:` in `<signingArgs>`, validated before running `scp-tool`, masked as `***` in `ResolutionReport`, and never written to XML or error messages.
- **iOS `.xcarchive` zipping**: Uses `/usr/bin/ditto -c -k --sequesterRsrc --keepParent` on macOS (preserving symlinks and resource forks), with a non-symlink-following Java ZIP fallback on non-macOS hosts.

## Releasing

Releases are **tag-driven** (not created on every commit). Push a Semantic Versioning tag (`vMAJOR.MINOR.PATCH`) to trigger `.github/workflows/release.yml`:

```bash
git tag -a v1.0.0 -m "Release v1.0.0"
git push origin v1.0.0
```

The workflow runs `mvn -B clean verify` and publishes a GitHub Release containing:
- `zshield-cli-<version>.tar.gz` and `.zip` (ready-to-run bundle with `bin/zshield` + `lib/zshield-cli-<version>.jar`)
- `zshield-cli-<version>.jar` and standalone `zshield` wrapper
- `zimperium-zshield-<version>.hpi` (Jenkins plugin)
- `SHA256SUMS.txt`

## Additional Documentation

- [Design Considerations & Requirements](docs/DESIGN.md)
- [Test Plan](docs/TEST_PLAN.md)
- [Migration Guide (v1.x to v2.0)](docs/MIGRATION.md)
