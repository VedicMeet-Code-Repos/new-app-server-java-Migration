package com.vedicmeet.appserver.ecommerce;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
@RestController @RequestMapping("/v2/v1/ecommerce/payment") @MigrationWrite
public class EcommerceOnlineController {
    private final EcommerceOnlineService service;private final AuthUserService users;private final TokenRevocationService revoked;
    public EcommerceOnlineController(EcommerceOnlineService service,AuthUserService users,TokenRevocationService revoked){this.service=service;this.users=users;this.revoked=revoked;}
    @PostMapping("/initiate") public Map<String,Object> initiate(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> body,@RequestParam MultiValueMap<String,String> query,HttpServletRequest req){return execute("initiate",principal,body,query,req);}
    @PostMapping("/confirm") public Map<String,Object> confirm(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> body,@RequestParam MultiValueMap<String,String> query,HttpServletRequest req){return execute("confirm",principal,body,query,req);}
    @PostMapping("/fail") public Map<String,Object> fail(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> body,@RequestParam MultiValueMap<String,String> query,HttpServletRequest req){return execute("fail",principal,body,query,req);}
    private Map<String,Object> execute(String action,AuthPrincipal principal,Map<String,Object> body,MultiValueMap<String,String> query,HttpServletRequest req){try{EcommerceCartEngine.Actor actor=actor(principal);if(actor==null)throw new Rejected("USER_NOT_FOUND");Map<String,Object> input=new LinkedHashMap<>();for(String key:List.of("fullName","address","landmark","city","pincode","phone","state","shipping","screen","gateway","paymentGateway","paymentIntentId","razorpay_order_id","razorpayOrderId","razorpay_payment_id","razorpayPaymentId","paymentId","razorpay_signature","razorpaySignature","signature","reason","message"))if(body.containsKey(key))input.put(key,body.get(key));input.put("platform",EcommerceCatalogController.input(query,body,req).get("platform"));
            Map<String,Object> result=switch(action){case "initiate"->service.initiate(input,actor);case "confirm"->service.confirm(input,actor);default->service.fail(input,actor);};return Map.of("code",200,"success",true,"message",switch(action){case "initiate"->"Payment initiated successfully";case "confirm"->"Payment confirmed and order placed successfully";default->"Payment failure recorded";},"result",result);}
        catch(Rejected known){return Map.of("code",400,"success",false,"message",known.getMessage(),"result",Map.of());}catch(RuntimeException unavailable){return Map.of("code",400,"success",false,"message","Unable to process store payment","result",Map.of());}}
    private EcommerceCartEngine.Actor actor(AuthPrincipal p){try{if(p==null||!Role.USER.equals(p.getRole())||revoked.isRevoked(p))return null;Document row=users.loadForHttp(p);if(row==null||id(row.get("_id"))==null||p.getTokenVersion()!=null&&!users.tokenVersionValid(p,row))return null;return new EcommerceCartEngine.Actor(id(row.get("_id")),Role.USER);}catch(RuntimeException unavailable){return null;}}
}
