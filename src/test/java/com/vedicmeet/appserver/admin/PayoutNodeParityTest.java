package com.vedicmeet.appserver.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.mongodb.client.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.apache.poi.ss.usermodel.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.io.ByteArrayInputStream;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PayoutNodeParityTest {
    private static final ObjectMapper JSON=new ObjectMapper().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .setDateFormat(new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"));
    static { JSON.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSON.registerModule(new com.fasterxml.jackson.databind.module.SimpleModule().addSerializer(org.bson.types.ObjectId.class,com.fasterxml.jackson.databind.ser.std.ToStringSerializer.instance)); }
    static Stream<Map<String,Object>> cases(String field)throws Exception{
        try(var stream=PayoutNodeParityTest.class.getResourceAsStream("/payout-node-735a12d.json")){
            assertNotNull(stream);Map<String,Object> root=JSON.readValue(stream,new TypeReference<>(){});
            assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.get("sourceCommit"));
            assertEquals("1.8.2",((Map<?,?>)root.get("versions")).get("excel4node"));
            return ((List<Map<String,Object>>)root.get(field)).stream();
        }
    }
    static Stream<Map<String,Object>> amounts()throws Exception{return cases("amounts");}
    static Stream<Map<String,Object>> periods()throws Exception{return cases("periods");}
    static Stream<Map<String,Object>> exports()throws Exception{return cases("exports");}
    static Stream<Map<String,Object>> settlements()throws Exception{return cases("settlements");}
    static Stream<Map<String,Object>> dates()throws Exception{return cases("dates");}
    @ParameterizedTest @MethodSource("amounts") @SuppressWarnings("unchecked")
    void feeStepsMatchTheActualNodeFunction(Map<String,Object> value){assertEquals(value.get("expected"),PayoutMath.payable(value.get("value"),(Map<String,Object>)value.get("payment")));}
    @ParameterizedTest @MethodSource("periods")
    void periodMatchesActualIstHelperIncludingAliasesAndInvalidCustomFallback(Map<String,Object> value)throws Exception{
        var range=PayoutDateRanges.calculate((String)value.get("filter"),(String)value.get("from"),(String)value.get("to"),Instant.parse(value.get("now").toString()));
        JSONAssert.assertEquals(JSON.writeValueAsString(value.get("expected")),JSON.writeValueAsString(range),true);
    }
    @ParameterizedTest @MethodSource("exports") @SuppressWarnings("unchecked")
    void realGeneratedWorkbookMatchesNodeCellsTypesWidthsFreezeAndMongoPipeline(Map<String,Object> value)throws Exception{
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> consultants=mock(MongoCollection.class),masters=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
        AggregateIterable<Document> aggregate=mock(AggregateIterable.class);
        when(consultants.aggregate(anyList())).thenAnswer(inv->{JSONAssert.assertEquals(JSON.writeValueAsString(value.get("expectedPipeline")),JSON.writeValueAsString(inv.getArgument(0)),true);return aggregate;});
        when(aggregate.into(any(List.class))).thenAnswer(inv->{List<Document> result=inv.getArgument(0);for(Map<String,Object> row:(List<Map<String,Object>>)value.get("rows"))result.add(Document.parse(JSON.writeValueAsString(row)));return result;});
        FindIterable<Document> find=mock(FindIterable.class);when(masters.find(any(Bson.class))).thenReturn(find);when(find.first()).thenReturn(new Document("payment",new Document("PG",2.5).append("TDS",10)));
        var service=new AdminPayoutWorkbookService(mongo,Clock.fixed(Instant.parse("2026-11-12T10:20:30Z"),ZoneOffset.UTC),ZoneOffset.UTC);
        var output=service.build((Map<String,String>)value.get("input"),(Boolean)value.get("withPeriod"));
        assertTrue(output.filename().endsWith(".xlsx"));assertTrue(output.bytes().length>1000);
        try(Workbook expected=WorkbookFactory.create(new ByteArrayInputStream(Base64.getDecoder().decode(value.get("workbookBase64").toString())));
            Workbook actual=WorkbookFactory.create(new ByteArrayInputStream(output.bytes()))){
            Sheet a=actual.getSheetAt(0),e=expected.getSheetAt(0);assertEquals(e.getSheetName(),a.getSheetName());assertEquals(e.getLastRowNum(),a.getLastRowNum());
            assertEquals(1,a.getPaneInformation().getHorizontalSplitPosition());
            for(int r=0;r<=e.getLastRowNum();r++)for(int c=0;c<e.getRow(r).getLastCellNum();c++){
                Cell x=e.getRow(r).getCell(c),y=a.getRow(r).getCell(c);
                if(x==null||x.getCellType()==CellType.BLANK){assertTrue(y==null||y.getCellType()==CellType.BLANK);continue;}
                assertNotNull(y);assertEquals(x.getCellType(),y.getCellType());
                if(x.getCellType()==CellType.NUMERIC)assertEquals(x.getNumericCellValue(),y.getNumericCellValue());else assertEquals(x.getStringCellValue(),y.getStringCellValue());
                assertEquals(e.getColumnWidth(c),a.getColumnWidth(c));
            }
        }
    }
    @ParameterizedTest @MethodSource("settlements") @SuppressWarnings("unchecked")
    void rawNodeRowsAfterMongooseCastingMatchJavaDocuments(Map<String,Object> value)throws Exception{
        var mapped=PayoutSettlementDocuments.map((Map<String,Object>)value.get("row"),value.get("wallet"),value.get("period").toString(),"2026",Instant.parse("2026-11-12T10:20:30Z"),ZoneOffset.UTC);
        JSONAssert.assertEquals(JSON.writeValueAsString(value.get("payout")),JSON.writeValueAsString(mapped.payout()),true);
        if(value.get("ledger")==null)assertNull(mapped.ledger());else JSONAssert.assertEquals(JSON.writeValueAsString(value.get("ledger")),JSON.writeValueAsString(mapped.ledger()),true);
        double after=mapped.walletAfter()==null?((Number)value.get("wallet")).doubleValue():mapped.walletAfter();assertEquals(((Number)value.get("walletAfter")).doubleValue(),after);
    }
    @ParameterizedTest @MethodSource("dates")
    void dateFormsMatchNodeExceptTheDocumentedImpossibleDateRollover(Map<String,Object> value){
        Date actual=PayoutSettlementDocuments.date(value.get("value"),ZoneOffset.UTC);
        if("31/02/2026".equals(value.get("value"))){assertEquals("2031-02-20T00:00:00.000Z",value.get("expected"));assertNull(actual,"Do not turn an impossible February date into a different year");}
        else assertEquals(value.get("expected")==null?null:Instant.parse(value.get("expected").toString()),actual==null?null:actual.toInstant());
    }
}
