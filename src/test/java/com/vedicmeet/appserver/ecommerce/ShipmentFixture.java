package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;

/** Synthetic BSON interaction seam,NOT a Mongo transaction or rollback emulator. */
final class ShipmentFixture {
    static final Date NOW=Date.from(Instant.parse("2026-11-16T08:00:00Z"));static final Clock CLOCK=Clock.fixed(NOW.toInstant(),ZoneOffset.UTC);
    static final ObjectId ORDER=new ObjectId("00000000000000000000005a"),USER=new ObjectId("000000000000000000000003"),ADMIN=new ObjectId("000000000000000000000007");
    static class Rig {
        final OnlineFixture.Rig core=new OnlineFixture.Rig(OnlineFixture.cases("cases").filter(c->"init PHONEPE".equals(c.path("name").asText())).findFirst().orElseThrow());
        final EcommerceOrderModels models=new EcommerceOrderModels();final EcommerceOrderFinanceStore finance;
        final EcommerceCancelStore cancellation;final EcommerceShipmentStore store;final EcommerceShipmentGateway gateway=mock(EcommerceShipmentGateway.class);
        final EcommerceHistoryService owner=mock(EcommerceHistoryService.class);final EcommerceShipmentService service;
        Rig(){this("LEGACY_SYNC");}
        Rig(String mode){
            core.data.clear();core.rows("ecommerce_orders").add(models.document(new Document("_id",ORDER).append("userId",USER).append("orderNo","QA-STORE").append("orderStatus","CONFIRMED").append("shippingStatus","PENDING").append("paymentMethod","COD").append("paymentStatus","PENDING").append("total",100).append("createdAt",NOW).append("updatedAt",NOW).append("__v",0),NOW));
            core.rows("users").add(new Document("_id",USER).append("name","Synthetic User").append("details",new Document("email","qa@example.invalid")));
            core.rows("admins").add(new Document("_id",ADMIN).append("status",true).append("isDeleted",false));
            when(core.mongo.getCollectionNames()).thenReturn(Set.of(COLLECTION,"ecommerce_orders",EcommerceCancelPlan.COMMANDS,"admins","users","consultants","wallet_transactions","ecommerce_coupons",EcommerceWalletStore.NOTICES));
            when(core.collection("admins").findOneAndUpdate(any(Bson.class),any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0),u=i.getArgument(1);Document row=core.rows("admins").stream().filter(d->OnlineFixture.matches(d,q)).findFirst().orElse(null);if(row==null)return null;Document before=EcommerceOnlinePlan.copy(row);OnlineFixture.apply(row,u,false);return before;});
            finance=spy(new EcommerceOrderFinanceStore(core.mongo,core.carts,models));cancellation=spy(new EcommerceCancelStore(core.mongo,models,finance));store=spy(new EcommerceShipmentStore(core.mongo,models,finance,cancellation));
            service=new EcommerceShipmentService(store,gateway,models,owner,true,true,true,"java",mode,CLOCK);
            when(gateway.dispatch(any(),any(),any())).thenAnswer(i->ack(Operation.valueOf(((Document)i.getArgument(0)).getString("operation"))));
            when(gateway.inspect(any(),any())).thenAnswer(i->proof((Document)i.getArgument(0),(Document)i.getArgument(1),"VERIFIED"));
        }
        EcommerceCancelPlan.Admin admin(){return new EcommerceCancelPlan.Admin(ADMIN,"admin",null);}
        Document order(){return core.first("ecommerce_orders");}
        Document command(){return core.first(COLLECTION);}
        void existingShipment(){order().append("shiprocketOrderId","1001").append("shiprocketShipmentId","2001").append("awbCode","QA-AWB");}
        Document ack(Operation op){return switch(op){case CREATE->new Document("order_id",1001).append("shipment_id",2001).append("channel_order_id","QA-STORE");case AWB->new Document("response",new Document("data",new Document("awb_code","QA-AWB").append("courier_name","QA")));case PICKUP->new Document("pickup_status",1);case SYNC->new Document();};}
        EcommerceShipmentGateway.Proof proof(Document command,Document order,String proofState){
            Operation op=Operation.valueOf(command.getString("operation"));String status=op==Operation.PICKUP?"PICKUP_SCHEDULED":op==Operation.SYNC?"IN_TRANSIT":"AWB_ASSIGNED";
            Document tracking=new Document("status",status).append("shipmentId","2001").append("awb","QA-AWB").append("courierName","QA").append("courierCompanyId",9).append("pickupConfirmed",op==Operation.PICKUP);
            return new EcommerceShipmentGateway.Proof(proofState,"1001","2001","QA-STORE","QA-AWB",tracking,new Document("synthetic",true),NOW);
        }
    }
}
