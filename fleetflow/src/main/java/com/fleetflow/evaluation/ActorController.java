package com.fleetflow.evaluation;

import com.fleetflow.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.PreparedStatement;
import com.fleetflow.security.Tokens;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name="fleetflow.eval", havingValue="true")
public class ActorController {
    public record Near(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                       @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {}
    public record Seed(@NotNull @Min(0) @Max(1000) Integer riders,
                       @NotNull @Min(0) @Max(1000) Integer restaurants,
                       @NotNull @Min(0) @Max(1000) Integer customers,
                       @Valid @NotNull Near near, @Positive int rider_capacity) {}
    public record Actors(List<Map<String,Object>> riders, List<Map<String,Object>> restaurants,
                         List<Map<String,Object>> customers) {}

    private final JdbcTemplate db;
    private final Tokens tokens;

    public ActorController(JdbcTemplate db, Tokens tokens) {
        this.db = db;
        this.tokens = tokens;
    }

    @PostMapping("/api/eval/actors")
    @Transactional
    public Actors create(@Valid @RequestBody Seed seed) {
        return new Actors(createGroup(Role.RIDER, seed.riders(), seed.near(), seed.rider_capacity()),
            createGroup(Role.RESTAURANT, seed.restaurants(), seed.near(), 0),
            createGroup(Role.CUSTOMER, seed.customers(), seed.near(), 0));
    }

    private List<Map<String,Object>> createGroup(Role role, int count, Near near, int capacity) {
        List<Map<String,Object>> group = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            var key = new GeneratedKeyHolder();
            db.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO actors(actor_role,lat,lng,capacity) VALUES (?,?,?,?)", new String[]{"id"});
                ps.setString(1, role.name());
                ps.setDouble(2, near.lat());
                ps.setDouble(3, near.lng());
                ps.setInt(4, capacity);
                return ps;
            }, key);
            long id = Objects.requireNonNull(key.getKey()).longValue();
            String token = tokens.issue(id,role);
            group.add(role == Role.RIDER ? Map.of("id",id,"token",token,"capacity",capacity)
                : Map.of("id",id,"token",token));
        }
        return group;
    }
}
