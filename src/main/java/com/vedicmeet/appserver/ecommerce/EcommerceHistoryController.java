package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** These GETs may settle commission, so they require write ownership, too. */
@RestController @RequestMapping("/v2/v1/ecommerce/orders") @MigrationWrite
public class EcommerceHistoryController {
    private final EcommerceHistoryService service;private final AuthUserService users;private final TokenRevocationService revoked;
    public EcommerceHistoryController(EcommerceHistoryService service,AuthUserService users,TokenRevocationService revoked){this.service=service;this.users=users;this.revoked=revoked;}
    @GetMapping("") public Map<String,Object> list(@CurrentUser AuthPrincipal principal,@RequestParam Map<String,Object> input){return execute(principal,input,null);}
    @GetMapping("/{id}") public Map<String,Object> detail(@CurrentUser AuthPrincipal principal,@PathVariable String id){return execute(principal,Map.of(),id);}
    private Map<String,Object> execute(AuthPrincipal principal,Map<String,Object> input,String id){try{var actor=actor(principal);Map<String,Object> result=id==null?service.list(input,actor):service.detail(id,actor);return Map.of("code",200,"success",true,"message",id==null?"Orders fetched successfully":"Order fetched successfully","result",result);}catch(Rejected known){return fail(known.getMessage());}catch(RuntimeException unavailable){return fail("Unable to fetch store orders");}}
    private EcommerceCartEngine.Actor actor(AuthPrincipal p){if(p==null||!Role.USER.equals(p.getRole())||revoked.isRevoked(p))throw new Rejected("USER_NOT_FOUND");Document row=users.loadForHttp(p);if(row==null||id(row.get("_id"))==null||p.getTokenVersion()!=null&&!users.tokenVersionValid(p,row))throw new Rejected("USER_NOT_FOUND");return new EcommerceCartEngine.Actor(id(row.get("_id")),Role.USER);}
    private static Map<String,Object> fail(String message){return Map.of("code",400,"success",false,"message",message,"result",Map.of());}
}
