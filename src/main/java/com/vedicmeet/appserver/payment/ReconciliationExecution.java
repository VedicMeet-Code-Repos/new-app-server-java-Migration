package com.vedicmeet.appserver.payment;

/** Cooperative admission, not an atomic financial fence. Never persist/deserialize this authority. */
@FunctionalInterface
public interface ReconciliationExecution {
    void check();
    ReconciliationExecution UNMANAGED = () -> {};
    final class Stopped extends IllegalStateException {
        public Stopped(){super("PAYMENT_RECONCILIATION_ADMISSION_LOST");}
    }
}
