package io.quarkiverse.flow.devui;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.api.WorkflowFormat;
import cloud.openworkflow.sdk.api.WorkflowReader;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class TaskRunRecordingTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules().build();

    private static final String HEADER = """
            document:
              dsl: '1.0.0'
              namespace: test
              name: task-runs
              version: '1.0.0'
            """;

    private static final String RAISE_BOOM = """
            raise:
              error:
                type: https://example.com/errors/boom
                status: 500
                title: Boom
                detail: it went boom
            """;

    @Test
    @DisplayName("Sequential tasks give one run each, in order, with timing and payloads")
    void sequential_tasks_give_one_run_each_in_order() {
        FlowInstance instance = run("""
                do:
                  - first:
                      set:
                        value: 1
                  - second:
                      set:
                        value: 2
                """, Map.of());

        List<TaskRun> runs = instance.getTaskRuns();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(runs).extracting(TaskRun::taskName).containsExactly("first", "second");
            softly.assertThat(runs).extracting(TaskRun::status).containsOnly(WorkflowStatus.COMPLETED);
            softly.assertThat(runs).extracting(TaskRun::depth).containsOnly(0);
            softly.assertThat(runs).extracting(TaskRun::parentId).containsOnlyNulls();
            softly.assertThat(runs).allSatisfy(run -> assertThat(run.endTime()).isGreaterThanOrEqualTo(run.startTime()));
            softly.assertThat(runs.get(0).output()).isEqualTo(json("{\"value\":1}"));
            softly.assertThat(runs.get(1).input()).isEqualTo(runs.get(0).output());
        });
    }

    @Test
    @DisplayName("A task inside a for gives one run per iteration, under the for")
    void for_gives_one_run_per_iteration() {
        FlowInstance instance = run("""
                do:
                  - loop:
                      for:
                        each: it
                        in: .items
                      do:
                        - item:
                            set:
                              value: ${ $it }
                """, Map.of("items", List.of("a", "b", "c")));

        List<TaskRun> runs = instance.getTaskRuns();
        assertThat(runs).extracting(TaskRun::taskName).containsExactly("loop", "item", "item", "item");
        List<TaskRun> items = runs.subList(1, 4);
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(runs).extracting(TaskRun::depth).containsExactly(0, 1, 1, 1);
            softly.assertThat(runs).extracting(TaskRun::id).doesNotHaveDuplicates();
            softly.assertThat(runs).extracting(TaskRun::status).containsOnly(WorkflowStatus.COMPLETED);
            softly.assertThat(items).extracting(TaskRun::iteration).containsExactly(1, 2, 3);
            softly.assertThat(items).extracting(TaskRun::parentId).containsOnly(runs.get(0).id());
            softly.assertThat(items).extracting(run -> run.output().path("value").asString())
                    .containsExactly("a", "b", "c");
        });
    }

    @Test
    @DisplayName("Children of a nested for stay under their own iteration")
    void nested_for_keeps_children_under_their_own_iteration() {
        FlowInstance instance = run("""
                do:
                  - outer:
                      for:
                        each: o
                        in: '[1, 2]'
                      do:
                        - inner:
                            for:
                              each: i
                              in: '[1, 2]'
                            do:
                              - leaf:
                                  set:
                                    value: ${ $i }
                """, Map.of());

        List<TaskRun> runs = instance.getTaskRuns();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(runs).extracting(TaskRun::taskName)
                    .containsExactly("outer", "inner", "leaf", "leaf", "inner", "leaf", "leaf");
            softly.assertThat(runs).extracting(TaskRun::depth).containsExactly(0, 1, 2, 2, 1, 2, 2);
        });
    }

    @Test
    @DisplayName("Each retry attempt is its own run")
    void retry_gives_one_run_per_attempt() {
        FlowInstance instance = run("""
                do:
                  - guarded:
                      try:
                        - flaky:
                %s
                      catch:
                        errors:
                          with:
                            status: 500
                        retry:
                          delay:
                            milliseconds: 10
                          backoff:
                            constant: {}
                          limit:
                            attempt:
                              count: 2
                """.formatted(RAISE_BOOM.indent(12)), Map.of());

        List<TaskRun> attempts = instance.getTaskRuns().stream().filter(run -> run.taskName().equals("flaky")).toList();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(attempts).hasSizeGreaterThan(1);
            softly.assertThat(attempts).extracting(TaskRun::id).doesNotHaveDuplicates();
            softly.assertThat(attempts).extracting(TaskRun::status).containsOnly(WorkflowStatus.FAULTED);
            softly.assertThat(attempts).extracting(TaskRun::errorMessage).doesNotContainNull();
            softly.assertThat(attempts).extracting(TaskRun::retryAttempt).isSorted().doesNotHaveDuplicates();
        });
    }

    @Test
    @DisplayName("The branches of a fork are children of the fork")
    void fork_branches_are_children_of_the_fork() {
        FlowInstance instance = run("""
                do:
                  - both:
                      fork:
                        branches:
                          - a:
                              set:
                                value: 1
                          - b:
                              set:
                                value: 2
                """, Map.of());

        List<TaskRun> runs = instance.getTaskRuns();
        assertThat(runs.get(0).taskName()).isEqualTo("both");
        assertThat(runs.subList(1, runs.size()))
                .extracting(TaskRun::taskName).containsExactlyInAnyOrder("a", "b");
        assertThat(runs.subList(1, runs.size()))
                .extracting(TaskRun::parentId).containsOnly(runs.get(0).id());
    }

    @Test
    @DisplayName("A failed task keeps its error and its input")
    void failed_task_records_its_error_and_input() {
        FlowInstance instance = run("""
                do:
                  - explode:
                %s
                """.formatted(RAISE_BOOM.indent(6)), Map.of("sku", "B-2"));

        TaskRun run = onlyRun(instance);
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(run.status()).isEqualTo(WorkflowStatus.FAULTED);
            softly.assertThat(run.errorType()).isEqualTo("WorkflowException");
            softly.assertThat(run.errorMessage()).isNotBlank();
            softly.assertThat(run.input()).isEqualTo(json("{\"sku\":\"B-2\"}"));
            softly.assertThat(run.output()).isNull();
        });
    }

    @Test
    @DisplayName("The recorded input is the one selected by input.from")
    void input_from_is_reflected_in_the_recorded_input() {
        FlowInstance instance = run("""
                do:
                  - pick:
                      input:
                        from: ${ .customer }
                      set:
                        done: true
                """, Map.of("customer", Map.of("name", "Alice"), "other", 1));

        assertThat(onlyRun(instance).input()).isEqualTo(json("{\"name\":\"Alice\"}"));
    }

    @Test
    @DisplayName("A task that times out does not stay running")
    void timed_out_task_is_closed_when_the_instance_fails() {
        FlowInstance instance = run("""
                do:
                  - slow:
                      timeout:
                        after:
                          milliseconds: 200
                      wait:
                        seconds: 5
                """, Map.of());

        TaskRun run = onlyRun(instance);
        assertThat(run.status()).isEqualTo(WorkflowStatus.FAULTED);
        assertThat(run.endTime()).isEqualTo(instance.getEndTime().toEpochMilli());
    }

    @Test
    @DisplayName("A run that never ended is cancelled, not completed, when the instance completes")
    void unfinished_run_is_cancelled_when_the_instance_completes() {
        FlowInstance instance = new FlowInstance("id", "test", "wf", "1.0.0", WorkflowStatus.RUNNING,
                Instant.ofEpochMilli(1000), null);
        instance.startTaskRun(new TaskRun("/do/0/slow#1", null, 0, "slow", "/do/0/slow", 1, 0,
                WorkflowStatus.RUNNING, 1000, null, null, null, null, null));

        instance.recordCompletion(Instant.ofEpochMilli(2000), null);

        TaskRun run = onlyRun(instance);
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(run.status()).isEqualTo(WorkflowStatus.CANCELLED);
            softly.assertThat(run.endTime()).isEqualTo(2000L);
            softly.assertThat(run.errorMessage()).isEqualTo("The task did not report an end");
        });
    }

    @Test
    @DisplayName("A payload that can't be serialized becomes a placeholder")
    void unserializable_payload_becomes_a_placeholder() {
        ObjectMapper failing = new JsonMapper() {
            @Override
            public byte[] writeValueAsBytes(Object value) {
                throw new IllegalStateException("cannot serialize");
            }
        };

        FlowInstance instance = run("""
                do:
                  - first:
                      set:
                        value: 1
                """, Map.of(), failing);

        assertThat(instance.getStatus()).isEqualTo(WorkflowStatus.COMPLETED);
        assertThat(onlyRun(instance).input().asString()).startsWith("[not serializable: ");
    }

    @Test
    @DisplayName("Later changes to the input object don't alter the recorded input")
    void recorded_input_is_not_changed_by_later_mutations() {
        ObjectNode input = MAPPER.createObjectNode().put("name", "before");
        FlowInstance instance = run("""
                do:
                  - first:
                      set:
                        value: 1
                """, input);

        input.put("name", "after");

        assertThat(MAPPER.<JsonNode> valueToTree(instance.getInput())).isEqualTo(json("{\"name\":\"before\"}"));
        assertThat(onlyRun(instance).input()).isEqualTo(json("{\"name\":\"before\"}"));
    }

    @Test
    @DisplayName("An error that the workflow handled is not the error of a completed instance")
    void handled_error_is_not_the_error_of_a_completed_instance() {
        FlowInstance instance = run("""
                do:
                  - guarded:
                      try:
                        - explode:
                %s
                      catch:
                        errors:
                          with:
                            status: 500
                        do:
                          - recover:
                              set:
                                ok: true
                """.formatted(RAISE_BOOM.indent(12)), Map.of());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(instance.getStatus()).isEqualTo(WorkflowStatus.COMPLETED);
            softly.assertThat(instance.getErrorCode()).isNull();
            softly.assertThat(instance.getErrorMessage()).isNull();
            softly.assertThat(instance.getTaskRuns()).filteredOn(run -> run.taskName().equals("explode"))
                    .extracting(TaskRun::errorType).containsExactly("WorkflowException");
        });
    }

    private static FlowInstance run(String tasks, Object input) {
        return run(tasks, input, MAPPER);
    }

    private static FlowInstance run(String tasks, Object input, ObjectMapper mapper) {
        InMemoryWorkflowInstanceStore store = new InMemoryWorkflowInstanceStore();
        try (WorkflowApplication app = WorkflowApplication.builder()
                .withListener(new ManagementLifecycleListener(store, mapper))
                .build()) {
            WorkflowInstance instance = app
                    .workflowDefinition(WorkflowReader.readWorkflowFromString(HEADER + tasks, WorkflowFormat.YAML))
                    .instance(input);
            try {
                instance.start().join();
            } catch (CompletionException expectedForFaultedWorkflows) {
                assertThat(store.findByInstanceId(instance.id()).getStatus()).isEqualTo(WorkflowStatus.FAULTED);
            }
            return store.findByInstanceId(instance.id());
        }
    }

    private static TaskRun onlyRun(FlowInstance instance) {
        assertThat(instance.getTaskRuns()).hasSize(1);
        return instance.getTaskRuns().get(0);
    }

    private static JsonNode json(String json) {
        return MAPPER.readTree(json);
    }
}
