package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.*;

/** Source wallet arithmetic/ledger payloads, never public payment proof. */
public final class EcommerceWalletPlan {
    private EcommerceWalletPlan(){}
    public static double coins(Object raw){double value=number(first(raw,0));if(!Double.isFinite(value)||Math.abs(value)>9_000_000_000_000d)throw new Rejected("INVALID_WALLET_AMOUNT");return Math.floor(value*100+0.5)/100;}
    public static double amount(Map<String,Object> summary){double value=coins(summary.get("total"));if(value<=0)throw new Rejected("INVALID_PAYMENT_AMOUNT");return value;}
    public static final class Insufficient extends IllegalArgumentException {
        private final Map<String,Object> result;
        public Insufficient(double balance,double amount){super("INSUFFICIENT_WALLET_BALANCE");result=map("errorCode",getMessage(),"walletBalance",numeric(coins(balance)),"requiredAmount",numeric(coins(amount)),"shortfall",numeric(coins(Math.max(0,amount-balance))));}
        public Map<String,Object> result(){return result;}
    }
    public static String merchant(ObjectId user,Date now){return "ECOM-WALLET-"+now.getTime()+"-"+user.toHexString().substring(18);}
    public static Document debit(ObjectId user,ObjectId ledger,ObjectId order,String no,String merchant,Object cart,double amount,Date now){
        return base(ledger,now).append("userId",user).append("userType","user").append("transactionFor","ecommerce").append("coins",numeric(amount)).append("transactionType",1).append("walletDeductReason","Store order "+no)
            .append("meta",new Document("source","ecommerce_wallet_debit").append("orderNo",no).append("merchantOrderId",merchant).append("amount",numeric(amount)).append("cartId",cart).append("orderId",order));}
    public static Document commission(Document order,ObjectId ledger,double coins,Date now){return base(ledger,now).append("consultantId",order.get("consultantId")).append("userId",null).append("userType","cons").append("transactionFor","ecommerce_coupon").append("coins",numeric(coins)).append("transactionType",0).append("isConsTransfer",false).append("meta",new Document("source","ecommerce_coupon").append("orderId",order.get("_id")).append("orderNo",order.get("orderNo")).append("couponId",order.get("couponId")).append("couponCode",order.get("couponCode")).append("userId",order.get("userId")));}
    private static Document base(ObjectId id,Date now){return new Document("_id",id).append("createdAt",now).append("updatedAt",now).append("__v",0);}
    public static Document notification(Document order,double coins,Date now){String no=string(first(order.get("orderNo"))),code=string(first(order.get("couponCode"))),value=string(numeric(coins));
        Document notice=new Document("_id",order.get("_id")).append("orderId",order.get("_id")).append("consultantId",order.get("consultantId")).append("title","Coupon earning credited").append("message",("You earned "+value+" coins from ecommerce coupon "+code).strip()).append("data",new Document("screen","Wallet").append("orderId",string(order.get("_id"))).append("orderNo",no).append("couponCode",code).append("coins",value).append("source","ecommerce_coupon")).append("status","PENDING").append("attempts",0).append("sent",List.of()).append("nextAttemptAt",now).append("createdAt",now).append("updatedAt",now);if(order.get(EcommerceSharePlan.GENERATION) instanceof Number generation)notice.put("creditGeneration",generation.longValue());return notice;}
}
