package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
public class EcommerceShippingNoticeController {
    private final EcommerceShippingNoticeService service;private final ObjectMapper json;
    public EcommerceShippingNoticeController(EcommerceShippingNoticeService service,ObjectMapper json){this.service=service;this.json=json;}
    @PostMapping({"/v2/webhook/shiprocket","/v2/webhook/delivery-events"})
    public ResponseEntity<Map<String,Object>> receive(@RequestBody(required=false)String raw,HttpServletRequest request){
        try{
            service.requireOwnership();if(raw!=null&&raw.getBytes(StandardCharsets.UTF_8).length>65536)throw new EcommerceValues.Rejected("SHIPPING_WEBHOOK_BODY_INVALID");
            Map<String,Object> body;try{body=raw==null||raw.isBlank()?Map.of():json.readValue(raw,new TypeReference<LinkedHashMap<String,Object>>(){});if(body==null)throw new IllegalArgumentException();}catch(Exception invalid){throw new EcommerceValues.Rejected("SHIPPING_WEBHOOK_BODY_INVALID");}
            Map<String,List<String>> credentials=new LinkedHashMap<>();for(String header:List.of("x-shiprocket-token","x-api-key"))credentials.put(header,Collections.list(request.getHeaders(header)));
            credentials.put("query-token",request.getParameterValues("token")==null?List.of():Arrays.asList(request.getParameterValues("token")));
            if(body.containsKey("token")){if(!(body.get("token") instanceof String))throw new EcommerceShippingNoticePlan.Unauthorized();credentials.put("body-token",List.of((String)body.get("token")));}
            return ResponseEntity.ok(service.receive(body,credentials));
        }catch(EcommerceShippingNoticePlan.Unauthorized denied){return ResponseEntity.status(401).body(Map.of("success",false,"message","Unauthorized webhook"));}
        catch(EcommerceValues.Rejected invalid){return ResponseEntity.ok(Map.of("success",false,"message",invalid.getMessage()));}
        catch(RuntimeException unavailable){return ResponseEntity.status(503).header("Retry-After","30").body(Map.of("success",false,"message","Shipping webhook temporarily unavailable"));}
    }
}
