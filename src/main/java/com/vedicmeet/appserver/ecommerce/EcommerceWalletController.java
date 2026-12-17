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
public class EcommerceWalletController {
    private final EcommerceWalletService service;private final AuthUserService users;private final TokenRevocationService revoked;
    public EcommerceWalletController(EcommerceWalletService service,AuthUserService users,TokenRevocationService revoked){this.service=service;this.users=users;this.revoked=revoked;}
    @PostMapping("/payment/wallet") public Map<String,Object> pay(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> body,@RequestParam MultiValueMap<String,String> query,HttpServletRequest req){try{EcommerceCartEngine.Actor actor=actor(principal);if(actor==null)throw new Rejected("USER_NOT_FOUND");Map<String,Object> input=new LinkedHashMap<>();for(String key:List.of("fullName","address","landmark","city","pincode","phone","state","shipping","screen"))if(body.containsKey(key))input.put(key,body.get(key));input.put("platform",EcommerceCatalogController.input(query,body,req).get("platform"));return Map.of("code",200,"success",true,"message","Paid with wallet coins. Order placed successfully","result",service.pay(input,actor));}catch(EcommerceWalletPlan.Insufficient low){return fail(low.getMessage(),low.result());}catch(Rejected known){return fail(known.getMessage(),Map.of());}catch(RuntimeException error){return fail("Unable to pay with wallet",Map.of());}}
    private EcommerceCartEngine.Actor actor(AuthPrincipal p){try{if(p==null||!Role.USER.equals(p.getRole())||revoked.isRevoked(p))return null;Document row=users.loadForHttp(p);if(row==null||id(row.get("_id"))==null||p.getTokenVersion()!=null&&!users.tokenVersionValid(p,row))return null;return new EcommerceCartEngine.Actor(id(row.get("_id")),Role.USER);}catch(RuntimeException unavailable){return null;}}
    private static Map<String,Object> fail(String message,Map<String,Object> result){return Map.of("code",400,"success",false,"message",message,"result",result);}
}
