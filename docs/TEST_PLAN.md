# zshield-core Test Plan

This document tracks every test ID from the agreed test specification for Phase 1 (`zshield-core`) and later phases (`zshield-cli` and `jenkins-plugin`).

## Implemented in Phase 1 (`zshield-core`)

| ID | Test Method(s) | Status | Notes |
| --- | --- | --- | --- |
| P1 | `PlatformAndNwprojTest#testP1_deriveAndroidPlatform`, `testP1_deriveIosPlatform` | Implemented | Derives Android/iOS platform from `<platform type="...">`. |
| P2 | `PlatformAndNwprojTest#testP2_invalidXmlAndDtdRejected` | Implemented | Malformed XML and DOCTYPE/XXE rejected with `INVALID_INPUT`. |
| P3 | `PlatformAndNwprojTest#testP3_missingNwprojFile` | Implemented | Missing `.nwproj` rejected with `INVALID_INPUT`. |
| P4 | `PlatformAndNwprojTest#testP4_unknownPlatform` | Implemented | Unknown `<platform type="...">` rejected with `INVALID_INPUT`. |
| P5 | `PlatformAndNwprojTest#testP5_iosOnNonMacOsRejected` | Implemented | Tested via injectable OS name (`Linux`), not host OS. |
| O1 | `OverridesAndReportTest#testO1_noOverridesKeepsNwprojValuesUnchanged` | Implemented | Copy is byte-identical when no overrides are set. |
| O2 | `OverridesAndReportTest#testO2_apkOverrideOnlyChangesOriginalInput` | Implemented | Only `<originalInput>` becomes `@ZS_APK_PATH@`. |
| O3 | `OverridesAndReportTest#testO3_allAndroidOverrides` | Implemented | All Android overrides patched; nested `<sdk>` untouched. |
| O4 | `OverridesAndReportTest#testO4_iosSchemeAndConfigOverrideAndOmittedKeepsValue` | Implemented | Overridden iOS scheme patched; omitted config kept. |
| O5 | `OverridesAndReportTest#testO5_precedenceFlagOverEnvOverNwproj` | Implemented | Verifies `FLAG > ENV > NWPROJ` precedence. |
| O6 | `OverridesAndReportTest#testO6_resolutionReportContainsEverySettingWithSource`, `testO6_outputDirFlagAndDefaultSources` | Implemented | Every resolved setting (including `outputDir`, `workingCopy`, and `scpTool.step.*`) carries a `ValueSource`, with secrets masked. |
| S1 | `PathDetectorTest#testS1_scpToolExplicitFlag` | Implemented | Explicit path resolves with `FLAG`. |
| S2 | `PathDetectorTest#testS2_scpToolFromEnvVar` | Implemented | `ZSHIELD_SCP_TOOL` resolves with `ENV`. |
| S3 | `PathDetectorTest#testS3_scpToolFromPath` | Implemented | Fake `scp-tool` in temp `PATH` resolves with `DETECTED`. |
| S4 | `PathDetectorTest#testS4_scpToolFromMountedVolume` | Implemented | Mounted DMG glob under temp volumes dir resolves with `DETECTED`. |
| S5 | `PathDetectorTest#testS5_scpToolNotFoundListsSearchedLocations` | Implemented | `INVALID_INPUT` lists searched locations. |
| SG1 | `SigningArgsTest#testSG1_defaultSignModeLeavesNwprojSigningArgsUntouched` | Implemented | Default `SIGN` mode keeps `.nwproj` `<signingArgs>`. |
| SG2 | `SigningArgsTest#testSG2_noSignClearsSigningArgsAndRequiresNoPassword` | Implemented | `NO_SIGN` clears `<signingArgs>` and skips env-ref check. |
| SG3 | `SigningArgsTest#testSG3_emptySigningArgsInSignModeFails` | Implemented | Empty `<signingArgs>` in `SIGN` mode throws `INVALID_INPUT`. |
| SG4 | `SigningArgsTest#testSG4_convenienceInputsGenerateApksignerStringForApk` | Implemented | Generates apksigner args with `env:ZS_*` password refs. |
| SG5 | `SigningArgsTest#testSG5_convenienceInputsGenerateJarsignerStringForAab` | Implemented | Generates jarsigner args with `-storepass:env`/`-keypass:env`. |
| SG6 | `SigningArgsTest#testSG6_rawSigningArgsOverrideWinsOverConvenienceInputs` | Implemented | Raw `signingArgs` takes precedence over convenience inputs. |
| SG7 | `SigningArgsTest#testSG7_syntaxMismatchRejectedBothDirections` | Implemented | Rejects `--ks` on `.aab` and `-keystore` on `.apk`. |
| SG8 | `SigningArgsTest#testSG8_missingEnvVarNamedAndValueNeverPrinted` | Implemented | Missing env var named in error; secret values never printed. |
| SG9 | `SigningArgsTest#testSG9_secretsMaskedInReportAndCopy` | Implemented | Passwords masked as `***` in report and omitted from XML copy. |
| SG10 | `SigningArgsTest#testSG10_keystoreWithoutExtensionAccepted` | Implemented | Keystore path with no file extension accepted. |
| F1 | `PlatformAndNwprojTest#testF1_sourceNwprojAndSourceApkByteForByteUnchanged` | Implemented | Source `.nwproj` and `.apk` unchanged byte-for-byte. |
| F2 | `PlatformAndNwprojTest#testF2_commentsAndUntouchedXmlIdentical` | Implemented | Comments and untouched XML remain byte-identical. |
| F3 | `PlatformAndNwprojTest#testF3_ciCopyWrittenBesideSource` | Implemented | `<name>-ci.nwproj` written beside source `.nwproj`. |
| E1 | `EngineExecutionTest#testE1_dryRunWritesCopyAndDoesNotInvokeScpTool` | Implemented | Dry run writes copy and never executes `scp-tool`. |
| E4 | `EngineExecutionTest#testE4_scpToolNonZeroExitStopsSequence` | Implemented | Fake POSIX `scp-tool` exiting 1 stops sequence with `TOOL_FAILURE`. The resolution report is logged before the first step. |
| E5 | `EngineExecutionTest#testE5_emptyProtectedOutputFailsWithStagingFailure` | Implemented | Empty `<protectedOutput>` throws `STAGING_FAILURE`. |
| A1 | `ArtifactStagerTest#testA1_androidApkAndAabStagingPreservesLayout` | Implemented | Stages `.apk`/`.aab` preserving relative layout. |
| A2 | `ArtifactStagerTest#testA2_xcarchiveZipDittoOnMacPreservesSymlink`, `testA2_xcarchiveZipJavaFallbackDoesNotFollowSymlinks` | Implemented | macOS `ditto` preserves symlinks; Java fallback does not follow symlinks. |
| A3 | `ArtifactStagerTest#testA3_iosIpaCopiedAndNestedIpaInXcarchiveExcluded` | Implemented | Top-level `.ipa` copied; nested `.ipa` inside `.xcarchive` excluded. |
| A4 | `ArtifactStagerTest#testA4_staleOutputClearedBeforeStaging` | Implemented | Existing stale files in output dir are deleted before staging. |

## Implemented in Phase 2 (`zshield-cli`)

| ID | Test Method(s) | Status | Notes |
| --- | --- | --- | --- |
| A5 | `ZShieldCliTest#testA5_outputDirFlagAndArtifactSummary` | Implemented | Verifies `-o`/`--output-dir` staging and text + `--json` artifact summary. |
| E2 | `ZShieldCliTest#testE2_usageErrorsReturnExitCode2`, `testE2_coreExceptionExitCodeMapping`, `testE2_helpAndVersionReturnExitCode0` | Implemented | Verifies CLI exit codes (`0`, `2`, `3`, `4`, `5`) and usage validation. Tool and staging failures still print the resolution report first. |
| E3 | `ZShieldCliTest#testE3_streamingOutputAndResolutionReport`, `testE3_secretsNeverAppearInCliOutput` | Implemented | Verifies live `scp-tool` output streaming, resolution report formatting, and secret masking. |

## Implemented in Phase 3 & 4 (`jenkins-plugin`)

Jenkins tests use `JenkinsRule` and a fake POSIX `scp-tool` script, so no zShield installation or license is needed.

| ID | Test Method(s) | Status | Notes |
| --- | --- | --- | --- |
| I3 | `ZShieldBuilderTest#testI3_freestyleBuildDelegatesToCoreAndArchivesStagedArtifacts`, `testI3_configRoundTripKeepsNewAndLegacyFields`, `testI3_legacyV1JobXmlLoadsWithoutError`, `testI3_signingPasswordsFromEnvAreMaskedInConsoleAndXml`, `testI3_toolFailureAbortsBuildWithClearMessage` | Implemented | Freestyle delegation, config round-trip, v1.x XML compatibility, `withEnv`/credential secret masking in console & `-ci.nwproj`, and `TOOL_FAILURE` build abort handling. |
| I4 | `ZShieldBuilderTest#testI4_pipelineStepCompatibilityAndArtifacts` | Implemented | `zShieldProtection(...)` works as a Pipeline step inside `node {}` and archives staged artifacts. |
| I4b (added) | `ZShieldBuilderTest#testI4b_remoteAgentExecutionStreamsLogsAndArchives` | Implemented | Added beyond the original spec. Verifies the protection task runs on a remote agent, streams logs back, and archives from the agent workspace. |

## Deferred to Later Phases

| ID | Status | Reason for Deferral |
| --- | --- | --- |
| I1 | Deferred (Integration) | End-to-end run with a real `scp-tool`, a licensed zShield installation, and a real Android project. Needs a licensed tool and project that are outside this repository. |
| I2 | Deferred (Integration) | End-to-end run with a real `scp-tool` and a real iOS project on macOS. Same external dependencies as I1. |
