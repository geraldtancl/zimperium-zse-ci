# zshield-core Unit Tests

Run all modules' tests from the repository root with:

```bash
mvn -B clean verify
```

## Deferred Test IDs

The following test IDs are intentionally deferred and tracked in `docs/TEST_PLAN.md`:

- **I1, I2**: End-to-end runs with a real `scp-tool` (Android and iOS). These need a licensed zShield installation and real projects.

Implemented in later phases: A5, E2, E3 (`zshield-cli`), and I3, I4, I4b (`jenkins-plugin`).
