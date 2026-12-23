# Design

## Context

See `proposal.md` - Why. The relevant current state:

- `pom.xml` pins each dependency version by hand. The five LangChain4j artifacts carry five versions (`1.21.0` for the stable modules, `1.21.0-beta31` for `langchain4j-local-ai` and `langchain4j-mcp`); the three Jackson 2 artifacts all read `2.22.2`, yet the resolved tree is skewed because the versions are chosen per artifact and transitive requirements win where they are nearer: `jackson-annotations` 2.22, `jackson-core` and `jackson-databind` 2.22.1, the declared modules 2.22.2.
- `maven-surefire-plugin` is not declared at all; it resolves to the version the installed Maven maps to the `test` phase (3.6.1 with Maven 3.10.3). `maven-failsafe-plugin` is declared at 3.5.4.
- `maven-enforcer-plugin` requires Maven 3.6.3. `mise.toml` pins the Maven tool as `"3"`, which resolves to whatever 3.x is current. `.github/workflows/ci.yml` provisions Java 25 but no Maven, so the run uses the runner image's Maven.
- The project's LLM path has a synchronous adapter (`StreamingChatModelAdapter`) over the OpenAI streaming model; the streaming handler there already implements `onError`, which is the failure path LangChain4j 1.25 moved streamed failures to.
- `com.networknt:json-schema-validator:3.x` pulls Jackson 3 (`tools.jackson.*`) transitively. Both Jackson majors are on the classpath, and the project also imports Jackson 3 directly (`tools.jackson.databind.JsonNode` in `SchemaViolationReport`, `tools.jackson.core.TokenStreamLocation` in `ConfigLoader` and `TaskManager`), so the Jackson 3 line is part of the project's own API surface and not only a transitive. The validator 3.0.9 declares `version.jackson=3.1.8`, an older line than the 3.2.1 resolved today.

## Goals / Non-Goals

**Goals:**

- Bring the direct dependencies and the build plugins to their current releases, with the security-relevant Jackson patches included.
- Have one declared version per artifact family, so no build can combine different versions of one family and a future version bump happens in one place.
- Declare every build plugin the gate runs, so the gate does not depend on the Maven installation's default plugin versions.
- Make Maven 3.10 the declared minimum and have every environment that builds the project use a Maven that satisfies it.

**Non-Goals:**

- Do not move to Jackson 3. The two majors coexist and are consumed by different libraries; unifying them is a separate change.
- Do not adopt prerelease build plugins (`maven-compiler-plugin` 4.0.0-beta, `maven-jar-plugin` 4.0.0-beta); their current stable releases stay.
- Do not take `junit-bom` 6.2.0-M1; 6.1.3 is the current stable release.
- Do not change application behaviour: no task YAML, prompt or schema changes, and the only source change is the call-site adaption that JavaParser 3.29 requires in `JavaFileParser`.

## Decisions

### D1: Umbrella BOMs instead of per-artifact version pins

Import `dev.langchain4j:langchain4j-bom:1.25.0` and `com.fasterxml.jackson:jackson-bom:2.23.1` in `dependencyManagement` and drop the explicit versions, keeping only the three Jackson 2 artifacts and the five LangChain4j artifacts declared.

- Rationale: the LangChain4j BOM manages the stable modules at 1.25.0 and the beta modules at 1.25.0-beta35, which is exactly the pairing the release notes prescribe; the Jackson BOM resolves every Jackson 2 artifact to one version and removes the skew that exists now.
- Alternative considered: bump each version by hand. Rejected: it keeps the family-drift failure mode and would need the same hand edits next release.

### D2: Manage the Jackson 3 family as well, and keep the two majors apart

Keep the Jackson 2 artifacts at the 2.23.1 line and manage the Jackson 3 artifacts with `tools.jackson:jackson-bom:3.2.4`.

- Rationale: `json-schema-validator` 3.0.9 declares Jackson 3.1.8, an older line than the 3.2.1 the project resolves and imports today, so without management the bump silently downgrades a directly imported library. 3.2.4 is the current patch release of the line the project already runs, so it moves the project neither to another line nor to a new minor.
- Alternative considered: accept the 3.1.8 the validator declares. Rejected: it downgrades a library the project imports, and the downgrade is declared nowhere.
- Alternative considered: unify both majors on one Jackson version. Rejected: that is a migration of its own; the two majors stay apart.
- Verification: after the bump, `dependency:tree` is checked that each of the LangChain4j, Jackson 2 and Jackson 3 families resolves to one version.

### D3: Maven 3.10 minimum, provisioned in every build environment

Raise `requireMavenVersion` to `3.10.0` (a plain version in this rule is the minimum), pin the Maven tool in `mise.toml` to the exact version (3.10.3), and make CI provision that Maven instead of using the runner image's default, since the default is not guaranteed to satisfy 3.10.

- Rationale: a declared minimum is only real if every environment enforces or provisions it; the runner image's Maven is an uncontrolled input.
- Alternative considered: a Maven Wrapper (`mvnw`). Rejected for this change: it adds wrapper files and changes every documented `mvn` invocation, and the project already has a toolchain file to pin against.
- Alternative considered: a third-party setup action. Rejected: an extra supply-chain input for a one-line download.

### D4: Pin the test-runner plugins

Declare `maven-surefire-plugin` and `maven-failsafe-plugin` at 3.7.0 (which requires Maven 3.9.0, satisfied by the new 3.10 floor) and update `maven-enforcer-plugin` to 3.7.0.

- Rationale: the gate must run the same runner versions everywhere; the failsafe version is part of the packaged-artefact verification.

### D5: Land the updates in phases, each verified and revertible

Order: low-risk patch/minor bumps, then Jackson, then LangChain4j, then JavaParser/JLine, then the plugin/Maven-floor work.

- Rationale: the LangChain4j jump is the only one with a cross-cutting behaviour change, and JavaParser and JLine change parsing and terminal behaviour; keeping them in their own commits makes a bisect meaningful and the rollback per phase a `git revert`.

## Risks / Trade-offs

- [LangChain4j 1.25 changed streamed failures to reach `onError` instead of being thrown, and the streamed transport is only reached through the OpenAI provider] -> the existing `StreamingChatModelAdapter.onError` already completes the future exceptionally, so the adapter is unchanged; the live run on the upgraded stack used the `ollama` blocking transport, so the streamed path is covered by `StreamingChatModelAdapterTest` and `AnalyseCmdStreamingProviderTest` only, which is accepted for this change.
- [The LangChain4j MCP module is beta, so no API-stability promise between beta31 and beta35] -> the used classes and builder methods were verified present in 1.25.0-beta35 by decompiling the published jars; the tool-execution tests cover behaviour. An end-to-end MCP run is not part of this change: no workspace registers an MCP server and none is introduced here.
- [JavaParser 3.29.0 widened `NameExpr.resolve()` and can change parser behaviour] -> the call site now skips a resolved type declaration instead of assuming a value declaration; the project's own rule is not to change parser behaviour without tests, so the Java parser and metric tests are the gate.
- [JLine 4.7.x changes terminal startup and the native-access path] -> the TUI is exercised manually and the `Enable-Native-Access` manifest entry is re-checked; `JarSmokeIT` covers the shaded artefact.
- [CI provisioning fails or the version is not downloadable] -> the provisioning step is explicit and fails the run loudly rather than silently falling back to the runner default.
- [The project imports Jackson 3 through `json-schema-validator`, so that transitive's version is an API surface] -> the Jackson 3 family is managed by its own BOM at 3.2.4, so a dependency change cannot silently move or downgrade it.
- [Importing the Jackson 3 BOM makes `versions:display-dependency-updates` report the BOM's own managed artifacts, currently 3.2.4 -> 3.3.1] -> this is noise from the imported management, not a stale direct dependency; the direct dependencies report no update, and the Jackson 3 line is moved deliberately when a later change chooses to.
- [The `openspec` used locally is newer than the version CI pins] -> the change is validated with the CI-pinned 1.14.3.

## Migration Plan

1. Phase per decision D5; `mvn -B verify` must be green before the next phase.
2. Each phase is one commit, so a rollback is `git revert <commit>`.
3. No workspace, `analysis.json`, `state.json`, task YAML, or prompt migration.

## Open Questions

- None blocking. Whether to also pin the Java tool in `mise.toml` to an exact build (it reads `openjdk-25` today) is left to a later change; the CI run already pins Java 25 through `actions/setup-java`. Whether to move the Jackson 3 family from the 3.2 line to 3.3 is likewise left to a later change; the design pins 3.2.4 because it is the line the project already runs.
