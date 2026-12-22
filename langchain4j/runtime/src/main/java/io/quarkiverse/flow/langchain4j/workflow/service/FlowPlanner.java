package io.quarkiverse.flow.langchain4j.workflow.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.WorkflowInstance;
import dev.langchain4j.agentic.planner.Action;
import dev.langchain4j.agentic.planner.AgentInstance;
import dev.langchain4j.agentic.planner.AgenticSystemTopology;
import dev.langchain4j.agentic.planner.InitPlanningContext;
import dev.langchain4j.agentic.planner.Planner;
import dev.langchain4j.agentic.planner.PlanningContext;
import dev.langchain4j.agentic.scope.AgenticScope;
import dev.langchain4j.agentic.workflow.ConditionalAgentInstance;
import dev.langchain4j.agentic.workflow.LoopAgentInstance;
import io.quarkiverse.flow.internal.FlowContextPropagator;
import io.quarkiverse.flow.langchain4j.workflow.flow.AgenticFlow;
import io.quarkiverse.flow.langchain4j.workflow.flow.ConditionalAgenticFlow;
import io.quarkiverse.flow.langchain4j.workflow.flow.LoopAgenticFlow;

public class FlowPlanner implements Planner {

    private static final Logger LOG = LoggerFactory.getLogger(FlowPlanner.class);
    private static final String PLANNER_KEY_PREFIX = "flow.agent.planner:";
    private final AgenticSystemTopology topology;
    private final AgenticFlow flow;
    private final FlowContextPropagator contextPropagator = FlowContextPropagator.current();
    private List<AgentInstance> subAgentsList;
    private BlockingQueue<AgentExchange> agentExchangeQueue;
    private Map<String, AgentExchange> currentExchanges;
    private AtomicInteger parallelAgents;
    private AgenticScope currentAgenticScope;
    private String plannerAgentId;
    private final AtomicReference<Throwable> abortCause = new AtomicReference<>();

    public FlowPlanner(AgenticSystemTopology topology, AgenticFlow flow) {
        this.topology = topology;
        this.flow = flow;
    }

    @Override
    public AgenticSystemTopology topology() {
        return topology;
    }

    @Override
    public void init(InitPlanningContext initPlanningContext) {
        // lazy creation since we are being instantiated twice upstream
        agentExchangeQueue = new LinkedBlockingQueue<>();
        currentExchanges = new ConcurrentHashMap<>();
        parallelAgents = new AtomicInteger(0);

        // Store subagents in ordered list for index-based lookup
        this.subAgentsList = new ArrayList<>(initPlanningContext.subagents());
        this.plannerAgentId = initPlanningContext.plannerAgent() != null ? initPlanningContext.plannerAgent().agentId() : null;
    }

    @Override
    public Action firstAction(PlanningContext planningContext) {
        final WorkflowInstance instance = flow.definition().instance(planningContext.agenticScope());
        planningContext.agenticScope().writeExecutionContext(instance.id(), this);
        if (plannerAgentId != null) {
            // Lets FlowAgentContextListener find this planner when the agentic system it drives fails
            planningContext.agenticScope().writeExecutionContext(plannerKey(plannerAgentId), this);
        }
        this.currentAgenticScope = planningContext.agenticScope();

        // Starts workflow on a different thread
        // Despite returning a CompletableFuture, the start() method executes on the same thread by design.
        // We use supplyAsync to force execution on the async executor thread, then flatten the nested future.
        // The caller's context (e.g. the OpenTelemetry span of the task invoking this agentic system) is carried over,
        // so the generated workflow joins the caller's trace.
        FlowContextPropagator.Snapshot callerContext = contextPropagator.capture();
        CompletableFuture.supplyAsync(() -> {
            try (FlowContextPropagator.Scope ignored = callerContext.activate()) {
                return instance.start();
            }
        }, flow.definition().application().executorService()).thenCompose(future -> future)
                .whenComplete((r, e) -> {
                    if (e != null) {
                        if (abortCause.get() != null) {
                            LOG.debug("Workflow failed because its agentic system failed", e);
                        } else {
                            LOG.error("Workflow failed", e);
                        }
                    }
                    signalTermination();
                });
        return internalNextAction();
    }

    @Override
    public Action nextAction(PlanningContext planningContext) {
        AgentExchange exchange = currentExchanges.remove(planningContext.previousAgentInvocation().agentId());
        if (exchange != null)
            exchange.continuation.complete(null);
        else
            LOG.warn("No exchange found for agent {}", planningContext.previousAgentInvocation().agentId());

        int remaining = parallelAgents.decrementAndGet();
        if (remaining > 0) {
            return done();
        }

        return internalNextAction();
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T extends AgentInstance> T as(Class<T> agentInstanceClass, AgentInstance agentInstance) {
        if (agentInstanceClass == LoopAgentInstance.class) {
            return (T) new FlowLoopAgentInstance((LoopAgenticFlow) flow, agentInstance);
        }
        if (agentInstanceClass == ConditionalAgentInstance.class) {
            return (T) new FlowConditionalAgentInstance((ConditionalAgenticFlow) flow, agentInstance);
        }
        return Planner.super.as(agentInstanceClass, agentInstance);
    }

    private Action internalNextAction() {
        List<AgentInstance> agents = new ArrayList<>();
        try {
            // Take first agent (blocking)
            AgentExchange currentExchange = agentExchangeQueue.take();
            if (currentExchange.agent == null) {
                LOG.debug("Workflow terminated");
                return done();
            }
            currentExchanges.put(currentExchange.agent.agentId(), currentExchange);
            agents.add(currentExchange.agent);

            // Drain any remaining agents with timeout to handle parallel enqueuing
            // The timeout handles race conditions in parallel workflows where branches enqueue concurrently
            while ((currentExchange = agentExchangeQueue.poll(100, TimeUnit.MILLISECONDS)) != null) {
                if (currentExchange.agent == null) {
                    LOG.debug("Workflow terminated");
                    break;
                }
                currentExchanges.put(currentExchange.agent.agentId(), currentExchange);
                agents.add(currentExchange.agent);
            }

            parallelAgents.set(agents.size());

            // Agents run on the planner thread or on LangChain4j's executor, not on the workflow task's thread:
            // hand each one the context of the task that requested it (activated by FlowAgentContextListener)
            if (currentAgenticScope != null) {
                for (AgentInstance agent : agents) {
                    AgentExchange exchange = currentExchanges.get(agent.agentId());
                    if (exchange != null) {
                        currentAgenticScope.writeExecutionContext(FlowAgentContextListener.contextKey(agent.agentId()),
                                exchange.context());
                    }
                }
            }

            LOG.debug("Executing {} agent(s)", agents.size());
            return agents.isEmpty() ? done() : call(agents);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.error("Interrupted while waiting for agent exchange", e);
            return done();
        }
    }

    public CompletableFuture<Void> executeAgent(int agentIndex) {
        return executeAgent(getAgentByIndex(agentIndex));
    }

    public CompletableFuture<Void> executeAgent(AgentInstance agent) {
        CompletableFuture<Void> continuation = new CompletableFuture<>();
        AgentExchange exchange = new AgentExchange(agent, continuation, contextPropagator.capture());

        try {
            agentExchangeQueue.put(exchange);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.error("Interrupted while queueing agent exchange", e);
            continuation.completeExceptionally(e);
        }

        // A call queued after abort(Throwable) drained the queue (e.g. a late parallel branch) would never be taken
        Throwable cause = abortCause.get();
        if (cause != null) {
            continuation.completeExceptionally(cause);
        }

        return continuation;
    }

    public AgentInstance getAgentByIndex(int index) {
        if (index < 0 || index >= subAgentsList.size()) {
            throw new IllegalStateException(
                    "Invalid subagent index: " + index +
                            ". Available subagents: " + subAgentsList.size() +
                            " (IDs: " + subAgentsList.stream().map(AgentInstance::agentId).toList() + ")");
        }
        return subAgentsList.get(index);
    }

    /**
     * Fails the agent calls the generated workflow is waiting for, after the agentic system this planner drives has
     * failed.
     * <p>
     * LangChain4j reports an agent's completion through {@link #nextAction(PlanningContext)}, but not its failure: when
     * an agent (or a nested agentic system) throws, the planning loop just ends. Without this, the continuations the
     * workflow's tasks join on would never complete, so the workflow instance would never end, its task would keep a
     * thread blocked, and a persisted instance would never be removed. Failing them makes the workflow fail with the
     * same cause.
     *
     * @param agenticScope the scope of the failed agentic system
     * @param agentId the id of the agent whose invocation failed
     * @param cause the failure
     */
    static void abort(AgenticScope agenticScope, String agentId, Throwable cause) {
        if (agenticScope != null && agentId != null
                && agenticScope.executionContext(plannerKey(agentId)) instanceof FlowPlanner planner) {
            planner.abort(cause);
        }
    }

    private void abort(Throwable cause) {
        if (abortCause.compareAndSet(null, cause)) {
            LOG.debug("Agentic system {} failed, failing its pending agent calls", plannerAgentId, cause);
            currentExchanges.values().forEach(exchange -> exchange.continuation().completeExceptionally(cause));
            currentExchanges.clear();
            AgentExchange exchange;
            while ((exchange = agentExchangeQueue.poll()) != null) {
                exchange.continuation().completeExceptionally(cause);
            }
            // Signal the planning loop to exit gracefully
            // Any exchanges queued after this will be caught by the abortCause check in executeAgent()
            signalTermination();
        }
    }

    private static String plannerKey(String agentId) {
        return PLANNER_KEY_PREFIX + agentId;
    }

    private void signalTermination() {
        agentExchangeQueue
                .offer(new AgentExchange(null, CompletableFuture.completedFuture(null), FlowContextPropagator.Snapshot.NONE));
    }

    /**
     * Encapsulates the bidirectional exchange between workflow execution and planner actions.
     */
    private record AgentExchange(AgentInstance agent, CompletableFuture<Void> continuation,
            FlowContextPropagator.Snapshot context) {
    }
}
