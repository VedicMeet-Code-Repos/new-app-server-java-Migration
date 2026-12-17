package com.vedicmeet.appserver.offer;

import org.bson.Document;
import java.time.ZoneId;
import java.util.*;

/** Exact read-only facet/result shape from cached735a12d user-segment.service.js. */
public final class OfferWaitlistStats {
    private static final long DAY=86400000L;
    private static final List<String> FIELDS=List.of("consultationCount","consultationCountByDevice","totalConsultations",
            "todayConsultations","last7dConsultations","last14dConsultations","last21dConsultations","last30dConsultations","failedIn24h");
    private OfferWaitlistStats(){}
    public static Document empty(){var out=new Document();FIELDS.forEach(name->out.put(name,0));return out;}
    public static List<Document> pipeline(Document user,Date now,ZoneId zone){
        Object phone=OfferSegmentPolicy.field(user.get("details"),"phone");
        Object id=user.get("_id");String userId=id==null?null:OfferSegmentPolicy.string(id);
        Object uuid=OfferSegmentPolicy.field(user.get("device"),"uuid");
        Object latest=uuid instanceof List<?> values&&!values.isEmpty()?values.get(values.size()-1):null;
        Date today=Date.from(now.toInstant().atZone(zone).toLocalDate().atStartOfDay(zone).toInstant());
        var completed=new Document("status","completed");var privateCalls=new Document("status","completed").append("used_for","private_call");
        // FAITHFUL(source-quirk): absent/falsy phone broadens these facets; do not silently add a predicate.
        if(OfferSegmentPolicy.truthy(phone)){completed.put("request_form.phoneNumber",phone);privateCalls.put("request_form.phoneNumber",phone);}
        var group=new Document("_id",null).append("totalConsultations",new Document("$sum",1))
                .append("todayConsultations",sumSince(today));
        for(int days:new int[]{7,14,21,30})group.put("last"+days+"dConsultations",sumSince(new Date(now.getTime()-days*DAY)));
        var facet=new Document("completedByPhone",List.of(new Document("$match",completed),new Document("$group",group)))
                .append("completedByPhonePrivateCall",List.of(new Document("$match",privateCalls),new Document("$count","count")));
        if(OfferSegmentPolicy.truthy(userId))facet.put("failedIn24h",List.of(new Document("$match",new Document("user_id",userId)
                        .append("status",new Document("$in",List.of("missed","cancelled","waiting")))
                        .append("createdAt",new Document("$gte",new Date(now.getTime()-DAY)))),new Document("$count","count")));
        if(OfferSegmentPolicy.truthy(latest))facet.put("completedByDevice",List.of(new Document("$match",new Document("deviceUsedToken",latest)
                .append("status","completed").append("used_for","private_call")),new Document("$count","count")));
        return List.of(new Document("$facet",facet));
    }
    private static Document sumSince(Date date){return new Document("$sum",new Document("$cond",List.of(new Document("$gte",List.of("$createdAt",date)),1,0)));}
    public static Document result(Document facet){
        var out=empty();Object completed=first(OfferSegmentPolicy.field(facet,"completedByPhone"));
        for(String name:List.of("totalConsultations","todayConsultations","last7dConsultations","last14dConsultations","last21dConsultations","last30dConsultations"))
            out.put(name,orZero(OfferSegmentPolicy.field(completed,name)));
        out.put("consultationCount",orZero(OfferSegmentPolicy.field(first(OfferSegmentPolicy.field(facet,"completedByPhonePrivateCall")),"count")));
        out.put("consultationCountByDevice",orZero(OfferSegmentPolicy.field(first(OfferSegmentPolicy.field(facet,"completedByDevice")),"count")));
        out.put("failedIn24h",orZero(OfferSegmentPolicy.field(first(OfferSegmentPolicy.field(facet,"failedIn24h")),"count")));
        return out;
    }
    private static Object orZero(Object value){return OfferSegmentPolicy.truthy(value)?value:0;}
    private static Object first(Object rows){return rows instanceof List<?> values&&!values.isEmpty()?values.get(0):null;}
}
