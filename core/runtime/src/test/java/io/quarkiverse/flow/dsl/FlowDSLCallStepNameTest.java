package io.quarkiverse.flow.dsl;

import static io.quarkiverse.flow.dsl.FlowDSL.call;
import static io.quarkiverse.flow.dsl.FlowDSL.grpc;
import static io.quarkiverse.flow.dsl.FlowDSL.http;
import static io.quarkiverse.flow.dsl.FlowDSL.openapi;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.api.types.TaskItem;
import io.quarkiverse.flow.dsl.configurers.FuncTaskConfigurer;

/**
 * The name given to {@code grpc(name)}, {@code openapi(name)} and {@code http(name)} must be kept when the step is passed
 * to {@code call(step)}, and an explicit name in {@code call(name, step)} must win.
 */
@DisplayName("FlowDSL — call(step) keeps the step's task name")
class FlowDSLCallStepNameTest {

    private static TaskItem single(FuncTaskConfigurer step) {
        List<TaskItem> items = FlowWorkflowBuilder.workflow("callStepNameTest").tasks(step).build().getDo();
        assertThat(items).hasSize(1);
        return items.get(0);
    }

    private static FuncCallGrpcStep sayHello(FuncCallGrpcStep step) {
        return step.proto("proto/greeter.proto").service("Greeter", "localhost").method("SayHello");
    }

    private static FuncCallOpenAPIStep getPet(FuncCallOpenAPIStep step) {
        return step.document("http://localhost/openapi.json").operation("getPetById");
    }

    @Nested
    @DisplayName("grpc")
    class Grpc {

        @Test
        @DisplayName("call_keeps_the_name_given_to_grpc")
        void call_keeps_the_name_given_to_grpc() {
            assertThat(single(call(sayHello(grpc("greet")))).getName()).isEqualTo("greet");
        }

        @Test
        @DisplayName("call_name_overrides_the_name_given_to_grpc")
        void call_name_overrides_the_name_given_to_grpc() {
            assertThat(single(call("explicit", sayHello(grpc("greet")))).getName()).isEqualTo("explicit");
        }

        @Test
        @DisplayName("call_name_names_an_unnamed_grpc_step")
        void call_name_names_an_unnamed_grpc_step() {
            assertThat(single(call("explicit", sayHello(grpc())))).extracting(TaskItem::getName).isEqualTo("explicit");
        }
    }

    @Nested
    @DisplayName("openapi")
    class OpenApi {

        @Test
        @DisplayName("call_keeps_the_name_given_to_openapi")
        void call_keeps_the_name_given_to_openapi() {
            assertThat(single(call(getPet(openapi("fetchPet")))).getName()).isEqualTo("fetchPet");
        }

        @Test
        @DisplayName("call_name_overrides_the_name_given_to_openapi")
        void call_name_overrides_the_name_given_to_openapi() {
            assertThat(single(call("explicit", getPet(openapi("fetchPet")))).getName()).isEqualTo("explicit");
        }

        @Test
        @DisplayName("call_name_names_an_unnamed_openapi_step")
        void call_name_names_an_unnamed_openapi_step() {
            assertThat(single(call("explicit", getPet(openapi()))).getName()).isEqualTo("explicit");
        }
    }

    @Nested
    @DisplayName("http")
    class Http {

        @Test
        @DisplayName("call_keeps_the_name_given_to_http")
        void call_keeps_the_name_given_to_http() {
            assertThat(single(call(http("fetchUsers").GET().endpoint("http://localhost/users"))).getName())
                    .isEqualTo("fetchUsers");
        }

        @Test
        @DisplayName("call_name_overrides_the_name_given_to_http")
        void call_name_overrides_the_name_given_to_http() {
            assertThat(single(call("explicit", http("fetchUsers").GET().endpoint("http://localhost/users"))).getName())
                    .isEqualTo("explicit");
        }

        @Test
        @DisplayName("call_keeps_the_step_settings_of_http")
        void call_keeps_the_step_settings_of_http() {
            TaskItem item = single(call(http("fetchUsers").GET().endpoint("http://localhost/users").outputAs(".users")));

            assertThat(item.getTask().getCallTask().getCallHTTP().getOutput()).isNotNull();
            assertThat(item.getTask().getCallTask().getCallHTTP().getOutput().getAs().getString()).isEqualTo(".users");
        }
    }
}
