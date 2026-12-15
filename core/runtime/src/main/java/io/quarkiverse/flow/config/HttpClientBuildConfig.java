package io.quarkiverse.flow.config;

import java.util.List;
import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigGroup;

/**
 * Build-time HTTP client configuration, shared by the default client ({@link FlowHttpBuildConfig}) and the named
 * clients ({@code quarkus.flow.http.client.named.<name>.*}).
 */
@ConfigGroup
public interface HttpClientBuildConfig {

    /**
     * Request/response filters to register on this client, as a comma-separated list of fully qualified class names.
     * <p>
     * Typical use is a {@code ClientRequestFilter} that signs each request (for example AWS Signature Version 4 or
     * HMAC), which cannot be expressed with the Serverless Workflow authentication policies.
     * <p>
     * Each class must be a CDI bean class (for example annotated with {@code @Singleton}) implementing
     * {@code ClientRequestFilter} and/or {@code ClientResponseFilter}; the container instance is registered, so the
     * filter can inject other beans. Do not annotate it with {@code @Provider}: Quarkus REST Client would also apply
     * it to every REST client of the application. The build fails if a class is not such a bean.
     * <p>
     * This property is fixed at build time.
     * <p>
     * Default client:
     *
     * <pre>
     * quarkus.flow.http.client.providers = org.acme.TracingFilter
     * </pre>
     * <p>
     * Named client:
     *
     * <pre>
     * quarkus.flow.http.client.named.aws.providers = org.acme.AwsSigV4ClientFilter
     * </pre>
     * <p>
     * Named clients do not inherit the providers of the default client.
     *
     * @return the filter bean class names to register, if configured
     */
    Optional<List<String>> providers();
}
