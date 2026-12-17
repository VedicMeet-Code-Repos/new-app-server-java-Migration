package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Strip only our private opening anchor at public boundaries, without mutating persisted data. */
public final class CallOpeningPublicProjection {
    private CallOpeningPublicProjection() {}
    public static Object clean(Object value) {
        if(value instanceof Map<?,?> input) {
            Map<Object,Object> copy=new LinkedHashMap<>();
            input.forEach((key,item)->copy.put(key,clean(item)));
            if("java".equals(copy.get("callOwner"))&&copy.get("callAttemptId") instanceof String&&copy.get("joinDispatchRevision") instanceof Number)
                copy.remove("joinDispatchRevision");
            // Also cover endpoints that return session_info itself rather than the whole row.
            if(copy.get("opening") instanceof Map<?,?> anchor
                    && CallOpeningPreparationStore.POLICY.equals(anchor.get("policy"))
                    && anchor.get("id") instanceof String id && id.startsWith(CallOpeningPreparationStore.TYPE+":")) {
                copy.remove("opening");
            }
            if(value instanceof Document) {
                Document doc=new Document();copy.forEach((key,item)->doc.put(String.valueOf(key),item));return doc;
            }
            return copy;
        }
        if(value instanceof Iterable<?> list) {
            ArrayList<Object> copy=new ArrayList<>();for(Object item:list)copy.add(clean(item));return copy;
        }
        return value; // ObjectIds/dates/nulls keep their existing serializers and values
    }
}
