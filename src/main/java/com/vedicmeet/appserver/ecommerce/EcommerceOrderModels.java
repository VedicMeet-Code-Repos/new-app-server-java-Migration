package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Component;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Pinned order schema hydration, including dotted nested paths; BSON is not JSON-string storage. */
@Component
public class EcommerceOrderModels {
    private static final ObjectMapper JSON=new ObjectMapper();private static final JsonNode MODEL=load();
    private static final JsonNode LEDGER=loadLedger();
    private static final JsonNode INTENT=loadIntent();
    private static final DateTimeFormatter ISO=new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private enum Missing{VALUE}
    private static JsonNode load(){try(var in=EcommerceOrderModels.class.getResourceAsStream("/ecommerce-checkout-models-735a12d.json")){JsonNode root=JSON.readTree(in);if(!"735a12d3fe1001453d4e97cc58448fa77a7cd2f1".equals(root.path("sourceCommit").asText()))throw new IllegalStateException("Order schema source mismatch");return root.path("models").path("order");}catch(Exception bad){throw new ExceptionInInitializerError(bad);}}
    public static String collection(){return MODEL.path("collection").asText();}
    private static JsonNode loadLedger(){try(var in=EcommerceOrderModels.class.getResourceAsStream("/ecommerce-wallet-models-735a12d.json")){JsonNode root=JSON.readTree(in);if(!"735a12d3fe1001453d4e97cc58448fa77a7cd2f1".equals(root.path("sourceCommit").asText()))throw new IllegalStateException("Wallet schema source mismatch");return root.path("models").path("wallet");}catch(Exception bad){throw new ExceptionInInitializerError(bad);}}
    public Document ledger(Map<String,Object> input,Date now){return new Document(fields(LEDGER.path("fields"),input,now));}
    private static JsonNode loadIntent(){try(var in=EcommerceOrderModels.class.getResourceAsStream("/ecommerce-online-models-735a12d.json")){JsonNode root=JSON.readTree(in);if(!"735a12d3fe1001453d4e97cc58448fa77a7cd2f1".equals(root.path("sourceCommit").asText()))throw new IllegalStateException("Intent schema source mismatch");return root.path("models").path("intent");}catch(Exception bad){throw new ExceptionInInitializerError(bad);}}
    public Document intent(Map<String,Object> input,Date now){return new Document(fields(INTENT.path("fields"),input,now));}
    public Map<String,Object> intentJson(Map<String,Object> input,Date now){return object(jsonValue(intent(input,now)));}
    public Document document(Map<String,Object> input,Date now){return new Document(fields(MODEL.path("fields"),input,now));}
    public Map<String,Object> json(Map<String,Object> input,Date now){return object(jsonValue(document(input,now)));}
    private Map<String,Object> fields(JsonNode descriptors,Map<String,Object> input,Date now){Map<String,Object> out=new LinkedHashMap<>();for(JsonNode f:descriptors){String name=f.path("name").asText();String blocked=null;String[] path=name.split("\\.");Object current=input;for(int i=0;i<path.length-1;i++){if(!(current instanceof Map<?,?> m)||!m.containsKey(path[i]))break;current=m.get(path[i]);if(current==null){blocked=String.join(".",Arrays.copyOf(path,i+1));break;}}
            if(blocked!=null){put(out,blocked,null);continue;}Object raw=get(input,name),value=Missing.VALUE;if(raw!=Missing.VALUE)value=cast(f,raw,now);else if(f.has("default"))value=JSON.convertValue(f.get("default"),Object.class);else if("NOW".equals(f.path("defaultKind").asText()))value=now;else if("AUTO_ID".equals(f.path("defaultKind").asText()))value=new ObjectId();if(value!=Missing.VALUE)put(out,name,value);}return out;}
    private Object cast(JsonNode field,Object raw,Date now){if(raw==null)return null;try{return switch(field.path("type").asText()){
        case "String"->raw instanceof String||raw instanceof Number||raw instanceof Boolean?string(raw):Missing.VALUE;
        case "Number"->{if(raw instanceof List<?>||raw instanceof Map<?,?>)yield Missing.VALUE;if("".equals(raw))yield null;double n=number(raw);yield Double.isNaN(n)?Missing.VALUE:numeric(n);}
        case "Boolean"->{if(List.of(true,1,"true","1","yes").contains(raw)||raw instanceof Number n&&n.doubleValue()==1)yield true;if(List.of(false,0,"false","0","no").contains(raw)||raw instanceof Number n&&n.doubleValue()==0)yield false;yield Missing.VALUE;}
        case "ObjectId"->{ObjectId id=id(raw);yield id==null?Missing.VALUE:id;}
        case "Date"->"".equals(raw)?null:date(raw);
        case "Mixed"->raw;
        case "Array"->{List<?> rows=raw instanceof List<?> list?list:List.of(raw);List<Object> out=new ArrayList<>();boolean valid=true;for(Object row:rows){Object value=cast(field.path("element"),row,now);if(value==Missing.VALUE){valid=false;break;}out.add(value);}yield valid?out:Missing.VALUE;}
        case "Object"->raw instanceof Map<?,?>?fields(field.path("fields"),object(raw),now):Missing.VALUE;
        default->Missing.VALUE;};}catch(Rejected badMoney){throw badMoney;}catch(RuntimeException invalidCast){return Missing.VALUE;}}
    private static Object get(Map<String,Object> map,String path){Object value=map;for(String part:path.split("\\.")){if(!(value instanceof Map<?,?> m)||!m.containsKey(part))return Missing.VALUE;value=m.get(part);}return value;}
    @SuppressWarnings("unchecked") private static void put(Map<String,Object> map,String path,Object value){String[] parts=path.split("\\.");Map<String,Object> parent=map;for(int i=0;i<parts.length-1;i++){Object next=parent.get(parts[i]);if(!(next instanceof Map<?,?>)){next=new LinkedHashMap<String,Object>();parent.put(parts[i],next);}parent=(Map<String,Object>)next;}parent.put(parts[parts.length-1],value);}
    private static Object jsonValue(Object raw){if(raw instanceof ObjectId id)return id.toHexString();if(raw instanceof Date date)return ISO.format(date.toInstant());if(raw instanceof Map<?,?> m){Map<String,Object> out=new LinkedHashMap<>();m.forEach((k,v)->out.put(String.valueOf(k),jsonValue(v)));return out;}if(raw instanceof List<?> list)return list.stream().map(EcommerceOrderModels::jsonValue).toList();return raw;}
    static Map<String,Object> object(Object raw){Map<String,Object> out=new LinkedHashMap<>();if(raw instanceof Map<?,?> m)m.forEach((k,v)->out.put(String.valueOf(k),v));return out;}
}
