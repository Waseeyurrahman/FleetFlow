package com.fleetflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:payments;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.password=test", "spring.rabbitmq.password=test",
        "fleetflow.eval=true", "fleetflow.jwt-secret=01234567890123456789012345678901",
        "fleetflow.webhook-secret=payments-test-only"
})
@AutoConfigureMockMvc
class PaymentsTest {
    private static final String PATH = "/api/payments/webhook";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    private String customer, restaurant;
    private long customerId, restaurantId, orderId;
    private String event;

    @BeforeEach
    void prepareOrder() throws Exception {
        var response = mvc.perform(post(ActorsTest.PATH).contentType("application/json")
                        .content(ActorsTest.SEED))
                .andExpect(status().isOk()).andReturn().getResponse();
        var actors = json.readTree(response.getContentAsByteArray());
        customerId = actors.at("/customers/0/id").asLong();
        restaurantId = actors.at("/restaurants/0/id").asLong();
        customer = "Bearer " + actors.at("/customers/0/token").asText();
        restaurant = "Bearer " + actors.at("/restaurants/0/token").asText();
        orderId = place("first");
        event = "evt_" + orderId;
    }

    private long place(String key) throws Exception {
        String body = """
            {"restaurant_id":%d,"total":850}
            """.formatted(restaurantId);
        var response = mvc.perform(post("/api/orders").header("Authorization", customer)
                        .header("Idempotency-Key", key).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).get("id").asLong();
    }

    private void change(String token, String next, int code) throws Exception {
        mvc.perform(post("/api/orders/{id}/status", orderId).header("Authorization", token)
                        .contentType("application/json").content("{\"status\":\"" + next + "\"}"))
                .andExpect(status().is(code));
    }

    private String body(long id, long amount) {
        return """
            {"id":"%s","type":"payment.succeeded","data":{"order_id":%d,"amount":%d}}
            """.formatted(event, id, amount);
    }

    // Simulate the gateway independently of FleetFlow's verification code.
    private String sign(String body, long timestamp) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("payments-test-only".getBytes(UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal((timestamp + "." + body).getBytes(UTF_8));
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(digest);
    }

    private int send(String body, String signature) throws Exception {
        var request = post(PATH).contentType("application/json").content(body.getBytes(UTF_8));
        if (signature != null) request.header("X-Signature", signature);
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private int pay(String body) throws Exception {
        return send(body, sign(body, Instant.now().getEpochSecond()));
    }

    private void state(long id, boolean paid, String status, int count) {
        assertEquals(paid, db.queryForObject("SELECT paid FROM orders WHERE id=?", Boolean.class, id));
        assertEquals(status, db.queryForObject("SELECT status FROM orders WHERE id=?", String.class, id));
        assertEquals(count, db.queryForObject(
                "SELECT COUNT(*) FROM payment_events WHERE order_id=?", Integer.class, id));
    }

    @Test
    void restaurantCanAcceptOnlyAfterPayment() throws Exception {
        change(restaurant, "ACCEPTED", 409);
        state(orderId, false, "PLACED", 0);
        assertEquals(200, pay(body(orderId, 850)));
        state(orderId, true, "PLACED", 1);
        assertEquals(850L, db.queryForObject(
                "SELECT amount FROM payment_events WHERE order_id=? AND event_id=?",
                Long.class, orderId, event));
        change(restaurant, "ACCEPTED", 200);
        state(orderId, true, "ACCEPTED", 1);
        assertEquals(List.of("PLACED:" + customerId, "ACCEPTED:" + restaurantId),
                db.query("SELECT status, actor_id FROM order_history WHERE order_id=? ORDER BY id",
                        (rs, i) -> rs.getString(1) + ":" + rs.getLong(2), orderId));
    }

    @Test
    void missingSignature() throws Exception {
        assertEquals(401, send(body(orderId, 850), null));
        state(orderId, false, "PLACED", 0);
    }

    @Test
    void changedBytesInvalidateSignature() throws Exception {
        String original = body(orderId, 850);
        String header = sign(original, Instant.now().getEpochSecond());
        assertEquals(401, send(original + " ", header));
        state(orderId, false, "PLACED", 0);
    }

    @Test
    void staleAndFutureSignatures() throws Exception {
        String body = body(orderId, 850);
        long now = Instant.now().getEpochSecond();
        assertEquals(401, send(body, sign(body, now - 600)));
        assertEquals(401, send(body, sign(body, now + 600)));
        state(orderId, false, "PLACED", 0);
    }

    @Test
    void incorrectAmount() throws Exception {
        assertEquals(400, pay(body(orderId, 849)));
        state(orderId, false, "PLACED", 0);
    }

    @Test
    void cancelledOrder() throws Exception {
        change(customer, "CANCELLED", 200);
        assertEquals(409, pay(body(orderId, 850)));
        state(orderId, false, "CANCELLED", 0);
    }

    @Test
    void unknownOrder() throws Exception {
        assertEquals(404, pay(body(Long.MAX_VALUE, 850)));
        assertEquals(0, db.queryForObject(
                "SELECT COUNT(*) FROM payment_events WHERE event_id=?", Integer.class, event));
    }

    @Test
    void duplicateDeliveryAndReusedEventId() throws Exception {
        String original = body(orderId, 850);
        assertEquals(200, pay(original));
        assertEquals(409, pay(original));
        long second = place("second");
        assertEquals(409, pay(body(second, 850)));
        state(orderId, true, "PLACED", 1);
        state(second, false, "PLACED", 0);
    }

    @Test
    void simultaneousDelivery() throws Exception {
        String body = body(orderId, 850);
        String header = sign(body, Instant.now().getEpochSecond());
        var start = new CyclicBarrier(2);
        Callable<Integer> delivery = () -> {
            start.await(5, TimeUnit.SECONDS);
            return send(body, header);
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(delivery);
            var b = pool.submit(delivery);
            var codes = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertEquals(List.of(200, 409), codes.stream().sorted().toList());
        }
        state(orderId, true, "PLACED", 1);
    }

    @Test
    void failedOrderUpdateRollsBackEventAndAllowsRetry() throws Exception {
        // A temporary constraint in this isolated H2 database fails only the second write.
        assertTrue(db.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>)
                c -> c.getMetaData().getURL().startsWith("jdbc:h2:mem:payments")));
        String body = body(orderId, 850);
        db.execute("ALTER TABLE orders ADD CONSTRAINT fail_payment_update CHECK (id <> "
                + orderId + " OR paid = FALSE)");
        try {
            var failure = assertThrows(ServletException.class, () -> pay(body));
            assertInstanceOf(DataIntegrityViolationException.class, failure.getCause());
            state(orderId, false, "PLACED", 0);
        } finally {
            db.execute("ALTER TABLE orders DROP CONSTRAINT fail_payment_update");
        }
        assertEquals(200, pay(body));
        state(orderId, true, "PLACED", 1);
    }
}