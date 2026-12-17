package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.web.MockMultipartFile;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminPayoutSettlementServiceTest {
    private PayoutWorkbookParser parser;private MediaUploadService media;private AdminPayoutSettlementStore store;private MongoTemplate mongo;
    private AdminPayoutSettlementService service;private MockMultipartFile file;private PayoutWorkbookParser.SheetData sheet;
    @BeforeEach void setup(){
        parser=mock(PayoutWorkbookParser.class);media=mock(MediaUploadService.class);store=mock(AdminPayoutSettlementStore.class);mongo=mock(MongoTemplate.class);
        file=new MockMultipartFile("payOut","test.xls","application/vnd.ms-excel",new byte[]{1,2});sheet=new PayoutWorkbookParser.SheetData(List.of(),"period",0);
        service=service(true);when(parser.parse(any(),any())).thenReturn(sheet);when(media.upload(any(byte[].class),anyString(),anyString(),any())).thenReturn("Vedic_Meet/payout/test.xls");
        when(store.settle(any(),anyString(),any(),any())).thenReturn(Map.of("totalProcessed",0));
    }
    private AdminPayoutSettlementService service(boolean on){return new AdminPayoutSettlementService(parser,media,store,mongo,on,Clock.fixed(Instant.parse("2026-11-12T10:20:30Z"),ZoneOffset.UTC),ZoneOffset.UTC);}
    @Test void gateBlocksAllReadsUploadsAndWrites(){assertThrows(IllegalStateException.class,()->service(false).upload(file));verifyNoInteractions(parser,media,store,mongo);}
    @Test void actualFileMetadataAndOriginalBytesArePreservedAfterPrevalidation(){
        assertEquals(0,service.upload(file).get("totalProcessed"));var order=inOrder(parser,media,store);
        order.verify(parser).parse(new byte[]{1,2},ZoneOffset.UTC);order.verify(media).upload(new byte[]{1,2},"payout",".xls","application/vnd.ms-excel");
        order.verify(store).settle(eq(sheet),eq("Vedic_Meet/payout/test.xls"),any(),eq(ZoneOffset.UTC));verifyNoInteractions(mongo);
    }
    @Test void missingOrCorruptFileNeverUploadsOrWrites(){
        assertThrows(IllegalArgumentException.class,()->service.upload(null));when(parser.parse(any(),any())).thenThrow(new IllegalArgumentException("Invalid payout workbook"));
        assertThrows(IllegalArgumentException.class,()->service.upload(file));verifyNoInteractions(media,store,mongo);
    }
    @Test void providerFailureCannotReachTheDatabaseStore(){
        when(media.upload(any(byte[].class),anyString(),anyString(),any())).thenThrow(new IllegalStateException("upload failed"));
        assertThrows(IllegalStateException.class,()->service.upload(file));verifyNoInteractions(store,mongo);
    }
    @Test @SuppressWarnings("unchecked") void failedCommitSchedulesReferenceReviewWithoutDeletingS3(){
        MongoCollection<Document> review=mock(MongoCollection.class);when(mongo.getCollection(Collections.JAVA_MEDIA_RECONCILIATION)).thenReturn(review);
        when(store.settle(any(),anyString(),any(),any())).thenThrow(new IllegalStateException("injected write failure"));
        assertThrows(IllegalStateException.class,()->service.upload(file));verify(review).insertOne(argThat(doc->"REVIEW_REQUIRED".equals(doc.get("status"))&&List.of("Vedic_Meet/payout/test.xls").equals(doc.get("newKeys"))));
        verify(media).upload(any(byte[].class),eq("payout"),eq(".xls"),eq("application/vnd.ms-excel"));verifyNoMoreInteractions(media);
    }
    @Test void sizeGuardRunsBeforeLoadingOrParsingFile(){
        var huge=new MockMultipartFile("payOut","huge.xlsx","application/octet-stream",new byte[]{1}){@Override public long getSize(){return 10485761;}@Override public byte[] getBytes(){throw new AssertionError("Must not allocate oversized bytes");}};
        assertThrows(IllegalArgumentException.class,()->service.upload(huge));verifyNoInteractions(parser,media,store,mongo);
    }
}
