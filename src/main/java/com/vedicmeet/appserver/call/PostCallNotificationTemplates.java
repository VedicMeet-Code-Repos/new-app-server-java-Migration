package com.vedicmeet.appserver.call;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/** Pinned userNotifcationTemplate exports; wallet pushes use the source's absent type. */
final class PostCallNotificationTemplates {
    record Notice(String title,String body,Map<String,Object> data,String type){}
    private PostCallNotificationTemplates(){}
    static Notice wallet(double coins,boolean added){
        if(!Double.isFinite(coins))throw new PostCallEvidence.ReviewRequired("POST_CALL_NOTICE_AMOUNT_INVALID");
        String amount;
        if(Math.abs(coins)>=1e21)amount=Double.toString(coins).replace("E","e+").replace("e+-","e-").replace(".0e","e");
        else {BigDecimal rounded=new BigDecimal(coins).setScale(2,RoundingMode.HALF_UP);amount=(coins<0&&rounded.signum()==0?"-":"")+rounded.toPlainString();}
        return new Notice("Vedic Meet",added?amount+" Coins have been added to your wallet.":" "+amount+" Coins have been deducted from your wallet.",Map.of("screen","MyWallet","coins",coins),null);
    }
    static Notice coupon(long completed,boolean second){
        if(completed!=1&&completed!=2)throw new IllegalArgumentException("POST_CALL_COUPON_COUNT_INVALID");
        String title=second?"20% Cashback on Next Recharge!":completed==1?"💬 Chat/Call ended?":"❤️ Loved your consultation?";
        String body=second?"Offer expires in 20 minutes⏰":completed==1?"Continue your session at just ₹5/min!":"Get 50% off on your next recharge-save for future consultations!";
        return new Notice(title,body,Map.of("screen","ConsultancyScreen","coupon","FIVEMIN"),"user");
    }
}
