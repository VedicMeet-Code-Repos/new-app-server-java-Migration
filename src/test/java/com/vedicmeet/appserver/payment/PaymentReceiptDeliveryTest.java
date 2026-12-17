package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.integrations.HttpJsonClient;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.payment.PaymentReceiptPlan.Channel;

class PaymentReceiptDeliveryTest {
    HttpJsonClient http=mock(HttpJsonClient.class);JavaMailSender smtp=mock(JavaMailSender.class);ObjectMapper mapper=new ObjectMapper();
    PaymentReceiptDelivery delivery(boolean mail,boolean clever){return new PaymentReceiptDelivery(mail,clever,smtp,"receipts@example.invalid",http,mapper,"https://in1.api.clevertap.com/1/upload","test-account","test-only-passcode");}
    static PaymentReceiptPlan plan(Channel c){Document p=PaymentReceiptPayloadsTest.body();p.put("INVOICE","VM-INV265001");return new PaymentReceiptPlan(new Document("_id","PAYMENT_RECEIPT:"+"a".repeat(24)).append("deliveryHash","b".repeat(64))
            .append("targets",new Document("email","buyer@example.invalid").append("identity","7000000001")).append("payload",p)
            .append("event",new Document("action","recharge_completed").append("timestamp","2026-11-14T12:00:00.000Z").append("source","razorpay").append("amount",118.0)),c,"T");}
    @Test void disabledDeliveryCannotTouchEitherProvider(){var d=delivery(false,false);assertFalse(d.ready(Channel.EMAIL));assertFalse(d.ready(Channel.CLEVERTAP));assertThrows(PaymentReceiptStore.Retry.class,()->d.prepare(plan(Channel.EMAIL)));verifyNoInteractions(http,smtp);}
    @Test void sourceSubjectHtmlAndOriginalRecipientReachSmtpWithoutAttachments()throws Exception{
        when(smtp.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));var d=delivery(true,false);var p=plan(Channel.EMAIL);d.send(d.prepare(p));
        var sent=ArgumentCaptor.forClass(MimeMessage.class);verify(smtp).send(sent.capture());MimeMessage m=sent.getValue();assertEquals("Vedic meet invoice",m.getSubject());
        assertEquals("buyer@example.invalid",m.getAllRecipients()[0].toString());assertEquals(p.id(),m.getHeader("X-VedicMeet-Receipt-Id",null));assertEquals(PaymentReceiptPayloads.render(p.payload()),m.getContent());verifyNoInteractions(http);
    }
    @Test void smtpFailureIsBoundedAndDoesNotLeakAddressOrProviderText(){when(smtp.createMimeMessage()).thenThrow(new IllegalStateException("test-only-sensitive transport text"));var d=delivery(true,false);
        RuntimeException e=assertThrows(RuntimeException.class,()->d.send(d.prepare(plan(Channel.EMAIL))));assertEquals("PAYMENT_RECEIPT_DELIVERY_NOT_ACKNOWLEDGED",e.getMessage());assertNull(e.getCause());}
    @Test void sourceCleverEventHasOnlyItsOriginalFourPropertiesAndChecksApplicationAck()throws Exception{
        when(http.post(anyString(),anyMap(),anyString())).thenReturn("{\"status\":\"success\",\"processed\":1,\"unprocessed\":[]}");var d=delivery(false,true);d.send(d.prepare(plan(Channel.CLEVERTAP)));
        var body=ArgumentCaptor.forClass(String.class);verify(http).post(eq("https://in1.api.clevertap.com/1/upload"),eq(Map.of("X-CleverTap-Account-Id","test-account","X-CleverTap-Passcode","test-only-passcode")),body.capture());
        var row=mapper.readTree(body.getValue()).path("d").get(0);assertEquals("WALLET_RECHARGE",row.path("evtName").asText());assertEquals("7000000001",row.path("identity").asText());assertEquals(4,row.path("evtData").size());assertEquals(118,row.path("evtData").path("amount").asDouble());verifyNoInteractions(smtp);
    }
    @ParameterizedTest @ValueSource(strings={"{}","null","not-json","{\"status\":\"success\"}","{\"status\":\"fail\",\"processed\":0,\"unprocessed\":[]}","{\"status\":\"success\",\"processed\":1,\"unprocessed\":[{}]}","{\"status\":\"success\",\"processed\":2,\"unprocessed\":[]}"})
    void http200WithoutOneAcceptedEventIsNotDeliverySuccess(String reply){when(http.post(anyString(),anyMap(),anyString())).thenReturn(reply);var d=delivery(false,true);assertThrows(IllegalStateException.class,()->d.send(d.prepare(plan(Channel.CLEVERTAP))));}
    @ParameterizedTest @ValueSource(strings={"http://in1.api.clevertap.com/1/upload","https://api.clevertap.com.evil/1/upload","https://user@api.clevertap.com/1/upload","https://api.clevertap.com/1/upload?x=1","https://127.0.0.1/1/upload"})
    void untrustedOrCredentialBearingAnalyticsUrlIsNotReady(String url){var d=new PaymentReceiptDelivery(false,true,null,"",http,mapper,url,"account","pass");assertFalse(d.ready(Channel.CLEVERTAP));verifyNoInteractions(http);}
    @Test void smtpUsesDedicatedMandatoryTlsAndBoundedTimeoutsWithoutConnecting(){var sender=PaymentReceiptDelivery.configuredSender(true,"smtp.example.invalid",587,"test-user","test-password");assertNotNull(sender);
        assertEquals("true",sender.getJavaMailProperties().get("mail.smtp.starttls.required"));assertEquals("true",sender.getJavaMailProperties().get("mail.smtp.ssl.checkserveridentity"));assertEquals("5000",sender.getJavaMailProperties().get("mail.smtp.writetimeout"));}
    @Test void missingCredentialsOrDisabledSmtpNeverConstructsReadySender(){assertNull(PaymentReceiptDelivery.configuredSender(false,"smtp.example.invalid",587,"u","p"));assertNull(PaymentReceiptDelivery.configuredSender(true,"smtp.example.invalid",587,"u",""));assertNull(PaymentReceiptDelivery.configuredSender(true,"smtp.example.invalid",25,"u","p"));}
    @Test void disabledOrUnreviewedOwnershipCannotBeEnabledByOneFlag(){var d=delivery(false,false);assertDoesNotThrow(()->new PaymentReceiptSafetyGuard(d,false,false,false,"","").verify());
        var enabled=delivery(true,false);assertThrows(IllegalStateException.class,()->new PaymentReceiptSafetyGuard(enabled,true,true,false,"java","TEST").verify());assertThrows(IllegalStateException.class,()->new PaymentReceiptSafetyGuard(enabled,true,true,true,"node","TEST").verify());assertDoesNotThrow(()->new PaymentReceiptSafetyGuard(enabled,true,true,true,"java","TEST").verify());}
    @Test void planCopiesCannotMutateInternalRecipientOrReceiptAndStringsAreRedacted(){var p=plan(Channel.EMAIL);p.payload().put("INVOICE","changed");assertEquals("VM-INV265001",p.payload().get("INVOICE"));assertEquals("PaymentReceiptPlan[redacted]",p.toString());assertEquals("PreparedReceiptDelivery[redacted]",delivery(true,false).prepare(p).toString());}
}
