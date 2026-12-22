package com.fleetflow;

import com.fasterxml.jackson.databind.ObjectMapper;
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
class ActorsTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    static final String PATH="/api/eval/actors";
    static final String SEED="""
        {"riders":2,"customers":1,"restaurants":1,"near":{"lat":17.4,"lng":78.5},"rider_capacity":2}
        """;

    @Test void seedAndAuthorize() throws Exception {
        var result = mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(SEED))
            .andExpect(status().isOk()).andExpect(jsonPath("$.riders.length()").value(2))
            .andExpect(jsonPath("$.riders[0].capacity").value(2))
            .andExpect(jsonPath("$.riders[0].id").isNumber())
            .andExpect(jsonPath("$.restaurants[0].token").isString())
            .andExpect(jsonPath("$.customers[0].capacity").doesNotExist())
            .andReturn();
        var actors = mapper.readTree(result.getResponse().getContentAsString());
        String customer = actors.at("/customers/0/token").asText();
        mvc.perform(get("/api/riders/1/offers").header("Authorization","Bearer "+customer))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mvc.perform(get("/api/admin/check").header("Authorization","Bearer "+customer))
            .andExpect(status().isForbidden());
    }

    @Test void rejectsBadInputs() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(SEED.replace("17.4","91")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        mvc.perform(get("/api/orders/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders/1").header("Authorization","Bearer invalid"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
    }

    @Test void docs() throws Exception {
        mvc.perform(get("/docs")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/eval/actors'].post").exists());
    }

    @Test void signupLoginAndIdentity() throws Exception {
        String request = """
            {"email":"%s@example.test","password":"a-local-password","role":"ADMIN"}
            """.formatted(java.util.UUID.randomUUID());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(request))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("CUSTOMER"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(request))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(request.replace("a-local-password","wrong-password")))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(request))
            .andExpect(status().isOk()).andReturn();
        var session = mapper.readTree(result.getResponse().getContentAsString());
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+session.get("token").asText()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("CUSTOMER"))
            .andExpect(jsonPath("$.id").value(session.get("id").asInt()));
    }

    @Test void configuredAdminCanLogin() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
            {"email":"admin@example.test","password":"admin-example-123"}
            """)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test void riderCannotReadAnotherRidersOffers() throws Exception {
        var result = mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(SEED))
            .andExpect(status().isOk()).andReturn();
        var actors = mapper.readTree(result.getResponse().getContentAsString());
        mvc.perform(get("/api/riders/"+actors.at("/riders/1/id").asText()+"/offers")
            .header("Authorization","Bearer "+actors.at("/riders/0/token").asText()))
            .andExpect(status().isForbidden());
    }
}
