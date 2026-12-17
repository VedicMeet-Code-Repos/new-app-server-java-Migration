package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;

@RestController @RequestMapping("/v2/admin/ecommerce/shiprocket")
@RequireRole({Role.ADMIN,Role.SUB_ADMIN}) @MigrationWrite
public class EcommerceShipmentController {
    private final EcommerceShipmentService service;private final AuthUserService users;private final TokenRevocationService revoked;
    public EcommerceShipmentController(EcommerceShipmentService service,AuthUserService users,TokenRevocationService revoked){this.service=service;this.users=users;this.revoked=revoked;}
    @PostMapping("/create") public Map<String,Object> create(@CurrentUser AuthPrincipal p,@RequestBody(required=false)Map<String,Object> body,@RequestHeader(name="Idempotency-Key",required=false)String key){return call(Operation.CREATE,p,body,key,"Shiprocket shipment created successfully");}
    @PostMapping("/assign-awb") public Map<String,Object> awb(@CurrentUser AuthPrincipal p,@RequestBody(required=false)Map<String,Object> body,@RequestHeader(name="Idempotency-Key",required=false)String key){return call(Operation.AWB,p,body,key,"Shiprocket AWB assigned successfully");}
    @PostMapping("/pickup") public Map<String,Object> pickup(@CurrentUser AuthPrincipal p,@RequestBody(required=false)Map<String,Object> body,@RequestHeader(name="Idempotency-Key",required=false)String key){return call(Operation.PICKUP,p,body,key,"Shiprocket pickup requested successfully");}
    @PostMapping("/sync") public Map<String,Object> sync(@CurrentUser AuthPrincipal p,@RequestBody(required=false)Map<String,Object> body,@RequestHeader(name="Idempotency-Key",required=false)String key){return call(Operation.SYNC,p,body,key,"Shiprocket tracking synced successfully");}
    @RequestMapping(value={"/create","/assign-awb","/pickup","/sync"},method=RequestMethod.POST,consumes={"application/x-www-form-urlencoded","multipart/form-data"})
    public Map<String,Object> form(@CurrentUser AuthPrincipal p,jakarta.servlet.http.HttpServletRequest request,@RequestHeader(name="Idempotency-Key",required=false)String key){
        Map<String,Object> body=new LinkedHashMap<>();request.getParameterMap().forEach((name,values)->body.put(name,values.length==1?values[0]:List.of(values)));
        String suffix=request.getRequestURI().substring(request.getRequestURI().lastIndexOf('/')+1);
        return switch(suffix){case "create"->create(p,body,key);case "assign-awb"->awb(p,body,key);case "pickup"->pickup(p,body,key);default->sync(p,body,key);};
    }
    private Map<String,Object> call(Operation operation,AuthPrincipal p,Map<String,Object> body,String key,String message){try{
        service.requireOwnership();if(p==null||!(Role.ADMIN.equals(p.getRole())||Role.SUB_ADMIN.equals(p.getRole()))||revoked.isRevoked(p))throw new Rejected("ADMIN_NOT_FOUND");
        Document admin=users.loadForHttp(p);if(admin==null||id(admin.get("_id"))==null||p.getTokenVersion()!=null&&!users.tokenVersionValid(p,admin))throw new Rejected("ADMIN_NOT_FOUND");
        var result=service.execute(operation,body,key,new EcommerceCancelPlan.Admin(id(admin.get("_id")),p.getRole(),p.getTokenVersion()));return Map.of("code",200,"success",true,"message",message,"result",result);
    }catch(RuntimeException failed){return Map.of("code",500,"success",false,"message",failed instanceof Rejected?failed.getMessage():"Unable to manage store shipment","result",Map.of());}}
}
