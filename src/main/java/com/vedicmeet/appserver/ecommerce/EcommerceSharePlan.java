package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Source share branches and ledger shapes. No repository or transport side effects. */
public final class EcommerceSharePlan {
    public static final String VERSION="javaEcommerceFinanceVersion",GENERATION="javaEcommerceCreditGeneration";
    public enum Action { NONE, CREDIT, REVERSE, RELEASE_HOLD }
    private EcommerceSharePlan(){}

    public static boolean failed(Document order){return List.of("CANCELLED","RETURNED","RTO").contains(upper(order.get("orderStatus")));}
    public static boolean paid(Document order){return "PAID".equals(upper(order.get("paymentStatus")))&&!failed(order);}
    private static String upper(Object value){return string(first(value)).toUpperCase(Locale.ROOT);}
    public static double coins(Document order){double raw=number(first(order.get("consultantShareAmount"),0));if(!Double.isFinite(raw)||Math.abs(raw)>9_000_000_000_000d)throw review();return Math.floor(raw+0.5);}
    public static Action action(Document order){
        if(id(order.get("consultantId"))==null||coins(order)<=0)return Action.NONE;
        boolean credited=flag(order.get("consultantShareCredited"));
        if(failed(order))return credited?Action.REVERSE:flag(order.get("consultantShareHeld"))?Action.RELEASE_HOLD:Action.NONE;
        return paid(order)&&!credited?Action.CREDIT:Action.NONE;
    }
    static boolean flag(Object raw){if(raw==null)return false;if(List.of(true,1,"true","1","yes").contains(raw))return true;if(List.of(false,0,"false","0","no").contains(raw))return false;if(raw instanceof Number n&&(n.doubleValue()==0||n.doubleValue()==1))return n.doubleValue()==1;throw review();}
    public static long generation(Document order){Object raw=order.get(GENERATION);if(raw==null)return 0;double value=number(raw);if(!Double.isFinite(value)||value<0||value!=Math.rint(value)||value>=9_000_000_000_000d)throw review();return (long)value;}
    public static Document changes(Document order,Action action,Date now){
        Document fields=new Document("consultantShareHeld",false).append("updatedAt",now);
        if(action==Action.CREDIT)fields.append("consultantShareCredited",true).append("consultantShareCreditedAt",now).append(GENERATION,generation(order)+1);
        else fields.append("consultantShareReleasedAt",now);
        if(action==Action.REVERSE)fields.append("consultantShareCredited",false);
        return fields;
    }
    public static Document ledger(Document order,Action action,ObjectId ledgerId,Date now){
        Document result=EcommerceWalletPlan.commission(order,ledgerId,coins(order),now);
        if(action==Action.REVERSE){result.put("transactionType",1);result.put("walletDeductReason",("Ecommerce order "+string(first(order.get("orderStatus"),"cancelled"))+" "+string(first(order.get("orderNo")))).strip());((Document)result.get("meta")).put("source","ecommerce_coupon_cancel");}
        return result;
    }
    /** Reject contradictory old evidence; do not infer that a historical wallet write completed. */
    public static void evidence(Document order,Action action,List<Document> rows){
        if(rows.size()>500)throw review();double net=0;int count=0;
        for(Document row:rows){
            Map<String,Object> meta=EcommerceCartEngine.object(row.get("meta"));double value=number(row.get("coins")),type=number(row.get("transactionType"));
            if(!"cons".equals(row.get("userType"))||!"ecommerce_coupon".equals(row.get("transactionFor"))||row.get("userId")!=null||flag(row.get("isConsTransfer"))||!Objects.equals(id(row.get("consultantId")),id(order.get("consultantId")))||!Objects.equals(id(meta.get("orderId")),id(order.get("_id")))||!Objects.equals(id(meta.get("userId")),id(order.get("userId")))||!Objects.equals(id(meta.get("couponId")),id(order.get("couponId")))||!Objects.equals(meta.get("orderNo"),order.get("orderNo"))||!Objects.equals(meta.get("couponCode"),order.get("couponCode"))||!Double.isFinite(value)||value<=0||value!=Math.rint(value)||value>9_000_000_000_000d||!(type==0||type==1)||!Objects.equals(meta.get("source"),type==0?"ecommerce_coupon":"ecommerce_coupon_cancel"))throw review();
            net+=type==0?value:-value;count+=type==0?1:-1;
        }
        if(action==Action.CREDIT&&(net!=0||count!=0)||action==Action.REVERSE&&(net!=coins(order)||count!=1))throw review();
    }
    static Rejected review(){return new Rejected("ECOMMERCE_SHARE_FINANCIAL_REVIEW_REQUIRED");}
}
