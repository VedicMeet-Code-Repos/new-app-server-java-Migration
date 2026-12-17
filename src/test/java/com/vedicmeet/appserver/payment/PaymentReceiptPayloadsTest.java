package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class PaymentReceiptPayloadsTest {
    @Test void sixActualNodePayloadAndBothHtmlVariantsMatchCachedSource()throws Exception{
        var mapper=new ObjectMapper();var root=mapper.readTree(getClass().getResourceAsStream("/payment-receipt-node-735a12d.json"));
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());assertEquals(6,root.path("cases").size());
        for(var c:root.path("cases")){
            Document tx=Document.parse(c.path("transaction").toString()),user=Document.parse(c.path("user").toString());
            tx.put("updatedAt",Date.from(Instant.parse(c.at("/transaction/updatedAt").asText())));
            var payload=PaymentReceiptPayloads.body(tx,user,mapper.convertValue(c.path("entity"),Map.class));payload.put("INVOICE","VM-INV265001");
            var expected=c.at("/expected/invoicePayload").deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)expected).remove("PAYMENT_DATE");
            Document actual=new Document(payload);assertEquals(Instant.parse(c.at("/expected/invoicePayload/PAYMENT_DATE").asText()),actual.remove("PAYMENT_DATE") instanceof Date d?d.toInstant():null);
            assertEquals(expected.size(),actual.size());expected.fields().forEachRemaining(e->{if(e.getValue().isNumber())assertEquals(e.getValue().asDouble(),((Number)actual.get(e.getKey())).doubleValue(),0.0);else assertEquals(e.getValue(),mapper.valueToTree(actual.get(e.getKey())));});
            assertEquals(c.path("html").asText(),PaymentReceiptPayloads.render(payload));
        }
    }
    @Test void actualNumberToWordsReferenceMatchesNormalFractionalAndSafeLimitCases()throws Exception{
        var root=new ObjectMapper().readTree(getClass().getResourceAsStream("/payment-receipt-node-735a12d.json"));assertEquals(20,root.path("wordCases").size());
        for(var c:root.path("wordCases"))assertEquals(c.path("expected").asText(),PaymentReceiptPayloads.words(c.path("value").asDouble()));
    }
    @Test void customerHtmlAndPlaceholderTextAreEscapedWithoutSecondSubstitution(){
        Document payload=body();payload.put("INVOICE","VM-INV261");payload.put("NAME","<img src=x onerror='bad'>@@INVOICE@@ & \"test\"");
        String html=PaymentReceiptPayloads.render(payload);assertTrue(html.contains("&lt;img src=x onerror=&#39;bad&#39;&gt;@@INVOICE@@ &amp; &quot;test&quot;"));assertFalse(html.contains("<img src=x"));
    }
    @Test void sourceAddressVersusStateColumnInconsistencyIsNotSilentlyCorrected(){
        Document user=new Document("details",new Document("state","Haryana").append("address","Delhi road"));var p=PaymentReceiptPayloads.body(tx(),user,Map.of("method","upi"));
        assertEquals(9.0,p.get("CGST"));assertEquals(0.0,p.get("IGST"));p.put("INVOICE","VM-INV261");String html=PaymentReceiptPayloads.render(p);assertTrue(html.contains("<th>IGST 18%</th>"));
    }
    @Test void sourceTaxTotalIsPreservedWithoutChangingPaidOrWalletCoins(){var p=body();assertEquals(118.0,p.get("TOTAL_AMOUNT"));assertEquals(100.0,p.get("PAID_AMOUNT"));assertEquals(84.75,p.get("COINS"));}
    @ParameterizedTest @ValueSource(doubles={-1,Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.MAX_VALUE})
    void invalidAmountTextCannotMakeAnInvoice(double value){assertThrows(IllegalStateException.class,()->PaymentReceiptPayloads.words(value));}
    @Test void numericStringsUseMongooseNumericBehaviorNotJsConcatenation(){Document tx=tx();tx.put("paidAmount","100.00");tx.put("coins","84.75");var p=PaymentReceiptPayloads.body(tx,new Document(),Map.of());assertEquals(118.0,p.get("TOTAL_AMOUNT"));assertEquals(100.0,p.get("PAID_AMOUNT"));}
    @Test void missingCustomerFieldsCannotCrashRendering(){Document p=body();p.remove("NAME");p.put("ADDRESS",null);p.put("INVOICE","VM-INV261");assertDoesNotThrow(()->PaymentReceiptPayloads.render(p));}
    @Test void malformedNestedFieldsCannotCopyArbitraryPrivateDocumentsIntoReceiptText(){Document privateValue=new Document("test-only-private-field","test-sensitive-marker");Document user=new Document("name",privateValue).append("details",new Document("phone",privateValue));
        Document p=PaymentReceiptPayloads.body(tx(),user,Map.of("method",privateValue));p.put("INVOICE","VM-INV261");assertEquals("",p.get("NAME"));assertEquals("",p.get("PAYMENT_TYPE"));assertFalse(p.toJson().contains("test-sensitive-marker"));assertFalse(PaymentReceiptPayloads.render(p).contains("test-sensitive-marker"));}
    static Document tx(){return new Document("paidAmount",100).append("coins",84.75).append("updatedAt",new Date(0));}
    static Document body(){return PaymentReceiptPayloads.body(tx(),new Document("name","Test"),Map.of("method","upi"));}
}
