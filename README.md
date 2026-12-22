# README

[![CI](https://github.com/Framstag/LLMAnalysisJinni/actions/workflows/ci.yml/badge.svg)](https://github.com/Framstag/LLMAnalysisJinni/actions/workflows/ci.yml)

## About

This is a small experiment to find out how we can use LLMs for
big code analysis tasks, where just dropping all code into the LLM and calling a (huge) number of manual prompts is not possible because of context size limits and context quality issues with much data.

The general assumption is that switching from a big prompt an all data in to an iterative approach with small consecutive prompts should be more successful.

The application implements the following strategies to handle the above issues:

* Automate prompt calling using a scriptable execution engine
* Enforce JSON response in all cases, using custom managed result object JSON schemas as input to the LLM.
* Explicitly build an "over all" state/context in form of a JSON structure (in memory and on disk).
* Use a template engine to enrich prompts with dynamic content from this state, thus building minimal prompts as small and selective as possible.
* Use template inclusion to centralize common facts for multiple prompts.
* Allow looping over substructures of the context state, thus allow iterations over findings (like the list of identified source modules).
* Implement dependency handling between prompt calls to allow the engine to always call prompts at times, where depending on information was successfully gathered.
* Store execution state to be able to recover from execution failures.
* Use a template engine to postprocess the gathered state and generate a summarizing documentation again.  
* Make use of embedded MCP tools, to modularize analysis capabilities and make the engine extendable. 
 
The current code implements prompts, result objects and documentation templates for executing a simple software architecture analysis.

However, the engine could be used for other purposes, too

## License

The software and the prompts are licensed under GPL.

## Setup

We use [Mise](https://mise.jdx.dev/) for a definition of used developer tools versions. See the `mise.toml` for details.

For coding agents and developer conventions, see `AGENTS.md` and the files in `guidelines/`.

## Build

The SBOM unit tests parse a checked-in copy of an application SBOM under `src/test/resources/sbom`, so they do not depend on the build generating the project SBOM first. The build still generates the aggregate SBOM under `target` in the `package` phase for the packaged-artefact verification, so a single command is enough on a clean checkout:

```
mvn clean package
```

With the artefact smoke test included (see below), use:

```
mvn verify
```

The build requires Maven 3.10 or newer; `maven-enforcer-plugin` fails a build on an older Maven and names the version it found. `mise install` provides the required version, and the CI workflow installs the same version rather than using the Maven of the runner image.

The build also produces a self-contained artefact, `target/LLMAnalysisJinni-jar-with-dependencies.jar`, which can be started with `java -jar`. The `verify` phase runs an artefact smoke test against it, because the unit tests run on the full classpath and cannot see that a class only resolved at runtime is missing from the packaged jar. That test checks that the jar writes diagnostics to the console and that XML parsers can be created from it. A run started from the jar that produces no output at all is therefore a packaging defect, not a silent success: check the build, not the model configuration.

The terminal UI needs restricted native access for its terminal implementation. The executable jar declares `Enable-Native-Access: ALL-UNNAMED` in its manifest, which the JDK honours for `java -jar`. When starting the application another way, for example with `mvn exec:java`, pass `--enable-native-access=ALL-UNNAMED` yourself (for example through `MAVEN_OPTS`), otherwise the JVM prints native access warnings and a future JDK will block the terminal implementation.

## Usage

### Initialize a workspace

Create an empty workspace directory:

```
mkdir workspaces/test
```

Call the tool to initialize the workspace and store the required parameter in the configuration file:

```
workspace init --modelProvider=OLLAMA--modelUrl http://<ollama-url> --model "gpt-oss:20b" -j=true -- <project diretory> analysis/software-architecture <workspace directory>
```
This creates a `config.json` in the workspace directory


### Start analysis

A typical call to analyze a given project would be:

```
analyse <workspace directory>
```

Note, that you only need to pass the workspace directory, because all other required configuration is already stored there.

Tasks whose dependencies are satisfied execute in parallel (configurable via `--task-parallelism` or `config.json`). The analysis creates an `analysis.json` (containing the analysis result) and a `state.json` (containing tasks execution information) in the workspace directory. Chat interactions are logged per task in `logs/<taskId>[_<loopIndex>].log`. While the TUI is the display mode, the engine's own log records go to `logs/engine.log` (overwritten per run) instead of the terminal, and the latest warning or error is also shown inside the frame.

#### Configuration Precedence

Command line options only override the workspace configuration when they are actually passed:

1. A value passed on the command line (for example `--log-response true`) wins.
2. Otherwise the value stored in the workspace `config.json` applies.
3. Otherwise the built-in default applies.

Leaving an option out therefore never resets a setting that was configured in the workspace. The effective value of every such setting and the source it came from are reported in the run log after the configuration is loaded.

#### CLI Options

The default column below is the built-in default, which only applies when neither the option nor `config.json` supplies a value.

| Option | Description | Default |
|--------|-------------|---------|
| `--task-parallelism` | Number of parallel DAG tasks to execute concurrently | 2 (built-in) |
| `--use-streaming` | Stream the model response instead of one blocking transfer (OpenAI provider only) | false |
| `--single-step` | Stop execution after one task (including its loop indices) | false |
| `--execution-trace` | Show verbose SLF4J chat execution trace on console (disables TUI) | false |
| `--execution-trace-system` | Show system messages in console execution trace | false |
| `--log-request` | Activate langchain4j low-level log of chat requests | false |
| `--log-response` | Activate langchain4j low-level log of chat responses | false |
| `-o` / `--executeOnly` | Task ID to execute exclusively. Repeat the option (`-o A -o B`) or use a comma-separated list (`-o A,B`); ids are not accepted as separate arguments. The workspace directory may be given before or after the option. | (all active) |

#### Display Modes

The tool selects the display mode automatically:

- **TUI mode** (default): Live-updating terminal UI showing task list, status icons, elapsed time, per-worker interaction timelines, loop progress, and token usage. Used when stdout is a terminal and the execution trace is not active.
- **Simple mode** (non-TTY): Sequential status lines when output is piped, when stdout is not a terminal, or when no terminal can be created.
- **Execution-trace mode**: Verbose SLF4J console output with full chat message history. Each log line is tagged with the originating task ID via SLF4J MDC. Enabled by `--execution-trace=true` or by the execution trace entry in `config.json`, and mutually exclusive with the TUI.

Whenever the TUI is not used, the run reports the display mode it uses instead and the reason the TUI was not started, so a fall back to plain output is always visible.

#### Retry Behaviour

If a loop task fails on some indices, the task is marked as failed and will be re-executed on the next run. Already successful indices are preserved and skipped on retry.

A step that is rejected is reported with the reason it was rejected. The reasons are:

| Reason | Meaning |
|--------|---------|
| `no response text` | The model returned no text at all. |
| `the response was truncated` | The model stopped in the middle of its answer, so the response is only a part of an answer. |
| `no JSON payload in the response` | The response carries no JSON payload. |
| `the located JSON payload does not parse` | A payload was found, but it is not valid JSON. |
| `schema violation` | The payload parses, but it does not conform to the declared response schema. |
| `tool round bound exceeded` | The model asked for more tool rounds than one attempt may use. The reason names the tools it asked for. |
| `repeated tool call in sequence` | The model asked for the same tool with the same arguments as in the directly preceding tool round. The repeated call was not executed; the attempt is retried in a fresh conversation and the repair hint tells the model not to repeat the call. |
| `retriable model error` | The model call failed with an error another attempt may get past. |

The tool loop blocks a call the model repeats directly in sequence, because the tools are deterministic within a run and the same call cannot produce a new result. A call repeated after other tool calls in between is executed as usual, since other tools may have changed the state it reads; its tool result carries a warning that the call was made earlier and the result is unchanged, and the engine logs a warning naming the tool. Alternating calls are therefore never blocked and stay bounded by `maxToolRoundTrips`.

The chat log of a step (`logs/<taskId>[_<loopIndex>][.attempt<N>].log`) holds the whole conversation of the attempt, including the reasoning of the model, so a failed step can be read.

#### Token Usage

The engine records what every task step costs in the `state.json` of the workspace. A step is a non-loop task, or one loop index of a loop task, and the recorded figure is the sum of the attempts of the last execution of that step, so a retried task reports what it really cost. A loop task carries the usage of each of its indices and the sum of them. The usage of a step that failed is kept, because the tokens were spent as well.

The usage of a workspace is reported with:

```
state tokens <workspace directory>
```

The report names the total over all tasks, the usage of every task, and the usage of every loop index of a loop task. The same data is available as JSON for scripts:

```
state tokens <workspace directory> --json
```

The figures are the ones recorded in the execution state, so they describe the last execution of each step and not the sum of all runs of the workspace. A step that was not executed again keeps the figure of its last execution. Dropping a task with `state drop` also drops its recorded usage, and clearing the state with `state clear` drops every recorded usage.

For generating a documentation of the analysis results, a possible command line could be:

```
document workspaces/spring-petclinic
```

Again, all other information is loaded from the configuration file in
the workspace directory.

The documentation is generated as an Asciidoc file (`Documentation.adoc` by default).
The output format can be changed with the `--document-postfix` option:

```
document --document-postfix .md workspaces/spring-petclinic
```

The template that is rendered is chosen with the `--template` option (`-t`). The value is the template name
without the `.hbs` suffix, looked up in the `documentation/` directory of the analysis directory that
`config.json` names:

```
document --template Documentation_German.adoc workspaces/spring-petclinic
```

Without the option the command renders `Documentation.adoc`, the template it always rendered. The template name
does not change the name of the output file: the document is still written to `Documentation<postfix>`, so a run
with an alternate template overwrites the document of the default template in the same workspace. A name that
matches no template fails before anything is written.

#### Previewing the generated documentation

The document contains the dependency diagrams as diagram source: a `[plantuml]` listing block holding a `@startuml` ... `@enduml` script. The engine emits that source and never a picture, and it writes no image file, so the block is drawn by whatever preview toolchain you read the document with. A preview that shows the script as text is therefore expected behaviour, not a defect of the document.

| Preview toolchain | Diagram blocks |
|-------------------|----------------|
| VS Code `AsciiDoc` extension (`asciidoctor.asciidoctor-vscode`) | Drawn once diagram rendering is enabled; it is off by default |
| IntelliJ AsciiDoc plugin with a diagram renderer, for example the PlantUML integration plugin | Drawn |
| Plain Asciidoctor without `asciidoctor-diagram` | Printed as literal code, no error |
| Asciidoctor.js without a diagram extension | Printed as literal code, no error |
| Pandoc | Printed as literal code, no error |

The VS Code extension renders diagrams through Kroki. Enable it in the settings:

```json
{
  "asciidoc.extensions.enableKroki": true
}
```

Older builds of the extension use `asciidoc.use_kroki` instead of `asciidoc.extensions.enableKroki`. The extension reads the setting when it starts, so the preview only picks up the change after the editor window is reloaded.

Rendering sends the diagram source to the configured server. The default is the public `kroki.io` service, which receives the class and package names of the analysed project. To keep that on your own machine, run a local Kroki instance - the gateway container serves PlantUML on its own:

```
docker run -d -p 8000:8000 yuzutech/kroki
```

Then point the reader at it, either with `asciidoc.extensions.kroki.serverUrl` in the VS Code settings, with the `kroki-server-url` attribute in the document header, or with an `.asciidoctorconfig` file.

Each diagram costs its own rendering request, so a preview of a large report makes one request per diagram - `workspaces/maven/Documentation.adoc` contains 172 diagrams, for example. The public instance is community-run and shared and carries no availability guarantee, so preview a report of that size against a local server.

### Java Analysis Dependencies

For Java source analysis, LLMAnalysisJinni needs access to all compiled dependency JARs to resolve types and class references. Set the property `"javaTool.jarDependenciesDirectory"` in `config.json` to the path containing all required `*.jar` files.

For Maven projects, this directory can be created by running:

```
mvn dependency:copy-dependencies -DoutputDirectory=libs
```

Then point the config to this directory:

```json
{
  "properties": {
    "javaTool.jarDependenciesDirectory": "/path/to/project/libs"
  }
}
```

## Config file documentation

The config.json file has the following attributes:

| Attribute         | Desription                                                   | Default |
|-------------------|--------------------------------------------------------------|---------|
| modelProvider     | Name of the model provider, currently  'OLLAMA'  or 'OPENAI' |         |
| modelURL          | The full connection URL to the ollama instance               |         |
| modelName         | The name of the model, e.g. "gpt-oss:20b"                    |         |
| chatWindowSize    | Number of messages in context during one task execution      | 50      |
| requestTimeout    | Request timeout in minutes                                   | 120     |
| maximumTokens     | The maximum number of tokens                                 | 65536   |
| nativeJSON        | Use the native JSON support                                  | false   |
| useStreaming      | Stream the model response instead of one blocking transfer (OpenAI provider only) | false |
| logRequests       | Log HTTP request                                             | false   |
| logResponses      | Log TTP responses                                            | false   |
| taskParallelism   | Number of parallel DAG tasks to execute concurrently         | 2       |
| loopParallelism   | Number of parallel workers for loop tasks                    | 1       |
| retries           | Maximum attempts of one task step (1 = no retry)             | 3       |
| maxToolRoundTrips | Maximum tool-call rounds the model may use within one step attempt | 10   |
| mcpServers        | An array of MCP Servers                                      |         |
| projectDirectory  | Path to the project directory                                |         |
| analysisDirectory | Path to the analysis files                                   |         |
| javaTool.jarDependenciesDirectory | Path to directory containing all dependency JARs for Java analysis |         |

For the MCP Server configuration:

| Attribute   | Desription                                               | Default |
|-------------|----------------------------------------------------------|---------|
| name        | Free form name of the MCP Server                         |         |
| type        | Type of connection, currently 'http' or 'stdio'          |         |
| url         | Connection URL for type 'http'                           |         |
| command     | Array of command line arguments for type 'stdio'         |         |
| environment | Map of evironment variables names and values for 'stdio' |         |
| logEvents   | Log events for 'stdio'                                   | false   |

## Implementation

The implementation makes use of the following frameworks and libraries:

* Langchain4j for accessing models in chat mode
* Handlebars for templating of prompts and result document
* Jackson for (de)serializing JSON and YAML
* Picocli for CLI parsing
* JavParser for parsing Java Files
* FastCSV for writing CSV files
* networknt/json-schema-validator for validating JSON schemas and data against JSON schemas
* JLine 3 for terminal handling (TUI display, ANSI colours, cursor control)