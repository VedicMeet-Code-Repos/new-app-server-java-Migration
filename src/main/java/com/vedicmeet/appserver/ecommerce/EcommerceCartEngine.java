package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Cached Node cart/quote arithmetic. Repository calls MUST run within its owning transaction. */
@Component
public class EcommerceCartEngine {
    public record Actor(ObjectId id,String role){}
    public interface Data {
        Document cart(Actor actor,Date now);
        void save(Document cart,Date now);
        Map<ObjectId,Map<String,Object>> products(Set<ObjectId> ids,Date now);
        List<Map<String,Object>> offers(Date now);
        /** Returns the BEFORE snapshot after taking a transactional coupon write fence. */
        Document coupon(String code,Date now);
        long syncUsage(Document coupon,Date now);
        List<Document> seconds(ObjectId user,List<ObjectId> consultants);
        void event(Actor actor,Map<String,Object> event,Date now);
        default ObjectId newId(){return new ObjectId();}
    }
    private static final ObjectMapper JSON=new ObjectMapper();
    private final EcommerceCatalogModels models;
    @Autowired public EcommerceCartEngine(AppConstants constants){this(new EcommerceCatalogModels(constants.mediaUrl));}
    EcommerceCartEngine(EcommerceCatalogModels models){this.models=models;}

    public Map<String,Object> execute(String operation,Map<String,Object> input,Actor actor,Date now,Data data){
        if("quote".equals(operation))return quote(input,actor==null?null:actor.id(),now,data);
        if(actor==null||actor.id()==null)throw new Rejected("USER_NOT_FOUND");
        Document cart=data.cart(actor,now);List<Document> items=documents(cart.get("items"));
        if(items.size()>100)throw new Rejected("CART_ITEM_LIMIT_REVIEW");for(Document item:items)item.put("addons",storedAddons(addons(item.get("addons"))));cart.put("items",items);
        if("checkout-summary".equals(operation))return summary(cart,actor.id(),input.get("platform"),now,data,true);
        if("payment-summary".equals(operation))return summary(cart,actor.id(),input.get("platform"),now,data,true,Boolean.TRUE.equals(input.get("ignoreCouponUsageLimit")));
        if("clear".equals(operation)){items.clear();cart.put("couponCode","");cart.put("couponId",null);data.save(cart,now);}
        else if("add".equals(operation)){
            ObjectId pid=id(input.get("productId"));if(pid==null)throw new Rejected("PRODUCT_NOT_FOUND");
            Map<String,Object> p=data.products(Set.of(pid),now).get(pid);
            if(p==null||!EcommerceCatalogPricing.visible(p,actor.id().toHexString()))throw new Rejected("PRODUCT_NOT_FOUND");
            double quantity=quantity(input.get("quantity"));List<Map<String,Object>> addons=addons(input.get("addons"));
            String key=addonKey(addons),code=code(input.get("couponCode"));if(!code.isEmpty())cart.put("couponCode",code);
            Document found=null;for(Document item:items)if(pid.equals(id(item.get("productId")))&&key.equals(addonKey(addons(item.get("addons"))))){found=item;break;}
            if(found==null){if(items.size()>=100)throw new Rejected("CART_ITEM_LIMIT_REVIEW");items.add(new Document("_id",data.newId()).append("productId",pid).append("quantity",numeric(quantity)).append("addons",storedAddons(addons)).append("priceSnapshot",p.getOrDefault("price",0)).append("finalPriceSnapshot",p.getOrDefault("price",0)));}
            else found.put("quantity",numeric(checkedQuantity(finite(found.get("quantity"),1)+quantity)));
            data.save(cart,now);data.event(actor,event("cart_add",first(input.get("screen"),"product_detail"),pid,null,map("quantity",numeric(quantity),"addons",addons)),now);
        }else if("update".equals(operation)||"remove".equals(operation)){
            ObjectId itemId=id(input.get("cartItemId"));Document found=items.stream().filter(i->Objects.equals(id(i.get("_id")),itemId)&&itemId!=null).findFirst().orElseThrow(()->new Rejected("CART_ITEM_NOT_FOUND"));
            if("update".equals(operation))found.put("quantity",numeric(quantity(input.get("quantity"))));else items.remove(found);
            data.save(cart,now);data.event(actor,event("cart_"+operation,first(input.get("screen"),"cart"),id(found.get("productId")),input.get("cartItemId"),"update".equals(operation)?map("quantity",found.get("quantity")):null),now);
        }else if(!"summary".equals(operation))throw new IllegalArgumentException("Unknown cart operation");
        return summary(cart,actor.id(),input.get("platform"),now,data);
    }

    Map<String,Object> summary(Document cart,ObjectId actor,Object rawPlatform,Date now,Data data){
        return summary(cart,actor,rawPlatform,now,data,false);
    }
    Map<String,Object> summary(Document cart,ObjectId actor,Object rawPlatform,Date now,Data data,boolean strictCoupon){
        return summary(cart,actor,rawPlatform,now,data,strictCoupon,false);
    }
    Map<String,Object> summary(Document cart,ObjectId actor,Object rawPlatform,Date now,Data data,boolean strictCoupon,boolean ownReservation){
        String platform=platform(rawPlatform);List<Document> stored=documents(cart.get("items"));Set<ObjectId> ids=new LinkedHashSet<>();for(Document item:stored){ObjectId id=id(item.get("productId"));if(id!=null)ids.add(id);}
        Map<ObjectId,Map<String,Object>> products=data.products(ids,now);List<Map<String,Object>> offers=data.offers(now),items=new ArrayList<>();double subtotal=0,gstTotal=0;
        for(Document item:stored){Map<String,Object> raw=products.get(id(item.get("productId")));if(raw==null||!truthy(raw.get("status"))||truthy(raw.get("isDeleted"))||!EcommerceCatalogPricing.visible(raw,actor.toHexString()))continue;
            Map<String,Object> p=EcommerceCatalogPricing.apply(raw,offers,actor.toHexString(),platform);double qty=quantity(item.get("quantity"));List<Map<String,Object>> addons=addons(item.get("addons"));double addon=sum(addons,"price"),normal=number(first(p.get("price"),0)),market=number(first(p.get("compareAtPrice"),normal)),fin=number(first(p.get("finalPrice"),normal)),gst=Math.max(0,number(first(p.get("gstPercent"),0)));
            double taxable=(fin+addon)*qty,taxableMarket=(market+addon)*qty,taxableNormal=(normal+addon)*qty,tax=round(taxable*gst/100),line=taxable+tax,marketLine=taxableMarket+round(taxableMarket*gst/100),normalLine=taxableNormal+round(taxableNormal*gst/100);subtotal+=line;gstTotal+=tax;
            Object category=p.get("categoryId");Object title=category instanceof Map<?,?> m?first(m.get("title")):"";Object image=first(p.get("primaryImageUrl"),list(p.get("imageUrls")).isEmpty()?"":list(p.get("imageUrls")).get(0));
            items.add(map("cartItemId",string(item.get("_id")),"productId",p.get("_id"),"title",p.get("title"),"imageUrl",image,"category",title,"quantity",numeric(qty),"marketPrice",numeric(market),"normalPrice",numeric(normal),"price",numeric(normal),"pricingPlatform",first(p.get("pricingPlatform"),platform),"finalPrice",numeric(fin),"offer",p.get("offer"),"addons",addons,"addonTotal",numeric(addon),"gstPercent",numeric(gst),"gstAmount",numeric(tax),"taxableLineTotal",numeric(taxable),"marketUnitPrice",numeric(market+addon),"normalUnitPrice",numeric(normal+addon),"unitPrice",numeric(fin+addon),"marketLineTotal",numeric(marketLine),"normalLineTotal",numeric(normalLine),"offerDiscountAmount",numeric(Math.max(0,taxableNormal-taxable)),"lineTotal",numeric(line)));
        }
        String originalCode=code(cart.get("couponCode"));double discount=0,share=0;Map<String,Object> coupon=null;Object consultant=null;
        if(!originalCode.isEmpty()&&!items.isEmpty()){
            try{var quoted=quote(map("code",originalCode,"items",items.stream().map(i->map("productId",i.get("productId"),"quantity",i.get("quantity"),"addons",i.get("addons"))).toList(),"platform",platform,"ignoreUsageLimit",ownReservation),actor,now,data);
                discount=number(quoted.get("discountAmount"));share=number(quoted.get("consultantShareAmount"));consultant=quoted.get("consultantId");coupon=object(quoted.get("coupon"));cart.put("couponId",id(coupon.get("_id")));data.save(cart,now);
            }catch(Rejected businessOnly){if(strictCoupon)throw businessOnly;cart.put("couponCode","");cart.put("couponId",null);data.save(cart,now);}
        }
        double distributed=0;boolean distribute=discount>0&&subtotal>0;for(int i=0;i<items.size();i++){var item=items.get(i);double line=number(item.get("lineTotal")),allocation=0,payable=line;if(distribute){allocation=i==items.size()-1?Math.max(0,discount-distributed):round(discount*line/subtotal);distributed+=allocation;allocation=Math.min(line,allocation);payable=Math.max(0,line-allocation);}item.put("couponDiscountAmount",numeric(allocation));item.put("linePayable",numeric(payable));item.put("totalSaved",numeric(Math.max(0,number(item.get("marketLineTotal"))-payable)));}
        double total=Math.max(0,subtotal-discount),market=sum(items,"marketLineTotal");
        return map("cartId",string(cart.get("_id")),"items",items,"marketSubtotal",numeric(market),"normalSubtotal",numeric(sum(items,"normalLineTotal")),"subtotal",numeric(subtotal),"withoutCouponTotal",numeric(subtotal),"withoutDiscountTotal",numeric(market),"offerDiscountAmount",numeric(sum(items,"offerDiscountAmount")),"gstTotal",numeric(gstTotal),"discountAmount",numeric(discount),"couponDiscountAmount",numeric(discount),"total",numeric(total),"payableAmount",numeric(total),"totalSaved",numeric(Math.max(0,market-total)),"pricingPlatform",platform,"couponCode",coupon==null?originalCode:first(coupon.get("code"),originalCode),"couponId",coupon==null?null:coupon.get("_id"),"coupon",coupon,"consultantId",consultant,"consultantShareAmount",numeric(share),"itemCount",numeric(sum(items,"quantity")));
    }

    Map<String,Object> quote(Map<String,Object> input,ObjectId actor,Date now,Data data){
        String code=code(input.get("code"));List<Document> items=documents(parseArray(input.get("items")));if(items.size()>100)throw new Rejected("CART_ITEM_LIMIT_REVIEW");
        Document raw=data.coupon(code,now);if(raw==null)throw new Rejected("INVALID_COUPON");Map<String,Object> coupon=models.render("coupon",raw,now,false);
        // Unknown reservedCount serializes in Node but has no direct schema getter. A quote is NOT a capacity reservation.
        if(raw.containsKey("reservedCount"))coupon.put("reservedCount",raw.get("reservedCount"));
        double limit=number(first(coupon.get("usageLimit"),0)),used=number(first(coupon.get("usedCount"),0));if(!truthy(input.get("ignoreUsageLimit"))&&limit>0){used=data.syncUsage(raw,now);if(used>=limit)throw new Rejected("COUPON_LIMIT_EXCEEDED");}
        List<ObjectId> consultantIds=list(coupon.get("consultantIds")).stream().filter(EcommerceValues::truthy).map(EcommerceValues::id).filter(Objects::nonNull).toList();Object consultant=null;String requested=string(first(input.get("consultantId")));boolean scoped="SPECIFIC_CONSULTANTS".equals(coupon.get("consultantScope"));
        if(scoped&&!consultantIds.isEmpty()){
            ObjectId requestedId=requested.isEmpty()?null:id(requested);if(!requested.isEmpty()&&!consultantIds.contains(requestedId))throw new Rejected("COUPON_NOT_VALID_FOR_CONSULTANT");consultant=(requestedId==null?consultantIds.get(0):requestedId).toHexString();
            double min=coupon.containsKey("minConsultationMinutes")?number(coupon.get("minConsultationMinutes")):Double.NaN;if(!Double.isFinite(min)||min<0)min=25;
            if(min>0){String message="This coupon can be used only after completing at least "+string(numeric(min))+" minutes of consultation with the consultant.";if(actor==null)throw new Rejected(message);double needed=min*60;List<Document> seconds=data.seconds(actor,requestedId==null?consultantIds:List.of(requestedId));if(seconds.stream().noneMatch(row->number(first(row.get("totalSeconds"),0))>=needed))throw new Rejected(message);}
        }
        if("SPECIFIC_USERS".equals(coupon.get("userScope"))&&(actor==null||list(coupon.get("userIds")).stream().noneMatch(v->actor.equals(id(v)))))throw new Rejected("COUPON_NOT_VALID_FOR_USER");
        Set<ObjectId> ids=new LinkedHashSet<>();for(Document i:items){ObjectId id=id(i.get("productId"));if(id!=null)ids.add(id);}var products=data.products(ids,now);var offers=data.offers(now);String platform=platform(first(input.get("platform"),input.get("appPlatform"),input.get("deviceType")));double subtotal=0,eligible=0;
        for(Document item:items){Map<String,Object> rawProduct=products.get(id(item.get("productId")));if(rawProduct==null||!EcommerceCatalogPricing.visible(rawProduct,actor==null?"":actor.toHexString()))continue;Map<String,Object> product=EcommerceCatalogPricing.apply(rawProduct,offers,actor==null?"":actor.toHexString(),platform);double addon=sum(addons(item.get("addons")),"price");double taxable=(number(first(product.get("finalPrice"),rawProduct.get("price"),0))+addon)*quantity(item.get("quantity")),gst=Math.max(0,number(first(product.get("gstPercent"),rawProduct.get("gstPercent"),0))),line=taxable+round(taxable*gst/100);subtotal+=line;
            String scope=string(coupon.get("scope"));if("ALL_PRODUCTS".equals(scope)||"PRODUCT".equals(scope)&&list(coupon.get("productIds")).stream().anyMatch(v->Objects.equals(id(v),id(product.get("_id"))))||"CATEGORY".equals(scope)&&list(coupon.get("categoryIds")).stream().anyMatch(v->Objects.equals(id(v),categoryId(product))))eligible+=line;
        }
        double minimum=number(first(coupon.get("minOrderAmount"),0));if(minimum>0&&subtotal<minimum)throw new Rejected("This coupon requires a minimum order of ₹"+string(numeric(minimum))+".");if(eligible<=0)throw new Rejected("This coupon is not applicable on the selected products.");
        double discount=discount(eligible,coupon),share=0;if(consultant!=null){double base="DISCOUNT_AMOUNT".equals(coupon.get("consultantShareOn"))?discount:subtotal,value=number(first(coupon.get("consultantShareValue"),0));if("PERCENTAGE".equals(coupon.get("consultantShareType")))share=Math.max(0,round(base*value/100));else if("FLAT".equals(coupon.get("consultantShareType")))share=Math.max(0,value);}
        return map("code",coupon.get("code"),"subtotal",numeric(subtotal),"eligibleAmount",numeric(eligible),"discountAmount",numeric(discount),"payableAmount",numeric(Math.max(0,subtotal-discount)),"consultantId",consultant,"consultantShareAmount",numeric(share),"coupon",coupon);
    }
    static double discount(double amount,Map<String,Object> rule){double raw="PERCENTAGE".equals(rule.get("discountType"))?amount*number(first(rule.get("discountValue"),0))/100:number(first(rule.get("discountValue"),0)),cap=number(first(rule.get("maxDiscountAmount"),0));return Math.max(0,Math.min(amount,round(cap>0?Math.min(raw,cap):raw)));}
    static double round(double value){return Math.floor(value+0.5);}
    static String code(Object value){return string(first(value)).strip().toUpperCase(Locale.ROOT);}
    static double finite(Object value,double fallback){double n=number(value);return Double.isFinite(n)?n:fallback;}
    static double quantity(Object value){return checkedQuantity(Math.max(1,finite(value,1)));}
    private static double checkedQuantity(double q){if(!Double.isFinite(q)||q<1||q>1_000_000)throw new Rejected("INVALID_CART_QUANTITY");return q;}
    static Object parseArray(Object value){if(value==null||"".equals(value))return List.of();if(value instanceof String text){try{return JSON.readValue(text,Object.class);}catch(Exception invalid){return List.of();}}return value;}
    static List<Document> documents(Object value){if(value==null)return new ArrayList<>();if(!(value instanceof List<?> list))throw new Rejected("INVALID_CART_ITEMS");List<Document> result=new ArrayList<>();for(Object v:list){if(!(v instanceof Map<?,?> m))throw new Rejected("INVALID_CART_ITEMS");Document row=new Document();m.forEach((k,x)->row.put(String.valueOf(k),x));result.add(row);}return result;}
    static List<Map<String,Object>> addons(Object value){Object array=parseArray(value);if(!(array instanceof List<?> list)||list.size()>50)throw new Rejected("INVALID_CART_ADDONS");List<Map<String,Object>> out=new ArrayList<>();for(Object v:list){Map<?,?> item=v instanceof Map<?,?> m?m:Map.of();Object title=first(item.get("title"));double price=finite(item.get("price"),0);if(truthy(title)||price!=0)out.add(map("title",title,"price",numeric(price)));}return out;}
    private static List<Map<String,Object>> storedAddons(List<Map<String,Object>> addons){List<Map<String,Object>> out=new ArrayList<>();for(var addon:addons){Object title=addon.get("title");if(!(title instanceof String||title instanceof Number||title instanceof Boolean))throw new Rejected("INVALID_CART_ADDONS");out.add(map("title",string(title),"price",addon.get("price")));}return out;}
    static String addonKey(List<Map<String,Object>> addons){try{return JSON.writeValueAsString(addons);}catch(Exception invalid){throw new Rejected("INVALID_CART_ADDONS");}}
    private static Map<String,Object> event(String type,Object screen,ObjectId product,Object item,Map<String,Object> meta){Map<String,Object> out=map("eventType",type,"screen",screen,"productId",product);if(item!=null)out.put("cartItemId",item);if(meta!=null)out.put("metadata",meta);return out;}
    static Map<String,Object> object(Object raw){Map<String,Object> out=new LinkedHashMap<>();if(raw instanceof Map<?,?> m)m.forEach((k,v)->out.put(String.valueOf(k),v));return out;}
    static Map<String,Object> map(Object... values){Map<String,Object> out=new LinkedHashMap<>();for(int i=0;i<values.length;i+=2)out.put((String)values[i],values[i+1]);return out;}
    private static double sum(List<Map<String,Object>> items,String key){double sum=0;for(var item:items)sum+=number(first(item.get(key),0));return sum;}
}
