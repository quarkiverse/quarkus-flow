package io.quarkiverse.flow.oidc.it;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@WithTestResource(LocalKeyBearerResource.class)
class IdentityTokenTest extends IdentityTokenTestBase {
}
