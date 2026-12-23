# Proposal

## Why

The build's direct dependencies and build plugins have fallen behind their current releases, and the way their versions are declared has two concrete defects: the five LangChain4j artifacts are hand-pinned per artifact, so a stable module and a beta module can drift apart, and the three Jackson 2 artifacts resolve to three different patch levels (`jackson-annotations` 2.22, `jackson-core`/`jackson-databind` 2.22.1, the dataformat/datatype modules 2.22.2). Two of the pending Jackson patches carry CVE fixes. The build also declares a minimum Maven version that predates the plugins it could use, and it does not declare a version for the test-runner plugins at all, so `mvn verify` runs with whatever Maven ships.

## What Changes

- Refresh the direct dependencies to their current releases: Jackson 2.23.1 (CVE-2026-142547, CVE-2026-142548), LangChain4j 1.25.0 and 1.25.0-beta35, CycloneDX core 13.5.0, JavaParser 3.29.0, JLine 4.7.1, Handlebars 4.6.1, json-schema-validator 3.0.9, Logback 1.6.10, fastcsv 4.4.1.
- Replace the five hand-pinned LangChain4j versions with the `langchain4j-bom` import, so the stable modules and the beta modules (`langchain4j-local-ai`, `langchain4j-mcp`) move together.
- Replace the three hand-pinned Jackson 2 versions with the `jackson-bom` import, so every Jackson 2 artifact resolves to one version, and manage the Jackson 3 artifacts with `tools.jackson:jackson-bom`, so the version the validator would otherwise dictate cannot downgrade the Jackson 3 line the project imports.
- Update the build plugins and declare the missing test-runner plugin versions, so the build gate runs with pinned plugin versions instead of Maven's defaults.
- **BREAKING** for build environments: raise the required Maven version to 3.10, and make the environments that build the project provision that version instead of inheriting whatever Maven is installed.

## Capabilities

### New Capabilities

- `dependency-version-management`: how the build declares the versions of its dependencies and its own build plugins, so that the versions are current, consistent across an artifact family, and do not depend on the Maven installation's defaults.

### Modified Capabilities

- `continuous-integration`: the verification run must use the Maven version the build declares, so the run cannot pass on a Maven installation that the build no longer supports.

## Impact

- `pom.xml`: `dependencyManagement` gains three BOM imports; the direct dependency versions and the plugin versions change; `maven-enforcer-plugin` gains the raised Maven floor and the `maven-surefire-plugin`/`maven-failsafe-plugin` versions are declared.
- `mise.toml`: the Maven tool is pinned to the version the build requires.
- `.github/workflows/ci.yml`: the run provisions the declared Maven version instead of the runner's default.
- `README.md` and `AGENTS.md`: the build sections state the required Maven version.
- JavaParser 3.29 widened `NameExpr.resolve()` from `ResolvedValueDeclaration` to `ResolvedDeclaration`, so `JavaFileParser` adapts its call site: it treats only a resolved value declaration as a type source and skips a resolved type declaration. This is the only source change the update needs.
- The SBOM unit tests read a checked-in fixture, so a dependency change does not require a test change; `JarSmokeIT` still parses the generated `target/bom.json`.
