package com.vedicmeet.appserver.ecommerce;
import com.vedicmeet.appserver.notification.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
class EcommerceCouponNoticeWorkerTest {
    EcommerceCouponNoticeStore store=mock(EcommerceCouponNoticeStore.class);EcommerceWalletService owner=mock(EcommerceWalletService.class);FcmPushClient fcm=mock(FcmPushClient.class);PushNotificationService push=mock(PushNotificationService.class);EcommerceCouponNoticeWorker worker;Document job;
    @BeforeEach void setup(){worker=new EcommerceCouponNoticeWorker(store,owner,fcm,push);when(fcm.isReadyFor("cons")).thenReturn(true);job=EcommerceWalletPlan.notification(new Document("_id",ORDER).append("consultantId",USER).append("orderNo",number()).append("couponCode","SAVE"),12,NOW);job.append("attempts",1).append("claimToken","synthetic-claim");when(store.claim()).thenReturn(job);when(store.stillCredited(job)).thenReturn(true);when(store.tokens(job)).thenReturn(List.of("test-token"));when(push.sendNotificationAndCons(anyString(),anyString(),anyString(),anyMap(),anyString(),anyString())).thenReturn(true);}
    @Test void invalidOwnershipOrFcmConfigurationNeverClaimsAnyJob(){doThrow(new IllegalStateException("off")).when(owner).requireOwnership();assertThrows(IllegalStateException.class,worker::runOne);verifyNoInteractions(store);reset(owner);when(fcm.isReadyFor("cons")).thenReturn(false);assertThrows(IllegalStateException.class,worker::validateActivation);worker.runOne();verifyNoInteractions(store);}
    @Test void sourcePushPayloadIsSentOnlyAfterClaimAndFencedRenewal(){worker.runOne();var sequence=inOrder(store,push);sequence.verify(store).claim();sequence.verify(store).stillCredited(job);sequence.verify(store).tokens(job);sequence.verify(store).renew(job);sequence.verify(push).sendNotificationAndCons(eq("cons"),eq("test-token"),eq("You earned 12 coins from ecommerce coupon SAVE"),eq(EcommerceCartEngine.object(job.get("data"))),eq("Coupon earning credited"),eq("cons"));sequence.verify(store).acknowledge(job,EcommerceCouponNoticeWorker.hash("test-token"));sequence.verify(store).complete(job,"DELIVERED_OR_NO_DEVICES");assertFalse(job.toJson().contains("test-token"));}
    @Test void previouslyAcknowledgedTokenIsNotSentAgain(){job.put("sent",List.of(EcommerceCouponNoticeWorker.hash("test-token")));worker.runOne();verifyNoInteractions(push);verify(store).complete(job,"DELIVERED_OR_NO_DEVICES");}
    @Test void providerFalseNeverMarksDeliveryComplete(){when(push.sendNotificationAndCons(anyString(),anyString(),anyString(),anyMap(),anyString(),anyString())).thenReturn(false);worker.runOne();verify(store).failed(job);verify(store,never()).acknowledge(any(),anyString());verify(store,never()).complete(any(),anyString());}
    @Test void lostLeasePreventsProviderSend(){doThrow(new IllegalStateException("lost")).when(store).renew(job);worker.runOne();verifyNoInteractions(push);verify(store).failed(job);}
    @Test void reversedCancelledOrMissingCreditIsSupersededNotRenotified(){when(store.stillCredited(job)).thenReturn(false);worker.runOne();verify(store).complete(job,"SUPERSEDED");verifyNoInteractions(push);verify(store,never()).tokens(any());}
    @Test void emptyDeviceListIsAnExplicitSuccessfulNoop(){when(store.tokens(job)).thenReturn(List.of());worker.runOne();verifyNoInteractions(push);verify(store).complete(job,"DELIVERED_OR_NO_DEVICES");}
    @Test void retryCeilingCannotSendANinthAttempt(){job.put("attempts",9);worker.runOne();verify(store).failed(job);verifyNoInteractions(push);}
}
