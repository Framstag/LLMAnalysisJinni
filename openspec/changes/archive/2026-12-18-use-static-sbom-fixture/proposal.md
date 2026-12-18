# Proposal

## Why

The SBOM unit tests read `target/bom.json`, the aggregate SBOM the build generates for the application itself. That couples the unit tests to the build order: `target/bom.json` has to exist before the tests run, a dependency bump breaks the hardcoded expectation lists, and running a single test from an IDE fails on a clean tree because the Maven phase that generates the file never ran.

## What Changes

- Add a checked-in copy of the generated SBOM as a test fixture under `src/test/resources/sbom/`.
- Point the SBOM unit tests at the fixture instead of `target/bom.json`; the dependency and licence expectations become a contract with the fixture, not with the current `pom.xml`.
- Remove the need to generate the project SBOM before the unit test phase; the CycloneDX plugin may keep its default `package` phase, because the packaged-jar smoke test still runs after `package`.
- Keep the packaged-jar smoke probe (`JarSmokeProbe` / `JarSmokeIT`) reading the generated `target/bom.json`, so it still proves the project's own emitted SBOM parses from the shaded artefact.
- Update the build documentation (`README.md`, `AGENTS.md`) that describes the old test-time dependency on `target/bom.json`.

## Capabilities

### New Capabilities

- `sbom-test-fixture`: the SBOM unit tests read a checked-in SBOM fixture instead of the build-generated application SBOM, and a dependency change does not require touching the tests.

### Modified Capabilities

## Impact

- `src/test/resources/sbom/` gains the application SBOM fixture.
- `SBOMToolTest` loads the fixture instead of `target/bom.json`.
- `pom.xml` can drop the `process-classes` binding of the CycloneDX plugin.
- `README.md` and `AGENTS.md` build sections are updated.
- `JarSmokeProbe` and `JarSmokeIT` are unchanged.
