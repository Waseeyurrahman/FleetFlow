package com.fleetflow.riders;

import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RiderAvailabilityServiceTest {
    @Test
    void filtersByCapacityAndKeepsDistanceOrder() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:rider_availability;MODE=PostgreSQL");
        // Keep this isolated in-memory database alive only for this test.
        try (var connection = source.getConnection()) {
            new ResourceDatabasePopulator(new ClassPathResource(
                    "db/migration/V1__actors.sql")).execute(source);
            NamedParameterJdbcTemplate db = new NamedParameterJdbcTemplate(source);
            db.getJdbcTemplate().update("""
                    INSERT INTO actors(actor_role, lat, lng, capacity, active_orders)
                    VALUES ('RIDER', 17, 78, 2, 0),
                           ('RIDER', 17, 78, 2, 2),
                           ('RIDER', 17, 78, 2, 1),
                           ('CUSTOMER', 17, 78, 0, 0)
                    """);

            RiderLocationService locations = mock(RiderLocationService.class);
            when(locations.nearbyActive(17.44, 78.50, 1.0))
                    .thenReturn(List.of(2L, 3L, 1L, 4L, 999L));
            RiderAvailabilityService service = new RiderAvailabilityService(locations, db);
            assertEquals(List.of(3L, 1L), service.nearbyAvailable(17.44, 78.50, 1.0));

            db.getJdbcTemplate().update("UPDATE actors SET active_orders = capacity WHERE id = 3");
            assertEquals(List.of(1L), service.nearbyAvailable(17.44, 78.50, 1.0));
            db.getJdbcTemplate().update("UPDATE actors SET active_orders = capacity WHERE id = 1");
            assertEquals(List.of(), service.nearbyAvailable(17.44, 78.50, 1.0));
            when(locations.nearbyActive(17.44, 78.50, 1.0)).thenReturn(List.of());
            assertEquals(List.of(), service.nearbyAvailable(17.44, 78.50, 1.0));
        }
    }
}
