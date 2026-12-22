package io.quarkiverse.flow.oidc.it;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(IdentityTokenTaskAttributeTestBase.FromTaskAttribute.class)
@WithTestResource(LocalKeyBearerResource.class)
class IdentityTokenTaskAttributeTest extends IdentityTokenTaskAttributeTestBase {
}
