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
    "spring.datasource.url=jdbc:h2:mem:disabled;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.password=test","spring.rabbitmq.password=test",
    "fleetflow.eval=false","ADMIN_EMAIL=","ADMIN_PASSWORD=","fleetflow.jwt-secret=01234567890123456789012345678901"})
@AutoConfigureMockMvc
class DisabledTest {
    @Autowired MockMvc mvc;

    @Test void noPublicSeedingByDefault() throws Exception {
        mvc.perform(post(ActorsTest.PATH).contentType(MediaType.APPLICATION_JSON).content(ActorsTest.SEED))
            .andExpect(status().isNotFound());
    }
}
