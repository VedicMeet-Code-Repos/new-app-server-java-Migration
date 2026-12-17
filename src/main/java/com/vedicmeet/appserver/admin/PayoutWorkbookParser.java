package com.vedicmeet.appserver.admin;

import org.apache.poi.ss.usermodel.*;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Component;
import java.io.*;
import java.time.ZoneId;
import java.util.*;
import java.util.zip.ZipInputStream;

/** Bounded values-only import. Never evaluates formulas, links or macros. */
@Component
public class PayoutWorkbookParser {
    public record SheetData(List<Map<String,Object>> rows,String period,int totalProcessed) { }
    public SheetData parse(byte[] bytes,ZoneId zone){
        if(bytes==null||bytes.length==0)throw new IllegalArgumentException("No payout file uploaded.");
        if(bytes.length>10485760)throw new IllegalArgumentException("Payout workbook exceeds byte limit");
        zipBounds(bytes);
        try(Workbook book=WorkbookFactory.create(new ByteArrayInputStream(bytes))){
            if(book.getNumberOfSheets()==0)throw new IllegalArgumentException("Empty payout workbook");
            Sheet sheet=book.getSheetAt(0);List<List<Object>> nonblank=new ArrayList<>();
            if(sheet.getLastRowNum()>10000)throw new IllegalArgumentException("Payout workbook exceeds row limit");
            for(Row row:sheet){
                if(row.getLastCellNum()>64)throw new IllegalArgumentException("Payout workbook exceeds column limit");
                List<Object> cells=new ArrayList<>();
                for(int i=0;i<row.getLastCellNum();i++)cells.add(value(row.getCell(i)));
                while(!cells.isEmpty()&&(cells.get(cells.size()-1)==null||"".equals(cells.get(cells.size()-1))))cells.remove(cells.size()-1);
                if(cells.stream().anyMatch(value->value!=null&&!"".equals(value)))nonblank.add(cells);
            }
            if(nonblank.isEmpty())throw new IllegalArgumentException("Empty payout workbook");
            List<Object> headers=nonblank.get(0);Set<String> seen=new HashSet<>();
            for(Object header:headers)if(!(header instanceof String text)||text.isEmpty()||!seen.add(text))throw new IllegalArgumentException("Invalid or duplicate payout headers");
            if(!seen.contains("UserId")||!seen.contains("WithdrawAmount"))throw new IllegalArgumentException("Required payout headers are missing");
            String period=String.valueOf(headers.get(headers.size()-1));List<Map<String,Object>> rows=new ArrayList<>();Set<String> consultants=new HashSet<>();
            for(int i=1;i<nonblank.size();i++){
                List<Object> cells=nonblank.get(i);Map<String,Object> row=new LinkedHashMap<>();
                for(int col=0;col<headers.size();col++)if(col<cells.size()&&cells.get(col)!=null)row.put(headers.get(col).toString(),cells.get(col));
                Object id=row.get("UserId");
                if(id==null||"".equals(id)||"-".equals(id)){rows.add(row);continue;}
                if(!(id instanceof String text)||!ObjectId.isValid(text))throw new IllegalArgumentException("Invalid consultant UserId");
                if(!consultants.add(text.toLowerCase(Locale.ROOT)))throw new IllegalArgumentException("Duplicate consultant in payout workbook");
                double amount=PayoutMath.number(row.get("WithdrawAmount"));
                if(!Double.isFinite(amount)||amount<0)throw new IllegalArgumentException("Invalid WithdrawAmount");
                if("Paid".equals(row.get("Status"))&&PayoutMath.truthy(row.get("PayoutDate"))&&!"-".equals(row.get("PayoutDate"))&&PayoutSettlementDocuments.date(row.get("PayoutDate"),zone)==null)throw new IllegalArgumentException("Invalid PayoutDate");
                rows.add(row);
            }
            return new SheetData(List.copyOf(rows),period,nonblank.size()-1);
        }catch(IOException|org.apache.poi.EncryptedDocumentException invalid){throw new IllegalArgumentException("Invalid or encrypted payout workbook",invalid);}
    }
    private Object value(Cell cell){
        if(cell==null)return null;
        return switch(cell.getCellType()){
            case BLANK->null;case STRING->cell.getStringCellValue();case BOOLEAN->cell.getBooleanCellValue();
            case NUMERIC->DateUtil.isCellDateFormatted(cell)?Date.from(cell.getLocalDateTimeCellValue().toInstant(java.time.ZoneOffset.UTC)):cell.getNumericCellValue();
            case FORMULA->throw new IllegalArgumentException("Payout formulas must be replaced with values before upload");
            default->throw new IllegalArgumentException("Invalid payout cell");
        };
    }
    private void zipBounds(byte[] bytes){
        if(bytes.length<2||bytes[0]!='P'||bytes[1]!='K')return;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(bytes))){
            long total=0;int count=0;byte[] buffer=new byte[8192];java.util.zip.ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                String name=entry.getName().toLowerCase(Locale.ROOT);
                if(++count>256||name.contains("vbaproject")||name.contains("externallinks/"))throw new IllegalArgumentException("Unsupported payout workbook package");
                int size;while((size=zip.read(buffer))!=-1){total+=size;if(total>52428800)throw new IllegalArgumentException("Payout workbook expands beyond limit");}
            }
        }catch(IOException invalid){throw new IllegalArgumentException("Invalid payout workbook package",invalid);}
    }
}
