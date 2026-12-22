package com.fleetflow.orders;

public enum OrderStatus {
    PLACED, ACCEPTED, READY, PICKED_UP, DELIVERED, CANCELLED;

    public boolean allows(OrderStatus next) {
        return switch (this) {
            case PLACED -> next == ACCEPTED || next == CANCELLED;
            case ACCEPTED -> next == READY || next == CANCELLED;
            case READY -> next == PICKED_UP;
            case PICKED_UP -> next == DELIVERED;
            case DELIVERED, CANCELLED -> false;
        };
    }
}
