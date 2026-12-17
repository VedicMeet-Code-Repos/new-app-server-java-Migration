package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/v2/cons/availability")
@RequireRole(Role.CONSULTANT)
public class ConsultantOnlineTimeController {
    private final ConsultantOnlineTimeService service;private final AuthUserService users;
    public ConsultantOnlineTimeController(ConsultantOnlineTimeService service,AuthUserService users){this.service=service;this.users=users;}
    /** Node repairs availability during this GET: do not expose it as a safe shadow read. */
    @GetMapping("/online-time") @MigrationWrite
    public Map<String,Object> dashboard(@CurrentUser AuthPrincipal actor,@RequestParam MultiValueMap<String,String> query){
        try{var current=users.loadForHttp(actor);if(current==null)return fail("Consultant not found");Map<String,Object> out=new LinkedHashMap<>();out.put("success",true);out.put("data",service.dashboard(current,ConsultantHistoryInput.query(query).get("range")));out.put("message","Online time fetched successfully");return out;}
        catch(ConsultantOnlineTimeService.Disabled disabled){return fail(disabled.getMessage());}
        catch(RuntimeException failed){return fail("Unable to fetch online time");}
    }
    private Map<String,Object> fail(String message){return Map.of("success",false,"message",message);}
}
