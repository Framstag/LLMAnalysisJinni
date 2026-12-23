# AGENTS.md — AI Agent Guide for LLMAnalysisJinni

## Project

LLMAnalysisJinni is a Java/Maven engine for scriptable LLM-based code analysis. It runs a DAG of small tasks instead of one huge prompt. Each task can use Handlebars prompts, JSON Schema responses, tag dependencies, loops, and MCP tool access.

Current domain: `analysis/software-architecture/`.

## Repo map

```text
.
├── AGENTS.md
├── LICENSE
├── Models.md
├── README.md
├── .github/workflows/            # CI (see Build)
├── LLMAnalysisJinni.iml          # local IDE file
├── mise.toml
├── mise.local.toml               # local Mise overrides
├── openspec/
├── analysis/software-architecture/
├── examples/
├── guidelines/
│   ├── CodeStyles.md
│   └── TestApproach.md
├── src/
├── target/                       # generated build output
└── workspaces/                   # local analysis workspaces
```

## Main Java areas

```text
src/main/java/com/framstag/llmaj/
  Main.java               # Picocli entry point
  AnalysisContext.java    # project/workspace/state context
  cli/                    # workspace, analyse, document, state, tools
  config/                 # config.json load/store
  handlebars/             # prompt/result template factory
  json/                   # Jackson/ObjectMapper helpers
  lc4j/                   # LangChain4j execution and tool filtering
  state/                  # analysis.json persistence and loop state
  tasks/                  # YAML task loading, DAG scheduling, state.json
  tools/                  # MCP tool registration and implementations
```

## Guidelines

Do not duplicate project rules here. Use:

- `guidelines/CodeStyles.md`
- `guidelines/TestApproach.md`
- `Models.md`
- `README.md`
- `analysis/software-architecture/README.md`

## Environment

```bash
mise install
```

`mise install` also provides the OpenSpec validation tool in the pinned version, so that the developer validates
the specifications with the version the CI run uses.

Stack:

- Java 25
- Maven 3.10 or newer
- Node 22
- Pandoc

## Build

```bash
mvn verify -DskipTests
mvn verify
```

The aggregate SBOM of the project is generated in the `package` phase. The SBOM unit tests parse a checked-in fixture under `src/test/resources/sbom`, not `target/bom.json`, so a dependency change does not require a test change. The packaged-artefact smoke test still parses the generated `target/bom.json`, so `mvn package` and `mvn verify` work in a single run on a clean checkout.

The same gate runs in CI. The `CI` workflow (`.github/workflows/ci.yml`) validates the OpenSpec specifications and then runs `mvn -B verify` on every push to `main`, on every pull request, and on demand. It runs the documented gate rather than a reduced substitute, so a run that only compiles or only runs the tests on the full classpath is not accepted as verification. The check is advisory until branch protection on `main` requires it; enabling that is a repository setting, not part of the workflow file.

The specification validation runs the strict mode, so a specification that reports a warning fails the run as well. The version of the validation tool is pinned in `mise.toml` and in the workflow, and a test keeps the two pins equal.

The build requires Maven 3.10 or newer. `maven-enforcer-plugin` fails a build on an older Maven and names the version it found, so a build environment cannot silently fall back to an older Maven. `mise.toml` pins the Maven tool to the version the build requires, and the `CI` workflow installs that same version instead of using the Maven of the runner image; a test keeps the requirement in the build, the pin in `mise.toml` and the version the workflow installs equal.

`mvn verify` also runs the artefact smoke test (`smoke/JarSmokeIT`) against the packaged
`target/LLMAnalysisJinni-jar-with-dependencies.jar`. It checks that the jar reports
diagnostics on the console and that XML parsers can be created from it, because classes
that are only resolved at runtime (logback configurators, XML parser implementations) are
invisible to the unit tests, which run on the full classpath. Do not enable
`minimizeJar` in the shade configuration: it removes exactly those classes. A jar run that
produces no output at all is a packaging defect, not a silent success.

JLine's terminal calls restricted `java.lang.foreign` methods. The executable jar declares
`Enable-Native-Access: ALL-UNNAMED` in its manifest, which the JDK honours for `java -jar`.
When starting the application any other way, for example with `mvn exec:java`, pass the
equivalent `--enable-native-access=ALL-UNNAMED` (for example through `MAVEN_OPTS`), so that
no native access warning is printed and the TUI keeps working once the JDK starts blocking
restricted methods.

## CLI

### Init workspace

```bash
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- \
  workspace init \
  --modelProvider=OLLAMA \
  --modelUrl=http://localhost:11434 \
  --model="qwen2.5:7b" \
  -j=true \
  --project=<project-dir> \
  --analysis=analysis/software-architecture \
  <workspace-dir>
```

Writes `config.json` into the workspace.

### Analyse

```bash
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- analyse <workspace-dir>
```

Outputs:

- `analysis.json`
- `state.json`

### Document

```bash
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- document <workspace-dir>
```

Outputs `Documentation.adoc`. The rendered template is chosen with `-t`/`--template`, the template name under the
analysis directory's `documentation/` directory without the `.hbs` suffix; it defaults to `Documentation.adoc`.

### State helpers

```bash
# show task state
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- state dump <workspace-dir>

# clear task state, keep analysis.json
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- state clear <workspace-dir>

# drop selected task states
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- state drop <workspace-dir> TaskId

# report the token usage of a workspace (table, or JSON with --json)
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- state tokens <workspace-dir>

# run selected active tasks only (`-o` is a single value: repeat it or use a comma-separated list;
# the workspace directory may be given before or after the option)
mvn exec:java -Dexec.mainClass="com.framstag.llmaj.Main" -- analyse -o TaskId <workspace-dir>
```

## Analysis pipeline

`analysis/software-architecture/tasks.yaml` defines the DAG. Rough flow:

1. tool/version
2. README locate
3. project summary
4. build systems
5. module discovery
6. per-module purpose/architecture/build/language analysis
7. SBOM load/dependency/license/technology analysis
8. file statistics/code size
9. Java parser reports
10. Java metric evaluations
11. documentation render

See `analysis/software-architecture/README.md` for task table and quality ratings.

## Task YAML

New analysis features usually need only YAML, prompts, and schemas.

```yaml
---
id: MyTaskId
name: Human-readable name
systemPrompt: prompts/systemprompt.md
prompt: prompts/my_task.md
responseFormat: results/MySchema.json
responseProperty: myProperty
active: true
dependsOn:
  - some_tag
tags:
  - my_tag
loopOn: /modules/modules
toolWhitelist:
  - filesystem_get_all_files_in_dir
```

Rules:

- `dependsOn` references tags, not task IDs.
- `tags` unlock dependent tasks.
- `active` defaults to `true`.
- `loopOn` is a JSONPath into `analysis.json`.
- `responseProperty` stores the result.
- `toolWhitelist` / `toolBlacklist` are regex filters matched against the whole tool name; an empty whitelist permits every tool, the whitelist keeps and the blacklist carves out of the whitelist, and a pattern that is not a valid regular expression fails task loading.

Validation checks required fields, tag references, dependency cycles, active `executeOnly` targets, and JSON Schema syntax.

## Prompt model

Handlebars templates can use:

- `context` — project root, workspace, config, analysis state
- `analysis` — `analysis.json`
- `currentLoopElement` — current loop item
- `loopIndex` — current loop index
- partials like `{{> macros/list_of_modules}}`

Template root is the active analysis directory.

## LLM execution

Each task expects JSON matching `responseFormat`.

Runtime:

- prompt is patched with schema description
- tool calls may happen before final answer
- Ollama can use native JSON when `-j=true`
- OpenAI uses tool calls first, then final JSON-only call
- JSON is extracted, parsed with Jackson, then schema-validated
- a rejected response (no response text, no JSON payload, unparseable payload, schema violation, repeated tool call in sequence) is attempted again, up to the `retries` attempt budget of the workspace config (default 3, `1` disables)
- every attempt is a fresh conversation; from the second attempt on the user message carries a repair hint naming the reason and the schema violations
- only a conformant response is stored; a step whose attempts are all rejected is marked failed and writes no response property
- retriable model errors (timeout, rate limit, server error) are attempted again; non-retriable ones (authentication, unknown model, invalid request) and IO failures fail the step immediately
- a tool error does not fail the step: arguments the framework cannot prepare, and a tool that raises, are returned to the model as the tool result, so it can correct the call and continue
- a tool name that does not exist is answered with the tool result naming the requested name and the tools that are available, instead of ending the attempt
- a tool the task's whitelist and blacklist do not permit is refused the same way and is not executed, even when the tool service registers it; the refusal names the requested tool and the permitted tools
- the tool-call rounds a model may use within one attempt are bounded by `maxToolRoundTrips` (workspace config, default 10, minimum 1); the round beyond the bound is not executed, the attempt is rejected with a reason naming the bound, and the step's attempt budget decides what follows
- a tool call repeated directly in sequence (same tool name and canonically equal arguments as in the directly preceding tool round, or twice in the same round) is not executed: the attempt is rejected with `repeated tool call in sequence`, retried in a fresh conversation, and the repair hint names the repeated call and tells the model not to repeat it. A call repeated after other tool calls in between is executed, its tool result carries a warning that the call was made earlier and the result is unchanged, and the engine logs a warning naming the tool. No configuration option controls this rule

Do not assume invalid JSON aborts a run. It is reported as a rejected attempt and retried.

## MCP tools

Registered in `ToolFactory.java`:

- `info`
- `fileio`
- `filesystem`
- `sbom`
- `filestatistics`
- `java`

Use narrow tool whitelists. Broad wildcards need justification.

Adding a new MCP tool requires Java changes.

## State

Workspace:

```text
<workspace-dir>/
  config.json     # model, paths, runtime options
  analysis.json   # accumulated analysis results/context
  state.json      # task execution state
  logs/           # per-task conversation logs; engine.log for the engine's own records while the TUI runs
```

While the TUI is the display mode, the engine's own log records go to `logs/engine.log`
(overwritten per run, one warning or error also shown inside the TUI frame) instead of the terminal.

Task states:

- `PENDING`
- `PROCESSING`
- `SUCCESSFUL`
- `FAILED`

Successful task tags unlock dependents. Loop tasks remember successful indices and skip them on rerun.

A task step (a non-loop task, or one loop index) is attempted up to `retries` times before it is marked
failed. A failed task is executed again on the next run. Each attempt leaves its own chat log, and every
retry is reported in the TUI, the piped output and the engine log.

`state dump` marks a task as `x` when it was successful, `!` when it failed, ` ` when it is pending, `/`
when it is inactive, and `-` otherwise. A failed task is not marked `x`, so the next run executes it
again.

### Token usage

`state.json` carries the token usage of every executed step: `tokenUsage` for the task and
`indexTokenUsage` for the loop indices of a loop task. The figure of a step is the sum of the
attempts of its last execution, so a retried step reports what it really cost. No per-attempt
history is kept, and the usage of a failed step is kept because the tokens were spent.

`state tokens <workspace>` reports the total of a workspace, the usage per task and the usage per
loop index; `--json` writes the same data as JSON. The recorded figure describes the last execution
of a step, not the sum of all runs of the workspace.

## Add analysis domain

Create:

```text
analysis/my-domain/
  tasks.yaml
  prompts/
  results/
  macros/       # optional
  facts/        # optional
  documentation/# optional
```

Initialize with:

```bash
--analysis=analysis/my-domain
```

For normal analysis tasks, add prompts, schemas, YAML, update domain README, run tests. Add Java only for new tools or engine changes.

## Testing

Use JUnit unit tests. See `guidelines/TestApproach.md`.

Current tests cover JSON helpers, filesystem tools, Java tools, SBOM tools, task definitions, and documentation templates.

## OpenSpec

Use OpenSpec for structured changes.

```text
openspec/config.yaml
openspec/changes/
openspec/specs/
```

Workflow: propose → apply → verify → archive. Keep specs small and testable.

## Common pitfalls

- Do not add Maven deps for analysis logic.
- Put static knowledge in `facts/`, dynamic snippets in `macros/`.
- Use tags in `dependsOn`, not task IDs.
- Every task needs `responseFormat`.
- `active: false` tasks do not run by default.
- A schema violation is a failure, not a warning: the step is retried and then marked failed.
- Each attempt writes its own chat log (`logs/<TaskId>.log`, `logs/<TaskId>.attempt2.log`, ...).
- Use `state clear`/`state drop` for task reruns; do not delete `analysis.json` unless intended.
- Avoid broad tool wildcards.
- Do not change Java parser behavior without tests.

## Models

See `Models.md`.

Useful Ollama models:

- `qwen2.5:7b` — OK, small context
- `qwen3:4b` — bigger context, more creative
- `gpt-oss:20b` — better results, slower

Use `-j=true` when native JSON mode is supported.
