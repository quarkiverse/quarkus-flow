package io.quarkiverse.flow.oidc.it;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.SecurityIdentityAugmentor;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;

/**
 * An application augmentor exposing a token as an identity attribute, the way a custom authentication mechanism without
 * a {@code TokenCredential} would. The value differs from the bearer token, so a test can tell which source was read.
 * It is only read when {@code quarkus.flow.oidc.subject-token.security-identity.attribute} names it.
 */
@ApplicationScoped
public class TokenAttributeAugmentor implements SecurityIdentityAugmentor {

    public static final String ATTRIBUTE = "flow.test.token";

    @Override
    public Uni<SecurityIdentity> augment(SecurityIdentity identity, AuthenticationRequestContext context) {
        if (identity.isAnonymous()) {
            return Uni.createFrom().item(identity);
        }
        return Uni.createFrom().item(QuarkusSecurityIdentity.builder(identity)
                .addAttribute(ATTRIBUTE, "from-attribute-" + identity.getPrincipal().getName())
                .build());
    }
}
