package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.payment.PaymentHttpTransport;
import org.bson.Document;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** No account data/errors/tokens are logged or persisted. A POST acknowledgement is not final proof. */
@Component
public class ShiprocketCancellationClient implements EcommerceShippingGateway {
    private final PaymentHttpTransport http;private final ObjectMapper json;private final boolean enabled;private final String base,email,password,pickup;private final Clock clock;private String token="";private long tokenUntil;
    @Autowired public ShiprocketCancellationClient(PaymentHttpTransport http,ObjectMapper json,@Value("${vedicmeet.ecommerce.shiprocket-enabled:false}")boolean enabled,@Value("${vedicmeet.ecommerce.shiprocket-base-url:}")String base,@Value("${vedicmeet.ecommerce.shiprocket-email:}")String email,@Value("${vedicmeet.ecommerce.shiprocket-password:}")String password,@Value("${vedicmeet.ecommerce.shiprocket-pickup-location:}")String pickup){this(http,json,enabled,base,email,password,pickup,Clock.systemUTC());}
    ShiprocketCancellationClient(PaymentHttpTransport http,ObjectMapper json,boolean enabled,String base,String email,String password,String pickup,Clock clock){this.http=http;this.json=json;this.enabled=enabled;this.base=base;this.email=email;this.password=password;this.pickup=pickup;this.clock=clock;}
    public void requireReady(){if(!enabled||!EcommercePaymentServiceClient.safeUrl(base)||email==null||email.isBlank()||password==null||password.isBlank()||pickup==null||pickup.isBlank())throw new EcommerceValues.Rejected("SHIPROCKET_CONFIG_REQUIRED");}
    private String url(String path){return base.replaceAll("/+$","")+path;}
    private Map<String,Object> parse(String body){try{if(body==null||body.length()>1_048_576)throw new IllegalArgumentException();Map<String,Object> result=json.readValue(body,new TypeReference<LinkedHashMap<String,Object>>(){});if(result==null)throw new IllegalArgumentException();return result;}catch(Exception invalid){throw new IllegalStateException("SHIPROCKET_RESPONSE_INVALID");}}
    private synchronized String auth(){requireReady();if(!token.isBlank()&&clock.millis()<tokenUntil)return token;try{var response=http.exchange("POST",url("/auth/login"),Map.of(),"application/json",json.writeValueAsString(Map.of("email",email,"password",password)));if(!response.is2xx())throw new IllegalStateException();Object value=parse(response.body).get("token");if(!(value instanceof String s)||s.isBlank()||s.length()>16384)throw new IllegalStateException();token=s;tokenUntil=clock.millis()+82_800_000;return token;}catch(Exception unavailable){throw new NotDispatched();}}
    private synchronized void invalidToken(){token="";tokenUntil=0;}
    public Proof cancel(Document order){String bearer=auth();String id=EcommerceCancelPlan.providerId(order);try{var result=http.exchange("POST",url("/orders/cancel"),Map.of("Authorization","Bearer "+bearer),"application/json","{\"ids\":["+id+"]}");if(result.statusCode==401||result.statusCode==403){invalidToken();throw new NotDispatched();}}catch(NotDispatched notSent){throw notSent;}catch(RuntimeException ambiguous){/* Resolve only by authenticated read,never another blind POST. */}return inspect(order);}
    public Proof inspect(Document order){requireReady();try{String bearer=auth();String id=EcommerceCancelPlan.providerId(order);String date=order.get("createdAt") instanceof Date created?"?date="+created.toInstant().toString().substring(0,10):"";var result=http.exchange("GET",url("/orders/show/"+id)+date,Map.of("Authorization","Bearer "+bearer),"application/json","");if(result.statusCode==401||result.statusCode==403)invalidToken();if(!result.is2xx())return proof("UNAVAILABLE",order);Map<String,Object> data=EcommerceCartEngine.object(parse(result.body).get("data"));String found=EcommerceCancelPlan.providerId(new Document("shiprocketOrderId",data.get("id")));String channel=string(first(data.get("channel_order_id")));if(!id.equals(found)||!EcommerceCancelPlan.channel(order).equals(channel))return proof("REVIEW",order);Object code=data.get("status_code");String status=string(first(data.get("status"))).strip().toUpperCase(Locale.ROOT).replace(' ','_');boolean cancelled=List.of("CANCELED","CANCELLED","CANCELLED_BEFORE_DISPATCHED").contains(status);if(code!=null&&number(code)==5){if(!status.isEmpty()&&!cancelled)return proof("REVIEW",order);return proof("CONFIRMED",order);}if(cancelled)return proof(code==null?"CONFIRMED":"REVIEW",order);return proof("PENDING",order);}catch(RuntimeException unavailable){return proof("UNAVAILABLE",order);}}
    private Proof proof(String state,Document order){return new Proof(state,EcommerceCancelPlan.providerId(order),EcommerceCancelPlan.channel(order),new Date(clock.millis()));}
}
