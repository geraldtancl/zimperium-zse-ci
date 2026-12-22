# Zimperium zShield CI

[![CI](https://github.com/geraldtancl/zimperium-zse-ci/actions/workflows/ci.yml/badge.svg)](https://github.com/geraldtancl/zimperium-zse-ci/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/geraldtancl/zimperium-zse-ci)](https://github.com/geraldtancl/zimperium-zse-ci/releases/latest)

Automate [Zimperium zShield](https://www.zimperium.com/) `scp-tool` protection for Android (`.apk` / `.aab`)
and iOS (`.xcarchive` / `.ipa`) builds from any CI system — Jenkins, GitLab CI, GitHub Actions, Azure
DevOps, Bitbucket Pipelines — or directly from a developer laptop.

The tool reads your existing `.nwproj` file, makes a working copy (`<name>-ci.nwproj`) beside it, and
runs `scp-tool` from that directory. **Your original `.nwproj` and original app binary are never
modified.** Settings in the `.nwproj` are used as-is unless you explicitly override them.

## Prerequisites

- **Java 17** or newer (`java -version`)
- **Zimperium zShield** (`scp-tool`) installed on the machine that runs the tool
- **Android:** Android SDK (build-tools + NDK) and, if signing, your signing keystore
- **iOS:** a **macOS** machine with Xcode (iOS protection cannot run on Linux or Windows)

## Download & Run

Download the latest release bundle from
[GitHub Releases](https://github.com/geraldtancl/zimperium-zse-ci/releases/latest)
(`zshield-cli-<version>.tar.gz` or `.zip`), extract it, and run the wrapper — no build required:

```bash
tar -xzf zshield-cli-1.0.0.tar.gz
./zshield-cli-1.0.0/bin/zshield --nwproj path/to/app.nwproj
```

The bundle already contains the wrapper (`bin/zshield`) and the CLI JAR (`lib/zshield-cli-<version>.jar`)
side by side, so there is nothing else to arrange. Verify downloads with `SHA256SUMS.txt`
(`sha256sum -c SHA256SUMS.txt`, or `shasum -a 256 -c SHA256SUMS.txt` on macOS).

Prefer running Java directly? The standalone `zshield-cli-<version>.jar` asset works on its own on any OS
(including Windows, where the bash wrapper is not used):

```bash
java -jar zshield-cli-1.0.0.jar --nwproj path/to/app.nwproj
```

## Quick Start

### Local laptop (values from `.nwproj` only)

If your `.nwproj` already works locally, that is all you need:

```bash
./bin/zshield --nwproj protection.nwproj
```

The platform is derived from `<platform type="...">` in the `.nwproj`. The APK/AAB (`<originalInput>`),
Java home, Android build-tools/NDK, and `<signingArgs>` are taken from the project file, and `scp-tool`
resolves the relative paths exactly as it does for a manual run.

### Android CI (explicit overrides + signing)

Override only what differs in CI. The values below generate the right `apksigner` (`.apk`) or
`jarsigner` (`.aab`) arguments automatically:

```bash
./bin/zshield \
  --nwproj protection.nwproj \
  --apk app/build/outputs/apk/release/app-release.apk \
  --keystore signing/release.jks \
  --keystore-pass "$KS_PASS" \
  --key-alias release \
  --key-pass "$KEY_PASS" \
  --output-dir build/zshield-artifacts
```

> **Security tip:** passwords passed this way are converted to `env:` references for `scp-tool` and are
> never written into the `.nwproj` copy — but they do appear in your shell command. Prefer exporting CI
> secrets as environment variables and referencing them (see `--signing-args` below), and rely on your
> CI's secret masking.

Skip signing entirely (protection still runs, `--signing-args` is cleared):

```bash
./bin/zshield --nwproj protection.nwproj --no-sign
```

Full control over the signing command (advanced; wins over the convenience flags above):

```bash
export ZS_KEYSTORE_PASS=...   # from your CI secret store
./bin/zshield --nwproj protection.nwproj \
  --signing-args "--ks signing/release.jks --ks-pass env:ZS_KEYSTORE_PASS --ks-key-alias release"
```

For `.aab` inputs use the `jarsigner` form instead (e.g. `-keystore … -storepass:env ZS_KEYSTORE_PASS …`).

### iOS (macOS agent)

```bash
./bin/zshield --nwproj ios_shield.nwproj --output-dir build/zshield-artifacts
```

Each `.xcarchive` is compressed to `<name>.xcarchive.zip` (symlinks and permissions preserved on macOS);
`.ipa` files are staged as-is. Override the scheme/configuration only when needed:
`--ios-scheme MyScheme --ios-config Release`.

### Preview without running anything

```bash
./bin/zshield --nwproj protection.nwproj --dry-run
```

`--dry-run` writes the `*-ci.nwproj` copy and prints the full resolution report (see below) without
invoking `scp-tool` — ideal for checking a new CI agent.

## Options

Only **`--nwproj` is required**. Every other setting falls back to the `.nwproj`, then to
auto-detection. Explicit options always win.

| Option | Required? | Description |
| --- | --- | --- |
| `--nwproj <path>` | **Required** | Source `.nwproj` file (never modified; writes `<name>-ci.nwproj` beside it). Platform is read from it. |
| `-o, --output-dir <path>` | Optional | Directory to stage protected artifacts (cleared before each run). Default: `<project>/zshield-output`. |
| `--scp-tool <path>` | Optional | Explicit `scp-tool` path (otherwise auto-detected from `PATH`, `ZSHIELD_HOME`, standard install locations, and mounted DMGs under `/Volumes`). |
| `--apk, --input <path>` | Optional | Override Android `.apk`/`.aab` input (`<originalInput>`). |
| `--java-home <path>` | Optional | Override Java home (`<javaHome>`). |
| `--android-build-tools <path>` | Optional | Override Android build-tools directory (`<androidBuildTools>`). |
| `--android-ndk <path>` | Optional | Override Android NDK directory (`<platform><sdk>`). |
| `--ios-scheme <name>` | Optional | Override iOS build scheme (`<buildTarget>`). |
| `--ios-config <name>` | Optional | Override iOS build configuration (`<buildConfig>`). |
| `--no-sign` | Optional | Disable Android signing (clears `<signingArgs>`; no password needed). |
| `--signing-args <args>` | Optional | Raw full replacement for `<signingArgs>` (wins over convenience options). |
| `--keystore <path>` | Optional | Signing keystore path (any filename or extension). |
| `--keystore-pass <pass>` | Optional | Keystore password (used via `env:ZS_KEYSTORE_PASS`; never written to XML, masked in logs). |
| `--key-alias <alias>` | Optional | Signing key alias. |
| `--key-pass <pass>` | Optional | Key password (used via `env:ZS_KEY_PASS`; never written to XML, masked in logs). |
| `--dry-run` | Optional | Write `*-ci.nwproj` and print the resolution report without running `scp-tool`. |
| `--json` | Optional | Emit a machine-readable JSON summary on stdout (tool logs stream to stderr). |

Precedence: **CLI flag > environment variable > `.nwproj` > auto-detected**. Before `scp-tool` starts,
the tool prints a masked resolution report showing every setting, its value, and where it came from
(`[FLAG]`, `[ENV]`, `[NWPROJ]`, `[DETECTED]`, `[DEFAULT]`) — including the output directory, the working
copy path, and the exact `scp-tool` steps that will run. Passwords always appear as `***`.

## Publishing Artifacts from CI

Stage into one folder with `--output-dir`, then upload it with your CI's native artifact step:

```yaml
# GitLab CI
protect:
  script:
    - ./bin/zshield --nwproj protection.nwproj --output-dir build/zshield-artifacts
  artifacts:
    paths: [build/zshield-artifacts/]
```

```yaml
# GitHub Actions
- run: ./bin/zshield --nwproj protection.nwproj --output-dir build/zshield-artifacts
- uses: actions/upload-artifact@v4
  with: { name: zshield-artifacts, path: build/zshield-artifacts/ }
```

```yaml
# Azure DevOps
- script: ./bin/zshield --nwproj protection.nwproj --output-dir build/zshield-artifacts
- task: PublishBuildArtifacts@1
  inputs: { PathtoPublish: build/zshield-artifacts, ArtifactName: zshield-artifacts }
```

## Jenkins Plugin

Prefer a Jenkins UI? Download `zimperium-zshield-<version>.hpi` from the same GitHub Release and install
it on Jenkins 2.452.4+ (Java 17). In Freestyle jobs, add the **Zimperium zShield Protection** build step;
in Pipeline use the `zShieldProtection` step. Blank fields fall back to the `.nwproj` values.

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
            nwprojPath: 'protection.nwproj',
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

## Exit Codes

| Code | Category | Meaning |
| --- | --- | --- |
| `0` | Success | Protection (or `--dry-run` / `--help` / `--version`) succeeded. |
| `1` | Internal | Unexpected runtime error. |
| `2` | `USAGE` | Invalid CLI arguments or conflicting flags. |
| `3` | `INVALID_INPUT` | Missing/invalid `.nwproj`, missing tool/SDK, signing syntax mismatch, or unset `env:` secret. |
| `4` | `TOOL_FAILURE` | `scp-tool` exited non-zero on any step (`--upgrade`, `--prepare`, `--analyze`, `--protect`). |
| `5` | `STAGING_FAILURE` | Protected output missing/empty or `.xcarchive` compression failed. |

## Security Notes

- Passwords are referenced via `env:` in `<signingArgs>`, validated before `scp-tool` runs, and masked
  as `***` in the resolution report. They are never written to the `.nwproj` copy or error messages.
- `.nwproj` parsing disables DOCTYPE/DTDs and external entities (XXE protection).
- Only fields you explicitly override are patched in `<name>-ci.nwproj`; comments and untouched XML stay
  byte-identical.

## Troubleshooting

- **Start with `--dry-run`.** The resolution report shows exactly which `scp-tool`, Java home, SDK paths,
  and signing settings were picked up — and from where.
- **`scp-tool` not found (exit 3):** install zShield on the agent, or pass `--scp-tool <path>` /
  `ZSHIELD_SCP_TOOL`. The error lists every location searched.
- **iOS on Linux/Windows fails fast:** iOS protection requires a macOS agent with Xcode.

## Documentation

- [Migration Guide (Jenkins plugin v1.x to v2.0)](docs/MIGRATION.md)
- [Building from source & releasing](CONTRIBUTING.md)
