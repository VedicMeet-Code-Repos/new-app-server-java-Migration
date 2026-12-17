package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Actual XLSX export, in memory. Node's cells, pagination and period-boundary quirks remain. */
@Service
public class AdminPayoutWorkbookService {
    public record Export(byte[] bytes, String filename) { }
    private static final String[] HEADERS = {"UserId","Name","Email","DateOfJoining","WithdrawAmount","PAN","PhoneNumber","BankName","BankAccountNumber","BankIFSCCode","BankHolderName","PayoutMonth","TransactionId","PayoutDate"};
    private static final int[] WIDTHS = {40,25,30,20,20,15,20,30,20,20,20,20,20,20,20,20};
    private final MongoTemplate mongo;
    private final Clock clock;
    private final ZoneId nodeZone;
    @Autowired
    public AdminPayoutWorkbookService(MongoTemplate mongo, @Value("${vedicmeet.node-server-time-zone:UTC}") String zone) { this(mongo, Clock.systemUTC(), ZoneId.of(zone)); }
    AdminPayoutWorkbookService(MongoTemplate mongo, Clock clock, ZoneId zone) { this.mongo=mongo;this.clock=clock;this.nodeZone=zone; }

    public Export build(Map<String,String> request, boolean withPeriod) {
        Map<String,String> query=request==null?Map.of():request;
        String filter=query.getOrDefault("filter","today");
        PayoutDateRanges.Range range=withPeriod?PayoutDateRanges.calculate(filter,query.get("startDate"),query.get("endDate"),clock.instant()):null;
        List<Document> rows=mongo.getCollection(Collections.CONSULTANTS).aggregate(pipeline(query,range)).into(new ArrayList<>());
        String period=range==null?null:display(range.startDate(),"dd/MM/yyyy")+" - "+display(range.endDate(),"dd/MM/yyyy");
        try(var book=new XSSFWorkbook();var output=new ByteArrayOutputStream()) {
            Sheet sheet=book.createSheet("Payout Sheet");sheet.createFreezePane(0,1);
            Font font=book.createFont();font.setFontName("Calibri");font.setFontHeightInPoints((short)12);
            CellStyle style=book.createCellStyle();style.setFont(font);
            Row header=sheet.createRow(0);
            for(int index=0;index<(withPeriod?16:14);index++) {
                sheet.setColumnWidth(index,WIDTHS[index]*256);
                text(header,index,index<14?HEADERS[index]:index==14?"Status":period,style);
            }
            for(int index=0;index<rows.size();index++) {
                Document data=rows.get(index),wallet=data.get("consWallet",Document.class);
                double balance=wallet==null?Double.NaN:PayoutMath.number(wallet.get("totalCredits"))-PayoutMath.number(wallet.get("totalDebits"));
                Document master=mongo.getCollection(Collections.MASTERS).find(new Document()).first();
                @SuppressWarnings("unchecked") Map<String,Object> payment=master==null?null:(Map<String,Object>)master.get("payment");
                double payable=Double.parseDouble(PayoutMath.payable(balance,payment));
                if(!Double.isFinite(payable))throw new IllegalArgumentException("Invalid payout amount");
                Row row=sheet.createRow(index+1);row.setHeightInPoints(15);
                Object joined=data.get("createdAt");
                String joinedText=joined==null?"-":display(date(joined),"dd/MM/yyyy");
                String phone=PayoutMath.truthy(data.get("countryCode"))&&PayoutMath.truthy(data.get("mobile"))?data.get("countryCode")+" "+data.get("mobile"):"-";
                String month=range==null?clock.instant().atZone(nodeZone).format(DateTimeFormatter.ofPattern("MMMM",Locale.ENGLISH)):display(range.startDate(),"MMMM yyyy");
                Object[] cells={data.get("_id"),data.get("name"),data.get("email"),joinedText,payable,data.get("panNumber"),phone,data.get("bankName"),data.get("accountNumber"),data.get("ifsc"),data.get("bankHolderName"),month};
                for(int col=0;col<cells.length;col++) {
                    if(col==4){Cell cell=row.createCell(col,CellType.NUMERIC);cell.setCellValue(payable);cell.setCellStyle(style);}
                    else text(row,col,PayoutMath.truthy(cells[col])?String.valueOf(cells[col]):"-",style);
                }
                if(withPeriod){text(row,12,"-",style);text(row,13,"-",style);text(row,14,"-",style);text(row,15,period,style);}
                sheet.setColumnWidth(4,30*256);
            }
            book.write(output);
            String filename=clock.millis()+"_payout"+(withPeriod?"_"+filter.replaceAll("[^A-Za-z0-9 _-]","_"):"")+".xlsx";
            return new Export(output.toByteArray(),filename);
        }catch(java.io.IOException invalid){throw new IllegalStateException("Unable to generate payout workbook",invalid);}
    }
    private void text(Row row,int col,String value,CellStyle style){Cell cell=row.createCell(col,CellType.STRING);cell.setCellValue(value);cell.setCellStyle(style);}
    private String display(Date value,String pattern){return value.toInstant().atZone(nodeZone).format(DateTimeFormatter.ofPattern(pattern,Locale.ENGLISH));}
    private Date date(Object value){return value instanceof Date date?date:Date.from(Instant.parse(value.toString()));}

    static List<Document> pipeline(Map<String,String> query,PayoutDateRanges.Range range){
        // Source computes skip from the raw strings BEFORE parseInt; do not silently accept '2x'.
        double rawSkip=(PayoutMath.number(query.getOrDefault("page","1"))-1)*PayoutMath.number(query.getOrDefault("limit","1000"));
        String limitRaw=query.getOrDefault("limit","1000").trim();
        var matcher=java.util.regex.Pattern.compile("^[+-]?\\d+").matcher(limitRaw);
        if(!matcher.find()||!Double.isFinite(rawSkip)||rawSkip<0||rawSkip!=Math.floor(rawSkip)||rawSkip>Integer.MAX_VALUE)throw new IllegalArgumentException("Invalid payout pagination");
        int limit=Integer.parseInt(matcher.group());if(limit<=0||limit>10000)throw new IllegalArgumentException("Invalid payout pagination");
        Document walletMatch=new Document("$expr",new Document("$eq",List.of("$$consultantId","$consultantId"))).append("userType","cons").append("isConsTransfer",false);
        if(range!=null)walletMatch.put("createdAt",new Document("$gte",range.startDate()).append("$lte",range.endDate()));
        List<Document> pipeline=new ArrayList<>();pipeline.add(new Document("$match",new Document("status",true).append("isDeleted",false)));
        pipeline.add(new Document("$lookup",new Document("from","wallet_transactions").append("let",new Document("consultantId","$_id"))
                .append("pipeline",List.of(new Document("$match",walletMatch),Document.parse("{$group:{_id:null,totalCredits:{$sum:{$cond:[{$eq:['$transactionType',0]},{$toDouble:'$coins'},0]}},totalDebits:{$sum:{$cond:[{$eq:['$transactionType',1]},{$toDouble:'$coins'},0]}}}}"))).append("as","consWallet")));
        for(String type:List.of("PANCARD","BANK"))pipeline.add(new Document("$lookup",new Document("from","banks").append("let",new Document("consultantId","$_id"))
                .append("pipeline",List.of(Document.parse("{$match:{$expr:{$and:[{$eq:['$$consultantId','$consultantId']},{$eq:['$documentType','"+type+"']}]}}}"))).append("as",type.equals("BANK")?"consBank":"consPancard")));
        pipeline.add(new Document("$unwind","$consWallet"));
        for(String field:List.of("consPancard","consBank"))pipeline.add(new Document("$unwind",new Document("path","$"+field).append("preserveNullAndEmptyArrays",true)));
        pipeline.add(Document.parse("{$addFields:{name:'$accountName',email:'$details.email',mobile:'$details.phone',countryCode:'$details.phonePrefix',createdAt:'$created_at'}}"));
        pipeline.add(Document.parse("{$project:{_id:1,name:1,email:1,createdAt:1,consWallet:1,countryCode:1,wallet:1,mobile:1,panNumber:'$consPancard.panNumber',accountNumber:'$consBank.accountNumber',bankName:'$consBank.bankName',ifsc:'$consBank.ifsc',bankHolderName:'$consBank.bankHolderName'}}"));
        pipeline.add(new Document("$sort",new Document("createdAt",-1)));pipeline.add(new Document("$skip",(int)rawSkip));pipeline.add(new Document("$limit",limit));return pipeline;
    }
}
