package com.fleetflow.auth;

import jakarta.validation.*;
import jakarta.validation.constraints.*;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final Accounts accounts;

    public AuthController(Accounts accounts) {
        this.accounts = accounts;
    }

    public record Credentials(@NotBlank @Email @Size(max=254) String email,
                              @NotBlank @Size(min=12,max=72) String password) {
        @AssertTrue
        public boolean isWithinByteLimit() {
            return password == null || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72;
        }
    }

    @Bean
    ApplicationRunner adminSetup(@Value("${ADMIN_EMAIL:}") String email,
                                 @Value("${ADMIN_PASSWORD:}") String password, Validator validator) {
        return args -> {
            if (email.isBlank() && password.isBlank()) return;
            if (!validator.validate(new Credentials(email,password)).isEmpty())
                throw new IllegalArgumentException("Invalid admin email or password configuration");
            accounts.provisionAdmin(email,password);
        };
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Accounts.Session register(@Valid @RequestBody Credentials request) {
        return accounts.register(request.email(),request.password());
    }

    @PostMapping("/login")
    public Accounts.Session login(@Valid @RequestBody Credentials request) {
        return accounts.login(request.email(),request.password());
    }

    @GetMapping("/me")
    public Map<String,Object> me(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("id",Long.valueOf(jwt.getSubject()),"role",jwt.getClaimAsString("role"));
    }
}
