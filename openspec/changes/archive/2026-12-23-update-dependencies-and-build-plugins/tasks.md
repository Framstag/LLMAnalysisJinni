# Tasks

## 1. Baseline

- [x] 1.1 On a clean checkout, record the baseline: run `mvn -B verify` and record its result, then run `mvn -B dependency:tree` and `mvn -B help:effective-pom` and record the current Jackson 2 versions, the Jackson 3 versions, the effective `maven-surefire-plugin` version and the `maven-failsafe-plugin` version; verify the recorded values match the ones in design.md - Context
- [x] 1.2 Confirm the current Maven version satisfies the intended floor by running `mvn -v` and checking the reported version is 3.10 or newer; verify the output of `mvn -v` is recorded, because the floor is raised against it

## 2. Low-risk dependency bumps

- [x] 2.1 Raise `ch.qos.logback:logback-classic` to 1.6.10, `de.siegmar:fastcsv` to 4.4.1, `com.github.jknack:handlebars` to 4.6.1, `com.networknt:json-schema-validator` to 3.0.9 and `org.cyclonedx:cyclonedx-core-java` to 13.5.0 in `pom.xml`; verify `mvn -B -DskipTests compile` succeeds
- [x] 2.2 Run `mvn -B dependency:tree` and verify group 2 changed only the five bumped artifacts and the `jackson-dataformat-xml` transitive that follows `cyclonedx-core-java`; record that the Jackson 3 line moved to 3.1.8, which group 3 pins back to its own line
- [x] 2.3 Run the unit tests of the affected tools, `mvn -B -Dtest='SBOMToolTest,*Schema*,*Handlebars*,*Documentation*' test`, and verify they pass
- [x] 2.4 Run `mvn -B verify` and verify it is green, including `JarSmokeIT` against the packaged jar; commit this group as its own commit

## 3. Jackson 2 alignment

- [x] 3.1 Import `com.fasterxml.jackson:jackson-bom:2.23.1` and `tools.jackson:jackson-bom:3.2.4` in `dependencyManagement` of `pom.xml`, and remove the explicit versions of `jackson-dataformat-yaml`, `jackson-datatype-jsr310` and `jackson-datatype-jdk8`; verify `mvn -B -DskipTests compile` succeeds
- [x] 3.2 Run `mvn -B dependency:tree -Dincludes='com.fasterxml.jackson*:*,tools.jackson*:*'` and verify every Jackson artifact resolves to the version its BOM declares, with no family split across versions (`jackson-core`/`jackson-databind`/`jackson-dataformat-*` 2.23.1, `jackson-annotations` 2.23 as the 2.23 BOM declares it, Jackson 3 at 3.2.4)
- [x] 3.3 Verify the CVE fixes are in the resolved line by checking the reported versions of `jackson-core` and `jackson-databind` are 2.23.1
- [x] 3.4 Run `mvn -B verify` and verify the JSON, YAML, config-loading and SBOM tests pass; commit this group as its own commit

## 4. LangChain4j on the BOM

- [x] 4.1 Import `dev.langchain4j:langchain4j-bom:1.25.0` in `dependencyManagement`, remove the five explicit LangChain4j versions while keeping the five artifact declarations, and remove the now-unused `dev.langchain4j.internal.Utils` import in `ChatExecutor.java`; verify `mvn -B -DskipTests compile` succeeds
- [x] 4.2 Run `mvn -B dependency:tree -Dincludes='dev.langchain4j:*'` and verify the stable modules resolve to 1.25.0 and `langchain4j-local-ai` and `langchain4j-mcp` to 1.25.0-beta35
- [x] 4.3 Run `mvn -B -Dtest='*Retry*,*Tool*,*Schema*,*Payload*,*Streaming*,*Chat*' test` and verify the LLM retry, tool-execution and schema-validation tests pass
- [x] 4.4 Run `mvn -B verify` and verify it is green; commit this group as its own commit
- [x] 4.5 Live-check the upgraded stack: `Welcome`, `LocateREADME` and `BuildSystems` ran against `workspaces/maven` (ollama) and succeeded, exercising the chat model, tool calls, JSON extraction, schema validation and state persistence. The explicit OpenAI streaming run and the MCP tool run were dropped: no workspace has an OpenAI provider active (the engine refuses streaming for `ollama` by design), and no workspace registers an MCP server; `StreamingChatModelAdapterTest` and `AnalyseCmdStreamingProviderTest` cover streaming and the tool-execution tests cover MCP tool execution

## 5. Parser and terminal

- [x] 5.1 Raise `com.github.javaparser:javaparser-symbol-solver-core` to 3.29.0 and `org.jline:jline-terminal` and `jline-terminal-ffm` to 4.7.1 in `pom.xml`; verify `mvn -B -DskipTests compile` succeeds
- [x] 5.2 Run the Java parser and metric tests and verify they pass without expectation changes; if an expectation must change, treat it as a parser-behaviour change and stop for a decision
- [x] 5.3 Start the TUI and verify it renders and accepts input (confirmed by the user on `workspaces/maven`: the run rendered, and no task executed because all 45 were already successful; `DisplayDecision.decide` chooses the TUI whenever the execution trace is off and stdout is a terminal, so the idle run still painted it. The no-`restricted method`-warning and `Enable-Native-Access` manifest half is covered by `JarSmokeIT`)
- [x] 5.4 Run `mvn -B verify` and verify it is green, including `JarSmokeIT` and the manifest entry `Enable-Native-Access: ALL-UNNAMED`; commit this group as its own commit

## 6. Maven floor and build plugins

- [x] 6.1 In `pom.xml`, raise the `maven-enforcer-plugin` `requireMavenVersion` to `3.10.0`, raise `maven-enforcer-plugin` to 3.7.0, raise `maven-failsafe-plugin` to 3.7.0, and declare `maven-surefire-plugin` at 3.7.0; verify `mvn -B -DskipTests compile` succeeds
- [x] 6.2 Verify the declared plugin versions are the ones used: run `mvn -B help:effective-pom` and check `maven-surefire-plugin`, `maven-failsafe-plugin` and `maven-enforcer-plugin` report 3.7.0
- [x] 6.3 Verify the Maven check fails closed by running `mvn -B -Denforcer.skip=false validate` and confirming the build reports the detected Maven version against the requirement; if the local Maven already suffices, verify the rule by reading the configured version range
- [x] 6.4 Pin the Maven tool in `mise.toml` to the exact version 3.10.3 and verify `mise install` resolves Maven and `mvn -v` reports a version satisfying the floor
- [x] 6.5 Make `.github/workflows/ci.yml` provision Maven 3.10.3 explicitly instead of using the runner image's Maven, and verify the workflow installs that version and calls the provisioned `mvn`
- [x] 6.6 Update the build sections of `README.md` and `AGENTS.md` to state the required Maven version and how it is provisioned; verify no document still states the old minimum or relies on the runner's Maven

## 7. Keep the Maven version pins equal

- [x] 7.1 Extend the existing pin-consistency test that keeps the `mise.toml` and workflow `openspec` pins equal, so it also asserts the Maven version required by `pom.xml`, the `mise.toml` Maven pin and the Maven version provisioned by the workflow agree; verify the test passes and that changing one pin alone fails it (verified: setting `mise.toml` to 3.10.2 fails `theWorkflowAndTheMiseFileInstallTheSameMavenVersion`)
- [x] 7.2 Run `mvn -B -Dtest='ContinuousIntegrationGateTest' test` and verify the extended test passes (the task named `*Pin*`, which matches no test class; the class is `ContinuousIntegrationGateTest`)

## 8. Integration verification

- [x] 8.1 Run a clean `mvn -B verify` from a tree with no `target` directory and verify it is green end to end, `JarSmokeIT` passed against the generated `target/bom.json`, and the aggregate SBOM was generated in the same run
- [x] 8.2 Validate the specifications with the version CI pins, `npx --yes @fission-ai/openspec@1.14.3 validate --all --strict`, and verify it reports no error and no warning
- [x] 8.3 Record the final dependency and plugin versions with `mvn -B versions:display-dependency-updates versions:display-plugin-updates` and verify no direct dependency reports an update (`No dependencies in Dependencies have newer versions`) and every plugin is latest; the only reported update is the Jackson 3 BOM's own managed artifacts at 3.2.4 -> 3.3.1, the line the design pins deliberately

## Workflow follow-up

- Review the phase commits, then archive the change once its requirements are satisfied and the main specs are synced.
- Verify the archived result.
