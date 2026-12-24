package com.fleetflow.riders;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class RiderAvailabilityService {

    private final RiderLocationService locations;

    private final NamedParameterJdbcTemplate db;

    public RiderAvailabilityService(
            RiderLocationService locations,
            NamedParameterJdbcTemplate db) {

        this.locations = locations;
        this.db = db;
    }

    public List<Long> nearbyAvailable(
            double lat,
            double lng,
            double radiusKm) {

        List<Long> candidates =
                locations.nearbyActive(lat, lng, radiusKm);

        if (candidates.isEmpty()) {
            return List.of();
        }

        Set<Long> available = new HashSet<>(
                db.queryForList("""
                    SELECT id FROM actors
                    WHERE id IN (:ids)
                      AND actor_role = 'RIDER'
                      AND active_orders < capacity
                    """,
                        Map.of("ids", candidates),
                        Long.class)
        );

        return candidates.stream()
                .filter(available::contains)
                .toList();
    }
}