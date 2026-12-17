package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Auditable schema-owned public DTOs, driven by pinned descriptors, not arbitrary Mongo fields. */
public final class EcommerceCatalogModels {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final JsonNode ROOT=load("catalog"),CART=load("cart");private static final DateTimeFormatter ISO=new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private static JsonNode load(String name){try(var in=EcommerceCatalogModels.class.getResourceAsStream("/ecommerce-"+name+"-models-735a12d.json")){JsonNode root=JSON.readTree(in);if(!"735a12d3fe1001453d4e97cc58448fa77a7cd2f1".equals(root.path("sourceCommit").asText()))throw new IllegalStateException("Catalog schema source mismatch");return root;}catch(Exception bad){throw new ExceptionInInitializerError(bad);}}
    private enum Missing{VALUE}
    private final String media;
    public EcommerceCatalogModels(String media){this.media=media==null?"":media;}
    public static String collection(String model){return definition(model).path("collection").asText();}
    public static Document projection(String model){Document fields=new Document();definition(model).path("fields").forEach(f->fields.put(f.path("name").asText(),1));return fields;}
    private static JsonNode definition(String model){JsonNode value=ROOT.path("models").get(model);if(value==null)value=CART.path("models").get(model);if(value==null)throw new IllegalArgumentException("Unknown catalog model");return value;}
    public Map<String,Object> render(String model,Map<String,Object> raw,Date now,boolean selected){Map<String,Object> out=fields(definition(model).path("fields"),raw,now,selected);
        if(definition(model).path("virtuals").asBoolean()){
            if(List.of("category","banner").contains(model))out.put("imageUrl",truthy(out.get("image"))?media+string(out.get("image")):"");
            if(List.of("product","review").contains(model))out.put("imageUrls",list(out.get("images")).stream().map(v->media+string(v)).toList());
            if(model.equals("product")){List<?> images=list(out.get("images"));out.put("primaryImageUrl",!images.isEmpty()&&truthy(images.get(0))?media+string(images.get(0)):"");}
            out.put("id",out.get("_id"));
        }return out;
    }
    private Map<String,Object> fields(JsonNode descriptors,Map<String,Object> raw,Date now,boolean selected){Map<String,Object> out=new LinkedHashMap<>();for(JsonNode f:descriptors){String name=f.path("name").asText();Object value=Missing.VALUE;
            if(raw.containsKey(name))value=cast(f,raw.get(name),now);else if(!selected&&f.has("default"))value=JSON.convertValue(f.get("default"),Object.class);else if(!selected&&f.path("defaultKind").asText().equals("NOW"))value=ISO.format(now.toInstant());
            if(value!=Missing.VALUE)out.put(name,value);
        }return out;}
    private Object cast(JsonNode field,Object value,Date now){if(value==null)return null;String type=field.path("type").asText();try{return switch(type){
            case "String"->value instanceof String||value instanceof Number||value instanceof Boolean?string(value):Missing.VALUE;
            case "Number"->{if(value instanceof List<?>||value instanceof Map<?,?>)yield Missing.VALUE;if(value instanceof String s&&s.isEmpty())yield null;double n=number(value);yield Double.isNaN(n)?Missing.VALUE:numeric(n);}
            case "Boolean"->{if(value instanceof Number n){if(n.doubleValue()==1)yield true;if(n.doubleValue()==0)yield false;}if(List.of(true,1,"true","1","yes").contains(value))yield true;if(List.of(false,0,"false","0","no").contains(value))yield false;yield Missing.VALUE;}
            case "ObjectId"->{var id=id(value);yield id==null?Missing.VALUE:id.toHexString();}
            case "Date"->ISO.format(date(value).toInstant());
            case "Array"->{List<?> values=value instanceof List<?> l?l:List.of(value);List<Object> result=new ArrayList<>();boolean valid=true;for(Object item:values){Object cast=cast(field.path("element"),item,now);if(cast==Missing.VALUE){valid=false;break;}result.add(cast);}yield valid?result:Missing.VALUE;}
            case "Object"->{if(!(value instanceof Map<?,?> map))yield Missing.VALUE;Map<String,Object> raw=new LinkedHashMap<>();map.forEach((k,v)->raw.put(String.valueOf(k),v));yield fields(field.path("fields"),raw,now,false);}
            default->Missing.VALUE;
        };}catch(EcommerceValues.Rejected invalidPrice){throw invalidPrice;}catch(RuntimeException invalidCast){return Missing.VALUE;}}
}
