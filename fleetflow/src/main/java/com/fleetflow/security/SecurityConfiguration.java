package com.fleetflow.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.*;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {
    @Bean
    SecretKey key(@Value("${fleetflow.jwt-secret}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) throw new IllegalArgumentException("JWT_SECRET needs at least 32 bytes");
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder encoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder decoder(SecretKey key) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer("fleetflow"));
        return decoder;
    }

    @Bean
    SecurityFilterChain filter(HttpSecurity http, ObjectMapper json) throws Exception {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("role");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/docs", "/swagger-ui/**", "/v3/api-docs/**", "/actuator/health",
                    "/api/eval/actors", "/api/auth/register", "/api/auth/login", "/error").permitAll()
                    .requestMatchers(
                            org.springframework.http.HttpMethod.POST,
                            "/api/payments/webhook"
                    ).permitAll()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/riders/{id}/**").access((auth,ctx) ->
                    new org.springframework.security.authorization.AuthorizationDecision(
                        auth.get().getName().equals(ctx.getVariables().get("id")) &&
                        auth.get().getAuthorities().stream().anyMatch(role -> "ROLE_RIDER".equals(role.getAuthority()))))
                .anyRequest().authenticated())
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req,res,err) -> problem(res,json,401,"Unauthorized"))
                .accessDeniedHandler((req,res,err) -> problem(res,json,403,"Forbidden")))
            .oauth2ResourceServer(o -> o
                .authenticationEntryPoint((req,res,err) -> problem(res,json,401,"Unauthorized"))
                .jwt(j -> j.jwtAuthenticationConverter(converter)))
            .build();
    }

    private static void problem(HttpServletResponse res, ObjectMapper json, int code, String title)
            throws IOException {
        res.setStatus(code);
        res.setContentType("application/problem+json");
        json.writeValue(res.getOutputStream(), Map.of("type","about:blank","status",code,
            "title",title,"detail",title));
    }
}
