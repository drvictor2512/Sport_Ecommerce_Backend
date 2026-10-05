package backend.model;

import java.time.Instant;

public record OrderStatusEvent(OrderStatus status, String actorId, Instant at) {}
