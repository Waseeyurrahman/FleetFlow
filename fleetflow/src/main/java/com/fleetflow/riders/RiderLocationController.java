package com.fleetflow.riders;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/riders")
public class RiderLocationController {

    private final RiderLocationService locations;

    public RiderLocationController(
            RiderLocationService locations) {

        this.locations = locations;
    }

    public record LocationAck(long last_seen_ms) {}

    @PostMapping("/{id}/location")
    public LocationAck update(
            @PathVariable("id") long riderId,
            @Valid @RequestBody RiderLocationRequest request) {

        long lastSeen = locations.update(
                riderId,
                request.lat(),
                request.lng()
        );

        return new LocationAck(lastSeen);
    }
}