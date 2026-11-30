package com.dhanprahari.gateway;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * DEMO ONLY: issues signed JWTs so the dashboard can log in without an identity provider.
 * VIEWER is free; ANALYST requires the demo password (gateway.demo.analyst-password). In production this would
 * be an external IdP (Keycloak, Auth0...) and the gateway would only validate tokens.
 */
@RestController
public class DemoTokenController {

    private final JwtEncoder encoder;
    private final Duration ttl;
    private final String analystPassword;

    public DemoTokenController(SecretKey jwtKey, @Value("${gateway.jwt.ttl}") Duration ttl,
                               @Value("${gateway.demo.analyst-password}") String analystPassword) {
        this.encoder = NimbusJwtEncoder.withSecretKey(jwtKey).build();
        this.ttl = ttl;
        this.analystPassword = analystPassword;
    }

    @PostMapping("/auth/demo-token")
    public Map<String, Object> token(@RequestBody TokenRequest request) {
        String role = request.role() == null ? "VIEWER" : request.role();
        if (!role.equals("VIEWER") && !role.equals("ANALYST")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "role must be VIEWER or ANALYST");
        }
        if (role.equals("ANALYST") && !analystPassword.equals(request.password())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "wrong analyst password");
        }
        String name = request.name() == null || request.name().isBlank() ? role.toLowerCase() + "-demo"
                : request.name().replaceAll("[^A-Za-z0-9._-]", "").substring(0, Math.min(request.name().length(), 32));
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("dhanprahari-gateway").subject(name).issuedAt(now).expiresAt(now.plus(ttl))
                .claim("roles", List.of(role)).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return Map.of("token", token, "role", role, "subject", name, "expiresAt", now.plus(ttl).toString());
    }

    public record TokenRequest(String role, String password, String name) {
    }
}
