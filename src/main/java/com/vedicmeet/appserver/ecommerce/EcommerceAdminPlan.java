package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Exact source normalizer defaults/branches; create/update validation differs intentionally. */
public final class EcommerceAdminPlan {
    /** The six catalog types of the 735a12d baseline; their collections must exist before any admin write. */
    public static final Set<String> CORE=Set.of("category","product","banner","offer","coupon","review");
    /** Node 554e0d9 added "section" (home sections) and "delivery" (delivery options). */
    public static final Set<String> WRITABLE=Set.of("category","product","banner","section","delivery","offer","coupon","review");private static final ObjectMapper JSON=new ObjectMapper();private EcommerceAdminPlan(){}
    public static void writable(String type){if(type==null||!WRITABLE.contains(type))throw new Rejected("INVALID_ECOMMERCE_TYPE");}
    static Object parse(Object value,Object fallback){if(value==null||"".equals(value))return fallback;if(value instanceof Map<?,?>||value instanceof List<?>)return value;try{return JSON.readValue(string(value),Object.class);}catch(Exception invalid){return fallback;}}
    static List<?> array(Object value){Object p=parse(value,value);if(p instanceof List<?> l)return l.stream().filter(EcommerceValues::truthy).toList();if(p instanceof String s)return Arrays.stream(s.split(",")).map(String::strip).filter(x->!x.isEmpty()).toList();return List.of();}
    static boolean bool(Object value,boolean fallback){return value==null||"".equals(value)?fallback:value instanceof Boolean b?b:"true".equalsIgnoreCase(string(value));}
    static Number num(Object value,double fallback){double n=number(value);return numeric(Double.isFinite(n)?n:fallback);}
    static String slug(Object raw){return string(raw).strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","-").replaceAll("(^-|-$)+","");}
    public static Map<String,Object> normalize(String type,Map<String,Object> i,Date now){writable(type);Document p=new Document();String title=string(first(i.get("title"))).strip();switch(type){
        case "category"->{p.append("title",title).append("slug",slug(first(i.get("slug"),title)));for(String k:List.of("description","icon"))p.put(k,first(i.get(k)));p.put("sortOrder",num(i.get("sortOrder"),0));}
        case "product"->{p.append("title",title).append("slug",slug(first(i.get("slug"),title)));for(String k:List.of("sku","shortDescription","description"))p.put(k,first(i.get(k)));if(i.containsKey("categoryId"))p.put("categoryId",i.get("categoryId"));for(String k:List.of("price","compareAtPrice","androidPrice","androidCompareAtPrice","iosPrice","iosCompareAtPrice","gstPercent","stock","sortOrder"))p.put(k,num(i.get(k),0));p.put("addons",parse(i.get("addons"),List.of()));p.put("tags",array(i.get("tags")));p.put("userScope",first(i.get("userScope"),"ALL_USERS"));p.put("userIds","SPECIFIC_USERS".equals(i.get("userScope"))?array(i.get("userIds")):List.of());p.put("isFeatured",bool(i.get("isFeatured"),false));}
        case "banner"->{for(String k:List.of("title","subtitle","ctaText","ctaLink"))p.put(k,first(i.get(k)));for(String k:List.of("productId","categoryId"))p.put(k,truthy(i.get(k))?i.get(k):null);for(String k:List.of("startsAt","endsAt"))p.put(k,truthy(i.get(k))?EcommerceAdminModels.dateValue(i.get(k)):null);p.put("sortOrder",num(i.get("sortOrder"),0));}
        case "offer","coupon"->{for(String k:List.of("title","description"))p.put(k,first(i.get(k)));p.put("scope",first(i.get("scope"),"ALL_PRODUCTS"));for(String k:List.of("productIds","categoryIds","userIds"))p.put(k,array(i.get(k)));if(i.containsKey("discountType"))p.put("discountType",i.get("discountType"));for(String k:List.of("discountValue","maxDiscountAmount"))p.put(k,num(i.get(k),0));p.put("userScope",first(i.get("userScope"),"ALL_USERS"));for(String k:List.of("startsAt","endsAt"))p.put(k,truthy(i.get(k))?EcommerceAdminModels.dateValue(i.get(k)):null);for(String k:List.of("priority","minOrderAmount","usageLimit"))if(i.containsKey(k))p.put(k,num(i.get(k),0));if("coupon".equals(type)){String scope="ALL_CONSULTANTS".equals(i.get("consultantScope"))?"NO_CONSULTANT":string(first(i.get("consultantScope"),"NO_CONSULTANT"));boolean specific="SPECIFIC_CONSULTANTS".equals(scope);p.put("code",string(first(i.get("code"))).strip().toUpperCase(Locale.ROOT));p.put("consultantScope",scope);p.put("consultantIds",specific?array(i.get("consultantIds")):List.of());p.put("consultantShareType",specific?first(i.get("consultantShareType"),"NONE"):"NONE");p.put("consultantShareValue",specific?num(i.get("consultantShareValue"),0):0);p.put("consultantShareOn",first(i.get("consultantShareOn"),"TOTAL_PRICE"));p.put("minConsultationMinutes",specific?numeric(Math.max(0,i.containsKey("minConsultationMinutes")?num(i.get("minConsultationMinutes"),25).doubleValue():25)):0);}}
        case "delivery"->{p.put("title",title);p.put("subtitle",string(first(i.get("subtitle"))).strip());p.put("price",numeric(Math.max(0,num(i.get("price"),0).doubleValue())));p.put("sortOrder",num(i.get("sortOrder"),0));}
        case "section"->{p.put("title",title);p.put("subtitle",string(first(i.get("subtitle"))).strip());p.put("layout","RANKED".equals(string(first(i.get("layout"),"POPULAR")).toUpperCase(Locale.ROOT))?"RANKED":"POPULAR");p.put("productIds",array(i.get("productIds")).stream().filter(v->id(v)!=null).toList());p.put("sortOrder",num(i.get("sortOrder"),0));}
        case "review"->{if(i.containsKey("productId"))p.put("productId",i.get("productId"));p.put("reviewerName",string(first(i.get("reviewerName"))).strip());for(String k:List.of("reviewerLocation","title","comment"))p.put(k,first(i.get(k)));p.put("rating",numeric(Math.max(1,Math.min(5,i.containsKey("rating")?num(i.get("rating"),5).doubleValue():5))));p.put("isVerifiedBuyer",bool(i.get("isVerifiedBuyer"),true));p.put("reviewDate",truthy(i.get("reviewDate"))?EcommerceAdminModels.dateValue(i.get("reviewDate")):now);p.put("sortOrder",num(i.get("sortOrder"),0));}
    }p.put("status",bool(i.get("status"),true));return p;}
    public record Page(String type,Document query,Document sort,int skip,int limit){}
    public static Page page(Map<String,Object> input){String type=string(first(input.get("type")));if(!WRITABLE.contains(type)&&!List.of("order","tracking").contains(type))throw new Rejected("INVALID_ECOMMERCE_TYPE");EcommerceAdminModels.definition("tracking".equals(type)?"event":type);int page=EcommerceHistoryService.integer(input.get("page"),1),limit=EcommerceHistoryService.integer(input.get("limit"),10);long skip=(long)(page-1)*limit;if(limit>500||skip>10_000_000)throw new Rejected("INVALID_ORDER_PAGINATION");Document q=new Document();if(!List.of("order","tracking").contains(type))q.put("isDeleted",false);if(!"tracking".equals(type)&&input.containsKey("status")&&!"".equals(input.get("status")))q.put("status",bool(input.get("status"),false));String search=string(first(input.get("search")));if(search.length()>256)throw new Rejected("INVALID_CATALOG_SEARCH");if(!search.isEmpty()){List<String> keys="tracking".equals(type)?List.of("eventType","screen","cartItemId","deviceId","platform"):List.of("title","code","slug","sku","orderNo","eventType","screen");q.put("$or",keys.stream().map(k->new Document(k,new Document("$regex",search).append("$options","i"))).toList());}String filter="product".equals(type)?"categoryId":"review".equals(type)?"productId":null;if(filter!=null&&truthy(input.get(filter))){var oid=id(input.get(filter));if(oid==null)throw new Rejected("INVALID_CATALOG_REFERENCE");q.put(filter,oid);}String sort=string(input.getOrDefault("sortBy","createdAt"));if(sort.isEmpty()||sort.startsWith("$")||sort.indexOf('\0')>=0||!EcommerceAdminModels.projection("tracking".equals(type)?"event":type).containsKey(sort))throw new Rejected("INVALID_CATALOG_SORT");return new Page(type,q,new Document(sort,"asc".equals(input.get("sortOrder"))?1:-1),(int)skip,limit);}
    public static List<Document> trackingPipeline(Page p,boolean count){
        List<Document> pipe=new ArrayList<>();
        pipe.add(new Document("$match",p.query()));
        pipe.add(new Document("$sort",new Document("createdAt",-1)));
        Document device=new Document("$concat",List.of("device:",new Document("$ifNull",List.of("$deviceId","unknown"))));
        Document key=new Document("$cond",List.of(new Document("$ne",Arrays.asList("$userId",null)),new Document("$toString","$userId"),device));
        Document group=new Document("_id",key);
        for(String k:List.of("userId","deviceId","platform"))group.put(k,new Document("$first","$"+k));
        group.put("latestActivityAt",new Document("$first","$createdAt"));
        group.put("firstActivityAt",new Document("$last","$createdAt"));
        group.put("latestEventType",new Document("$first","$eventType"));
        group.put("latestScreen",new Document("$first","$screen"));
        group.put("totalEvents",new Document("$sum",1));
        pipe.add(new Document("$group",group));pipe.add(new Document("$sort",new Document("latestActivityAt",-1)));
        if(count)pipe.add(new Document("$count","total"));else{pipe.add(new Document("$skip",p.skip()));pipe.add(new Document("$limit",p.limit()));}
        return pipe;
    }
}
