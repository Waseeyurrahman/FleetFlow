package com.fleetflow.orders;

import com.fleetflow.Role;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static com.fleetflow.orders.OrderController.*;
import static com.fleetflow.orders.OrderStatus.*;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class Orders {
    private final JdbcTemplate db;

    public Orders(JdbcTemplate db) {
        this.db = db;
    }

    private record Row(long id, long customer, long restaurant, Long rider,
                       long total, boolean paid, OrderStatus status) {
        boolean ownedBy(Actor actor) {
            return switch (actor.role()) {
                case CUSTOMER -> customer == actor.id();
                case RESTAURANT -> restaurant == actor.id();
                case RIDER -> Objects.equals(rider, actor.id());
                case ADMIN -> true;
            };
        }
    }

    @Transactional
    public View create(Actor actor, String key, Create request) {
        if (actor.role() != Role.CUSTOMER)
            throw new ResponseStatusException(FORBIDDEN, "Customer required");

        // Lock an existing row even when the idempotency key has never been seen.
        var customer = db.queryForList(
            "SELECT id FROM actors WHERE id=? AND actor_role='CUSTOMER' FOR UPDATE",
            Long.class, actor.id());
        if (customer.isEmpty()) throw new ResponseStatusException(FORBIDDEN, "Unknown customer");

        var previous = db.query("""
            SELECT id,restaurant_id,total FROM orders WHERE customer_id=? AND request_key=?
            """, (rs, i) -> {
                if (rs.getLong("restaurant_id") != request.restaurant_id() ||
                    rs.getLong("total") != request.total())
                    throw new ResponseStatusException(CONFLICT, "Key already used for a different order");
                // Replay the original response even when the live order has advanced.
                return new View(rs.getLong("id"), PLACED, rs.getLong("total"));
            }, actor.id(), key);
        if (!previous.isEmpty()) return previous.getFirst();

        if (db.queryForList("SELECT id FROM actors WHERE id=? AND actor_role='RESTAURANT'",
                Long.class, request.restaurant_id()).isEmpty())
            throw new ResponseStatusException(BAD_REQUEST, "Unknown restaurant");

        var generated = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement("""
                INSERT INTO orders(customer_id,restaurant_id,request_key,total,status)
                VALUES (?,?,?,?,'PLACED')
                """, new String[]{"id"});
            statement.setLong(1, actor.id());
            statement.setLong(2, request.restaurant_id());
            statement.setString(3, key);
            statement.setLong(4, request.total());
            return statement;
        }, generated);
        long id = Objects.requireNonNull(generated.getKey()).longValue();
        recordStatus(id, actor.id(), PLACED);
        return new View(id, PLACED, request.total());
    }

    private Row load(Actor actor, long id, boolean lock) {
        var row = db.query("""
            SELECT id,customer_id,restaurant_id,rider_id,total,paid,status FROM orders WHERE id=?
            """ + (lock ? " FOR UPDATE" : ""), (rs,i) -> new Row(
                rs.getLong("id"), rs.getLong("customer_id"), rs.getLong("restaurant_id"),
                rs.getObject("rider_id", Long.class), rs.getLong("total"),
                rs.getBoolean("paid"), OrderStatus.valueOf(rs.getString("status"))), id)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Order missing"));
        if (!row.ownedBy(actor)) throw new ResponseStatusException(FORBIDDEN,"Access denied");
        return row;
    }

    public View get(Actor actor, long id) {
        var row = load(actor, id, false);
        return new View(id, row.status(), row.total());
    }

    @Transactional
    public View change(Actor actor, long id, OrderStatus next) {
        var row = load(actor, id, true);
        boolean permitted = switch (actor.role()) {
            case CUSTOMER -> next == CANCELLED;
            case RESTAURANT -> next == ACCEPTED || next == READY || next == CANCELLED;
            case RIDER -> next == PICKED_UP || next == DELIVERED;
            case ADMIN -> next == CANCELLED;
        };
        if (!permitted) throw new ResponseStatusException(FORBIDDEN,"Action denied");
        if (!row.status().allows(next))
            throw new ResponseStatusException(CONFLICT,"Illegal status transition");
        if (next == ACCEPTED && !row.paid())
            throw new ResponseStatusException(CONFLICT,"Payment required");
        db.update("UPDATE orders SET status=? WHERE id=?", next.name(), id);
        recordStatus(id, actor.id(), next);
        return new View(id, next, row.total());
    }

    private void recordStatus(long id, long actor, OrderStatus status) {
        db.update("INSERT INTO order_history(order_id,actor_id,status) VALUES (?,?,?)",
            id, actor, status.name());
    }
}
