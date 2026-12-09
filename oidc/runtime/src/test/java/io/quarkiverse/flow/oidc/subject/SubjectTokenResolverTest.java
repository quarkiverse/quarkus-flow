package io.quarkiverse.flow.oidc.subject;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.inject.Instance;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowInstanceData;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.persistence.metadata.PersistenceMetaUtils;
import io.quarkiverse.flow.oidc.registry.OidcConfigResolver;
import io.quarkus.security.identity.CurrentIdentityAssociation;

class SubjectTokenResolverTest {

    private final Map<String, Object> input = new HashMap<>();
    private WorkflowInstanceData instance;
    private WorkflowContext workflow;
    private OidcConfigResolver config;
    private Instance<CurrentIdentityAssociation> identityAssociation;
    private SubjectTokenResolver resolver;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        config = mock(OidcConfigResolver.class);
        when(config.resolveSubjectInputKey(any(), any(), any())).thenReturn("subjectToken");
        when(config.resolveSecurityIdentityEnabled(any(), any(), any())).thenReturn(true);
        when(config.resolveSecurityIdentityAttribute(any(), any(), any())).thenReturn(Optional.empty());

        WorkflowModel model = mock(WorkflowModel.class);
        when(model.asMap()).thenReturn(Optional.of(input));
        instance = mock(WorkflowInstanceData.class);
        when(instance.input()).thenReturn(model);
        when(instance.findMetadata(CapturedSubjectToken.METADATA_KEY, CapturedSubjectToken.class))
                .thenReturn(Optional.empty());
        workflow = mock(WorkflowContext.class, RETURNS_DEEP_STUBS);
        when(workflow.instanceData()).thenReturn(instance);

        identityAssociation = mock(Instance.class);
        when(identityAssociation.isResolvable()).thenReturn(true);

        resolver = new SubjectTokenResolver(config, identityAssociation);
    }

    @Test
    @DisplayName("declared_subject_wins_over_input_and_captured_token")
    void declared_subject_wins_over_input_and_captured_token() {
        input.put("subjectToken", "from-input");
        capture("from-identity");

        assertThat(resolver.resolve(workflow, null, null, "declared")).contains("declared");
    }

    @Test
    @DisplayName("input_wins_over_captured_token")
    void input_wins_over_captured_token() {
        input.put("subjectToken", "from-input");
        capture("from-identity");

        assertThat(resolver.resolve(workflow, null, null, null)).contains("from-input");
    }

    @Test
    @DisplayName("captured_token_is_used_when_nothing_else_has_one")
    void captured_token_is_used_when_nothing_else_has_one() {
        capture("from-identity");

        assertThat(resolver.resolve(workflow, null, null, null)).contains("from-identity");
    }

    @Test
    @DisplayName("blank_or_non_text_values_are_skipped")
    void blank_or_non_text_values_are_skipped() {
        input.put("subjectToken", Map.of("not", "a token"));
        capture("from-identity");

        assertThat(resolver.resolve(workflow, null, null, " ")).contains("from-identity");

        input.put("subjectToken", "");
        assertThat(resolver.resolve(workflow, null, null, null)).contains("from-identity");
    }

    @Test
    @DisplayName("missing_subject_token_is_empty_not_an_error")
    void missing_subject_token_is_empty_not_an_error() {
        assertThat(resolver.resolve(workflow, null, null, null)).isEmpty();
    }

    @Test
    @DisplayName("non_object_input_is_ignored")
    void non_object_input_is_ignored() {
        when(instance.input().asMap()).thenReturn(Optional.empty());

        assertThat(resolver.resolve(workflow, null, null, null)).isEmpty();
    }

    @Test
    @DisplayName("explanation_names_what_each_source_had")
    void explanation_names_what_each_source_had() {
        when(instance.findMetadata(CapturedSubjectToken.METADATA_KEY, UncapturedSubjectToken.class))
                .thenReturn(Optional.of(new UncapturedSubjectToken("anonymous")));

        assertThat(resolver.explainMissing(workflow, null, null, null)).isEqualTo(
                "Checked: policy subject: none; input 'subjectToken': missing; caller: anonymous.");
    }

    @Test
    @DisplayName("explanation_without_a_capture_record_points_to_a_restored_instance")
    void explanation_without_a_capture_record_points_to_a_restored_instance() {
        when(instance.findMetadata(CapturedSubjectToken.METADATA_KEY, UncapturedSubjectToken.class))
                .thenReturn(Optional.empty());

        assertThat(resolver.explainMissing(workflow, null, null, null)).endsWith(
                "; caller: none held (instance restored after a restart?).");
    }

    @Test
    @DisplayName("explanation_says_when_capture_is_turned_off")
    void explanation_says_when_capture_is_turned_off() {
        when(config.resolveSecurityIdentityEnabled(any(), any(), any())).thenReturn(false);

        assertThat(resolver.explainMissing(workflow, null, null, null)).endsWith(
                "; caller: use disabled (subject-token.security-identity.enabled=false).");
    }

    @Test
    @DisplayName("explanation_says_when_no_security_extension_provides_the_identity")
    void explanation_says_when_no_security_extension_provides_the_identity() {
        when(identityAssociation.isResolvable()).thenReturn(false);

        assertThat(resolver.explainMissing(workflow, null, null, null)).endsWith(
                "; caller: no Quarkus Security extension.");
    }

    @Test
    @DisplayName("capture_failure_reason_is_left_out_of_persisted_metadata")
    void capture_failure_reason_is_left_out_of_persisted_metadata() {
        WorkflowInstanceData data = mock(WorkflowInstanceData.class);
        when(data.metadata()).thenReturn(Map.of(
                CapturedSubjectToken.METADATA_KEY, new UncapturedSubjectToken("the caller is anonymous"),
                "other", "kept"));

        assertThat(PersistenceMetaUtils.durableMetadata(data)).containsOnlyKeys("other");
    }

    @Test
    @DisplayName("explanation_tells_why_the_input_had_no_token")
    void explanation_tells_why_the_input_had_no_token() {
        input.put("subjectToken", 42);
        assertThat(resolver.explainMissing(workflow, null, null, null))
                .contains("; input 'subjectToken': not text;");

        input.put("subjectToken", " ");
        assertThat(resolver.explainMissing(workflow, null, null, null))
                .contains("; input 'subjectToken': blank;");

        when(instance.input().asMap()).thenReturn(Optional.empty());
        assertThat(resolver.explainMissing(workflow, null, null, null))
                .contains("; input: not an object;");
    }

    @Test
    @DisplayName("explanation_tells_a_blank_declared_subject_apart_from_none")
    void explanation_tells_a_blank_declared_subject_apart_from_none() {
        assertThat(resolver.explainMissing(workflow, null, null, " ")).startsWith("Checked: policy subject: blank; ");
    }

    @Test
    @DisplayName("explanation_never_contains_the_token")
    void explanation_never_contains_the_token() {
        input.put("subjectToken", Map.of("token", "secret-value"));

        assertThat(resolver.explainMissing(workflow, null, null, null)).doesNotContain("secret-value");
    }

    @Test
    @DisplayName("captured_token_is_left_out_of_persisted_metadata")
    void captured_token_is_left_out_of_persisted_metadata() {
        WorkflowInstanceData data = mock(WorkflowInstanceData.class);
        when(data.metadata()).thenReturn(Map.of(
                CapturedSubjectToken.METADATA_KEY, new CapturedSubjectToken("secret"),
                "other", "kept"));

        assertThat(PersistenceMetaUtils.durableMetadata(data))
                .containsOnlyKeys("other");
    }

    @Test
    @DisplayName("task_reads_the_attribute_its_configuration_names")
    void task_reads_the_attribute_its_configuration_names() {
        when(instance.findMetadata(CapturedSubjectToken.METADATA_KEY, CapturedSubjectToken.class))
                .thenReturn(Optional.of(new CapturedSubjectToken("from-credential",
                        Map.of("payments.token", "from-payments", "orders.token", "from-orders"))));
        when(config.resolveSecurityIdentityAttribute(any(), any(), any())).thenReturn(Optional.empty());
        when(config.resolveSecurityIdentityAttribute(any(), eq("charge"), any()))
                .thenReturn(Optional.of("payments.token"));

        assertThat(resolver.resolve(workflow, "charge", null, null)).contains("from-payments");
        assertThat(resolver.resolve(workflow, "list", null, null)).contains("from-credential");
    }

    @Test
    @DisplayName("captured_token_is_not_used_where_its_use_is_disabled")
    void captured_token_is_not_used_where_its_use_is_disabled() {
        capture("from-identity");
        when(config.resolveSecurityIdentityEnabled(any(), eq("internal"), any()))
                .thenReturn(false);

        assertThat(resolver.resolve(workflow, "internal", null, null)).isEmpty();
        assertThat(resolver.resolve(workflow, "external", null, null)).contains("from-identity");
    }

    @Test
    @DisplayName("input_key_is_resolved_for_the_task")
    void input_key_is_resolved_for_the_task() {
        input.put("subjectToken", "default-field");
        input.put("paymentToken", "payment-field");
        when(config.resolveSubjectInputKey(any(), eq("charge"), any()))
                .thenReturn("paymentToken");

        assertThat(resolver.resolve(workflow, "charge", null, null)).contains("payment-field");
        assertThat(resolver.resolve(workflow, "list", null, null)).contains("default-field");
    }

    @Test
    @DisplayName("explanation_names_the_attribute_the_task_reads_when_it_was_not_captured")
    void explanation_names_the_attribute_the_task_reads_when_it_was_not_captured() {
        capture("from-credential");
        when(config.resolveSecurityIdentityAttribute(any(), any(), any())).thenReturn(Optional.of("payments.token"));

        assertThat(resolver.resolve(workflow, null, null, null)).isEmpty();
        assertThat(resolver.explainMissing(workflow, null, null, null)).endsWith(
                "; caller: no text attribute 'payments.token' (subject-token.security-identity.attribute).");
    }

    private void capture(String token) {
        when(instance.findMetadata(CapturedSubjectToken.METADATA_KEY, CapturedSubjectToken.class))
                .thenReturn(Optional.of(new CapturedSubjectToken(token)));
    }
}
