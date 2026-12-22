# Contributing & Maintainer Guide

Developer documentation for building, testing, and releasing `zimperium-zse-ci`.
For end-user usage, see [README.md](README.md).

## Repository Structure

| Module | Artifact | Runtime Dependencies | Purpose |
| --- | --- | --- | --- |
| `zshield-core` | `com.zimperium.zshield:zshield-core` | Pure JDK 17 (none) | Parses `.nwproj`, resolves paths & signing, patches `<name>-ci.nwproj`, runs `scp-tool`, stages artifacts. |
| `zshield-cli` | `com.zimperium.zshield:zshield-cli` | Pure JDK 17 (shaded JAR) | Standalone CLI for GitHub Actions, GitLab CI, Azure DevOps, Bitbucket, or local runs. |
| `jenkins-plugin` | `io.jenkins.plugins:zimperium-zshield` (`.hpi`) | `zshield-core`, `structs` | Jenkins Freestyle & Pipeline (`zShieldProtection`) wrapper delegating to `zshield-core` on the agent. |

Design rationale and requirements: [docs/DESIGN.md](docs/DESIGN.md).
Test matrix (P/O/S/SG/F/E/A/I IDs): [docs/TEST_PLAN.md](docs/TEST_PLAN.md).

## Prerequisites

- **Java 17** or newer
- **Maven 3.9+**
- **Zimperium zShield (`scp-tool`)** on the build agent (macOS required for iOS protection) — only needed to run protection end-to-end, not for unit tests.

## Build & Test

```bash
mvn -B clean verify
```

Outputs:

- Shaded CLI JAR: `zshield-cli/target/zshield-cli-0.1.0-SNAPSHOT.jar`
- Jenkins plugin HPI: `jenkins-plugin/target/zimperium-zshield.hpi`

> **Change discipline (required):** whenever code in `zshield-core`, `zshield-cli`, or
> `jenkins-plugin` changes, run a full reactor build (`mvn -B clean verify`) so all tests pass and
> both runnable artifacts (CLI JAR + Jenkins `.hpi`) are rebuilt and up to date. Running only the
> `test` phase leaves stale artifacts — this has bitten us before (see `docs/DESIGN.md` §3).

## Releasing

Releases are **tag-driven and manually gated** — they are *not* created on every commit, so the
Releases page stays clean and intentional. Normal pushes to `main` only run CI (`.github/workflows/ci.yml`).

To cut a release, push a Semantic Versioning tag (`vMAJOR.MINOR.PATCH`) to trigger
`.github/workflows/release.yml`:

```bash
# 1. (Recommended) bump <version> in the module pom.xml files to the release version
git tag -a v1.0.1 -m "Release v1.0.1"
git push origin v1.0.1
```

Versioning guidance:

- `vX.Y.Z+1` (**patch**) — bug fixes only
- `vX.Y+1.0` (**minor**) — new backwards-compatible features (new CLI flag, CI template, etc.)
- `vX+1.0.0` (**major**) — breaking CLI, config, or `.nwproj` behavior changes

The release workflow runs `mvn -B clean verify` and publishes a GitHub Release containing:

- `zshield-cli-<version>.tar.gz` and `.zip` — ready-to-run bundle (`bin/zshield` + `lib/zshield-cli-<version>.jar` + `README.md`)
- `zshield-cli-<version>.jar` and the standalone `zshield` wrapper script
- `zimperium-zshield-<version>.hpi` (Jenkins plugin)
- `SHA256SUMS.txt`

## Before Changing Repository Visibility

If this repository was private: audit the **entire git history** (not just `HEAD`) for secrets,
personal paths, internal hostnames, and credentials before making it public — flipping visibility
exposes all history. Confirm a `LICENSE` file exists; without one, the source is effectively
"all rights reserved" even when publicly visible.
