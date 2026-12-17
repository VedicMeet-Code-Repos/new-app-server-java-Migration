package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.payment.PaymentHttpTransport;
import org.bson.Document;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Component;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;

/** No automatic mutation retries, credentials in persistence, or network inside a Mongo transaction. */
@Component
public class ShiprocketFulfillmentClient implements EcommerceShipmentGateway {
    private final PaymentHttpTransport http;private final ObjectMapper json;private final boolean enabled;
    private final String base,email,password;private final EcommerceShipmentPlan.Config config;private final Clock clock;
    private String token="";private long tokenUntil;
    @Autowired public ShiprocketFulfillmentClient(PaymentHttpTransport http,ObjectMapper json,
            @Value("${vedicmeet.ecommerce.shiprocket-enabled:false}")boolean enabled,
            @Value("${vedicmeet.ecommerce.shiprocket-base-url:}")String base,
            @Value("${vedicmeet.ecommerce.shiprocket-email:}")String email,
            @Value("${vedicmeet.ecommerce.shiprocket-password:}")String password,
            @Value("${vedicmeet.ecommerce.shiprocket-pickup-location:}")String pickup,
            @Value("${vedicmeet.ecommerce.shiprocket-channel-id:}")String channel,
            @Value("${vedicmeet.ecommerce.shiprocket-default-email:}")String defaultEmail,
            @Value("${vedicmeet.ecommerce.shiprocket-length:0}")double length,
            @Value("${vedicmeet.ecommerce.shiprocket-breadth:0}")double breadth,
            @Value("${vedicmeet.ecommerce.shiprocket-height:0}")double height,
            @Value("${vedicmeet.ecommerce.shiprocket-weight:0}")double weight){
        this(http,json,enabled,base,email,password,new EcommerceShipmentPlan.Config(pickup,channel,defaultEmail,length,breadth,height,weight),Clock.systemUTC());
    }
    ShiprocketFulfillmentClient(PaymentHttpTransport http,ObjectMapper json,boolean enabled,String base,String email,String password,EcommerceShipmentPlan.Config config,Clock clock){this.http=http;this.json=json;this.enabled=enabled;this.base=base;this.email=email;this.password=password;this.config=config;this.clock=clock;}
    public void requireReady(){if(!enabled||!EcommercePaymentServiceClient.safeUrl(base)||email==null||email.isBlank()||password==null||password.isBlank()||config.pickup()==null||config.pickup().isBlank())throw new Rejected("SHIPROCKET_CONFIG_REQUIRED");}
    private String url(String path){return base.replaceAll("/+$","")+path;}
    private String encode(String s){return URLEncoder.encode(s,StandardCharsets.UTF_8);}
    private Map<String,Object> parse(String text){try{if(text==null||text.getBytes(StandardCharsets.UTF_8).length>1_048_576)throw new IllegalArgumentException();Map<String,Object> out=json.readValue(text,new TypeReference<LinkedHashMap<String,Object>>(){});if(out==null)throw new IllegalArgumentException();return out;}catch(Exception invalid){throw new IllegalStateException("SHIPROCKET_RESPONSE_INVALID");}}
    private synchronized String auth(){requireReady();if(!token.isEmpty()&&clock.millis()<tokenUntil)return token;try{var r=http.exchange("POST",url("/auth/login"),Map.of(),"application/json",json.writeValueAsString(Map.of("email",email,"password",password)));if(!r.is2xx())throw new IllegalStateException();Object value=parse(r.body).get("token");if(!(value instanceof String s)||s.isBlank()||s.length()>16384)throw new IllegalStateException();token=s;tokenUntil=clock.millis()+82_800_000L;return token;}catch(Exception unavailable){throw new NotDispatched();}}
    private synchronized void clearToken(){token="";tokenUntil=0;}
    private Document request(String method,String path,Document body){
        String serialized;try{serialized=json.writeValueAsString(body);}catch(Exception invalid){throw new NotDispatched();}
        String bearer=auth();var result=http.exchange(method,url(path),Map.of("Authorization","Bearer "+bearer),"application/json",serialized);
        if(result.statusCode==401||result.statusCode==403){clearToken();throw new NotDispatched();}
        if(!result.is2xx())throw new IllegalStateException("SHIPROCKET_REQUEST_OUTCOME_UNCONFIRMED");
        return sanitized(parse(result.body));
    }
    @Override public Document dispatch(Document command,Document order,Document user){
        requireReady();Operation operation=Operation.valueOf(command.getString("operation"));
        if(operation==Operation.SYNC)return new Document();
        if(operation==Operation.CREATE){
            if(config.defaultEmail()==null||config.defaultEmail().isBlank()||!positive(config.length())||!positive(config.breadth())||!positive(config.height())||!positive(config.weight()))throw new NotDispatched();
            Document populated=EcommerceOnlinePlan.copy(order);populated.put("userId",user);
            Document payload=EcommerceShipmentPlan.payload(populated,config,new Date(clock.millis()));
            return request("POST","/orders/create/adhoc",payload);
        }
        String shipment=providerNumber(order.get("shiprocketShipmentId"));if(shipment.isEmpty())throw new NotDispatched();
        if(operation==Operation.PICKUP)return request("POST","/courier/generate/pickup",new Document("shipment_id",List.of(shipment)));
        Document payload=new Document("shipment_id",shipment);Object courier=command.get("courierId");if(truthy(courier))payload.put("courier_id",courier);
        return request("POST","/courier/assign/awb",payload);
    }
    private boolean positive(double value){return Double.isFinite(value)&&value>0;}
    @Override public Proof inspect(Document command,Document order){
        requireReady();try{return verified(command,order);}catch(Rejected mismatch){return observation("REVIEW",order,"","",new Document(),new Document());}catch(RuntimeException unavailable){return observation("UNAVAILABLE",order,"","",new Document(),new Document());}
    }
    private Proof verified(Document command,Document order){
        Operation operation=Operation.valueOf(command.getString("operation"));
        Map<String,Object> ack=EcommerceOrderModels.object(command.get("ack"));
        String provider=operation==Operation.CREATE?providerNumber(first(ack.get("order_id"),ack.get("orderId"))):EcommerceCancelPlan.providerId(order);
        if(provider.isEmpty())provider=discover(command,order);
        if(provider.isEmpty())return observation("PENDING",order,"","",new Document(),new Document());
        String date=order.get("createdAt") instanceof Date at?"?date="+at.toInstant().toString().substring(0,10):"";
        Document response=request("GET","/orders/show/"+provider+date,new Document());Map<String,Object> data=EcommerceOrderModels.object(response.get("data"));
        if(!provider.equals(providerNumber(data.get("id")))||!EcommerceCancelPlan.channel(order).equals(string(first(data.get("channel_order_id")))))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if(truthy(config.channel())&&!string(config.channel()).equals(string(first(data.get("channel_id")))))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if(operation==Operation.CREATE&&Boolean.TRUE.equals(command.get("force"))&&provider.equals(string(first(order.get("shiprocketOrderId")))))throw new Rejected("SHIPMENT_FORCE_REVIEW_REQUIRED");
        List<Map<String,Object>> shipments=new ArrayList<>();for(Object raw:list(data.get("shipments")))shipments.add(EcommerceOrderModels.object(raw));
        if(shipments.size()>1)throw new Rejected("SHIPMENT_MULTIPLE_CHILDREN_REVIEW_REQUIRED");
        String wanted=operation==Operation.CREATE?providerNumber(first(ack.get("shipment_id"),ack.get("shipmentId"))):providerNumber(order.get("shiprocketShipmentId"));
        if(!wanted.isEmpty())shipments.removeIf(s->!wanted.equals(providerNumber(first(s.get("id"),s.get("shipment_id")))));
        if(shipments.isEmpty())return observation("PENDING",order,provider,"",new Document(),response);
        if(shipments.size()!=1)throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        Map<String,Object> shipment=shipments.get(0);String shipmentId=providerNumber(first(shipment.get("id"),shipment.get("shipment_id")));
        if(shipmentId.isEmpty()||truthy(shipment.get("order_id"))&&!provider.equals(providerNumber(shipment.get("order_id"))))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        String awb=string(first(shipment.get("awb"),shipment.get("awb_code")));
        if(!awb.isEmpty()&&!awb.matches("[A-Za-z0-9_-]{1,128}"))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if(operation==Operation.SYNC&&(!Boolean.TRUE.equals(command.get("notice"))||truthy(order.get("awbCode")))&&!awb.equals(string(first(order.get("awbCode")))))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if(operation==Operation.CREATE&&Boolean.TRUE.equals(command.get("force"))&&shipmentId.equals(string(first(order.get("shiprocketShipmentId")))))throw new Rejected("SHIPMENT_FORCE_REVIEW_REQUIRED");
        String state=shipmentStatus(shipment,data);Document tracking=new Document("status",state).append("shipmentId",shipmentId).append("awb",awb)
                .append("courierName",first(shipment.get("courier"),shipment.get("courier_name")))
                .append("courierCompanyId",first(shipment.get("courier_id"),shipment.get("courier_company_id")))
                .append("message",state);
        if(operation==Operation.SYNC&&(!Boolean.TRUE.equals(command.get("notice"))||!awb.isEmpty())){
            Document rawTracking=request("GET","/courier/track/awb/"+encode(awb),new Document());tracking=tracking(rawTracking,provider,shipmentId,awb,tracking);response=rawTracking;
        }
        if(operation==Operation.AWB&&awb.isEmpty())return observation("PENDING",order,provider,shipmentId,tracking,response);
        if(operation==Operation.AWB&&truthy(command.get("courierId"))&&!string(command.get("courierId")).equals(string(first(tracking.get("courierCompanyId")))))throw new Rejected("SHIPMENT_COURIER_MISMATCH");
        String orderState=EcommerceShipmentPlan.status(tracking.get("status")).getString("orderStatus");
        boolean parentCancelled=parentCancelled(data);
        if(parentCancelled!="CANCELLED".equals(orderState))throw new Rejected("SHIPMENT_CANCELLATION_CONTRADICTION");
        tracking.put("parentCancellationConfirmed",parentCancelled);
        tracking.put("accountChannelId",first(data.get("channel_id")));
        if((operation==Operation.CREATE||operation==Operation.PICKUP)&&List.of("CANCELLED","SHIPPED","DELIVERED","OUT_FOR_DELIVERY","RTO","RETURNED").contains(orderState))throw new Rejected("SHIPMENT_STATE_ADVANCED");
        if(operation==Operation.AWB&&"CANCELLED".equals(orderState))throw new Rejected("SHIPMENT_STATE_ADVANCED");
        boolean pickupConfirmed="PACKED".equals(orderState)||validPickupDate(first(shipment.get("pickup_scheduled_date"),data.get("pickup_scheduled_date")));
        tracking.put("pickupConfirmed",pickupConfirmed);
        if(operation==Operation.PICKUP&&!pickupConfirmed)return observation("PENDING",order,provider,shipmentId,tracking,response);
        return new Proof("VERIFIED",provider,shipmentId,EcommerceCancelPlan.channel(order),awb,tracking,response,new Date(clock.millis()));
    }
    private String discover(Document command,Document order){
        if(!truthy(config.channel()))throw new Rejected("SHIPMENT_DISCOVERY_CHANNEL_REVIEW_REQUIRED");
        String reference=EcommerceCancelPlan.channel(order);String query="/orders?filter_by=channel_order_id&filter="+encode(reference)+"&per_page=11&page=1";
        if(truthy(config.channel()))query+="&channel_id="+encode(string(config.channel()));
        Document result=request("GET",query,new Document());List<?> rows=list(result.get("data"));if(rows.size()>10)throw new Rejected("SHIPMENT_DISCOVERY_AMBIGUOUS");
        List<String> matches=new ArrayList<>();for(Object row:rows){Map<String,Object> r=EcommerceOrderModels.object(row);if(!reference.equals(string(first(r.get("channel_order_id")))))continue;String candidate=providerNumber(r.get("id"));if(Boolean.TRUE.equals(command.get("force"))&&candidate.equals(string(first(order.get("shiprocketOrderId")))))continue;if(!candidate.isEmpty())matches.add(candidate);}
        Map<String,Object> pagination=EcommerceOrderModels.object(EcommerceOrderModels.object(result.get("meta")).get("pagination"));
        if(number(pagination.get("total_pages"))>1||matches.size()>1)throw new Rejected("SHIPMENT_DISCOVERY_AMBIGUOUS");
        return matches.isEmpty()?"":matches.get(0);
    }
    static String shipmentStatus(Map<String,Object> shipment,Map<String,Object> order){
        String raw=EcommerceShipmentPlan.normalized(first(shipment.get("status"),shipment.get("current_status")));
        Object code=first(shipment.get("status_id"),shipment.get("status_code"));String fromCode=switch((int)number(code)){case 1,2->"AWB_ASSIGNED";case 3->"PICKUP_SCHEDULED";case 6->"SHIPPED";case 7->"DELIVERED";case 8,45->"CANCELLED";case 9->"RTO_INITIATED";case 10->"RTO_DELIVERED";case 17->"OUT_FOR_DELIVERY";case 18->"IN_TRANSIT";case 42->"PICKED_UP";default->"";};
        if(raw.matches("[0-9]+")){code=raw;raw="";fromCode=switch(Integer.parseInt(string(code))){case 1,2->"AWB_ASSIGNED";case 3->"PICKUP_SCHEDULED";case 6->"SHIPPED";case 7->"DELIVERED";case 8,45->"CANCELLED";case 9->"RTO_INITIATED";case 10->"RTO_DELIVERED";case 17->"OUT_FOR_DELIVERY";case 18->"IN_TRANSIT";case 42->"PICKED_UP";default->"";};}
        if("CANCELED".equals(raw)||"CANCELLED_BEFORE_DISPATCHED".equals(raw))raw="CANCELLED";
        if("PICKUP_SCHEDULED/GENERATED".equals(raw))raw="PICKUP_SCHEDULED";
        if(!raw.isEmpty()&&!fromCode.isEmpty()&&!EcommerceShipmentPlan.status(raw).get("orderStatus").equals(EcommerceShipmentPlan.status(fromCode).get("orderStatus")))throw new Rejected("SHIPMENT_STATUS_CONTRADICTION");
        String state=raw.isEmpty()?fromCode:raw;
        if(state.isEmpty()){
            String orderText=EcommerceShipmentPlan.normalized(order.get("status"));int orderCode=(int)number(order.get("status_code"));
            if(orderCode==5||List.of("CANCELED","CANCELLED").contains(orderText))state="CANCELLED";
            else if(orderCode==4||"PICKUP_SCHEDULED".equals(orderText))state="PICKUP_SCHEDULED";
            else throw new Rejected("SHIPMENT_STATUS_UNVERIFIED");
        }
        if((int)number(order.get("status_code"))==5&&!"CANCELLED".equals(EcommerceShipmentPlan.status(state).get("orderStatus")))throw new Rejected("SHIPMENT_STATUS_CONTRADICTION");
        return verifiedStatus(state);
    }
    private Document tracking(Document response,String provider,String shipment,String awb,Document fallback){
        Map<String,Object> data=EcommerceOrderModels.object(response.get("tracking_data"));List<?> rows=list(data.get("shipment_track"));
        if(rows.isEmpty()){
            Document extracted=EcommerceShipmentPlan.extract(response);
            if(!awb.equals(string(first(extracted.get("awb"))))||!shipment.equals(string(first(extracted.get("shipmentId"))))||!provider.equals(string(first(extracted.get("orderId")))))throw new Rejected("SHIPMENT_TRACKING_UNBOUND");
            if(!truthy(extracted.get("status"))||string(extracted.get("status")).matches("[0-9]+"))throw new Rejected("SHIPMENT_STATUS_UNVERIFIED");return extracted;
        }
        if(rows.size()>20)throw new Rejected("SHIPMENT_TRACKING_AMBIGUOUS");List<Map<String,Object>> matches=new ArrayList<>();
        for(Object row:rows){Map<String,Object> r=EcommerceOrderModels.object(row);if(awb.equals(string(first(r.get("awb_code"),r.get("awb")))))matches.add(r);}
        if(matches.size()!=1)throw new Rejected("SHIPMENT_TRACKING_AMBIGUOUS");Map<String,Object> found=matches.get(0);
        if(!shipment.equals(providerNumber(found.get("shipment_id")))||!provider.equals(providerNumber(found.get("order_id"))))throw new Rejected("SHIPMENT_TRACKING_UNBOUND");
        Document current=new Document(fallback);current.putAll(EcommerceShipmentPlan.extract(found));current.put("status",shipmentStatus(new LinkedHashMap<>(found),Map.of()));
        current.put("shipmentId",shipment);current.put("awb",awb);current.put("trackingUrl",first(data.get("track_url"),current.get("trackingUrl")));
        Object edd=first(data.get("etd"),data.get("edd"));if(truthy(edd))try{current.put("estimatedDeliveryDate",EcommerceAdminModels.dateValue(edd));}catch(RuntimeException ignored){}
        return current;
    }
    private boolean parentCancelled(Map<String,Object> data){String text=EcommerceShipmentPlan.normalized(data.get("status"));Object code=data.get("status_code");if(text.matches("[0-9]+")){if(code!=null&&number(code)!=number(text))throw new Rejected("SHIPMENT_STATUS_CONTRADICTION");code=text;text="";}boolean cancelled=List.of("CANCELED","CANCELLED").contains(text);if(code!=null){double n=number(code);if(!Double.isFinite(n)||n!=Math.rint(n))throw new Rejected("SHIPMENT_STATUS_CONTRADICTION");if(n==5){if(!text.isEmpty()&&!cancelled)throw new Rejected("SHIPMENT_STATUS_CONTRADICTION");return true;}if(cancelled)throw new Rejected("SHIPMENT_STATUS_CONTRADICTION");return false;}return cancelled;}
    private boolean validPickupDate(Object value){if(!(value instanceof String s)||s.isBlank())return false;try{java.time.LocalDateTime.parse(s.replace(' ','T'));return true;}catch(RuntimeException invalid){try{java.time.Instant.parse(s);return true;}catch(RuntimeException bad){return false;}}}
    private Proof observation(String state,Document order,String provider,String shipment,Document tracking,Document raw){return new Proof(state,provider,shipment,EcommerceCancelPlan.channel(order),string(first(tracking.get("awb"))),tracking,raw,new Date(clock.millis()));}
}
