package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ValidationException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

/** Deliberate security fix: Node accidentally exposes bank exports and settlement without admin auth. */
@RestController
@RequestMapping("/v2/admin/payout")
@RequireRole({Role.ADMIN,Role.SUB_ADMIN})
public class AdminPayoutController {
    private final AdminPayoutService service;
    public AdminPayoutController(AdminPayoutService service){this.service=service;}
    @GetMapping("/export")
    public ResponseEntity<?> export(@RequestParam Map<String,String> query){return download(()->{validate(query);return service.export(query);});}
    @GetMapping("/export-with-period")
    public ResponseEntity<?> exportWithPeriod(@RequestParam Map<String,String> query){return download(()->service.exportWithPeriod(query));}
    @PostMapping(value="/upload-with-settlement",consumes=MediaType.APPLICATION_JSON_VALUE)
    @MigrationWrite
    public ResponseEntity<?> uploadWithSettlement(@RequestBody(required=false)Map<String,Object> body){return response("Payout settlement completed successfully",()->service.uploadWithSettlement(body));}
    @PostMapping(value="/upload-with-settlement",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @MigrationWrite
    public ResponseEntity<?> uploadMultipart(@RequestParam Map<String,String> fields,@RequestPart(required=false)MultipartFile payOut,MultipartHttpServletRequest request){
        return response("Payout settlement completed successfully",()->{
            if(request.getFiles("payOut").size()>1)throw new IllegalArgumentException("Only one payOut file is supported");
            return service.uploadWithSettlement(new LinkedHashMap<>(fields),payOut);
        });
    }
    @PostMapping(value="/upload-with-settlement",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @MigrationWrite
    public ResponseEntity<?> uploadForm(@RequestParam Map<String,String> fields){return uploadWithSettlement(new LinkedHashMap<>(fields));}
    @GetMapping
    public ResponseEntity<?> list(@RequestParam Map<String,String> query){return response("Payout list fetched successfully",()->{validate(query);return service.list(query);});}
    @GetMapping("/specific-month")
    public ResponseEntity<?> specificMonth(@RequestParam Map<String,String> query){return response("Payout list fetched successfully",()->{validate(query);return service.specificMonth(query);});}
    /** Node 554e0d9 GET /wallet-visibility. (Java keeps the class-level admin auth; Node left it open.) */
    @GetMapping("/wallet-visibility")
    public ResponseEntity<?> walletVisibility(){
        return response("Consultant wallet payout visibility fetched",service::walletPayoutVisibility);
    }
    /** Node 554e0d9 POST /wallet-visibility {month, year, showOnWallet}; the message depends on the outcome. */
    @PostMapping("/wallet-visibility")
    @MigrationWrite
    public ResponseEntity<?> setWalletVisibility(@RequestBody(required=false)Map<String,Object> body){
        try{
            Map<String,Object> result=service.setWalletPayoutVisibility(body);
            String message=Boolean.TRUE.equals(result.get("showOnWallet"))
                    ?"Consultant wallet will show "+result.get("period")+" payout"
                    :"Consultant wallet payout details are hidden";
            return ResponseEntity.ok(Map.of("code",200,"success",true,"message",message,"result",result));
        }catch(RuntimeException failure){return failure(failure);}
    }
    private ResponseEntity<?> download(Supplier<AdminPayoutWorkbookService.Export> work){
        try{var file=work.get();return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.filename(),StandardCharsets.UTF_8).build().toString()).body(file.bytes());}
        catch(RuntimeException failure){return failure(failure);}
    }
    private ResponseEntity<?> response(String message,Supplier<?> work){
        try{return ResponseEntity.ok(Map.of("code",200,"success",true,"message",message,"result",work.get()));}
        catch(RuntimeException failure){return failure(failure);}
    }
    private ResponseEntity<?> failure(RuntimeException failure){
        if(failure instanceof ValidationException)return ResponseEntity.badRequest().body(Map.of("code",400,"success",false,"error",false,"message",failure.getMessage(),"result",List.of()));
        String message=failure instanceof IllegalArgumentException||failure.getMessage()!=null&&failure.getMessage().startsWith("Payout settlement ")?failure.getMessage():"Internal server error";
        return ResponseEntity.ok(Map.of("code",500,"success",false,"message",message==null?"Internal server error":message,"result",Map.of()));
    }
    private void validate(Map<String,String> query){
        for(String key:List.of("page","limit","search","month","year"))if(query.containsKey(key)&&query.get(key).isEmpty())throw new ValidationException("\""+key+"\" is not allowed to be empty");
        for(String key:query.keySet())if(!Set.of("page","limit","search","month","year").contains(key))throw new ValidationException("\""+key+"\" is not allowed");
    }
}
