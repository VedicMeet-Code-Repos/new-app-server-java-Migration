package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Node optionalAuthorization: invalid/missing identity becomes a GUEST, never a query userId. */
@RestController
@RequestMapping("/v2/v1/ecommerce")
public class EcommerceCatalogController {
    private final EcommerceCatalogService service;private final AuthUserService users;private final TokenRevocationService revocations;
    public EcommerceCatalogController(EcommerceCatalogService service,AuthUserService users,TokenRevocationService revocations){this.service=service;this.users=users;this.revocations=revocations;}
    @GetMapping("/storefront") public Map<String,Object> storefront(@CurrentUser AuthPrincipal principal,@RequestParam MultiValueMap<String,String> query,@RequestBody(required=false)Object body,HttpServletRequest request){try{return ok("Storefront fetched successfully",service.storefront(input(query,body,request),actor(principal)));}catch(Rejected known){return fail(known.getMessage());}catch(RuntimeException error){return fail("Unable to fetch storefront");}}
    @GetMapping("/product/{id}") public Map<String,Object> product(@PathVariable String id,@CurrentUser AuthPrincipal principal,@RequestParam MultiValueMap<String,String> query,@RequestBody(required=false)Object body,HttpServletRequest request){try{Map<String,Object> input=input(query,body,request);return ok("Product fetched successfully",service.productDetail(input.containsKey("id")?input.get("id"):id,input,actor(principal)));}catch(Rejected known){return fail(known.getMessage());}catch(RuntimeException error){return fail("Unable to fetch product");}}
    private ObjectId actor(AuthPrincipal principal){try{if(principal==null||!List.of(Role.USER,Role.CONSULTANT).contains(principal.getRole())||revocations.isRevoked(principal))return null;Document actor=users.loadForHttp(principal);if(actor==null||principal.getTokenVersion()!=null&&!users.tokenVersionValid(principal,actor))return null;return id(actor.get("_id"));}catch(RuntimeException badAuth){return null;}}
    static Map<String,Object> input(MultiValueMap<String,String> query,Object body,HttpServletRequest request){Map<String,Object> input=new LinkedHashMap<>();query.forEach((key,values)->input.put(key,values.size()==1?values.get(0):new ArrayList<>(values)));Object rawBody=body instanceof Map<?,?> m?m.get("platform"):null;input.put("platform",first(input.get("platform"),rawBody,request.getHeader("platform"),request.getHeader("app-os"),request.getHeader("platform-type")));input.remove("userId");return input;}
    private Map<String,Object> ok(String message,Object result){return Map.of("code",200,"success",true,"message",message,"result",result);}
    private Map<String,Object> fail(String message){return Map.of("code",500,"success",false,"message",message,"result",Map.of());}
}
