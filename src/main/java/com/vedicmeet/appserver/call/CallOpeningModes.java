package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.util.Objects;
import static com.vedicmeet.appserver.call.CallOpeningEvidence.*;

/** Source initiation mode, stored media mode and provider courier are distinct authorities. */
final class CallOpeningModes {
    private CallOpeningModes() {}

    static void require(CallOpeningPreparationStore.Request request, Document row) {
        Document info=doc(row.get("session_info"));
        Object stored=info.get("mode"), courier=info.get("callModeCourier");
        boolean compatible;
        if ("session".equals(request.mode())) {
            compatible="session".equals(row.get("used_for")) && "chat".equals(stored)
                    && "app".equals(request.courier()) && !"exotel".equals(courier);
        } else if ("exotel".equals(request.courier())) {
            // Current booking stores chat; historical audio rows may lack the courier field.
            compatible="audio".equals(request.mode()) && ("chat".equals(stored) && "exotel".equals(courier)
                    || "audio".equals(stored) && (courier==null || "exotel".equals(courier)));
        } else {
            compatible=request.mode().equals(stored) && !"exotel".equals(courier);
        }
        if (!compatible) throw review("CALL_OPEN_MODE_CHANGED");
    }

    static Document snapshot(Document row) {
        Document info=doc(row.get("session_info"));
        return new Document("storedMode",info.get("mode")).append("requestedMode",info.get("requestedMode"))
                .append("callModeCourier",info.get("callModeCourier"));
    }

    static void requireUnchanged(Document row, Document parentSnapshot) {
        for (var field:snapshot(row).entrySet()) {
            if (!parentSnapshot.containsKey(field.getKey()) || !Objects.equals(field.getValue(),parentSnapshot.get(field.getKey())))
                throw review("CALL_OPEN_MODE_BINDING_CHANGED");
        }
    }

    /** Called in the same transaction as the read, not a read-only authorize-then-write seam. */
    static Document fence(Document filter, Document row) {
        Document info=doc(row.get("session_info"));
        return filter.append("used_for",row.get("used_for")).append("session_info.mode",info.get("mode"))
                .append("session_info.requestedMode",info.get("requestedMode"))
                .append("session_info.callModeCourier",info.get("callModeCourier"));
    }
}
