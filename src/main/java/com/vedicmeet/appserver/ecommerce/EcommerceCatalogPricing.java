package com.vedicmeet.appserver.ecommerce;

import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Source display/offer calculation only. Not authority to debit a wallet or create an order. */
public final class EcommerceCatalogPricing {
    private EcommerceCatalogPricing(){}
    public static boolean visible(Map<String,Object> product,String actor){return !"SPECIFIC_USERS".equals(product.get("userScope"))||actor!=null&&!actor.isEmpty()&&list(product.get("userIds")).stream().anyMatch(id->string(id).equals(actor));}
    public static Map<String,Object> apply(Map<String,Object> product,List<Map<String,Object>> offers,String actor,Object inputPlatform){
        String platform=platform(inputPlatform);double base=number(first(product.get("price"),0)),compare=number(first(product.get("compareAtPrice"),0));String prefix=platform.equals("default")?"":platform;
        double special=prefix.isEmpty()?0:number(first(product.get(prefix+"Price"),0)),specialCompare=prefix.isEmpty()?0:number(first(product.get(prefix+"CompareAtPrice"),0)),price=special>0?special:base,compareAt=specialCompare>0?specialCompare:compare;
        Map<String,Object> best=null;double bestAmount=0;for(Map<String,Object> offer:offers){if(!matches(offer,product)||!visible(offer,actor))continue;double value=number(first(offer.get("discountValue"),0)),max=number(first(offer.get("maxDiscountAmount"),0));double raw="PERCENTAGE".equals(offer.get("discountType"))?price*value/100:value;double amount=Math.max(0,Math.min(price,Math.round(max>0?Math.min(raw,max):raw)));
            if(best==null||amount>bestAmount){bestAmount=amount;best=new LinkedHashMap<>();if(offer.containsKey("_id"))best.put("offerId",offer.get("_id"));for(String key:List.of("title","discountType","discountValue"))if(offer.containsKey(key))best.put(key,offer.get(key));best.put("discountAmount",numeric(amount));best.put("offerPrice",numeric(Math.max(0,price-amount)));if(offer.containsKey("endsAt"))best.put("endsAt",offer.get("endsAt"));}}
        Map<String,Object> out=new LinkedHashMap<>(product);out.put("price",numeric(price));out.put("compareAtPrice",numeric(compareAt));out.put("defaultPrice",numeric(base));out.put("defaultCompareAtPrice",numeric(compare));out.put("pricingPlatform",platform);out.put("offer",best);out.put("finalPrice",numeric(best==null?price:number(best.get("offerPrice"))));return out;
    }
    private static boolean matches(Map<String,Object> offer,Map<String,Object> product){String scope=string(offer.get("scope"));if(scope.equals("ALL_PRODUCTS"))return true;if(scope.equals("PRODUCT"))return list(offer.get("productIds")).stream().anyMatch(id->string(id).equals(string(product.get("_id"))));if(scope.equals("CATEGORY")){Object category=product.get("categoryId");String id=category instanceof Map<?,?> m?string(m.get("_id")):string(category);return list(offer.get("categoryIds")).stream().anyMatch(v->string(v).equals(id));}return false;}
}
