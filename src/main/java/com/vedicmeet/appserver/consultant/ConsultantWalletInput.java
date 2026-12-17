package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.crypto.CryptoService;
import org.springframework.stereotype.Component;
import java.util.*;

/** Node walletSchema validates merged/decrypted input, NOT the handler's original query. */
@Component
public class ConsultantWalletInput {
    static final List<String> FILTERS=List.of("yesterday","today","week","jan","feb","mar","apr","may","jun","jul","aug","sep","sept","oct","nov","dec");
    private final CryptoService crypto;
    public ConsultantWalletInput(CryptoService crypto){this.crypto=crypto;}
    public void validate(Object body,Map<String,Object> query){
        Map<String,Object> merged=new LinkedHashMap<>();
        if(body instanceof Map<?,?> values)values.forEach((k,v)->merged.put(String.valueOf(k),v));
        else if(body instanceof List<?> list)for(int i=0;i<list.size();i++)merged.put(""+i,list.get(i));
        merged.putAll(query);Object input=merged;
        if(ConsultantHistoryInput.truthy(merged.get("reqData"))){
            try{if(!(merged.get("reqData") instanceof String text)||crypto==null)throw new IllegalArgumentException();input=crypto.dataDecryption(text);}
            catch(RuntimeException invalid){throw new Invalid(500,true,"Internal server error during validation");}
        }
        if(!(input instanceof Map<?,?> values))throw new Invalid(400,false,"\"value\" must be of type object");
        if(!values.containsKey("filterBy"))throw new Invalid(400,false,"\"filterBy\" is required");
        if(!(values.get("filterBy") instanceof String text)||!FILTERS.contains(text))
            throw new Invalid(400,false,"\"filterBy\" must be one of ["+String.join(", ",FILTERS)+"]");
        for(Object key:values.keySet())if(!"filterBy".equals(key))throw new Invalid(400,false,"\""+key+"\" is not allowed");
    }
    public static final class Invalid extends IllegalArgumentException {
        public final int status;public final boolean error;
        public Invalid(int status,boolean error,String message){super(message);this.status=status;this.error=error;}
    }
}
