package com.fleetflow.riders;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.redis.DataRedisTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

// Use an empty disposable Redis instance only.
@DataRedisTest(properties = "spring.data.redis.host=127.0.0.1")
@Import(RiderLocationService.class)
class NearbyRidersIT {
    @Autowired RiderLocationService locations;
    @Autowired StringRedisTemplate redis;

    @Test
    void returnsOnlyFreshNearbyIdsInDistanceOrder() {
        assertEquals(List.of(), locations.nearbyActive(17.44, 78.50, 1));
        long first = locations.update(12, 17.4399, 78.4983);
        redis.opsForZSet().add("fleetflow:riders:last-seen", "12", first - 60_000L);
        redis.opsForGeo().add("fleetflow:riders:geo", new Point(78.50, 17.44), "15");
        locations.update(14, 17.4450, 78.5050);
        locations.update(13, 17.4420, 78.5010);
        locations.update(16, 17.4600, 78.5200);

        assertEquals(List.of(13L, 14L), locations.nearbyActive(17.44, 78.50, 1));
        locations.update(12, 17.4399, 78.4983);
        assertEquals(List.of(12L, 13L, 14L), locations.nearbyActive(17.44, 78.50, 1));
        assertThrows(IllegalArgumentException.class, () -> locations.nearbyActive(17.44, 78.50, 0));
    }
}
