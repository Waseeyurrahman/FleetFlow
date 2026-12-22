package com.fleetflow.security;

import com.fleetflow.Role;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
public class Tokens {
    private final JwtEncoder encoder;

    public Tokens(JwtEncoder encoder) {
        this.encoder = encoder;
    }

    public String issue(long id, Role role) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("fleetflow").subject(Long.toString(id))
            .issuedAt(now).expiresAt(now.plusSeconds(86400)).claim("role",role.name()).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header,claims)).getTokenValue();
    }
}
