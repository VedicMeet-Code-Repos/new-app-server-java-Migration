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
public class EcommerceCartController {
    private final EcommerceCartService service;private final AuthUserService users;private final TokenRevocationService revoked;
    public EcommerceCartController(EcommerceCartService service,AuthUserService users,TokenRevocationService revoked){this.service=service;this.users=users;this.revoked=revoked;}
    @GetMapping("/cart") public Map<String,Object> summary(@CurrentUser AuthPrincipal principal,@RequestParam MultiValueMap<String,String> query,@RequestBody(required=false)Object body,HttpServletRequest req){return call("summary","Cart fetched successfully",EcommerceCatalogController.input(query,body,req),principal);}
    @PostMapping("/cart/add") public Map<String,Object> add(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> input){return call("add","Added to cart",input,principal);}
    @PostMapping("/cart/update") public Map<String,Object> update(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> input){return call("update","Cart updated",input,principal);}
    @PostMapping("/cart/remove") public Map<String,Object> remove(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> input){return call("remove","Removed from cart",input,principal);}
    @PostMapping("/coupon/validate") public Map<String,Object> coupon(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> input,@RequestParam MultiValueMap<String,String> query,HttpServletRequest req){Map<String,Object> value=new LinkedHashMap<>(input);value.put("platform",EcommerceCatalogController.input(query,input,req).get("platform"));return call("quote","Coupon applied successfully",value,principal);}
    Map<String,Object> call(String operation,String message,Map<String,Object> raw,AuthPrincipal principal){try{var actor=actor(principal);if(actor==null&&!"quote".equals(operation))throw new Rejected("USER_NOT_FOUND");Map<String,Object> input=new LinkedHashMap<>(raw);input.remove("userId");return Map.of("code",200,"success",true,"message",message,"result",service.execute(operation,input,actor));}catch(Rejected known){return fail("quote".equals(operation)?couponError(known.getMessage()):known.getMessage());}catch(RuntimeException error){return fail("Unable to process e-commerce request");}}
    private EcommerceCartEngine.Actor actor(AuthPrincipal p){try{if(p==null||!List.of(Role.USER,Role.CONSULTANT).contains(p.getRole())||revoked.isRevoked(p))return null;Document row=users.loadForHttp(p);if(row==null||id(row.get("_id"))==null||p.getTokenVersion()!=null&&!users.tokenVersionValid(p,row))return null;return new EcommerceCartEngine.Actor(id(row.get("_id")),p.getRole());}catch(RuntimeException unavailable){return null;}}
    static String couponError(String message){return switch(message){case "INVALID_COUPON"->"This coupon is not valid.";case "COUPON_LIMIT_EXCEEDED"->"This coupon has reached its usage limit.";case "MIN_ORDER_AMOUNT_NOT_MET"->"Minimum order amount is not met for this coupon.";case "COUPON_NOT_APPLICABLE"->"This coupon is not applicable on the selected products.";case "COUPON_NOT_VALID_FOR_USER"->"This coupon is not valid for your account.";case "COUPON_NOT_VALID_FOR_CONSULTANT"->"This coupon is not valid for this consultant.";default->message==null||message.isEmpty()?"Coupon is not valid":message;};}
    private static Map<String,Object> fail(String message){return Map.of("code",400,"success",false,"message",message,"result",Map.of());}
}
