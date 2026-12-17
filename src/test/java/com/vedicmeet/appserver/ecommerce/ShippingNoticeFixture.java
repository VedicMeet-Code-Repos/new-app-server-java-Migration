package com.vedicmeet.appserver.ecommerce;
import com.mongodb.*;
import org.bson.Document;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.ShipmentFixture.*;

/** Synthetic BSON seam only. Native rollback/concurrency remains a separate Docker gate. */
final class ShippingNoticeFixture {
    static final String TOKEN="synthetic-callback-token-not-a-real-secret-0123456789";
    static Map<String,List<String>> credentials(){return Map.of("x-api-key",List.of(TOKEN));}
    static Document body(){return new Document("awb","QA-AWB").append("order_id","QA-STORE").append("sr_order_id",1001).append("shipment_id",2001).append("channel_id",42).append("current_status","IN_TRANSIT").append("message","Synthetic status").append("date","2026-11-16 07:59:00");}
    static class Rig {
        final ShipmentFixture.Rig base=new ShipmentFixture.Rig();final EcommerceShippingNoticeStore store;
        final EcommerceShippingNoticeService service;
        Rig(){
            base.existingShipment();store=spy(new EcommerceShippingNoticeStore(base.core.mongo,base.models,base.finance,base.cancellation));doNothing().when(store).verify();
            var collection=base.core.collection(EcommerceShippingNoticePlan.COLLECTION);
            doAnswer(i->{Document receipt=i.getArgument(0);if(base.core.rows(EcommerceShippingNoticePlan.COLLECTION).stream().anyMatch(d->Objects.equals(d.get("_id"),receipt.get("_id"))))throw new MongoWriteException(new WriteError(11000,"synthetic duplicate receipt",new org.bson.BsonDocument()),new ServerAddress());base.core.rows(EcommerceShippingNoticePlan.COLLECTION).add(EcommerceOnlinePlan.copy(receipt));return null;}).when(collection).insertOne(any(Document.class));
            service=new EcommerceShippingNoticeService(store,base.gateway,base.owner,base.models,true,true,true,"java","java",TOKEN,"synthetic-key-1",CLOCK);
            doAnswer(i->proof("IN_TRANSIT")).when(base.gateway).inspect(any(),any());
        }
        Document order(){return base.order();}Document receipt(){return base.core.first(EcommerceShippingNoticePlan.COLLECTION);}
        EcommerceShipmentGateway.Proof proof(String status){Document t=new Document("status",status).append("shipmentId","2001").append("awb","QA-AWB").append("accountChannelId",42).append("courierCompanyId",9).append("parentCancellationConfirmed","CANCELLED".equals(status));return new EcommerceShipmentGateway.Proof("VERIFIED","1001","2001","QA-STORE","QA-AWB",t,new Document("synthetic",true),NOW);}
        Map<String,Object> receive(){return service.receive(body(),credentials());}
        void pendingCommand(EcommerceShipmentCommand.Operation op,String phase){if(op==EcommerceShipmentCommand.Operation.CREATE){order().remove("shiprocketOrderId");order().remove("shiprocketShipmentId");order().remove("awbCode");}base.store.prepare(ORDER,"SHIPMENT:unknown",EcommerceShipmentCommand.input(op,Map.of()),base.admin(),NOW);base.command().put("phase",phase);base.command().put("dispatchAt",new Date(NOW.getTime()-180000));base.command().put("ack",base.ack(op));}
    }
}
