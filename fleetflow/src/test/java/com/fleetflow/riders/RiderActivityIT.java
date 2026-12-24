package com.fleetflow.riders;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.redis.DataRedisTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.*;

@DataRedisTest(properties = "spring.data.redis.host=127.0.0.1")
@Import(RiderLocationService.class)
class RiderActivityIT {

    @Autowired
    RiderLocationService locations;

    @Autowired
    StringRedisTemplate redis;

    @Test
    void riderBecomesInactiveAndReactivates() {

        long id = 901L;

        String key = "fleetflow:riders:last-seen";

        String member = Long.toString(id);

        assertFalse(
                locations.isActive(id),
                "Missing heartbeat"
        );

        long first = locations.update(
                id, 17.4399, 78.4983
        );

        assertTrue(
                locations.isActive(id),
                "Fresh heartbeat"
        );

        redis.opsForZSet().add(
                key,
                member,
                first - 60_000L
        );

        assertFalse(
                locations.isActive(id),
                "At least 60 seconds silent"
        );

        long refreshed = locations.update(
                id, 17.4400, 78.4985
        );

        assertTrue(
                locations.isActive(id),
                "Fresh ping after inactivity"
        );

        assertEquals(
                Double.valueOf(refreshed),
                redis.opsForZSet().score(key, member)
        );
    }
}