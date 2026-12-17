package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Locale;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;

/**
 * Default-OFF / MONEY. Source pending-meta-purchase-worker.js at cached 735a12d3: polls INITIATED
 * PhonePe/Paytm transactions, checks the gateway, and on success confirms the payment (idempotently via
 * {@link PaymentConfirmService}) then atomically claims the Meta purchase event before sending.
 * This source claim-before-send prevents repeat attempts, NOT lost/unknown external delivery.
 *
 * <p>The status-parsing ({@link #parsePaytmStatus}, {@link #mapPhonePeStatus}) and the per-transaction
 * source decisions ({@link #processOne}) are fixture-tested with explicit financial candidate fences.
 * The gateway status calls, the
 * Meta event, and the wallet-crediting confirm are behind {@link ReconciliationStore} so nothing fires in
 * a shadow launch; the scheduler that drives it is gated OFF by default (see CronScheduler).</p>
 */
@Service
public class PaymentReconciliationService {

    public enum ReconStatus { SUCCESS, FAILED, PENDING, ERROR }

    private final ReconciliationStore store;

    public PaymentReconciliationService(ReconciliationStore store) {
        this.store = store;
    }

    /** Source count is handled rows (including pending/stale), NOT number of wallet credits. */
    public int runReconciliation() {
        return runReconciliation(ReconciliationExecution.UNMANAGED);
    }
    public int runReconciliation(ReconciliationExecution execution) {
        execution.check();
        List<Document> pending = store.getPendingPayments();
        execution.check();
        int processed = 0;
        for (Document tx : pending) {
            execution.check();
            try {
                processOne(tx,execution);
                processed++;
            } catch (ReconciliationExecution.Stopped stop) {
                throw stop;
            } catch (RuntimeException e) {
                // Node logs and continues to the next tx.
            }
        }
        return processed;
    }

    /** processOne: retry++, gateway dispatch, then pending/failed/error/success handling + single Meta fire. */
    public void processOne(Document candidate) {
        processOne(candidate,ReconciliationExecution.UNMANAGED);
    }
    public void processOne(Document candidate,ReconciliationExecution execution) {
        execution.check();
        // Neither a provider seam nor the caller can mutate authority after the first poll begins.
        Document tx = Document.parse(candidate.toJson(JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).build()));
        Object txId = tx.get("_id");
        String orderId = str(tx.get("orderId"));
        String gateway = tx.get("paymentGateway") == null ? "" : str(tx.get("paymentGateway")).toLowerCase(Locale.ROOT);

        boolean claimed=store.claimPoll(tx);
        execution.check();
        if(!claimed)return;

        ReconStatus status;
        if ("phonepe".equals(gateway)) {
            status = store.phonePeStatus(orderId);
        } else if ("paytm".equals(gateway)) {
            status = store.paytmStatus(orderId);
        } else {
            status = store.phonePeStatus(orderId);
            execution.check();
            if (status == ReconStatus.PENDING || status == ReconStatus.ERROR) {
                status = store.paytmStatus(orderId);
                execution.check();
            }
            if (status == ReconStatus.PENDING || status == ReconStatus.ERROR) {
                return; // give up this run
            }
        }

        execution.check();

        if (status == ReconStatus.PENDING) {
            return; // retry next run
        }
        if (status == ReconStatus.FAILED) {
            store.markTransactionFailed(tx);
            return;
        }
        if (status == ReconStatus.ERROR) {
            return; // will retry
        }

        // status == SUCCESS
        try {
            store.confirmPayment(tx,execution);
        } catch (ReconciliationExecution.Stopped stop) {
            throw stop;
        } catch (RuntimeException e) {
            return;
        }

        execution.check();

        boolean alreadyFired=store.isMetaEventFired(txId);
        execution.check();
        if (alreadyFired) {
            return; // already fired — never a 2nd event
        }
        if (!store.isMetaPublisherReady()) {
            return; // do not burn the at-most-once claim while the external adapter is disabled
        }
        execution.check();
        if (!store.claimMetaEvent(tx)) {
            return; // another process claimed it
        }
        execution.check();
        store.fireMetaPurchaseEvent(tx);
        execution.check();
    }

    /** parsePaytmStatus: TXN_SUCCESS/01 → success, PENDING/402 → pending, else failed; non-success → error. */
    public ReconStatus parsePaytmStatus(Map<String, Object> verifyResult) {
        if (verifyResult == null || !Boolean.TRUE.equals(verifyResult.get("success"))) {
            return ReconStatus.ERROR;
        }
        Map<String, Object> data = asMap(verifyResult.get("data"));
        Map<String, Object> resultInfo = asMap(data.get("resultInfo"));
        String resultStatus = str(resultInfo.get("resultStatus"));
        resultStatus = resultStatus == null ? "" : resultStatus.toUpperCase();
        String resultCode = resultInfo.get("resultCode") == null ? "" : String.valueOf(resultInfo.get("resultCode"));

        if ("TXN_SUCCESS".equals(resultStatus) || "01".equals(resultCode)) return ReconStatus.SUCCESS;
        if ("PENDING".equals(resultStatus) || "402".equals(resultCode)) return ReconStatus.PENDING;
        return ReconStatus.FAILED;
    }

    /** mapPhonePeStatus: (success && state COMPLETED) || state paid → success; FAILED → failed; else pending. */
    public ReconStatus mapPhonePeStatus(Map<String, Object> result) {
        if (result == null) return ReconStatus.ERROR;
        Map<String, Object> data = asMap(result.get("data"));
        String state = str(data.get("state"));
        // Node precedence: (result.success && state==='COMPLETED') || state==='paid'
        if ((Boolean.TRUE.equals(result.get("success")) && "COMPLETED".equals(state)) || "paid".equals(state)) {
            return ReconStatus.SUCCESS;
        }
        if ("FAILED".equals(state)) return ReconStatus.FAILED;
        return ReconStatus.PENDING;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : Map.of();
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
