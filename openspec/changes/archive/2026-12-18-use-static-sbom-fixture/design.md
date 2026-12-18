# Design

## Context

See proposal.md - Why. Current coupling:

- `SBOMToolTest` loads `target/bom.json` in three tests and asserts static `CURRENT_DEPENDENCIES` and `CURRENT_LICENSES` lists.
- `pom.xml` binds `cyclonedx-maven-plugin:makeAggregateBom` to `process-classes` so `target/bom.json` exists before the unit tests.
- `JarSmokeProbe` defaults to `target/bom.json`; `JarSmokeIT` starts it without a path argument.
- `src/test/resources/sbom/` already holds small CycloneDX fixtures (`aggregator.cdx.json`, `no-graph.cdx.json`, `components-without-library.cdx.json`).

## Goals / Non-Goals

**Goals:**

- SBOM unit tests run without a build-generated SBOM and without a test change on dependency bumps.
- The packaged-jar smoke probe still parses the project's own generated SBOM from the shaded artefact.
- `mvn verify` remains a single-run gate on a clean checkout.

**Non-Goals:**

- Changing `SBOMTool`, `AppDependencyRead` or the licence read behavior.
- Removing the CycloneDX plugin or the application SBOM artefact.
- Replacing the existing small fixtures.

## Decisions

### Full copy of the generated application SBOM as fixture

Copy the current `target/bom.json` to `src/test/resources/sbom/application.cdx.json` and point the three tests at `sbom/application.cdx.json` via the fixture root (`toolForProjectRoot(Paths.get("src/test/resources"))`).

Alternatives considered:

- *Trimmed synthetic fixture*: smaller and readable, but needs a hand-built graph with a root entry plus licence data, and must be rewritten when the tool or schema evolves. The user chose the full copy.
- *Generating the fixture during the build*: keeps the coupling the change is meant to remove.

### Expectations stay static and describe the fixture

`CURRENT_DEPENDENCIES` and `CURRENT_LICENSES` remain explicit sorted lists matching the fixture, renamed to make clear they describe the fixture (for example `APPLICATION_FIXTURE_DEPENDENCIES` / `APPLICATION_FIXTURE_LICENCES`). Deriving them from the fixture at test time would remove the assertion value.

### Smoke probe stays on the generated SBOM

`JarSmokeProbe` and `JarSmokeIT` keep using `target/bom.json`. That check verifies the packaged artefact parses the document the project itself emits, and it runs at `verify`, after `package`.

### CycloneDX generation returns to the default phase

With the unit tests off `target/bom.json`, the `process-classes` binding and its comment in `pom.xml` are removed, leaving `makeAggregateBom` in its default `package` phase. `mvn verify` still generates the SBOM before `JarSmokeIT`.

### Documentation update

`README.md` (Build section) and `AGENTS.md` (Build section) stop describing the unit tests as parsing `target/bom.json` and the `process-classes` ordering. The `pom.xml` comment goes with the binding.

## Risks / Trade-offs

- [Fixture drifts from what the installed CycloneDX plugin emits] -> The smoke probe still parses the freshly generated `target/bom.json`, so a schema/parser mismatch in real output fails the verify gate; the unit fixture is refreshed deliberately when the parser contract changes.
- [Tests no longer notice a wrong dependency list of the application] -> Intended: the assertion target is the SBOM read behavior, not the project's dependency set.
- [`mvn test` no longer produces `target/bom.json`] -> Not needed by unit tests; `mvn package` and `mvn verify` still produce it.
