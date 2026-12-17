package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EcommerceShipmentPlanSafetyTest {
    final Date now=Date.from(Instant.parse("2026-11-16T08:00:00Z"));
    @Test void orderAndShipmentStatusDomainsAreNeverGuessedFromBareNumbers(){for(Object value:List.of(5,8,18,"5","8","18"))assertEquals("CONFIRMED",EcommerceShipmentPlan.status(value).get("orderStatus"));assertEquals("CANCELLED",EcommerceShipmentPlan.status("cancelled").get("orderStatus"));}
    @Test void sourceExtractionIsExplicitlyNotProviderIdentityOrFinancialProof(){var result=EcommerceShipmentPlan.extract(Map.of("tracking_data",Map.of("shipment_track",List.of(Map.of("awb_code","QA","current_status","DELIVERED")))));assertEquals("",result.get("awb"));assertEquals("",result.get("status"));}
    @Test void planDoesNotMutateOriginalOrderOrHistory(){Document original=new Document("orderStatus","CONFIRMED").append("statusHistory",List.of()).append("shippedAt",now);var changes=EcommerceShipmentPlan.changes(original,Map.of("status","SHIPPED"),null,now,new EcommerceOrderModels());assertEquals("CONFIRMED",original.get("orderStatus"));assertTrue(((List<?>)original.get("statusHistory")).isEmpty());assertFalse(changes.containsKey("shippedAt"));assertEquals("SHIPPED",changes.get("orderStatus"));}
    @Test void cancelledOrderNonCancellationCannotAppendHistoryOrResetState(){var changes=EcommerceShipmentPlan.changes(new Document("orderStatus","CANCELLED"),Map.of("status","DELIVERED"),Map.of(),now,new EcommerceOrderModels());assertTrue(changes.isEmpty());}
    @Test void nonFiniteStoredPricesAreRejectedRatherThanSentToProvider(){var cfg=new EcommerceShipmentPlan.Config("QA",null,"qa@example.invalid",1,1,1,0.1);assertThrows(EcommerceValues.Rejected.class,()->EcommerceShipmentPlan.payload(Map.of("total",Double.POSITIVE_INFINITY),cfg,now));assertThrows(EcommerceValues.Rejected.class,()->EcommerceShipmentPlan.payload(Map.of("items",List.of(Map.of("price","not-a-number"))),cfg,now));}
    @Test void sourceQuantityFormulaIsNotSilentlyCorrected(){var cfg=new EcommerceShipmentPlan.Config("QA",null,"qa@example.invalid",1,1,1,0.1);var payload=EcommerceShipmentPlan.payload(Map.of("items",List.of(Map.of("quantity",2,"linePayable",80))),cfg,now);var item=(Map<?,?>)((List<?>)payload.get("order_items")).get(0);assertEquals(80,item.get("selling_price"));assertEquals(2,item.get("units"));assertFalse(payload.containsKey("channel_id"));}
}
