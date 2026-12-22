package com.fleetflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:fleet;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE}",
    "ADMIN_EMAIL=admin@example.test","ADMIN_PASSWORD=admin-example-123", "spring.datasource.password=${TEST_DB_PASSWORD:test}","spring.rabbitmq.password=test",
    "fleetflow.eval=true","fleetflow.jwt-secret=01234567890123456789012345678901"})
@AutoConfigureMockMvc
class OrdersTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate db;
    JsonNode actors;
    String customer, restaurant, rider, body;

    @BeforeEach void seed() throws Exception {
        var response = mvc.perform(post(ActorsTest.PATH).contentType(MediaType.APPLICATION_JSON)
            .content(ActorsTest.SEED.replace("customers\":1","customers\":2").replace("restaurants\":1","restaurants\":2")))
            .andExpect(status().isOk()).andReturn().getResponse();
        actors = mapper.readTree(response.getContentAsString());
        customer = token("customers",0);
        restaurant = token("restaurants",0);
        rider = token("riders",0);
        body = """
            {"restaurant_id":%d,"total":350}
            """.formatted(actors.at("/restaurants/0/id").asLong());
    }

    String token(String group, int n) {
        return "Bearer " + actors.at("/"+group+"/"+n+"/token").asText();
    }

    JsonNode create(String who, String key, String json, int code) throws Exception {
        var req = post("/api/orders").header("Authorization",who)
            .contentType(MediaType.APPLICATION_JSON).content(json);
        if (key != null) req.header("Idempotency-Key",key);
        return mapper.readTree(mvc.perform(req).andExpect(status().is(code))
            .andReturn().getResponse().getContentAsString());
    }

    long place() throws Exception {
        var result = create(customer,"first",body,201);
        assertEquals("PLACED",result.get("status").asText());
        assertEquals(350,result.get("total").asLong());
        return result.get("id").asLong();
    }

    void change(long id, String who, String next, int code) throws Exception {
        var call = mvc.perform(post("/api/orders/"+id+"/status").header("Authorization",who)
            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\""+next+"\"}"))
            .andExpect(status().is(code));
        if (code==200) call.andExpect(jsonPath("$.status").value(next));
        else call.andExpect(jsonPath("$.status").value(code));
    }

    @Test void scopeAndValidation() throws Exception {
        create(customer,null,body,400);
        create(customer," ",body,400);
        create(customer,"first",body.replace("350","1.5"),400);
        create(customer,"first",body.replace("350","0"),400);
        create(customer,"first",body.replace("350","350,\"paid\":true"),400);
        create(restaurant,"first",body,403);
        long id = place();
        create(customer,"first",body.replace("350","351"),409);
        assertNotEquals(id,create(token("customers",1),"first",body,201).get("id").asLong());
        for (String stranger : new String[]{token("customers",1),token("restaurants",1),rider})
            mvc.perform(get("/api/orders/"+id).header("Authorization",stranger))
                .andExpect(status().isForbidden());
        change(id,token("customers",1),"CANCELLED",403);
        change(id,token("restaurants",1),"ACCEPTED",403);
        change(id,customer,"ACCEPTED",403);
        change(id,restaurant,"READY",409);
        change(id,restaurant,"ACCEPTED",409);
        change(id,customer,"CANCELLED",200);
        change(id,customer,"CANCELLED",409);
        assertEquals(id,place());
        mvc.perform(get("/api/orders/"+id).header("Authorization",customer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test void simultaneousCreates() throws Exception {
        var barrier = new CyclicBarrier(2);
        Callable<JsonNode> submit = () -> {
            barrier.await(10,TimeUnit.SECONDS);
            return create(customer,"race",body,201);
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            var result = first.get(30,TimeUnit.SECONDS);
            assertEquals(result,second.get(30,TimeUnit.SECONDS));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM order_history WHERE order_id=?",
                Integer.class,result.get("id").asLong()));
        }
    }

    @Test void simultaneousCancellation() throws Exception {
        long id = place();
        var barrier = new CyclicBarrier(2);
        Callable<Integer> cancel = () -> {
            barrier.await(10,TimeUnit.SECONDS);
            return mvc.perform(post("/api/orders/"+id+"/status").header("Authorization",customer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                .andReturn().getResponse().getStatus();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(cancel);
            var second = pool.submit(cancel);
            assertEquals(java.util.Set.of(200,409),java.util.Set.of(first.get(),second.get()));
        }
    }

    @Test void paidLifecycleWithTestFixtures() throws Exception {
        long id = place();
        // Fixtures stand in for future M6 payment and M4 assignment transactions.
        db.update("UPDATE orders SET paid=TRUE WHERE id=?",id);
        change(id,restaurant,"ACCEPTED",200);
        change(id,restaurant,"READY",200);
        change(id,customer,"CANCELLED",409);
        change(id,rider,"PICKED_UP",403);
        db.update("UPDATE orders SET rider_id=? WHERE id=?",actors.at("/riders/0/id").asLong(),id);
        change(id,token("riders",1),"PICKED_UP",403);
        change(id,rider,"DELIVERED",409);
        change(id,rider,"PICKED_UP",200);
        change(id,rider,"DELIVERED",200);
        change(id,rider,"DELIVERED",409);
        assertEquals(java.util.List.of("PLACED","ACCEPTED","READY","PICKED_UP","DELIVERED"),
            db.queryForList("SELECT status FROM order_history WHERE order_id=? ORDER BY id",String.class,id));
    }
}
