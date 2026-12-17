package com.vedicmeet.appserver.admin;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.*;

/** Pure Node row mapping AFTER the Mongoose strict schema/defaults have been applied. */
final class PayoutSettlementDocuments {
    record Mapped(Document payout, Document ledger, Double walletAfter) { }
    static Mapped map(Map<String,Object> row,Object wallet,String period,String year,Instant now,ZoneId zone) {
        ObjectId consultant=new ObjectId(String.valueOf(row.get("UserId")));
        double amount=PayoutMath.number(row.get("WithdrawAmount")),balance=PayoutMath.number(wallet);
        if(!Double.isFinite(amount))throw new IllegalArgumentException("Invalid WithdrawAmount");
        if(PayoutMath.truthy(wallet)&&!Double.isFinite(balance))throw new IllegalArgumentException("Invalid consultant wallet");
        if(value(row,"BankAccountNumber")!=null&&!Double.isFinite(PayoutMath.number(row.get("BankAccountNumber"))))throw new IllegalArgumentException("Invalid bank account number");
        Date[] range=period(period,zone);
        Document payout=new Document("consultantId",consultant).append("name",value(row,"Name")).append("email",value(row,"Email"))
                .append("phoneNumber",value(row,"PhoneNumber")).append("dateOfJoin",date(row.get("DateOfJoining"),zone))
                .append("monthOfPayOut",value(row,"PayoutMonth")).append("currentMonthSavingAmount",PayoutMath.truthy(wallet)?balance:0)
                .append("monthlyPayoutAmount",amount).append("panNumber",value(row,"PAN")).append("accountName",value(row,"BankHolderName"))
                .append("bankName",value(row,"BankName")).append("accountNumber",value(row,"BankAccountNumber")==null?null:PayoutMath.number(row.get("BankAccountNumber")))
                .append("ifsc",value(row,"BankIFSCCode")).append("payOutDate",value(row,"PayoutDate")==null?null:date(row.get("PayoutDate"),zone))
                .append("transactionId",value(row,"TransactionId")).append("settlementPeriod",new Document("startDate",range[0]).append("endDate",range[1])).append("status",true);
        // Node's strict payout schema DROPS `period`. Java's separate claim retains it instead.
        if(amount<1||!"Paid".equals(row.get("Status"))||!PayoutMath.truthy(wallet)||balance<amount)return new Mapped(payout,null,null);
        double remaining=Double.parseDouble(PayoutMath.fixed(balance-amount));
        Date created=Date.from(now),from=null,to=null;
        if(PayoutMath.truthy(row.get("PayoutDate"))) {
            Date parsed=date(row.get("PayoutDate"),zone);
            if(parsed!=null)created=parsed;
        }else if(range[0]!=null&&range[1]!=null){from=range[0];to=range[1];created=to;}
        Document meta=new Document();
        if(row.containsKey("PayoutMonth"))meta.put("payoutMonth",row.get("PayoutMonth"));
        meta.put("payoutYear",year);meta.put("period",period);
        if(row.containsKey("TransactionId"))meta.put("transactionId",row.get("TransactionId"));
        if(row.containsKey("PayoutDate"))meta.put("payoutDate",row.get("PayoutDate"));
        Document ledger=new Document("consultantId",consultant).append("transactionId",null)
                .append("walletDeductReason","Payout settlement for period "+period+" - transfer wallet amount to bank account number "+(row.containsKey("BankAccountNumber")?row.get("BankAccountNumber"):"undefined"))
                .append("invoiceURI","").append("transactionFor","payout").append("userType","cons").append("coins",amount)
                .append("totalAmountPayToPlateform",0).append("planDuration","").append("transactionType",1).append("isConsTransfer",false).append("isPayout",true)
                .append("payoutDate",new Document("startDate",from).append("endDate",to)).append("meta",meta).append("createdAt",created);
        return new Mapped(payout,ledger,remaining);
    }
    private static Object value(Map<String,Object> row,String key){Object raw=row.get(key);return !PayoutMath.truthy(raw)||"-".equals(raw)?null:String.valueOf(raw);}
    static Date[] period(String text,ZoneId zone){String[] parts=text==null?new String[0]:text.split(" - ",-1);return parts.length==2?new Date[]{date(parts[0],zone),date(parts[1],zone)}:new Date[]{null,null};}
    static Date date(Object raw,ZoneId zone){
        if(!PayoutMath.truthy(raw))return null;
        if(raw instanceof Date date)return date;
        if(raw instanceof Number number)return new Date(number.longValue());
        String text=String.valueOf(raw).trim();if(text.equals("-"))return null;
        for(String pattern:List.of("d/M/uuuu","M/d/uuuu","uuuu-MM-dd","uuuu/MM/dd","d/M/uu","M/d/uu")){
            try {
                // Source Moment's YYYY-MM-DD attempt discards the timestamp when a date prefix matches.
                String candidate=pattern.startsWith("uuuu")&&text.length()>10?text.substring(0,10):text;
                LocalDate day=LocalDate.parse(candidate,DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT));
                if(pattern.endsWith("/uu")&&day.getYear()>=2069)day=day.minusYears(100);
                if(day.getYear()<100)day=day.withYear(day.getYear()>68?1900+day.getYear():2000+day.getYear());
                return Date.from(day.atStartOfDay(zone).toInstant());
            }catch(DateTimeException ignored){ }
        }
        // Intentionally do not copy Moment's rollover of impossible dates into unrelated years.
        return null;
    }
}
