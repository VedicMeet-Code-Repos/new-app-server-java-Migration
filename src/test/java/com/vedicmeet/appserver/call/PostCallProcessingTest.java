package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.CleverTapClient;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PostCallProcessingTest {
    CallPostCallStore store;CallIntegrationOutboxService outbox;CallPostCallMoneyService money;PushNotificationService push;CleverTapClient clever;ChatServerClient chat;CallPostProcessingService service;
    Document p,row,user,cons;CallIntegrationOutboxService.ClaimedJob job;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){store=mock(CallPostCallStore.class);outbox=mock(CallIntegrationOutboxService.class);money=mock(CallPostCallMoneyService.class);push=mock(PushNotificationService.class);clever=mock(CleverTapClient.class);chat=mock(ChatServerClient.class);
        p=PostCallTestFixtures.payload();job=PostCallTestFixtures.job(p);row=PostCallTestFixtures.waitlist(p);service=new CallPostProcessingService(store,outbox,money,push,clever,chat);
        user=new Document("_id","U").append("details",new Document("phone","fake-test-identity")).append("device",new Document("fcmToken",List.of("fake-u1","fake-u2")));
        cons=new Document("_id","C").append("device",new Document("fcmToken",List.of("fake-c1")));
        when(store.validate(job)).thenAnswer(i->new CallPostCallStore.Snapshot(p,row,job.raw()));when(store.actor(Collections.USERS,"U")).thenReturn(user);when(store.actor(Collections.CONSULTANTS,"C")).thenReturn(cons);
        when(money.apply(job)).thenReturn(2.0);when(clever.isReady()).thenReturn(true);when(chat.createSummary(anyMap())).thenReturn(Map.of("success",true));
        when(push.sendNotificationAndCons(anyString(),anyString(),anyString(),anyMap(),anyString(),nullable(String.class))).thenReturn(true);
        when(outbox.stepCompleted(eq(job),anyString())).thenAnswer(i->job.completedSteps().contains(i.getArgument(1)));
        doAnswer(i->{((List<String>)job.raw().get("completedSteps")).add(i.getArgument(1));return null;}).when(outbox).markStep(eq(job),anyString());
        doAnswer(i->{job.raw().get("work",Document.class).put(i.getArgument(1),i.getArgument(2));return null;}).when(outbox).updateWork(eq(job),anyString(),any());
    }
    @Test void sourceWalletNoticesHaveAbsentTypeAndOriginalAmountFields(){service.process(job);
        verify(push).sendNotificationAndCons("cons","fake-c1","12.00 Coins have been added to your wallet.",Map.of("screen","MyWallet","coins",12.0),"Vedic Meet",null);
        verify(push).sendNotificationAndCons("user","fake-u1"," 20.00 Coins have been deducted from your wallet.",Map.of("screen","MyWallet","coins",20.0),"Vedic Meet",null);
        verify(push).sendNotificationAndCons("user","fake-u1","2.00 Coins have been added to your wallet.",Map.of("screen","MyWallet","coins",2.0),"Vedic Meet",null);
        verify(store).finish(job);verify(outbox,never()).markStep(anyString(),anyString());}
    @Test void rewardIsNotSuppressedByTheOldNinetyNineTypeSpecialCase(){p.put("sessionType","5COINSPERMIN_99AUDIOENDLESS");service.process(job);
        verify(push).sendNotificationAndCons(eq("user"),eq("fake-u1"),eq("2.00 Coins have been added to your wallet."),anyMap(),eq("Vedic Meet"),isNull());}
    @ParameterizedTest @ValueSource(longs={0,1,2,3}) void sourceCouponCountBranchesAreCheckpointedAndUseExactTitles(long count){when(store.completedCount("U")).thenReturn(count);service.process(job);
        verify(outbox).updateWork(job,"completedCount",count);
        if(count==1||count==2){String title=count==1?"💬 Chat/Call ended?":"❤️ Loved your consultation?";
            verify(push).sendNotificationAndCons(eq("user"),eq("fake-u1"),anyString(),eq(Map.of("screen","ConsultancyScreen","coupon","FIVEMIN")),eq(title),eq("user"));
            verify(push).sendNotificationAndCons("user","fake-u1","Offer expires in 20 minutes⏰",Map.of("screen","ConsultancyScreen","coupon","FIVEMIN"),"20% Cashback on Next Recharge!","user");
            verify(store,never()).saveNotification(eq(job),endsWith(":consultation-cashback"),any(),any(),any(),any(),any());
        }else verify(push,never()).sendNotificationAndCons(anyString(),anyString(),anyString(),anyMap(),eq("20% Cashback on Next Recharge!"),any());}
    @Test void failedDevicePushIsNotCheckpointedAsDelivered(){when(push.sendNotificationAndCons(eq("cons"),anyString(),anyString(),anyMap(),anyString(),nullable(String.class))).thenReturn(false);
        assertThrows(IllegalStateException.class,()->service.process(job));assertTrue(job.completedSteps().stream().noneMatch(s->s.startsWith("consultant-credit-push-")));
        verify(store).saveNotification(eq(job),endsWith(":consultant-credit"),eq("C"),eq("cons"),anyString(),anyString(),anyMap());
        verify(store,never()).finish(job);verify(clever).uploadEvent(anyString(),anyString(),anyMap());verify(chat).createSummary(anyMap());}
    @Test void aPushRetryDoesNotRepeatAlreadySubmittedDeviceSteps(){when(push.sendNotificationAndCons(eq("user"),eq("fake-u2"),startsWith(" 20.00"),anyMap(),anyString(),nullable(String.class))).thenReturn(false);
        assertThrows(IllegalStateException.class,()->service.process(job));when(push.sendNotificationAndCons(eq("user"),eq("fake-u2"),startsWith(" 20.00"),anyMap(),anyString(),nullable(String.class))).thenReturn(true);
        service.process(job);verify(push,times(1)).sendNotificationAndCons(eq("cons"),eq("fake-c1"),anyString(),anyMap(),anyString(),nullable(String.class));
        verify(push,times(1)).sendNotificationAndCons(eq("user"),eq("fake-u1"),startsWith(" 20.00"),anyMap(),anyString(),nullable(String.class));}
    @Test void savedCouponCountIsNotRecomputedForALaterConsultation(){job.raw().get("work",Document.class).put("completedCount",1L);when(store.completedCount("U")).thenReturn(99L);service.process(job);verify(store,never()).completedCount(any());
        verify(push).sendNotificationAndCons(eq("user"),eq("fake-u1"),anyString(),anyMap(),eq("💬 Chat/Call ended?"),eq("user"));}
    @Test void changedAuthorityIsRejectedBeforeMoneyOrProviders(){when(store.validate(job)).thenThrow(new PostCallEvidence.ReviewRequired("changed"));assertThrows(PostCallEvidence.ReviewRequired.class,()->service.process(job));verifyNoInteractions(money,push,clever,chat);}
    @Test void moneyFailureCannotProduceFalseWalletNotices(){when(money.apply(job)).thenThrow(new IllegalStateException("database failure"));assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(push,clever,chat);verify(store,never()).finish(job);}
    @Test void disabledAnalyticsIsNotMisreportedAsDelivered(){when(clever.isReady()).thenReturn(false);assertThrows(IllegalStateException.class,()->service.process(job));verify(outbox,never()).markStep(job,"clevertap");verify(chat).createSummary(anyMap());verify(store,never()).finish(job);}
    @Test void failedChatSummaryStaysPendingInsteadOfUsingRetryTime(){when(chat.createSummary(anyMap())).thenReturn(Map.of("success",false));assertThrows(IllegalStateException.class,()->service.process(job));
        verify(chat).createSummary(argThat(v->p.get("sessionTiming",Document.class).get("endTime").equals(((Map<?,?>)v.get("sessionTiming")).get("endTime"))));
        verify(outbox,never()).markStep(job,"chat-summary");verify(store,never()).finish(job);}
    @Test void analyticsUsesTheOriginalCouponSnapshotNotMutableWaitlistCoupon(){p.put("couponType","first_purchase");row.put("coupon",new Document("type","GENERAL"));service.process(job);
        verify(clever).uploadEvent(eq("fake-test-identity"),eq("FREE_CONSULTATIONS"),argThat(v->((Number)v.get("amount")).doubleValue()==0));}
    @Test void noTokenIsWrittenIntoJobCheckpoints(){service.process(job);assertTrue(job.completedSteps().stream().noneMatch(s->s.contains("fake-u")||s.contains("fake-c")));}
    @Test void aBadConsultantTokenCannotHideUserWalletHistoryOrBlockIndependentChatWork(){
        when(push.sendNotificationAndCons(eq("cons"),anyString(),anyString(),anyMap(),anyString(),nullable(String.class))).thenReturn(false);
        assertThrows(IllegalStateException.class,()->service.process(job));
        verify(store).saveNotification(eq(job),endsWith(":user-debit"),eq("U"),eq("user"),anyString(),anyString(),anyMap());
        verify(store).saveNotification(eq(job),endsWith(":special-reward"),eq("U"),eq("user"),anyString(),anyString(),anyMap());
        verify(chat).createSummary(anyMap());verify(store,never()).finish(job);
    }
    @Test void providerExceptionCannotPreventIndependentSummaryDelivery(){doThrow(new IllegalStateException("provider timeout")).when(clever).uploadEvent(anyString(),anyString(),anyMap());
        assertThrows(IllegalStateException.class,()->service.process(job));verify(chat).createSummary(anyMap());verify(outbox,never()).markStep(job,"clevertap");verify(store,never()).finish(job);}
    @Test void historyDatabaseFailureStillStopsAllUnprovenExternalWork(){doThrow(new IllegalStateException("database unavailable")).when(store).saveNotification(eq(job),anyString(),any(),anyString(),anyString(),anyString(),anyMap());
        assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(push,clever,chat);verify(store,never()).finish(job);}
}
