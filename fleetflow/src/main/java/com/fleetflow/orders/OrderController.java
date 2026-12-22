package com.fleetflow.orders;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fleetflow.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final Orders orders;

    public OrderController(Orders orders) {
        this.orders = orders;
    }

    public record Actor(long id, Role role) {
        static Actor from(Jwt jwt) {
            return new Actor(Long.parseLong(jwt.getSubject()), Role.valueOf(jwt.getClaimAsString("role")));
        }
    }

    public record Create(@Positive long restaurant_id, @Positive long total) {
        @JsonAnySetter
        public void rejectExtra(String key, Object value) {
            throw new IllegalArgumentException("Unknown order field");
        }
    }

    public record Change(@NotNull OrderStatus status) {}
    public record View(long id, OrderStatus status, long total) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public View create(@AuthenticationPrincipal Jwt jwt,
                       @RequestHeader("Idempotency-Key") String key,
                       @Valid @RequestBody Create request) {
        if (key.isBlank() || key.length() > 128)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Idempotency-Key");
        return orders.create(Actor.from(jwt), key, request);
    }

    @GetMapping("/{id}")
    public View get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return orders.get(Actor.from(jwt), id);
    }

    @PostMapping("/{id}/status")
    public View change(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                       @Valid @RequestBody Change request) {
        return orders.change(Actor.from(jwt), id, request.status());
    }
}
