package io.quarkiverse.flow.oidc.it;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.smallrye.jwt.build.Jwt;

/**
 * Makes the bearer mechanism on the classpath ({@code quarkus-oidc} or {@code smallrye-jwt}, one per runner module) verify
 * tokens with a key pair generated per run, so there is no OIDC server and no port. {@link #token(String)} signs a
 * token the application accepts. The other mechanism's properties are ignored.
 */
public class LocalKeyBearerResource implements QuarkusTestResourceLifecycleManager {

    public static final String ISSUER = "identity-it";

    private static KeyPair keyPair;

    @Override
    public Map<String, String> start() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            keyPair = generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        String publicKey = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
        return Map.of(
                "quarkus.oidc.public-key", publicKey,
                "quarkus.oidc.application-type", "service",
                "mp.jwt.verify.publickey", publicKey,
                "mp.jwt.verify.issuer", ISSUER);
    }

    @Override
    public void stop() {
        keyPair = null;
    }

    public static String token(String user) {
        return Jwt.upn(user)
                .issuer(ISSUER)
                .expiresIn(Duration.ofMinutes(5))
                .sign(keyPair.getPrivate());
    }

}
