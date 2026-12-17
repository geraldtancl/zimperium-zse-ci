# Migrating from `zimperium-zshield` 1.x to 2.0

Version 2.0 refactors the Jenkins plugin into a thin wrapper over `zshield-core` while keeping the same Jenkins plugin artifactId (`zimperium-zshield`), builder class (`io.jenkins.plugins.zimperium.zshield.ZShieldBuilder`), and Pipeline symbol (`zShieldProtection`).

## Breaking Changes & Requirements

1. **Java 17 & Jenkins 2.452.4+ required**
   - Version 1.x targeted Java 11. Version 2.0 compiles to Java 17 and bundles `zshield-core`.
2. **Replace v1.x (do not install side-by-side)**
   - Both versions share the `zimperium-zshield` artifactId; upgrade in place.
3. **Workspace keystore auto-scan removed**
   - Version 1.x scanned the workspace for the first `.ks` or `.jks` file and rewrote `--ks`.
   - Version 2.0 leaves `<signingArgs>` untouched from `.nwproj` unless you explicitly pass `keystorePath`, `signingArgs`, or `noSign: true`.
   - Any keystore filename/extension is now accepted (no `.ks`/`.jks` restriction).
4. **CI copy filename changed**
   - The generated copy beside the source `.nwproj` is now `<name>-ci.nwproj` (previously `<name>-jenkins.nwproj`).
5. **Deprecated `artifactPattern` field**
   - Existing Freestyle/Pipeline jobs containing `artifactPattern` continue to load without error, but the field is ignored; artifacts are always staged and archived from `zshield-android-artifacts/**` or `zshield-ios-artifacts/**`.

## New Capabilities in 2.0

- **Signing modes**: `noSign: true` clears `<signingArgs>`; `signingArgs` provides a raw override; `keystorePath` + `keyAlias` + `keystorePassEnvVar` + `keyPassEnvVar` generates `apksigner` (`.apk`) or `jarsigner` (`.aab`) arguments with `env:` password references.
- **macOS `ditto` for `.xcarchive`**: Preserves framework symlinks and resource forks on macOS agents instead of following symlinks with `ZipOutputStream`.
- **Platform derived from `.nwproj`**: `<platform type="android|ios">` is the source of truth; iOS jobs fail fast on non-macOS agents.
- **Standalone CLI (`zshield-cli`)**: Run the exact same `zshield-core` engine outside Jenkins in GitHub Actions, GitLab CI, or locally.
