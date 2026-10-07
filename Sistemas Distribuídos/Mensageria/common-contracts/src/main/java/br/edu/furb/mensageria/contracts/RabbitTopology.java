package br.edu.furb.mensageria.contracts;

public final class RabbitTopology {
    public static final String EVENTS_EXCHANGE = "events.exchange";
    public static final String DEAD_LETTER_EXCHANGE = "events.dlx";

    public static final String PAYMENT_QUEUE = "payment.queue";
    public static final String INVENTORY_QUEUE = "inventory.queue";
    public static final String NOTIFICATION_QUEUE = "notification.queue";

    public static final String PAYMENT_DLQ = "payment.dlq";
    public static final String INVENTORY_DLQ = "inventory.dlq";
    public static final String NOTIFICATION_DLQ = "notification.dlq";

    public static final String ORDER_CREATED = "order.created";
    public static final String PAYMENT_COMPLETED = "payment.completed";
    public static final String PAYMENT_FAILED = "payment.failed";
    public static final String INVENTORY_RESERVED = "inventory.reserved";
    public static final String INVENTORY_REJECTED = "inventory.rejected";

    public static final String PAYMENT_DEAD_LETTER = "dead-letter.payment";
    public static final String INVENTORY_DEAD_LETTER = "dead-letter.inventory";
    public static final String NOTIFICATION_DEAD_LETTER = "dead-letter.notification";

    private RabbitTopology() {
    }
}
