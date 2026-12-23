package com.fleetflow.payments;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
public class PaymentProcessor {

    private final JdbcTemplate db;

    public PaymentProcessor(JdbcTemplate db) {
        this.db = db;
    }

    private record Order(
            long total,
            boolean paid,
            String status
    ) {}

    @Transactional
    public void apply(PaymentService.Payment payment) {

        var order = db.query(
                        "SELECT total, paid, status " +
                                "FROM orders WHERE id = ? FOR UPDATE",

                        (rs, i) -> new Order(
                                rs.getLong("total"),
                                rs.getBoolean("paid"),
                                rs.getString("status")
                        ),

                        payment.orderId()

                ).stream()
                .findFirst()
                .orElseThrow(
                        () -> new ResponseStatusException(
                                NOT_FOUND,
                                "Order missing"
                        )
                );

        if (order.paid() ||
                !"PLACED".equals(order.status()))

            throw new ResponseStatusException(
                    CONFLICT,
                    "Order cannot be paid"
            );

        if (order.total() != payment.amount())

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Payment amount mismatch"
            );

        try {

            db.update(
                    "INSERT INTO payment_events" +
                            "(event_id, order_id, amount) VALUES (?, ?, ?)",

                    payment.eventId(),
                    payment.orderId(),
                    payment.amount()
            );

        } catch (DuplicateKeyException e) {

            throw new ResponseStatusException(
                    CONFLICT,
                    "Duplicate payment",
                    e
            );
        }

        int changed = db.update(
                "UPDATE orders SET paid = TRUE " +
                        "WHERE id = ? AND paid = FALSE " +
                        "AND status = 'PLACED'",

                payment.orderId()
        );

        if (changed != 1)

            throw new ResponseStatusException(
                    CONFLICT,
                    "Order was not updated"
            );
    }
}