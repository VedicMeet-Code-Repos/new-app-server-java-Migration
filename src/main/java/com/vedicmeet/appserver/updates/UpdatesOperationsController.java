package com.vedicmeet.appserver.updates;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.util.function.Supplier;

/** Source public reads; release writes require explicit gates AND an authenticated admin. */
@RestController @RequestMapping("/v2/updates")
public class UpdatesOperationsController {
    private final UpdatesOperationsService service;
    public UpdatesOperationsController(UpdatesOperationsService service){this.service=service;}
    @GetMapping("/index.android.bundle")public ResponseEntity<?> android(){return download("android","Android");}
    @GetMapping("/index.ios.bundle")public ResponseEntity<?> ios(){return download("ios","iOS");}
    private ResponseEntity<?> download(String platform,String display){try{return ResponseEntity.ok().header("Content-Type","application/javascript").header("Cache-Control","no-cache").body(service.bundle(platform));}catch(RuntimeException failure){return failure("Error serving "+display+" bundle",failure);}}
    @GetMapping("/checksum/{platform}")public ResponseEntity<?> checksum(@PathVariable String platform){return execute("Error calculating checksum",()->service.checksum(platform));}
    @GetMapping("/status")public ResponseEntity<?> status(HttpServletRequest request){return execute("Error getting update status",()->service.status(base(request)));}
    @GetMapping("/health")public ResponseEntity<?> health(){try{return ResponseEntity.ok(service.health());}catch(RuntimeException failure){return ResponseEntity.status(500).body(new Document("status","unhealthy").append("timestamp",new Date()).append("error","OTA_OPERATION_FAILED"));}}
    @GetMapping("/theme/manifest.json")public ResponseEntity<?> themeManifest(HttpServletRequest request){return execute("Error reading theme manifest",()->service.themeManifest(base(request)));}
    @GetMapping("/theme/theme.json")public ResponseEntity<?> theme(@RequestParam(required=false)String version){var response=execute("Error reading theme configuration",()->service.theme(version));return response.getStatusCode().value()==200?ResponseEntity.ok().header("Content-Type","application/json").body(response.getBody()):response;}
    @GetMapping("/theme/status")public ResponseEntity<?> themeStatus(){return execute("Error getting theme status",service::themeStatus);}
    @PostMapping("/generate-manifest")@MigrationWrite @RequireRole(Role.ADMIN)
    public ResponseEntity<?> generate(@RequestBody(required=false)Object body,HttpServletRequest request){return execute("Error generating manifest",()->service.generate(bodyMap(body),base(request)));}
    @PostMapping("/upload-android-bundle")@MigrationWrite @RequireRole(Role.ADMIN)
    public ResponseEntity<?> uploadAndroid(@RequestParam(required=false)MultipartFile[] bundle){return upload(bundle,"android","Android");}
    @PostMapping("/upload-ios-bundle")@MigrationWrite @RequireRole(Role.ADMIN)
    public ResponseEntity<?> uploadIos(@RequestParam(required=false)MultipartFile[] bundle){return upload(bundle,"ios","iOS");}
    @PostMapping("/theme/upload")@MigrationWrite @RequireRole(Role.ADMIN)
    public ResponseEntity<?> uploadTheme(@RequestBody(required=false)Object body,HttpServletRequest request){return execute("Error uploading theme configuration",()->service.uploadTheme(bodyMap(body),base(request)));}
    @DeleteMapping("/clear")@MigrationWrite @RequireRole(Role.ADMIN)
    public ResponseEntity<?> clear(){return execute("Error clearing bundles",service::clear);}
    private ResponseEntity<?> upload(MultipartFile[] files,String platform,String display){return execute("Error uploading "+display+" bundle",()->{if(files!=null&&files.length>1)throw new IllegalArgumentException("OTA_MULTIPART_REQUIRES_ONE_BUNDLE");return service.upload(files==null||files.length==0?null:files[0],platform);});}
    private static Map<String,Object> bodyMap(Object body){if(!(body instanceof Map<?,?> map))return Map.of();Map<String,Object> result=new LinkedHashMap<>();map.forEach((k,v)->result.put(String.valueOf(k),v));return result;}
    private static ResponseEntity<?> execute(String operation,Supplier<?> work){try{return ResponseEntity.ok(OtaJsonBody.of(work.get()));}catch(RuntimeException error){return failure(operation,error);}}
    private static ResponseEntity<?> failure(String operation,RuntimeException failure){
        if(failure instanceof UpdatesOperationsService.SourceFailure source)operation=source.operation;
        if(failure instanceof UpdatesOperationsService.Rejected rejected)return ResponseEntity.status(rejected.status).body(new Document("success",false).append("message",rejected.getMessage()));
        if(failure instanceof UpdatesOperationsService.Disabled)return ResponseEntity.ok(new Document("success",false).append("message",failure.getMessage()).append("code","OTA_DISABLED"));
        return ResponseEntity.status(500).body(new Document("success",false).append("message",operation).append("error","OTA_OPERATION_FAILED"));
    }
    static String base(HttpServletRequest request){String host=request.getHeader("Host");return (request.isSecure()||"https".equals(request.getHeader("x-forwarded-proto"))?"https":"http")+"://"+(host==null?"undefined":host);}
}
