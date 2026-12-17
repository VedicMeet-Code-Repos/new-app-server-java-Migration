package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Node optionalAuthorization: missing/invalid/blocked identity is a guest, not a trusted body userId. */
@RestController @RequestMapping("/v2/v1/ecommerce") @MigrationWrite
public class EcommerceEventController {
    private final EcommerceEventService service;
    private final AuthUserService users;
    private final TokenRevocationService revoked;
    public EcommerceEventController(EcommerceEventService service, AuthUserService users, TokenRevocationService revoked) {
        this.service=service; this.users=users; this.revoked=revoked;
    }
    @PostMapping("/track") public Map<String,Object> track(@CurrentUser AuthPrincipal principal,
            @RequestBody(required=false) Map<String,Object> body,
            @RequestHeader(name="x-device-id",required=false) String device,
            @RequestHeader(name="platform-type",required=false) String platform) {
        try {
            service.requireOwnership(); // OFF means no optional-auth DB/Redis I/O either.
            var result=service.track(body,actor(principal),device,platform);
            return Map.of("code",200,"success",true,"message","Event tracked","result",result);
        } catch (RuntimeException failed) {
            String message=failed instanceof Rejected ? failed.getMessage() : "Unable to track store event";
            return Map.of("code",400,"success",false,"message",message,"result",Map.of());
        }
    }
    private ObjectId actor(AuthPrincipal principal) {
        try {
            if (principal==null || !List.of(Role.USER,Role.CONSULTANT).contains(principal.getRole()) || revoked.isRevoked(principal)) return null;
            Document row=users.loadForHttp(principal);
            if (row==null || principal.getTokenVersion()!=null && !users.tokenVersionValid(principal,row)) return null;
            return id(row.get("_id"));
        } catch (RuntimeException unavailable) { return null; }
    }
}
