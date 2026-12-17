# zshield-core Unit Tests

Run all unit tests from the repository root with:

```bash
mvn -B clean test
```

## Deferred Test IDs

The following test IDs are intentionally deferred to later phases and are tracked in `docs/TEST_PLAN.md`:

- **A5**: Deferred to the `zshield-cli` phase (CLI output/artifact reporting behavior).
- **E2, E3**: Deferred to the `zshield-cli` phase (CLI argument/exit-code mapping and CLI execution output).
- **I1, I2, I3, I4**: Deferred to integration and `jenkins-plugin` phases (real `scp-tool` and Jenkins wrapper tests).
