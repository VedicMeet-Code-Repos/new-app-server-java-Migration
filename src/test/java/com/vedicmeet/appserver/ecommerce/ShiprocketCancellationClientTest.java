package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.payment.PaymentHttpTransport;
import org.bson.Document;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;

/** Protocol-only offline tests; no account, socket, credentials or network client. */
class ShiprocketCancellationClientTest {
    static final String BASE="https://shipping.example.invalid/v1/external";
    final PaymentHttpTransport http=mock(PaymentHttpTransport.class);
    final MutableClock clock=new MutableClock();
    final Document order=new Document("shiprocketOrderId",12345).append("orderNo","VED-TEST").append("createdAt",NOW);
    ShiprocketCancellationClient client(){return new ShiprocketCancellationClient(http,new ObjectMapper(),true,BASE,"qa@example.invalid","synthetic-test-only-password","QA",clock);}
    @BeforeEach void replies(){doReturn(new PaymentHttpTransport.Response(200,"{\"token\":\"synthetic-session\"}")).when(http).exchange(eq("POST"),eq(BASE+"/auth/login"),anyMap(),anyString(),anyString());doReturn(new PaymentHttpTransport.Response(204,"")).when(http).exchange(eq("POST"),eq(BASE+"/orders/cancel"),anyMap(),anyString(),anyString());status(5,"CANCELED",12345,"VED-TEST");}
    void status(int code,String status,int id,String channel){read(200,"{\"data\":{\"id\":"+id+",\"channel_order_id\":\""+channel+"\",\"status_code\":"+code+",\"status\":\""+status+"\"}}");}
    void read(int code,String body){doReturn(new PaymentHttpTransport.Response(code,body)).when(http).exchange(eq("GET"),startsWith(BASE+"/orders/show/"),anyMap(),anyString(),anyString());}
    @Test void empty204AcknowledgementRequiresBoundStatusFiveRead(){assertEquals("CONFIRMED",client().cancel(order).state());verify(http).exchange("POST",BASE+"/orders/cancel",Map.of("Authorization","Bearer synthetic-session"),"application/json","{\"ids\":[12345]}");verify(http).exchange(eq("GET"),eq(BASE+"/orders/show/12345?date="+NOW.toInstant().toString().substring(0,10)),anyMap(),eq("application/json"),eq(""));}
    @Test void cancellationRequestedIsNotCancellationCompleted(){status(18,"CANCELLATION REQUESTED",12345,"VED-TEST");assertEquals("PENDING",client().cancel(order).state());}
    @Test void successfulPostWithoutSuccessfulReadCannotRefund(){read(503,"synthetic private provider failure");assertEquals("UNAVAILABLE",client().cancel(order).state());}
    @Test void foreignProviderOrderCannotConfirm(){status(5,"CANCELED",999,"VED-TEST");assertEquals("REVIEW",client().inspect(order).state());}
    @Test void foreignMerchantOrderCannotConfirm(){status(5,"CANCELED",12345,"ANOTHER-ORDER");assertEquals("REVIEW",client().inspect(order).state());}
    @Test void contradictoryCodeAndTextRequiresReview(){status(5,"SHIPPED",12345,"VED-TEST");assertEquals("REVIEW",client().inspect(order).state());status(18,"CANCELLED",12345,"VED-TEST");assertEquals("REVIEW",client().inspect(order).state());}
    @Test void explicitBoundCancellationWithoutNumericCodeIsAccepted(){read(200,"{\"data\":{\"id\":12345,\"channel_order_id\":\"VED-TEST\",\"status\":\"CANCELLED\"}}");assertEquals("CONFIRMED",client().inspect(order).state());}
    @Test void tokenCachedFor23HoursThenRefreshed(){var c=client();c.inspect(order);c.inspect(order);verify(http).exchange(eq("POST"),endsWith("/auth/login"),anyMap(),anyString(),anyString());clock.instant=clock.instant.plusSeconds(23*3600);c.inspect(order);verify(http,times(2)).exchange(eq("POST"),endsWith("/auth/login"),anyMap(),anyString(),anyString());}
    @Test void loginFailureIsKnownNotDispatchedAndContainsNoProviderDetail(){doThrow(new IllegalStateException("synthetic private transport detail")).when(http).exchange(eq("POST"),endsWith("/auth/login"),anyMap(),anyString(),anyString());var error=assertThrows(EcommerceShippingGateway.NotDispatched.class,()->client().cancel(order));assertFalse(error.toString().contains("private"));verify(http,never()).exchange(anyString(),endsWith("/orders/cancel"),anyMap(),anyString(),anyString());}
    @Test void unauthorizedPostInvalidatesTokenBeforeSafeRetry(){var c=client();doReturn(new PaymentHttpTransport.Response(401,"private")).when(http).exchange(eq("POST"),endsWith("/orders/cancel"),anyMap(),anyString(),anyString());assertThrows(EcommerceShippingGateway.NotDispatched.class,()->c.cancel(order));c.inspect(order);verify(http,times(2)).exchange(eq("POST"),endsWith("/auth/login"),anyMap(),anyString(),anyString());}
    @Test void ambiguousPostIsFollowedOnlyByReadNotBlindRepeatedPost(){doThrow(new IllegalStateException("synthetic post timeout")).when(http).exchange(eq("POST"),endsWith("/orders/cancel"),anyMap(),anyString(),anyString());assertEquals("CONFIRMED",client().cancel(order).state());verify(http).exchange(eq("POST"),endsWith("/orders/cancel"),anyMap(),anyString(),anyString());verify(http).exchange(eq("GET"),contains("/orders/show/12345"),anyMap(),anyString(),anyString());}
    @Test void malformedOversizedAndAbsentProviderDataFailClosed(){for(String body:List.of("{bad","null","{}","x".repeat(1_048_577))){read(200,body);assertNotEquals("CONFIRMED",client().inspect(order).state());}}
    @Test void providerFailureIsRedactedAndNoCauseLeaks(){read(500,"synthetic private provider response");assertFalse(client().inspect(order).document().toJson().contains("private"));}
    @Test void disabledMissingAndUnsafeConfigCannotPerformAnyIo(){clearInvocations(http);for(String url:Arrays.asList(null,"","http://shipping.example.invalid","https://user:password@shipping.example.invalid","https://shipping.example.invalid?key=x","file:///temp")){var c=new ShiprocketCancellationClient(http,new ObjectMapper(),true,url,"qa","synthetic","QA",clock);assertThrows(EcommerceValues.Rejected.class,c::requireReady);}assertThrows(EcommerceValues.Rejected.class,new ShiprocketCancellationClient(http,new ObjectMapper(),false,BASE,"qa","synthetic","QA",clock)::requireReady);verifyNoInteractions(http);}
    static final class MutableClock extends Clock {Instant instant=NOW.toInstant();public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}public Instant instant(){return instant;}}
}
