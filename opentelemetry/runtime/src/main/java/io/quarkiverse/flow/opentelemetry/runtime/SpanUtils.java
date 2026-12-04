package io.quarkiverse.flow.opentelemetry.runtime;

import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_AGENT_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GenAiOperationNameIncubatingValues.INVOKE_AGENT;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_A2A_AGENT_CARD_ENDPOINT_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_A2A_AGENT_CARD_NAME_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_A2A_METHOD_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_A2A_SERVER_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_HTTP_TASK_REQUEST_METHOD_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_HTTP_TASK_URL_FULL_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_FUNCTION_NAME_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_GRPC_METHOD_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_GRPC_SERVER_ADDRESS_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_GRPC_SERVER_PORT_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_GRPC_SERVICE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_OPENAPI_DOCUMENT_ENDPOINT_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_OPENAPI_DOCUMENT_NAME_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.CALL_TASK_OPENAPI_OPERATION_ID_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RAISE_TASK_ERROR_DETAILS_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RAISE_TASK_ERROR_INSTANCE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RAISE_TASK_ERROR_REFERENCE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RAISE_TASK_ERROR_STATUS_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RAISE_TASK_ERROR_TITLE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RAISE_TASK_ERROR_TYPE_EXPRESSION_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RAISE_TASK_ERROR_TYPE_URI_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_CONTAINER_COMMAND_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_CONTAINER_IMAGE_NAME_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_CONTAINER_NAME_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_KIND_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_SCRIPT_CODE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_SCRIPT_LANGUAGE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_SCRIPT_SOURCE_ENDPOINT_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_SCRIPT_SOURCE_NAME_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_SHELL_COMMAND_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_WORKFLOW_NAMESPACE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_WORKFLOW_NAME_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.RUN_TASK_RUN_WORKFLOW_VERSION_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.TASK_EMIT_EVENT_ID_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.TASK_EMIT_EVENT_SOURCE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.TASK_EMIT_EVENT_SUBJECT_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.TASK_EMIT_EVENT_TYPE_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.TASK_EXECUTE_ACTION;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WAIT_TASK_DURATION_DAYS_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WAIT_TASK_DURATION_EXPRESSION_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WAIT_TASK_DURATION_HOURS_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WAIT_TASK_DURATION_LITERAL_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WAIT_TASK_DURATION_MILLISECONDS_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WAIT_TASK_DURATION_MINUTES_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WAIT_TASK_DURATION_SECONDS_ATTR;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WORKFLOW_CREATE_ACTION;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.WORKFLOW_EXECUTE_ACTION;

import java.util.Objects;
import java.util.function.Function;

import cloud.openworkflow.sdk.api.types.A2AArguments;
import cloud.openworkflow.sdk.api.types.CallA2A;
import cloud.openworkflow.sdk.api.types.CallFunction;
import cloud.openworkflow.sdk.api.types.CallGRPC;
import cloud.openworkflow.sdk.api.types.CallHTTP;
import cloud.openworkflow.sdk.api.types.CallOpenAPI;
import cloud.openworkflow.sdk.api.types.Container;
import cloud.openworkflow.sdk.api.types.DurationInline;
import cloud.openworkflow.sdk.api.types.EmitTask;
import cloud.openworkflow.sdk.api.types.Endpoint;
import cloud.openworkflow.sdk.api.types.Error;
import cloud.openworkflow.sdk.api.types.ErrorDetails;
import cloud.openworkflow.sdk.api.types.ErrorInstance;
import cloud.openworkflow.sdk.api.types.ErrorTitle;
import cloud.openworkflow.sdk.api.types.EventProperties;
import cloud.openworkflow.sdk.api.types.EventSource;
import cloud.openworkflow.sdk.api.types.ExternalResource;
import cloud.openworkflow.sdk.api.types.GRPCArguments;
import cloud.openworkflow.sdk.api.types.HTTPArguments;
import cloud.openworkflow.sdk.api.types.OpenAPIArguments;
import cloud.openworkflow.sdk.api.types.RaiseTask;
import cloud.openworkflow.sdk.api.types.RaiseTaskError;
import cloud.openworkflow.sdk.api.types.RunScript;
import cloud.openworkflow.sdk.api.types.RunShell;
import cloud.openworkflow.sdk.api.types.RunTask;
import cloud.openworkflow.sdk.api.types.Script;
import cloud.openworkflow.sdk.api.types.SubflowConfiguration;
import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.api.types.TimeoutAfter;
import cloud.openworkflow.sdk.api.types.UriTemplate;
import cloud.openworkflow.sdk.api.types.WaitTask;
import cloud.openworkflow.sdk.api.types.WithGRPCService;
import cloud.openworkflow.sdk.impl.lifecycle.EventType;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanBuilder;
import io.quarkiverse.flow.dsl.types.AgentFunction;
import io.quarkiverse.flow.dsl.types.CallJava;

public class SpanUtils {

    public static void appendWorkflowEvent(Span span, EventType eventType) {
        span.addEvent(eventType.toString());
    }

    public static void appendTaskEvent(Span span, EventType eventType) {
        span.addEvent(eventType.toString());
    }

    public static String generateTaskSpanName(String taskName) {
        return TASK_EXECUTE_ACTION + " " + taskName;
    }

    public static String generateWorkflowCreateSpanName(String workflowName) {
        return WORKFLOW_CREATE_ACTION + " " + workflowName;
    }

    public static String generateWorkflowExecuteSpanName(String workflowName) {
        return WORKFLOW_EXECUTE_ACTION + " " + workflowName;
    }

    public static <T extends TaskBase> TaskSpanEnricher<T> getTaskSpanEnricher(T task) {
        return switch (TaskType.fromTask(task)) {
            case CALL_HTTP -> (span, sourceTask) -> enrichCallHTTP(span, (CallHTTP) sourceTask);
            case CALL_GRPC -> (span, sourceTask) -> enrichCallGRPC(span, (CallGRPC) sourceTask);
            case CALL_OPENAPI -> (span, sourceTask) -> enrichCallOpenAPI(span, (CallOpenAPI) sourceTask);
            case CALL_FUNCTION -> (span, sourceTask) -> enrichCallFunction(span, (CallFunction) sourceTask);
            case CALL_A2A -> (span, sourceTask) -> enrichA2A(span, (CallA2A) sourceTask);
            case RUN -> (span, sourceTask) -> enrichRunTask(span, (RunTask) sourceTask);
            case WAIT -> (span, sourceTask) -> enrichWaitTask(span, (WaitTask) sourceTask);
            case EMIT -> (span, sourceTask) -> enrichEmitTask(span, (EmitTask) sourceTask);
            case RAISE -> (span, sourceTask) -> enrichRaiseTask(span, (RaiseTask) sourceTask);
            default -> (span, sourceTask) -> {
            }; // NOOP fallback
        };
    }

    private static void enrichCallHTTP(SpanBuilder span, CallHTTP task) {
        HTTPArguments httpArguments = task.getWith();
        if (httpArguments != null) {
            setIfNotNull(span, CALL_HTTP_TASK_REQUEST_METHOD_ATTR, httpArguments.getMethod(),
                    String::toUpperCase);
            if (httpArguments.getEndpoint() != null) {
                span.setAttribute(CALL_HTTP_TASK_URL_FULL_ATTR,
                        extractFullUri(httpArguments.getEndpoint()));
            }
        }
    }

    private static void enrichCallGRPC(SpanBuilder span, CallGRPC task) {
        GRPCArguments grpcArguments = task.getWith();
        if (grpcArguments != null) {
            setIfNotNull(span, CALL_TASK_GRPC_METHOD_ATTR, grpcArguments.getMethod());
            if (grpcArguments.getService() != null) {
                WithGRPCService grpcService = grpcArguments.getService();
                setIfNotNull(span, CALL_TASK_GRPC_SERVICE_ATTR, grpcService.getName());
                setIfNotNull(span, CALL_TASK_GRPC_SERVER_ADDRESS_ATTR, grpcService.getHost());
                setIfNotNull(span, CALL_TASK_GRPC_SERVER_PORT_ATTR,
                        Integer.toString(grpcService.getPort()));
            }
        }
    }

    private static void enrichCallOpenAPI(SpanBuilder span, CallOpenAPI task) {
        OpenAPIArguments openAPIArguments = task.getWith();
        if (openAPIArguments != null) {
            setIfNotNull(span, CALL_TASK_OPENAPI_OPERATION_ID_ATTR, openAPIArguments.getOperationId());
            ExternalResource externalResource = openAPIArguments.getDocument();
            if (externalResource != null) {
                setIfNotNull(span, CALL_TASK_OPENAPI_DOCUMENT_NAME_ATTR, externalResource.getName());
                if (externalResource.getEndpoint() != null) {
                    setIfNotNull(span, CALL_TASK_OPENAPI_DOCUMENT_ENDPOINT_ATTR,
                            extractFullUri(externalResource.getEndpoint()));
                }
            }
        }
    }

    private static void enrichCallFunction(SpanBuilder span, CallFunction task) {
        setIfNotNull(span, CALL_TASK_FUNCTION_NAME_ATTR, task.getCall());
    }

    /**
     * Types the span as a GenAI {@code invoke_agent} operation when the task invokes an agent, that is when it is a
     * {@code call: Java} task holding an {@link AgentFunction}. This is what the Java DSL
     * {@link io.quarkiverse.flow.dsl.FlowDSL#agent(String, io.quarkiverse.flow.dsl.types.UniqueIdBiFunction)
     * agent(..)} produces. The task name is the agent name. Any other task is left untouched.
     *
     * @param span the span being built
     * @param task the task
     * @param taskName the task name, used as the agent name
     */
    public static void enrichAgentCall(SpanBuilder span, TaskBase task, String taskName) {
        if (CallJava.functionOf(task).filter(AgentFunction.class::isInstance).isPresent()) {
            span.setAttribute(GEN_AI_OPERATION_NAME, INVOKE_AGENT)
                    .setAttribute(GEN_AI_AGENT_NAME, taskName);
        }
    }

    private static void enrichA2A(SpanBuilder span, CallA2A task) {
        A2AArguments a2AArguments = task.getWith();
        if (a2AArguments != null) {
            setIfNotNull(span, CALL_A2A_METHOD_ATTR, Objects.toString(a2AArguments.getMethod()));
            setIfNotNull(span, CALL_A2A_SERVER_ATTR, extractFullUri(a2AArguments.getServer()));
            ExternalResource agentCard = a2AArguments.getAgentCard();
            if (agentCard != null) {
                setIfNotNull(span, CALL_A2A_AGENT_CARD_NAME_ATTR, agentCard.getName());
                if (agentCard.getEndpoint() != null) {
                    setIfNotNull(span, CALL_A2A_AGENT_CARD_ENDPOINT_ATTR,
                            extractFullUri(agentCard.getEndpoint()));
                }
            }
        }
    }

    private static String extractFullUri(Endpoint endpoint) {
        return endpoint != null ? extractFullUri(endpoint.getUriTemplate()) : null;
    }

    private static String extractFullUri(UriTemplate uriTemplate) {
        if (uriTemplate != null) {
            if (uriTemplate.getLiteralUri() != null) {
                return uriTemplate.getLiteralUri().toString();
            } else {
                return uriTemplate.getLiteralUriTemplate();
            }
        }
        return null;
    }

    private static void enrichRunTask(SpanBuilder span, RunTask task) {
        if (task.getRun().getRunWorkflow() != null) {
            SubflowConfiguration subFlowConfig = task.getRun().getRunWorkflow().getWorkflow();
            if (subFlowConfig != null) {
                span.setAttribute(RUN_TASK_RUN_KIND_ATTR, "workflow");
                setIfNotNull(span, RUN_TASK_RUN_WORKFLOW_NAMESPACE_ATTR, subFlowConfig.getNamespace());
                setIfNotNull(span, RUN_TASK_RUN_WORKFLOW_NAME_ATTR, subFlowConfig.getName());
                setIfNotNull(span, RUN_TASK_RUN_WORKFLOW_VERSION_ATTR, subFlowConfig.getVersion());
            }
        } else if (task.getRun().getRunContainer() != null) {
            Container container = task.getRun().getRunContainer().getContainer();
            if (container != null) {
                span.setAttribute(RUN_TASK_RUN_KIND_ATTR, "container");
                setIfNotNull(span, RUN_TASK_RUN_CONTAINER_NAME_ATTR, container.getName());
                setIfNotNull(span, RUN_TASK_RUN_CONTAINER_IMAGE_NAME_ATTR, container.getImage());
                setIfNotNull(span, RUN_TASK_RUN_CONTAINER_COMMAND_ATTR, container.getCommand());
            }
        } else if (task.getRun().getRunScript() != null) {
            RunScript runScript = task.getRun().getRunScript();
            Script script = task.getRun().getRunScript().getScript() != null ? task.getRun().getRunScript().getScript().get()
                    : null;
            span.setAttribute(RUN_TASK_RUN_KIND_ATTR, "script");
            if (script != null) {
                setIfNotNull(span, RUN_TASK_RUN_SCRIPT_LANGUAGE_ATTR, script.getLanguage());
            }
            if (runScript.getScript() != null && runScript.getScript().getInlineScript() != null) {
                setIfNotNull(span, RUN_TASK_RUN_SCRIPT_CODE_ATTR,
                        runScript.getScript().getInlineScript().getCode());
            } else if (runScript.getScript() != null && runScript.getScript().getExternalScript() != null) {
                ExternalResource externalResource = runScript.getScript().getExternalScript().getSource();
                if (externalResource != null) {
                    setIfNotNull(span, RUN_TASK_RUN_SCRIPT_SOURCE_NAME_ATTR, externalResource.getName());
                    if (externalResource.getEndpoint() != null) {
                        setIfNotNull(span, RUN_TASK_RUN_SCRIPT_SOURCE_ENDPOINT_ATTR,
                                extractFullUri(externalResource.getEndpoint()));
                    }
                }
            }
        } else if (task.getRun().getRunShell() != null) {
            span.setAttribute(RUN_TASK_RUN_KIND_ATTR, "shell");
            RunShell runShell = task.getRun().getRunShell();
            if (runShell != null && runShell.getShell() != null) {
                setIfNotNull(span, RUN_TASK_RUN_SHELL_COMMAND_ATTR, runShell.getShell().getCommand());
            }
        }
    }

    private static void enrichWaitTask(SpanBuilder span, WaitTask task) {
        TimeoutAfter timeoutAfter = task.getWait();
        if (timeoutAfter != null) {
            if (timeoutAfter.getDurationLiteral() != null) {
                setIfNotNull(span, WAIT_TASK_DURATION_LITERAL_ATTR, timeoutAfter.getDurationLiteral());
            } else if (timeoutAfter.getDurationExpression() != null) {
                setIfNotNull(span, WAIT_TASK_DURATION_EXPRESSION_ATTR,
                        timeoutAfter.getDurationExpression());
            } else if (timeoutAfter.getDurationInline() != null) {
                DurationInline durationInline = timeoutAfter.getDurationInline();
                if (durationInline.getDays() > 0) {
                    span.setAttribute(WAIT_TASK_DURATION_DAYS_ATTR, durationInline.getDays());
                }
                if (durationInline.getHours() > 0) {
                    span.setAttribute(WAIT_TASK_DURATION_HOURS_ATTR, durationInline.getHours());
                }
                if (durationInline.getMinutes() > 0) {
                    span.setAttribute(WAIT_TASK_DURATION_MINUTES_ATTR, durationInline.getMinutes());
                }
                if (durationInline.getSeconds() > 0) {
                    span.setAttribute(WAIT_TASK_DURATION_SECONDS_ATTR, durationInline.getSeconds());
                }
                if (durationInline.getMilliseconds() > 0) {
                    span.setAttribute(WAIT_TASK_DURATION_MILLISECONDS_ATTR,
                            durationInline.getMilliseconds());
                }
            }
        }
    }

    private static void enrichRaiseTask(SpanBuilder span, RaiseTask task) {
        RaiseTaskError raiseTaskError = task.getRaise() != null ? task.getRaise().getError() : null;
        if (raiseTaskError != null) {
            if (raiseTaskError.getRaiseErrorReference() != null) {
                span.setAttribute(RAISE_TASK_ERROR_REFERENCE_ATTR, raiseTaskError.getRaiseErrorReference());
            } else if (raiseTaskError.getRaiseErrorDefinition() != null) {
                Error error = raiseTaskError.getRaiseErrorDefinition();
                if (error.getType() != null) {
                    if (error.getType().getExpressionErrorType() != null) {
                        span.setAttribute(RAISE_TASK_ERROR_TYPE_EXPRESSION_ATTR,
                                error.getType().getExpressionErrorType());
                    } else if (error.getType().getLiteralErrorType() != null) {
                        setIfNotNull(span, RAISE_TASK_ERROR_TYPE_URI_ATTR,
                                extractFullUri(error.getType().getLiteralErrorType()));
                    }
                }
                span.setAttribute(RAISE_TASK_ERROR_STATUS_ATTR, error.getStatus());
                ErrorInstance errorInstance = error.getInstance();
                if (errorInstance != null) {
                    if (errorInstance.getExpressionErrorInstance() != null) {
                        span.setAttribute(RAISE_TASK_ERROR_INSTANCE_ATTR,
                                errorInstance.getExpressionErrorInstance());
                    } else if (errorInstance.getLiteralErrorInstance() != null) {
                        span.setAttribute(RAISE_TASK_ERROR_INSTANCE_ATTR,
                                errorInstance.getLiteralErrorInstance());
                    }
                }
                ErrorTitle errorTitle = error.getTitle();
                if (errorTitle != null) {
                    if (errorTitle.getExpressionErrorTitle() != null) {
                        span.setAttribute(RAISE_TASK_ERROR_TITLE_ATTR,
                                errorTitle.getExpressionErrorTitle());
                    } else if (errorTitle.getLiteralErrorTitle() != null) {
                        span.setAttribute(RAISE_TASK_ERROR_TITLE_ATTR, errorTitle.getLiteralErrorTitle());
                    }
                }
                ErrorDetails errorDetails = error.getDetail();
                if (errorDetails != null) {
                    if (errorDetails.getExpressionErrorDetails() != null) {
                        span.setAttribute(RAISE_TASK_ERROR_DETAILS_ATTR,
                                errorDetails.getExpressionErrorDetails());
                    } else if (errorDetails.getLiteralErrorDetails() != null) {
                        span.setAttribute(RAISE_TASK_ERROR_DETAILS_ATTR,
                                errorDetails.getLiteralErrorDetails());
                    }
                }
            }
        }
    }

    private static void enrichEmitTask(SpanBuilder span, EmitTask task) {
        if (task.getEmit() != null && task.getEmit().getEvent() != null && task.getEmit().getEvent().getWith() != null) {
            EventProperties eventProperties = task.getEmit().getEvent().getWith();
            setIfNotNull(span, TASK_EMIT_EVENT_ID_ATTR, eventProperties.getId());
            setIfNotNull(span, TASK_EMIT_EVENT_TYPE_ATTR, eventProperties.getType());
            if (eventProperties.getSource() != null) {
                EventSource source = eventProperties.getSource();
                if (source.getRuntimeExpression() != null) {
                    span.setAttribute(TASK_EMIT_EVENT_SOURCE_ATTR, source.getRuntimeExpression());
                } else if (source.getUriTemplate() != null) {
                    setIfNotNull(span, TASK_EMIT_EVENT_SOURCE_ATTR,
                            extractFullUri(source.getUriTemplate()));
                }
            }
            setIfNotNull(span, TASK_EMIT_EVENT_SUBJECT_ATTR, eventProperties.getSubject());
        }
    }

    private static void setIfNotNull(SpanBuilder span, String attribute, String value) {
        setIfNotNull(span, attribute, value, s -> s);
    }

    private static void setIfNotNull(SpanBuilder span, String attribute, String value, Function<String, String> transform) {
        if (value != null) {
            span.setAttribute(attribute, transform.apply(value));
        }
    }
}
