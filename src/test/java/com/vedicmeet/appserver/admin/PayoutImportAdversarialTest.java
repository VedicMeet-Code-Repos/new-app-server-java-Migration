package com.vedicmeet.appserver.admin;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.time.ZoneOffset;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class PayoutImportAdversarialTest {
    private final PayoutWorkbookParser parser=new PayoutWorkbookParser();
    static byte[] workbook(String[] headers,Object[]... rows)throws Exception{
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            Sheet sheet=book.createSheet("Payout Sheet");Row h=sheet.createRow(0);
            for(int i=0;i<headers.length;i++)h.createCell(i).setCellValue(headers[i]);
            for(int r=0;r<rows.length;r++){Row row=sheet.createRow(r+1);for(int c=0;c<rows[r].length;c++){
                Object value=rows[r][c];if(value==null)continue;Cell cell=row.createCell(c);
                if(value instanceof Number n)cell.setCellValue(n.doubleValue());else cell.setCellValue(value.toString());
            }}
            book.write(out);return out.toByteArray();
        }
    }
    static final String ID="000000000000000000000001";
    static final String[] HEADERS={"UserId","WithdrawAmount","Status","PayoutDate","01/11/2026 - 07/11/2026"};
    @Test void parsesValuesPreservingNumericStringsAndIgnoresBlankRows()throws Exception{
        byte[] bytes=workbook(HEADERS,new Object[]{ID,"10.01","Paid","12/11/2026","period"},new Object[]{null,"",null});
        var sheet=parser.parse(bytes,ZoneOffset.UTC);assertEquals(1,sheet.totalProcessed());assertEquals("10.01",sheet.rows().get(0).get("WithdrawAmount"));assertEquals(HEADERS[4],sheet.period());
    }
    @Test void preservesSkippedMissingUserRowsInSourceTotalProcessed()throws Exception{
        var sheet=parser.parse(workbook(HEADERS,new Object[]{"-",10,"Paid"}),ZoneOffset.UTC);assertEquals(1,sheet.totalProcessed());
    }
    @Test void duplicateConsultantRowsCannotDoubleDebitTheSameWorkbook()throws Exception{
        assertThrows(IllegalArgumentException.class,()->parser.parse(workbook(HEADERS,new Object[]{ID,10,"Paid"},new Object[]{ID,20,"Paid"}),ZoneOffset.UTC));
    }
    @Test void duplicateHeadersAndInvalidIdsFailBeforeFinancialExecution()throws Exception{
        assertThrows(IllegalArgumentException.class,()->parser.parse(workbook(new String[]{"UserId","UserId","WithdrawAmount"},new Object[]{ID,ID,10}),ZoneOffset.UTC));
        assertThrows(IllegalArgumentException.class,()->parser.parse(workbook(HEADERS,new Object[]{"bad-id",10,"Paid"}),ZoneOffset.UTC));
    }
    @Test void negativeAndNonNumericAmountsFail()throws Exception{
        for(Object amount:List.of(-1,"NaN","Infinity","10x"))assertThrows(IllegalArgumentException.class,()->parser.parse(workbook(HEADERS,new Object[]{ID,amount,"Paid"}),ZoneOffset.UTC));
    }
    @Test void impossibleTransferDateDoesNotRollIntoAnUnrelatedYear()throws Exception{
        assertThrows(IllegalArgumentException.class,()->parser.parse(workbook(HEADERS,new Object[]{ID,10,"Paid","31/02/2026"}),ZoneOffset.UTC));
    }
    @Test void formulasAreNeverEvaluatedOrAcceptedAsMoney()throws Exception{
        byte[] bytes=workbook(HEADERS,new Object[]{ID,10,"Paid"});
        try(var book=WorkbookFactory.create(new ByteArrayInputStream(bytes));var out=new ByteArrayOutputStream()){
            book.getSheetAt(0).getRow(1).getCell(1).setCellFormula("1000+1");book.write(out);
            assertThrows(IllegalArgumentException.class,()->parser.parse(out.toByteArray(),ZoneOffset.UTC));
        }
    }
    @Test void corruptEmptyAndOversizedBytesFail(){
        for(byte[] bytes:List.of(new byte[0],new byte[]{1,2},new byte[10485761]))assertThrows(RuntimeException.class,()->parser.parse(bytes,ZoneOffset.UTC));
    }
    @Test void workbookRowLimitIsEnforced()throws Exception{
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            book.createSheet("Payout Sheet").createRow(10001).createCell(0).setCellValue("oversized");book.write(out);
            assertThrows(IllegalArgumentException.class,()->parser.parse(out.toByteArray(),ZoneOffset.UTC));
        }
    }
    @Test void macroAndExternalLinkPackagesAreRejectedBeforePoiLoadsThem()throws Exception{
        for(String name:List.of("xl/vbaProject.bin","xl/externalLinks/externalLink1.xml")){
            var out=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(out)){zip.putNextEntry(new ZipEntry(name));zip.write(new byte[]{1,2});zip.closeEntry();}
            assertThrows(IllegalArgumentException.class,()->parser.parse(out.toByteArray(),ZoneOffset.UTC));
        }
    }
    @Test void startupNeedsAllExplicitPayoutApprovals(){
        assertDoesNotThrow(()->new PayoutSafetyGuard(false,false,false,false,"node").validate());
        assertDoesNotThrow(()->new PayoutSafetyGuard(true,true,true,true,"java").validate());
        for(int missing=0;missing<4;missing++){
            int value=missing;assertThrows(IllegalStateException.class,()->new PayoutSafetyGuard(true,value!=0,value!=1,value!=2,value==3?"node":"java").validate());
        }
    }
}
