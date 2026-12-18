package com.framstag.llmaj.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.framstag.llmaj.json.ObjectMapperFactory;
import com.framstag.llmaj.lc4j.ToolFilter;
import com.networknt.schema.*;
import com.networknt.schema.Error;
import com.networknt.schema.dialect.Dialects;
import com.networknt.schema.serialization.DefaultNodeReader;
import com.networknt.schema.utils.JsonNodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.TokenStreamLocation;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public class TaskManager {
    private static final Logger logger = LoggerFactory.getLogger(TaskManager.class);
    private static final ObjectMapper mapper;
    public static final String STATE_JSON_FILENAME = "state.json";
    public static final String TASKS_YAML_FILENAME = "tasks.yaml";

    private final Path workingDirectory;
    private final List<TaskDefinition> allTasks;
    private final Set<String> pendingTaskIds;
    private final Set<String> successfullyProcessedTaskIds;
    private final Set<String> scheduledTags;

    private final Map<String,TaskState> taskStateMap;

    static {
        mapper = ObjectMapperFactory.getJSONObjectMapperInstance();
    }

    private TaskManager(Path workingDirectory,
                        List<TaskDefinition> allTasks,
                        Map<String,TaskState> taskStateMap,
                        Set<String> pendingTaskIds,
                        Set<String> successfullyProcessedTaskIds,
                        Set<String> scheduledTags) {
        this.workingDirectory = workingDirectory;
        this.allTasks =allTasks;
        this.taskStateMap = taskStateMap;
        this.pendingTaskIds = pendingTaskIds;
        this.successfullyProcessedTaskIds = successfullyProcessedTaskIds;
        this.scheduledTags= scheduledTags;
    }

    public static boolean deleteStateFile(Path workingDirectory) {
        File stateFile = workingDirectory.resolve(STATE_JSON_FILENAME).toFile();

        if (!stateFile.exists() || !stateFile.isFile()) {
            logger.warn("State file {} does not exist or is not a file", stateFile.getAbsolutePath());
            return false;
        }

        if (!stateFile.delete()) {
            logger.warn("Unable to delete file {}", stateFile.getAbsolutePath());
            return false;
        }

        return true;
    }

    private static void markDependentTasks(TaskDefinition task,
                                           Map<String, List<TaskDefinition>> taskListMap,
                                           Set<TaskDefinition> markedTask) {
        for (String tag : task.getDependsOn()) {
            for (TaskDefinition dependentTask : taskListMap.get(tag)) {
                if (!markedTask.contains(dependentTask)) {
                    markedTask.add(dependentTask);
                    markDependentTasks(dependentTask, taskListMap, markedTask);
                }
            }
        }
    }

    private static boolean validateRequiredFields(List<TaskDefinition> tasks) {
        boolean errorsFound = false;

        for (TaskDefinition task : tasks) {
            if (!task.hasSystemPrompt() && !task.hasPrompt()) {
                logger.error("Task '{}' has neither system prompt nor normal prompt!", task.getId());

                errorsFound = true;
            }

            if (!task.hasResponseFormat()) {
                logger.error("Task '{}' has no response format defined!", task.getId());

                errorsFound = true;
            }
        }

        return !errorsFound;
    }

    private static boolean validateDependsOn(List<TaskDefinition> tasks) {
        boolean errorsFound = false;

        // Collect all tags
        Set<String> allTags = tasks.stream()
                .map(TaskDefinition::getTags)
                .flatMap(Collection::stream)
                .collect(Collectors.toSet());

        // Check dependsOn only references existing tags
        for  (TaskDefinition task : tasks) {
            for (String tag : task.getDependsOn()) {
                if (!allTags.contains(tag)) {
                    logger.error("Task '{}' depends on Tag '{}', which is not defined by any task",
                            task.getId(),
                            tag);
                    errorsFound = true;
                }
            }
        }

        return !errorsFound;
    }

    /**
     * A task's tool whitelist and blacklist patterns are regular expressions the tool filter
     * compiles when the task runs. An unusable pattern is reported here, naming the task and the
     * pattern, so the task never runs with a filter that cannot select tools.
     */
    private static boolean validateToolFilterPatterns(List<TaskDefinition> tasks) {
        boolean errorsFound = false;

        for (TaskDefinition task : tasks) {
            errorsFound |= validateToolFilterPatternsOf(task, "whitelist", task.getToolWhitelist());
            errorsFound |= validateToolFilterPatternsOf(task, "blacklist", task.getToolBlacklist());
        }

        return !errorsFound;
    }

    private static boolean validateToolFilterPatternsOf(TaskDefinition task,
                                                        String listName,
                                                        List<String> patterns) {
        boolean errorsFound = false;

        for (String pattern : patterns) {
            if (!ToolFilter.isValidPattern(pattern)) {
                logger.error("Task '{}' has an unusable tool {} pattern '{}': it is not a valid regular expression",
                        task.getId(),
                        listName,
                        pattern);

                errorsFound = true;
            }
        }

        return errorsFound;
    }

    private static boolean validateExecuteVsActive(List<TaskDefinition> tasks,Set<String> executeOnly) {
        boolean errorsFound = false;

        for (TaskDefinition task : tasks) {
            if (executeOnly.contains(task.getId()) && !task.isActive()) {
                logger.warn("Task '{}' was marked for execution, but is not active => ignoring execution",
                        task.getId());

                errorsFound = true;
            }
        }

        return !errorsFound;
    }

    private static boolean validateNoDependencyCycles(List<TaskDefinition> tasks) {
        boolean errorsFound = false;

        // Build a map of tags to tasks
        Map<String,List<TaskDefinition>> taskListMap = new HashMap<>();

        for (TaskDefinition task : tasks) {
            for (String tag : task.getTags()) {
                if (!taskListMap.containsKey(tag)) {
                    taskListMap.put(tag, new LinkedList<>());
                }

                taskListMap.get(tag).add(task);
            }
        }

        // See if we can mark all tasks
        for (TaskDefinition task : tasks) {
            Set<TaskDefinition> markedTasks = new HashSet<>();

            markDependentTasks(task,taskListMap,markedTasks);

            if (markedTasks.contains(task)) {
                logger.error("The task '{}' starts a dependency cycle", task.getId());

                errorsFound = true;
            }
        }

        return !errorsFound;
    }

    private static boolean validateResponseSchema(Path analyseDirectory,
                                                  List<TaskDefinition> tasks) {
        boolean errorsFound = false;

        SchemaRegistry schemaRegistry = SchemaRegistry.withDialect(Dialects.getDraft202012(),
                builder -> builder.nodeReader(DefaultNodeReader.Builder::locationAware));
        Schema schema = schemaRegistry.getSchema(SchemaLocation.of(Dialects.getDraft202012().getId()));

        Set<Path> responseSchemaPaths = tasks.stream()
                .map(TaskDefinition::getResponseFormat)
                .collect(Collectors.toSet());

        for (Path path : responseSchemaPaths) {
            Path responseSchemaPath = analyseDirectory.resolve(path);

            try {
                String responseSchema = Files.readString(responseSchemaPath);

                List<Error> errors = schema.validate(responseSchema, InputFormat.JSON, executionContext ->
                    executionContext.executionConfig(executionConfig -> executionConfig.formatAssertionsEnabled(true))
                );

                if (!errors.isEmpty()) {
                    logger.error("There were errors in the response schema at '{}'", responseSchemaPath);
                    for (Error error : errors) {
                        TokenStreamLocation location = JsonNodes.tokenStreamLocationOf(error.getInstanceNode());

                        logger.error("ERROR: {},{}: {}", location.getLineNr(),location.getColumnNr(),error.getMessage());
                    }
                    errorsFound = true;
                }
            } catch (IOException|IllegalArgumentException e) {
                logger.error("Cannot load response schema at '{}'", responseSchemaPath, e);
                errorsFound = true;
            }
        }

        return !errorsFound;
    }

    /**
     * The status marker of one task in the state dump.
     * <p>
     * A failed task is reported as failed and not as pending: the next run executes it again either
     * way, but a reader of the dump has to be able to tell an outcome the run did not accept from a
     * task the run never reached.
     * <p>
     * Package private so the markers can be verified without capturing the log output.
     */
    String getTaskStatus(TaskDefinition task) {
        if (!task.isActive()) {
            return "/";
        }
        else if (successfullyProcessedTaskIds.contains(task.getId())) {
            return "x";
        }
        else if (isFailed(task)) {
            return "!";
        }
        else if (pendingTaskIds.contains(task.getId())) {
            return " ";
        }
        else {
            return "-";
        }
    }

    private boolean isFailed(TaskDefinition task) {
        TaskState state = taskStateMap.get(task.getId());

        return state != null && state.isFailed();
    }

    private static Path getStateFilePath(Path workingDirectory) {
        return workingDirectory.resolve("state.json");
    }

    private void saveState() {
        Path stateFilePath=getStateFilePath(workingDirectory);
        File stateFile = stateFilePath.toFile();

        logger.info("Writing current execution state  to '{}'...",stateFilePath);

        try {
            TaskState[] taskStates = taskStateMap.values().toArray(TaskState[]::new);
            mapper.writerWithDefaultPrettyPrinter().writeValue(stateFile, taskStates);
        } catch (IOException e) {
            logger.error("Exception while writing result to file", e);
        }
    }

    private TaskDefinition calculateNextTask() {
        List<TaskDefinition> toBeScheduledTasks = allTasks.stream()
                .filter(task -> pendingTaskIds.contains(task.getId()))
                .toList();

        for (TaskDefinition task : toBeScheduledTasks) {
            boolean scheduled = true;

            for (String dependsOn : task.getDependsOn()) {
                if (!scheduledTags.contains(dependsOn)) {
                    scheduled = false;
                    break;
                }
            }

            if (scheduled) {
                return task;
            }
        }

        return null;
    }

    public void dump() {
        for (TaskDefinition task : this.allTasks) {
            logger.info("Task: [{}] {} - {}",
                    getTaskStatus(task),
                    task.getId(),
                    task.getName());
        }
    }

    public List<TaskDefinition> getAllTasks() {
        return allTasks;
    }

    public boolean isTaskSuccessful(String taskId) {
        return successfullyProcessedTaskIds.contains(taskId);
    }

    /**
     * True while the task has not reached a status in this run. A completion for a task that is still
     * pending means its execution ended without changing the status.
     */
    public synchronized boolean hasPendingTask(String taskId) {
        return pendingTaskIds.contains(taskId);
    }

    /**
     * The ids of the tasks that have not reached a status in this run, sorted so a report of a run
     * that could not dispatch them is stable.
     */
    public synchronized List<String> getPendingTaskIds() {
        return pendingTaskIds.stream().sorted().toList();
    }

    public boolean hasPendingTasks() {
        return calculateNextTask() != null;
    }

    public TaskDefinition getNextTask() {
        return calculateNextTask();
    }

    /**
     * Return all pending tasks whose dependencies are satisfied.
     * Used by the parallel scheduler to batch-submit runnable tasks.
     */
    public synchronized List<TaskDefinition> getRunnableTasks() {
        return allTasks.stream()
                .filter(task -> pendingTaskIds.contains(task.getId()))
                .filter(task -> task.getDependsOn().stream()
                        .allMatch(scheduledTags::contains))
                .toList();
    }

    /**
     * Return true if any pending tasks remain (regardless of dependency state).
     * Used by the parallel scheduler to detect completion.
     */
    public synchronized boolean hasAnyPendingTasks() {
        return !pendingTaskIds.isEmpty();
    }

    public boolean isIndexSuccessful(TaskDefinition task, int index) {
        String taskId = task.getId();

        TaskState taskState = taskStateMap.get(taskId);
        if (taskState == null) {
            return false;
        }

        Set<Integer> indices = taskState.successfulIndices();
        if (indices == null) {
            return false;
        }

        return indices.contains(index);
    }

    public synchronized void markIndexSuccessful(TaskDefinition task, int index) {
        String taskId = task.getId();

        if (!pendingTaskIds.contains(taskId)) {
            logger.error("Trying to mark task with id {} as pending, though it is not pending!",
                    taskId);
            return;
        }

        TaskState currentState = taskStateMap.get(taskId);
        Set<Integer> indices = currentState != null ? currentState.successfulIndices() : null;

        if (indices == null) {
            indices = new HashSet<>();
        }

        indices.add(index);

        // The token usage is a cost, not progress, so it survives the replacement of the entry.
        taskStateMap.put(taskId,
                new TaskState(taskId,
                        ZonedDateTime.now(),
                        indices,
                        TaskStatus.PROCESSING,
                        currentState == null ? null : currentState.tokenUsage(),
                        currentState == null ? null : currentState.indexTokenUsage()));

        saveState();
    }

    public synchronized void markLoopTaskAsSuccessful(TaskDefinition task) {
        markTaskAsSuccessful(task);
    }

    public synchronized void markTaskAsSuccessful(TaskDefinition task) {
        String taskId = task.getId();

        if (!pendingTaskIds.contains(taskId)) {
            logger.error("Trying to mark task with id {} as finished, though it is not pending!",
                    taskId);
            return;
        }

        pendingTaskIds.remove(taskId);
        successfullyProcessedTaskIds.add(taskId);
        scheduledTags.addAll(task.getTags());

        // The successful indices are dropped here, because a finished task no longer needs them.
        // The token usage is kept: it is what the task cost, and the cost does not end with the task.
        TaskState currentState = taskStateMap.get(taskId);

        taskStateMap.put(taskId,
                new TaskState(taskId,
                        ZonedDateTime.now(),
                        null,
                        TaskStatus.SUCCESSFUL,
                        currentState == null ? null : currentState.tokenUsage(),
                        currentState == null ? null : currentState.indexTokenUsage()));

        saveState();
    }

    public synchronized void markTaskAsFailed(TaskDefinition task) {
        String taskId = task.getId();

        if (!pendingTaskIds.contains(taskId)) {
            logger.error("Trying to mark task with id {} as finished, though it is not pending!", taskId);
            return;
        }

        // Preserve any successful loop indices and the token usage from current state
        TaskState currentState = taskStateMap.get(taskId);
        Set<Integer> successfulIndices = currentState != null ? currentState.successfulIndices() : null;

        pendingTaskIds.remove(taskId);

        taskStateMap.put(taskId,
                new TaskState(taskId,
                        ZonedDateTime.now(),
                        successfulIndices,
                        TaskStatus.FAILED,
                        currentState == null ? null : currentState.tokenUsage(),
                        currentState == null ? null : currentState.indexTokenUsage()));

        saveState();
    }

    /**
     * Records the token usage of one step of a task.
     * <p>
     * A step is a non-loop task, or one loop index of a loop task. The usage replaces the usage the
     * step had before, so the recorded figure is the usage of the last execution of that step and
     * not a running total over several runs. The usage of a step that is not executed again stays
     * the one of its last execution.
     * <p>
     * For a loop task the usage of the task itself is the sum of the usages of its indices, written
     * from the same computation as the indices, so the two cannot disagree. For a non-loop task the
     * usage of the task is the usage of its one step.
     *
     * @param task  the task the step belongs to
     * @param index the loop index of the step, or null for a non-loop task
     * @param usage the token usage of the step, or null when the provider reported no count
     */
    public synchronized void recordStepTokenUsage(TaskDefinition task, Integer index, StepTokenUsage usage) {
        if (usage == null) {
            return;
        }

        String taskId = task.getId();

        TaskState currentState = taskStateMap.get(taskId);
        Map<Integer, StepTokenUsage> indexUsages = currentState == null || currentState.indexTokenUsage() == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(currentState.indexTokenUsage());

        if (index != null) {
            indexUsages.put(index, usage);
        } else {
            // A task that is not a loop task has no indices. The entries of a run in which it was
            // one are dropped, so the report does not name indices of a task that has none.
            indexUsages.clear();
        }

        // The task usage of a loop task is the sum of its indices, so a reader does not have to add
        // them up and the two figures cannot drift apart.
        StepTokenUsage taskUsage = index != null
                ? StepTokenUsage.sum(indexUsages.values())
                : usage;

        taskStateMap.put(taskId,
                new TaskState(taskId,
                        currentState == null ? ZonedDateTime.now() : currentState.lastExecution(),
                        currentState == null ? null : currentState.successfulIndices(),
                        currentState == null ? TaskStatus.PROCESSING : currentState.state(),
                        taskUsage,
                        indexUsages.isEmpty() ? null : indexUsages));

        saveState();
    }

    /**
     * The token usage recorded for a task, or null when the task has no recorded usage.
     */
    public synchronized StepTokenUsage getTokenUsage(String taskId) {
        TaskState state = taskStateMap.get(taskId);

        return state == null ? null : state.tokenUsage();
    }

    /**
     * The token usage recorded for the loop indices of a task, or an empty map when the task has
     * no recorded usage.
     */
    public synchronized Map<Integer, StepTokenUsage> getIndexTokenUsage(String taskId) {
        TaskState state = taskStateMap.get(taskId);

        if (state == null || state.indexTokenUsage() == null) {
            return Map.of();
        }

        return state.indexTokenUsage();
    }

    /**
     * The recorded token usage of every task, keyed by task id. Tasks without a recorded usage are
     * not part of the map.
     */
    public synchronized Map<String, StepTokenUsage> getTokenUsages() {
        Map<String, StepTokenUsage> usages = new LinkedHashMap<>();

        for (Map.Entry<String, TaskState> entry : taskStateMap.entrySet()) {
            StepTokenUsage usage = entry.getValue().tokenUsage();

            if (usage != null) {
                usages.put(entry.getKey(), usage);
            }
        }

        return usages;
    }

    public static TaskManager initializeTasks(Path analyseDirectory,
                                              Path workingDirectory,
                                              Set<String> executeOnly) throws IOException {
        Path taskFilePath = analyseDirectory.resolve(TASKS_YAML_FILENAME);
        Path stateFilePath = workingDirectory.resolve(STATE_JSON_FILENAME);
        File stateFile = stateFilePath.toFile();

        List<TaskDefinition> allTasks = TaskDefinition.loadTasks(taskFilePath);

        if (!validateRequiredFields(allTasks) ||
            !validateDependsOn(allTasks) ||
            !validateToolFilterPatterns(allTasks) ||
            !validateExecuteVsActive(allTasks,executeOnly) ||
            !validateNoDependencyCycles(allTasks) ||
            !validateResponseSchema(analyseDirectory,allTasks)) {
            logger.error("There were errors in the task definitions");

            return null;
        }

        Map<String, TaskDefinition> taskByIdMap = new HashMap<>();

        allTasks.forEach(task -> taskByIdMap.put(task.getId(), task));

        Set<String> pendingTaskIds;

        if (executeOnly != null && !executeOnly.isEmpty()) {
            pendingTaskIds = allTasks.stream()
                    .filter(TaskDefinition::isActive)
                    .map(TaskDefinition::getId)
                    .filter(executeOnly::contains)
                    .collect(Collectors.toSet());
        }
        else {
            pendingTaskIds = allTasks.stream()
                    .filter(TaskDefinition::isActive)
                    .map(TaskDefinition::getId)
                    .collect(Collectors.toSet());
        }

        Map<String,TaskState> taskStateMap;

        if (stateFile.exists() && stateFile.isFile()) {
            taskStateMap = Arrays.stream(TaskState.loadTaskState(stateFilePath))
                    .collect(Collectors.toMap(TaskState::taskId, Function.identity()));
        }
        else {
            taskStateMap = new HashMap<>();
        }

        Set<String> successfullyProcessedTaskIds = new HashSet<>();

        taskStateMap.forEach((taskId, state) -> {
            if (state.isSuccessful()) {
                pendingTaskIds.remove(taskId);
                successfullyProcessedTaskIds.add(taskId);
            }
        });

        Set<String> scheduledTags = new HashSet<>();

        taskStateMap.forEach((taskId, state) -> {
            if (state.isSuccessful()) {
                TaskDefinition task = taskByIdMap.get(taskId);
                if (task != null && task.isActive()) {
                    scheduledTags.addAll(task.getTags());
                }
            }
        });

        return new TaskManager(workingDirectory,
                allTasks,
                taskStateMap,
                pendingTaskIds,
                successfullyProcessedTaskIds,
                scheduledTags);
    }
}
