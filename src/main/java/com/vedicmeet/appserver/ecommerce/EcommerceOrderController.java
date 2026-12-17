package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@RestController @RequestMapping("/v2/v1/ecommerce") @MigrationWrite
public class EcommerceOrderController {
    private final EcommerceCodService service;private final AuthUserService users;private final TokenRevocationService revoked;
    public EcommerceOrderController(EcommerceCodService service,AuthUserService users,TokenRevocationService revoked){this.service=service;this.users=users;this.revoked=revoked;}
    @PostMapping("/orders") public Map<String,Object> create(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> body,@RequestParam MultiValueMap<String,String> query,HttpServletRequest req){try{if(!"COD".equals(body.get("paymentMethod")))throw new Rejected("ONLINE_PAYMENT_REQUIRED");EcommerceCartEngine.Actor actor=actor(principal);if(actor==null)throw new Rejected("USER_NOT_FOUND");Map<String,Object> input=new LinkedHashMap<>(body);input.put("platform",EcommerceCatalogController.input(query,body,req).get("platform"));for(String key:List.of("userId","__paymentVerified","__couponUsageConsumed","paidAt","paymentGateway","paymentIntentId","walletTransactionId","merchantOrderId","gatewayOrderId","gatewayTransactionId"))input.remove(key);return Map.of("code",200,"success",true,"message","Order placed successfully","result",service.create(input,actor));}catch(Rejected known){return fail(known.getMessage());}catch(RuntimeException error){return fail("Unable to place order");}}
    private EcommerceCartEngine.Actor actor(AuthPrincipal p){try{if(p==null||!List.of(Role.USER,Role.CONSULTANT).contains(p.getRole())||revoked.isRevoked(p))return null;Document row=users.loadForHttp(p);if(row==null||id(row.get("_id"))==null||p.getTokenVersion()!=null&&!users.tokenVersionValid(p,row))return null;return new EcommerceCartEngine.Actor(id(row.get("_id")),p.getRole());}catch(RuntimeException unavailable){return null;}}
    private static Map<String,Object> fail(String message){return Map.of("code",400,"success",false,"message",message,"result",Map.of());}
}
