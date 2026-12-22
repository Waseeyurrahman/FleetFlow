package com.fleetflow.auth;

import com.fleetflow.Role;
import com.fleetflow.security.Tokens;
import java.sql.PreparedStatement;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Accounts {
    private final JdbcTemplate db;
    private final Tokens tokens;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final String dummyHash = passwords.encode(UUID.randomUUID().toString());

    public Accounts(JdbcTemplate db, Tokens tokens) {
        this.db = db;
        this.tokens = tokens;
    }

    public record Session(long id, Role role, String token) {}
    private record Account(long id, Role role, String hash) {}

    private Optional<Account> find(String email) {
        return db.query("""
            SELECT actor_id,actor_role,password_hash FROM credentials
            JOIN actors ON actors.id=credentials.actor_id WHERE email=?
            """, (rs,i) -> new Account(rs.getLong(1),Role.valueOf(rs.getString(2)),rs.getString(3)),
            email.toLowerCase(Locale.ROOT)).stream().findFirst();
    }

    @Transactional
    public Session register(String email,String password) {
        long id = insert(email,password,Role.CUSTOMER);
        return new Session(id,Role.CUSTOMER,tokens.issue(id,Role.CUSTOMER));
    }

    @Transactional
    public void provisionAdmin(String email,String password) {
        var existing = find(email);
        if (existing.isEmpty()) insert(email,password,Role.ADMIN);
        else if (existing.get().role()!=Role.ADMIN)
            throw new IllegalStateException("Admin email already belongs to another role");
    }

    private long insert(String email,String password,Role role) {
        String hash = passwords.encode(password);
        var key = new GeneratedKeyHolder();
        db.update(c -> {
            PreparedStatement ps = c.prepareStatement(
                "INSERT INTO actors(actor_role,lat,lng,capacity) VALUES (?,0,0,0)",new String[]{"id"});
            ps.setString(1,role.name());
            return ps;
        },key);
        long id = Objects.requireNonNull(key.getKey()).longValue();
        try {
            db.update("INSERT INTO credentials(actor_id,email,password_hash) VALUES (?,?,?)",
                id,email.toLowerCase(Locale.ROOT),hash);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Email already registered");
        }
        return id;
    }

    public Session login(String email,String password) {
        var account = find(email);
        if (!passwords.matches(password,account.map(Account::hash).orElse(dummyHash)) || account.isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials");
        var actor = account.get();
        return new Session(actor.id(),actor.role(),tokens.issue(actor.id(),actor.role()));
    }
}
