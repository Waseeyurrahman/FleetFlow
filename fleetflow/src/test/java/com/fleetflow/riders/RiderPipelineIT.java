package com.fleetflow.riders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "FLEETFLOW_M3_IT", matches = "true")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://m3db:5432/fleetflow_it",
        "spring.datasource.username=fleetflow",
        "spring.datasource.password=isolated-test-only",
        "spring.data.redis.host=m3redis",
        "spring.rabbitmq.password=unused",
        "fleetflow.eval=true",
        "fleetflow.jwt-secret=integration-test-only-01234567890123456789"
})
@AutoConfigureMockMvc(printOnlyOnFailure = false, print = org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE)
class RiderPipelineIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired StringRedisTemplate redis;
    @Autowired RiderAvailabilityService availability;
    private JsonNode riders;
    private static final String HEARTBEATS = "fleetflow:riders:last-seen";
    private static final String PATH = "/api/riders/{id}/location";
    private static final String POSITION = "{\"lat\":17.44,\"lng\":78.50}";

    @BeforeEach
    void seed() throws Exception {
        String body = mvc.perform(post("/api/eval/actors").contentType("application/json").content("""
                {"riders":3,"restaurants":0,"customers":0,
                 "near":{"lat":17.44,"lng":78.50},"rider_capacity":2}
                """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        riders = json.readTree(body).get("riders");
        assertEquals(3, riders.size());
    }

    private long id(int i) { return riders.get(i).get("id").asLong(); }
    private String auth(int i) { return "Bearer " + riders.get(i).get("token").asText(); }

    private long ping(int i, double lat) throws Exception {
        String body = mvc.perform(post(PATH, id(i)).header("Authorization", auth(i))
                        .contentType("application/json").content("{\"lat\":" + lat + ",\"lng\":78.50}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long time = json.readTree(body).get("last_seen_ms").asLong();
        assertEquals(Double.valueOf(time), redis.opsForZSet().score(HEARTBEATS, Long.toString(id(i))));
        return time;
    }

    @Test
    void rejectsUnauthorizedAndInvalidUpdates() throws Exception {
        mvc.perform(post(PATH, id(0)).contentType("application/json").content(POSITION))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(PATH, id(0)).header("Authorization", auth(1))
                        .contentType("application/json").content(POSITION))
                .andExpect(status().isForbidden());
        for (String body : List.of("{}", "{\"lat\":89,\"lng\":78}", "{\"lat\":17,\"lng\":181}")) {
            mvc.perform(post(PATH, id(0)).header("Authorization", auth(0))
                    .contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        String member = Long.toString(id(0));
        assertNull(redis.opsForZSet().score(HEARTBEATS, member));
        assertNull(redis.opsForZSet().score("fleetflow:riders:geo", member));
    }

    @Test
    void returnsFreshRidersWithCapacityInDistanceOrder() throws Exception {
        long first = ping(0, 17.4401);
        ping(1, 17.4450);
        ping(2, 17.4420);
        assertEquals(List.of(id(0), id(2), id(1)), availability.nearbyAvailable(17.44, 78.50, 1));
        redis.opsForZSet().add(HEARTBEATS, Long.toString(id(0)), first - 60_000L);
        assertEquals(List.of(id(2), id(1)), availability.nearbyAvailable(17.44, 78.50, 1));
        assertEquals(1, db.update("UPDATE actors SET active_orders=capacity WHERE id=?", id(2)));
        assertEquals(List.of(id(1)), availability.nearbyAvailable(17.44, 78.50, 1));
        ping(0, 17.4402);
        assertEquals(List.of(id(0), id(1)), availability.nearbyAvailable(17.44, 78.50, 1));
    }
}
