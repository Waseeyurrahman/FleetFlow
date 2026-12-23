package com.fleetflow.payments;

import org.springframework.web.bind.annotation.*;

@RestController
public class PaymentController {

    private final PaymentService payments;
    private final PaymentProcessor processor;

    public PaymentController(
            PaymentService payments,
            PaymentProcessor processor) {

        this.payments = payments;
        this.processor = processor;
    }

    @PostMapping(
            path = "/api/payments/webhook",
            consumes = "application/json"
    )
    public void webhook(

            @RequestHeader(
                    value = "X-Signature",
                    required = false
            ) String signature,

            @RequestBody byte[] rawBody) {

        var payment = payments.validate(
                signature,
                rawBody
        );

        processor.apply(payment);
    }
}