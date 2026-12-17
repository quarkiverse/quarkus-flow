package io.quarkiverse.flow.oidc.subject;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkiverse.flow.oidc.FlowOidcConfig;

class SubjectTokenCaptureSourcesTest {

    private final Map<String, FlowOidcConfig.ClientOverrideConfig> overrides = new HashMap<>();
    private FlowOidcConfig config;

    @BeforeEach
    void setUp() {
        config = mock(FlowOidcConfig.class, RETURNS_DEEP_STUBS);
        when(config.client()).thenReturn(overrides);
        when(config.subjectToken().securityIdentity().enabled()).thenReturn(true);
        when(config.subjectToken().securityIdentity().attribute()).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("without_overrides_only_the_token_credential_is_captured")
    void without_overrides_only_the_token_credential_is_captured() {
        SubjectTokenCaptureListener.Sources sources = SubjectTokenCaptureListener.Sources.of(config);

        assertThat(sources.enabled()).isTrue();
        assertThat(sources.tokenCredential()).isTrue();
        assertThat(sources.attributes()).isEmpty();
    }

    @Test
    @DisplayName("every_attribute_named_by_any_key_is_captured")
    void every_attribute_named_by_any_key_is_captured() {
        override("acme:orders", Optional.empty(), Optional.of("orders.token"));
        override("acme:orders:1.0.0.task.charge", Optional.empty(), Optional.of("payments.token"));
        override("my-policy", Optional.empty(), Optional.of("orders.token"));

        SubjectTokenCaptureListener.Sources sources = SubjectTokenCaptureListener.Sources.of(config);

        assertThat(sources.attributes()).containsExactlyInAnyOrder("orders.token", "payments.token");
        assertThat(sources.tokenCredential()).as("tasks without an attribute still read the credential").isTrue();
    }

    @Test
    @DisplayName("a_global_attribute_skips_the_token_credential")
    void a_global_attribute_skips_the_token_credential() {
        when(config.subjectToken().securityIdentity().attribute()).thenReturn(Optional.of("global.token"));

        SubjectTokenCaptureListener.Sources sources = SubjectTokenCaptureListener.Sources.of(config);

        assertThat(sources.tokenCredential()).isFalse();
        assertThat(sources.attributes()).containsExactly("global.token");
    }

    @Test
    @DisplayName("capture_runs_when_any_key_enables_it")
    void capture_runs_when_any_key_enables_it() {
        when(config.subjectToken().securityIdentity().enabled()).thenReturn(false);
        assertThat(SubjectTokenCaptureListener.Sources.of(config).enabled()).isFalse();

        override("acme:orders", Optional.of(true), Optional.empty());

        assertThat(SubjectTokenCaptureListener.Sources.of(config).enabled()).isTrue();
    }

    @Test
    @DisplayName("captured_token_reads_only_the_requested_source")
    void captured_token_reads_only_the_requested_source() {
        CapturedSubjectToken captured = new CapturedSubjectToken("from-credential", Map.of("a", "from-a"));

        assertThat(captured.token(Optional.empty())).contains("from-credential");
        assertThat(captured.token(Optional.of("a"))).contains("from-a");
        assertThat(captured.token(Optional.of("b"))).as("no fallback to the credential").isEmpty();
        assertThat(captured.toString()).doesNotContain("from-");
    }

    private void override(String key, Optional<Boolean> enabled, Optional<String> attribute) {
        FlowOidcConfig.ClientOverrideConfig override = mock(FlowOidcConfig.ClientOverrideConfig.class,
                RETURNS_DEEP_STUBS);
        when(override.subjectToken().securityIdentity().enabled()).thenReturn(enabled);
        when(override.subjectToken().securityIdentity().attribute()).thenReturn(attribute);
        overrides.put(key, override);
    }
}
