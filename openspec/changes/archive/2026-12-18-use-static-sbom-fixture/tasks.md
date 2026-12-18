# Tasks

## 1. Fixture

- [x] 1.1 Copy the current `target/bom.json` to `src/test/resources/sbom/application.cdx.json` and verify it is an application SBOM with a root entry, dependency graph and licence data by parsing it with the CycloneDX `JsonParser`

## 2. Tests

- [x] 2.1 Point the three `SBOMToolTest` tests at `sbom/application.cdx.json` under `src/test/resources` and rename the expectation constants to fixture names; verify `mvn -Dtest=SBOMToolTest test` passes
- [x] 2.2 Verify the SBOM unit tests pass on a tree without `target/bom.json` by removing the file, running `mvn -Dtest=SBOMToolTest test`, and confirming it passes

## 3. Build and documentation

- [x] 3.1 Remove the `process-classes` binding and its comment from the CycloneDX plugin in `pom.xml` so `makeAggregateBom` uses its default `package` phase; verify a clean `mvn -Dtest=SBOMToolTest test` passes without producing `target/bom.json`
- [x] 3.2 Update the build sections in `README.md` and `AGENTS.md` to drop the test-time dependence on `target/bom.json` and the `process-classes` ordering; verify no documentation still says the SBOM tests parse `target/bom.json`

## 4. Integration verification

- [x] 4.1 Run `mvn clean verify` and verify it is green, `SBOMToolTest` passed against the fixture, `JarSmokeIT` passed against the generated `target/bom.json`, and `target/bom.json` was generated before the packaged-artefact verification
