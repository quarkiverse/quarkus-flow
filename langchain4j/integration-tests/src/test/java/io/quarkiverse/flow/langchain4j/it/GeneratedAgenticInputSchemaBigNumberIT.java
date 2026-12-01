package io.quarkiverse.flow.langchain4j.it;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static io.quarkiverse.flow.langchain4j.it.WiremockOllamaUtils.ollamaResponse;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.declarative.SequenceAgent;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.junit.QuarkusTest;

/**
 * End-to-end coverage for {@code BigDecimal} and {@code BigInteger} agent inputs: the generated input schema must type
 * them as numbers, since Jackson writes them as JSON numbers.
 */
@QuarkusTest
@QuarkusTestResource(value = GeneratedAgenticInputSchemaBigNumberIT.OllamaMockResource.class, restrictToAnnotatedClass = true)
public class GeneratedAgenticInputSchemaBigNumberIT {

    public static class OllamaMockResource implements QuarkusTestResourceLifecycleManager {

        private WireMockServer wireMock;

        @Override
        public Map<String, String> start() {
            wireMock = WiremockOllamaUtils.startOllamaMock();

            // ExpenseReviewer / DoubleExpenseReviewer
            wireMock.stubFor(post(urlEqualTo("/api/chat"))
                    .withRequestBody(containing("You review company expenses"))
                    .willReturn(aResponse()
                            .withStatus(200)
                            .withHeader("Content-Type", "application/json")
                            .withBody(ollamaResponse("APPROVE"))));

            return Map.of("quarkus.langchain4j.ollama.base-url", wireMock.baseUrl());
        }

        @Override
        public void stop() {
            if (wireMock != null) {
                wireMock.stop();
            }
        }
    }

    public record ExpenseEvent(Long expenseID, String description, BigDecimal amount) {
    }

    public record DoubleExpenseEvent(Long expenseID, String description, Double amount) {
    }

    public record BigIntegerExpenseEvent(Long expenseID, String description, BigInteger amountInCents) {
    }

    public interface ExpensePlanner {
        @SequenceAgent(outputKey = "decision", subAgents = { ExpenseReviewer.class })
        String analyze(@V("expense") ExpenseEvent expense);
    }

    public interface DoubleExpensePlanner {
        @SequenceAgent(outputKey = "decision", subAgents = { DoubleExpenseReviewer.class })
        String analyze(@V("expense") DoubleExpenseEvent expense);
    }

    public interface BigIntegerExpensePlanner {
        @SequenceAgent(outputKey = "decision", subAgents = { BigIntegerExpenseReviewer.class })
        String analyze(@V("expense") BigIntegerExpenseEvent expense);
    }

    public interface ExpenseReviewer {
        @UserMessage("""
                You review company expenses. Answer with exactly one word, APPROVE or REJECT.
                Expense: {{expense}}
                """)
        @Agent(description = "Reviews an expense", outputKey = "decision")
        String review(@V("expense") ExpenseEvent expense);
    }

    public interface DoubleExpenseReviewer {
        @UserMessage("""
                You review company expenses. Answer with exactly one word, APPROVE or REJECT.
                Expense: {{expense}}
                """)
        @Agent(description = "Reviews an expense", outputKey = "decision")
        String review(@V("expense") DoubleExpenseEvent expense);
    }

    public interface BigIntegerExpenseReviewer {
        @UserMessage("""
                You review company expenses. Answer with exactly one word, APPROVE or REJECT.
                Expense: {{expense}}
                """)
        @Agent(description = "Reviews an expense", outputKey = "decision")
        String review(@V("expense") BigIntegerExpenseEvent expense);
    }

    @Inject
    ExpensePlanner planner;

    @Inject
    DoubleExpensePlanner doublePlanner;

    @Inject
    BigIntegerExpensePlanner bigIntegerPlanner;

    @Test
    @DisplayName("test_big_decimal_amount_passes_input_validation")
    void test_big_decimal_amount_passes_input_validation() {
        // This used to be rejected upfront with "Schema validation errors: number found, [object, null] expected"
        String decision = planner.analyze(new ExpenseEvent(1L, "Team lunch", new BigDecimal("10.00")));

        assertThat(decision).isEqualTo("APPROVE");
    }

    @Test
    @DisplayName("test_big_integer_amount_passes_input_validation")
    void test_big_integer_amount_passes_input_validation() {
        // This used to be rejected upfront with "Schema validation errors: number found, [object, null] expected"
        String decision = bigIntegerPlanner.analyze(new BigIntegerExpenseEvent(1L, "Team lunch", BigInteger.valueOf(1000)));

        assertThat(decision).isEqualTo("APPROVE");
    }

    @Test
    @DisplayName("test_double_amount_passes_input_validation")
    void test_double_amount_passes_input_validation() {
        String decision = doublePlanner.analyze(new DoubleExpenseEvent(1L, "Team lunch", 10.00));

        assertThat(decision).isEqualTo("APPROVE");
    }
}
