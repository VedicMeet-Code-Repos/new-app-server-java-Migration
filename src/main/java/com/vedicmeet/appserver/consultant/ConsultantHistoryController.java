package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** Three active cached Node reads, not write operations; existing gateway review still required. */
@RestController
@RequestMapping("/v2/v1/cons")
public class ConsultantHistoryController {
    private final ConsultantHistoryService service;private final ConsultantHistoryInput input;private final AuthUserService users;
    public ConsultantHistoryController(ConsultantHistoryService service,ConsultantHistoryInput input,AuthUserService users){this.service=service;this.input=input;this.users=users;}
    @GetMapping("/bank_request_history") @RequireRole(Role.CONSULTANT)
    public ResponseEntity<?> bank(@CurrentUser AuthPrincipal actor,@RequestParam MultiValueMap<String,String> query,@RequestBody(required=false)Object body){return requests(actor,query,body,true);}
    @GetMapping("/pan_request_history") @RequireRole(Role.CONSULTANT)
    public ResponseEntity<?> pan(@CurrentUser AuthPrincipal actor,@RequestParam MultiValueMap<String,String> query,@RequestBody(required=false)Object body){return requests(actor,query,body,false);}
    private ResponseEntity<?> requests(AuthPrincipal principal,MultiValueMap<String,String> raw,Object body,boolean bank){
        try{var query=ConsultantHistoryInput.query(raw);input.validateRequestHistory(body,query);return success(bank?"Bank request history fetched successfully":"PAN request history fetched successfully",service.requests(actor(principal),bank,query));}
        catch(ConsultantHistoryInput.Invalid invalid){Map<String,Object> error=envelope(invalid.status,false,invalid.getMessage(),List.of());error.put("error",invalid.error);return ResponseEntity.status(invalid.status).body(error);}
        catch(ConsultantHistoryInput.Rejected rejected){return failure(rejected.getMessage());}catch(RuntimeException failed){return failure(bank?"Unable to fetch bank request history":"Unable to fetch PAN request history");}
    }
    @GetMapping("/order/follow_ups") @RequireRole({Role.USER,Role.CONSULTANT})
    public ResponseEntity<?> followUps(@CurrentUser AuthPrincipal principal,@RequestParam MultiValueMap<String,String> query){
        try{return success("Follow up history",service.followUps(actor(principal),principal.getRole(),ConsultantHistoryInput.query(query)));}
        catch(ConsultantHistoryInput.Rejected rejected){return failure(rejected.getMessage());}catch(RuntimeException failed){return failure("Unable to fetch follow-up history");}
    }
    private Document actor(AuthPrincipal p){if(p==null)throw new ConsultantHistoryInput.Rejected("Invalid token");Document actor=users.loadForHttp(p);if(actor==null)throw new ConsultantHistoryInput.Rejected("Invalid token");return actor;}
    private ResponseEntity<?> success(String message,Object result){return ResponseEntity.ok(envelope(200,true,message,result));}
    private ResponseEntity<?> failure(String message){return ResponseEntity.ok(envelope(500,false,message,null));}
    private Map<String,Object> envelope(int code,boolean success,String message,Object result){Map<String,Object> out=new LinkedHashMap<>();out.put("code",code);out.put("success",success);out.put("message",message);out.put("result",result);return out;}
}
