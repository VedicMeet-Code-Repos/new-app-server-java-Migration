package com.vedicmeet.appserver.payment;

import org.bson.Document;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/** Source receipt content, NOT a tax-policy correction. Never a wallet/settlement calculator. */
public final class PaymentReceiptPayloads {
    private PaymentReceiptPayloads() {}
    private static final String[] SMALL={"zero","one","two","three","four","five","six","seven","eight","nine","ten","eleven","twelve","thirteen","fourteen","fifteen","sixteen","seventeen","eighteen","nineteen"};
    private static final String[] TENS={"","","twenty","thirty","forty","fifty","sixty","seventy","eighty","ninety"};
    private static final long[] SCALES={1_000_000_000_000_000L,1_000_000_000_000L,1_000_000_000L,1_000_000L,1_000L};
    private static final String[] NAMES={"quadrillion","trillion","billion","million","thousand"};
    private static final Pattern TOKEN=Pattern.compile("@@([A-Z_]+)@@");
    private static final DateTimeFormatter JS_DATE=DateTimeFormatter.ofPattern("EEE MMM dd uuuu HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'",Locale.US).withZone(ZoneOffset.UTC);

    public static Document body(Document tx,Document user,Map<String,Object> entity){
        Document details=doc(user==null?null:user.get("details"));double paid=number(tx.get("paidAmount")),coins=number(tx.get("coins"));
        boolean delhi=containsDelhi(details.get("state"))||containsDelhi(details.get("address"));
        double cgst=delhi?paid*9/100:0,sgst=delhi?paid*9/100:0,igst=delhi?0:paid*18/100;
        // Match Number.toFixed(2) on the actual IEEE-754 result, rather than decimal-input rounding.
        double total=new BigDecimal(delhi?paid+cgst+sgst:paid+igst).setScale(2,RoundingMode.HALF_UP).doubleValue();
        return new Document("NAME",user==null?null:text(user.get("name"))).append("EMAIL",text(details.get("email")))
                .append("ADDRESS",text(details.get("address"))).append("MOBILE",jsMissing(details,"phonePrefix")+" "+jsMissing(details,"phone"))
                .append("PAYMENT_DATE",tx.get("updatedAt") instanceof Date d?new Date(d.getTime()):"")
                .append("PAYMENT_TYPE",text(entity.get("method"))).append("GST",18).append("PAID_AMOUNT",paid).append("COINS",coins)
                .append("CGST",cgst).append("SGST",sgst).append("IGST",igst).append("STATE",text(details.get("state")))
                .append("TOTAL_AMOUNT",total).append("PAID_AMOUNT_IN_WORD",words(paid));
    }
    public static String words(double value){
        if(!Double.isFinite(value)||value<0||value>RechargeClockPlan.MAX_SAFE)throw failure("AMOUNT_INVALID");
        return wholeWords((long)value); // number-to-words 1.2.4 removes the decimal part.
    }
    private static String wholeWords(long n){
        if(n<20)return SMALL[(int)n];
        if(n<100)return TENS[(int)(n/10)]+(n%10==0?"":"-"+SMALL[(int)(n%10)]);
        if(n<1000)return SMALL[(int)(n/100)]+" hundred"+(n%100==0?"":" "+wholeWords(n%100));
        for(int i=0;i<SCALES.length;i++)if(n>=SCALES[i])return wholeWords(n/SCALES[i])+" "+NAMES[i]+(n%SCALES[i]==0?"":", "+wholeWords(n%SCALES[i]));
        throw failure("AMOUNT_INVALID");
    }
    public static String render(Document payload){
        String resource=containsDelhi(payload.get("STATE"))?"/payment/receipt-delhi.html":"/payment/receipt-igst.html";
        try(var input=PaymentReceiptPayloads.class.getResourceAsStream(resource)){
            if(input==null)throw failure("TEMPLATE_UNAVAILABLE");
            String template=new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            var matcher=TOKEN.matcher(template);StringBuffer out=new StringBuffer();
            // One substitution pass: inserted customer text is never interpreted as another token.
            while(matcher.find())matcher.appendReplacement(out,java.util.regex.Matcher.quoteReplacement(escape(display(payload.get(matcher.group(1))))));
            matcher.appendTail(out);return out.toString();
        }catch(java.io.IOException unavailable){throw failure("TEMPLATE_UNAVAILABLE");}
    }
    static String display(Object value){
        if(value==null)return "";
        if(value instanceof Date d)return JS_DATE.format(d.toInstant());
        if(value instanceof Number n){double v=n.doubleValue();if(!Double.isFinite(v))throw failure("AMOUNT_INVALID");return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();}
        return String.valueOf(value);
    }
    static String escape(String v){return v.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    static boolean containsDelhi(Object v){return v instanceof String s&&s.trim().toLowerCase(Locale.ROOT).contains("delhi");}
    static Document doc(Object v){return v instanceof Document d?d:new Document();}
    static String text(Object v){return v instanceof String s?s:"";}
    static double number(Object v){try{double d=v instanceof Number n?n.doubleValue():Double.parseDouble(String.valueOf(v));if(!Double.isFinite(d)||d<0||d>RechargeClockPlan.MAX_SAFE)throw failure("AMOUNT_INVALID");return d;}catch(NumberFormatException bad){throw failure("AMOUNT_INVALID");}}
    private static String jsMissing(Document d,String field){Object v=d.get(field);return !d.containsKey(field)?"undefined":v==null?"null":v instanceof String||v instanceof Number||v instanceof Boolean?String.valueOf(v):"undefined";}
    static IllegalStateException failure(String code){return new IllegalStateException("PAYMENT_RECEIPT_"+code);}
}
