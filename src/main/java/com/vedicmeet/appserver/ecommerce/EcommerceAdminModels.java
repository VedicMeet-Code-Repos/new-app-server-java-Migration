package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.time.*;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Native schema-owned BSON and public views. No arbitrary client field becomes a write. */
@Component
public class EcommerceAdminModels {
    private static final ObjectMapper JSON=new ObjectMapper();private static final JsonNode ROOT=load();private final String media;
    @Autowired public EcommerceAdminModels(AppConstants constants){this(constants.mediaUrl);}
    public EcommerceAdminModels(String media){this.media=media;}
    private static JsonNode load(){try(var in=EcommerceAdminModels.class.getResourceAsStream("/ecommerce-admin-models-735a12d.json")){JsonNode r=JSON.readTree(in);if(!"735a12d3fe1001453d4e97cc58448fa77a7cd2f1".equals(r.path("sourceCommit").asText()))throw new IllegalStateException();com.fasterxml.jackson.databind.node.ObjectNode models=((com.fasterxml.jackson.databind.node.ObjectNode)r.path("models")).deepCopy();try(var extra=EcommerceAdminModels.class.getResourceAsStream("/ecommerce-admin-models-554e0d9.json")){models.setAll((com.fasterxml.jackson.databind.node.ObjectNode)JSON.readTree(extra).path("models"));}return models;}catch(Exception bad){throw new ExceptionInInitializerError(bad);}}
    public static JsonNode definition(String type){JsonNode d=ROOT.get(type);if(d==null)throw new Rejected("INVALID_ECOMMERCE_TYPE");return d;}
    public static String collection(String type){return definition(type).path("collection").asText();}
    public static Document projection(String type){Document result=new Document();definition(type).path("fields").forEach(f->result.put(f.path("name").asText(),1));return result;}
    public Document create(String type,Map<String,Object> input,ObjectId id,Date now){Map<String,Object> values=new LinkedHashMap<>(input);values.put("_id",id);values.put("createdAt",now);values.put("updatedAt",now);values.put("__v",0);List<String> errors=new ArrayList<>();Document row=fields(definition(type).path("fields"),values,now,true,true,true,"",errors);if(!errors.isEmpty())throw new Rejected(collection(type)+" validation failed: "+String.join(", ",errors));return row;}
    public Document update(String type,Map<String,Object> input,Date now){return fields(definition(type).path("fields"),input,now,false,false,true,"",new ArrayList<>());}
    /** Native schema hydration without write setters; also used by isolated JSON reference seams. */
    Document hydrate(String type,Map<String,Object> input,Date now){return fields(definition(type).path("fields"),input,now,false,false,false,"",new ArrayList<>());}
    /** Mongoose applies defaults to selected paths,not to the excluded remainder of a populated document. */
    Map<String,Object> selected(String type,Map<String,Object> raw,String selected,Date now){Set<String> paths=new HashSet<>(Arrays.asList(selected.split(" ")));paths.add("_id");Map<String,Object> values=new LinkedHashMap<>();for(JsonNode f:definition(type).path("fields")){String key=f.path("name").asText();if(!paths.contains(key))continue;if(raw.containsKey(key))values.put(key,raw.get(key));else if(f.has("default"))values.put(key,JSON.convertValue(f.get("default"),Object.class));else if(f.has("defaultKind")){String d=f.get("defaultKind").asText();if("ARRAY".equals(d))values.put(key,List.of());else if("NOW".equals(d))values.put(key,now);else if("MIXED".equals(d))values.put(key,new Document());}}return render(type,values,now,true);}
    private Document fields(JsonNode descriptors,Map<String,Object> input,Date now,boolean defaults,boolean validate,boolean setters,String prefix,List<String> errors){Document out=new Document();for(JsonNode f:descriptors){String key=f.path("name").asText();Object value=null;boolean present=input.containsKey(key);if(present)value=cast(f,input.get(key),now,validate,setters,prefix+key,errors);else if(defaults&&f.has("default")){value=JSON.convertValue(f.get("default"),Object.class);present=true;}else if(defaults&&f.has("defaultKind")){value=switch(f.get("defaultKind").asText()){case "NOW"->now;case "AUTO_ID"->new ObjectId();case "ARRAY"->new ArrayList<>();default->new Document();};present=true;}
        if(validate){if(f.path("required").asBoolean()&&(!present||value==null||"".equals(value)))errors.add(prefix+key+": Path `"+key+"` is required.");else if(value!=null){if(f.has("enum")&&!contains(f.get("enum"),value))errors.add(prefix+key+": `"+string(value)+"` is not a valid enum value for path `"+key+"`.");if(value instanceof Number n){if(f.has("min")&&n.doubleValue()<f.get("min").asDouble())errors.add(prefix+key+": Path `"+key+"` ("+string(value)+") is less than minimum allowed value ("+f.get("min")+").");if(f.has("max")&&n.doubleValue()>f.get("max").asDouble())errors.add(prefix+key+": Path `"+key+"` ("+string(value)+") is more than maximum allowed value ("+f.get("max")+").");}}}if(present)out.put(key,value);}return out;}
    private static boolean contains(JsonNode list,Object v){for(JsonNode x:list)if(Objects.equals(x.asText(),string(v)))return true;return false;}
    private Object cast(JsonNode f,Object raw,Date now,boolean validate,boolean setters,String path,List<String> errors){if(raw==null)return null;return switch(f.path("type").asText()){
        case "String"->{if(raw instanceof Map<?,?>||raw instanceof List<?>)throw new Rejected("INVALID_CATALOG_FIELD_"+path);String s=string(raw);if(setters&&f.path("trim").asBoolean())s=s.strip();if(setters&&f.path("lowercase").asBoolean())s=s.toLowerCase(Locale.ROOT);if(setters&&f.path("uppercase").asBoolean())s=s.toUpperCase(Locale.ROOT);yield s;}
        case "ObjectId"->{ObjectId oid=id(raw);if(oid==null)throw new Rejected("INVALID_CATALOG_FIELD_"+path);yield oid;}
        case "Number"->{if("".equals(raw))yield null;double n=number(raw);if(!Double.isFinite(n))throw new Rejected("INVALID_CATALOG_FIELD_"+path);yield numeric(n);}
        case "Boolean"->{if(List.of(true,1,"true","1","yes").contains(raw))yield true;if(List.of(false,0,"false","0","no").contains(raw))yield false;throw new Rejected("INVALID_CATALOG_FIELD_"+path);}
        case "Date"->dateValue(raw);
        case "Mixed"->EcommerceOnlinePlan.deep(raw);
        case "Object"->{if(!(raw instanceof Map<?,?>))throw new Rejected("INVALID_CATALOG_FIELD_"+path);yield fields(f.path("fields"),EcommerceOrderModels.object(raw),now,true,validate,setters,path+".",errors);}
        case "Array"->{List<?> source=raw instanceof List<?> l?l:List.of(raw);List<Object> result=new ArrayList<>();int i=0;for(Object item:source)result.add(cast(f.path("element"),item,now,validate,setters,path+"."+(i++),errors));yield result;}
        default->throw new Rejected("INVALID_CATALOG_FIELD_"+path);};}
    static Date dateValue(Object raw){if(raw==null||"".equals(raw))return null;if(raw instanceof Date d)return d;String s=string(raw);try{return Date.from(Instant.parse(s));}catch(RuntimeException bad){try{return Date.from(LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant());}catch(RuntimeException invalid){throw new Rejected("INVALID_CATALOG_DATE");}}}
    public Map<String,Object> render(String type,Map<String,Object> input,Date now,boolean selected){Document safe=fields(definition(type).path("fields"),input,now,!selected,false,false,"",new ArrayList<>());Map<String,Object> out=EcommerceOrderModels.object(publicValue(safe));if(definition(type).path("virtuals").asBoolean()){if(List.of("category","banner").contains(type))out.put("imageUrl",truthy(out.get("image"))?media+string(out.get("image")):"");if(List.of("product","review").contains(type))out.put("imageUrls",list(out.get("images")).stream().map(v->media+string(v)).toList());if("product".equals(type))out.put("primaryImageUrl",!list(out.get("images")).isEmpty()&&truthy(list(out.get("images")).get(0))?media+string(list(out.get("images")).get(0)):"");out.put("id",out.get("_id"));}return out;}
    static Object publicValue(Object value){if(value instanceof ObjectId id)return id.toHexString();if(value instanceof Date date)return new DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(date.toInstant());if(value instanceof Map<?,?> m){Map<String,Object> out=new LinkedHashMap<>();m.forEach((k,v)->{String key=string(k);if(!key.startsWith("javaEcommerce")&&!key.toLowerCase(Locale.ROOT).matches(".*(password|secret|token|credential).*"))out.put(key,publicValue(v));});return out;}if(value instanceof List<?> l)return l.stream().map(EcommerceAdminModels::publicValue).toList();return value;}
}
