package com.vedicmeet.appserver.ecommerce;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
@RestController @RequestMapping("/v2/admin/ecommerce") @RequireRole({Role.ADMIN,Role.SUB_ADMIN}) @MigrationWrite
public class EcommerceCancelController {
    private final EcommerceCancelService service;private final AuthUserService auth;private final TokenRevocationService revoked;
    public EcommerceCancelController(EcommerceCancelService service,AuthUserService auth,TokenRevocationService revoked){this.service=service;this.auth=auth;this.revoked=revoked;}
    @PostMapping("/order/cancel") public Map<String,Object> cancel(@CurrentUser AuthPrincipal principal,@RequestBody Map<String,Object> body){try{if(principal==null||!List.of(Role.ADMIN,Role.SUB_ADMIN).contains(principal.getRole())||revoked.isRevoked(principal))throw new Rejected("ADMIN_NOT_FOUND");Document admin=auth.loadForHttp(principal);if(admin==null||id(admin.get("_id"))==null||principal.getTokenVersion()!=null&&!auth.tokenVersionValid(principal,admin))throw new Rejected("ADMIN_NOT_FOUND");Map<String,Object> input=new LinkedHashMap<>();for(String key:List.of("id","orderId","reason"))if(body.containsKey(key))input.put(key,body.get(key));var result=service.cancel(input,new EcommerceCancelPlan.Admin(id(admin.get("_id")),principal.getRole(),principal.getTokenVersion()));return Map.of("code",200,"success",true,"message","Order cancelled successfully","result",result);}catch(Rejected known){return failure(known.getMessage());}catch(RuntimeException unavailable){return failure("Unable to cancel store order");}}
    private static Map<String,Object> failure(String message){return Map.of("code",500,"success",false,"message",message,"result",Map.of());}
}
