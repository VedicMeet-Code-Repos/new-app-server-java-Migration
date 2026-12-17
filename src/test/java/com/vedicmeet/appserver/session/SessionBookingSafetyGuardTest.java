package com.vedicmeet.appserver.session;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class SessionBookingSafetyGuardTest {
    BookingCommitFixture.Rig r;@BeforeEach void setup(){r=new BookingCommitFixture.Rig();}@AfterEach void cleanup(){r.close();}
    @Test void disabledStartupDoesNotInspectMongoOrInventApproval(){var store=mock(MongoSessionBookingStore.class);new SessionBookingSafetyGuard(store,false,false,false,"",false).activation();verifyNoInteractions(store);}
    @Test void enablingBookingAloneCannotBypassReviewWritesOrOwner(){var store=mock(MongoSessionBookingStore.class);for(int i=0;i<3;i++){var g=new SessionBookingSafetyGuard(store,true,i!=0,i!=1,i==2?"node":"java",true);assertThrows(IllegalStateException.class,g::activation);}verifyNoInteractions(store);}
    @ParameterizedTest @ValueSource(strings={"","node","JAVA"," java ","java,node"})void ownerMustBeExplicitAndExact(String owner){assertThrows(IllegalStateException.class,()->new SessionBookingSafetyGuard(r.store,true,true,true,owner,true).requireEnabled());}
    @Test void enabledReviewedStartupVerifiesExistingNamespacesAndClaimRetention(){new SessionBookingSafetyGuard(r.store,true,true,true,"java",true).activation();verify(r.store).verifySafety();}
    @Test void missingClaimNamespaceRefusesActivationWithoutAutoDdl(){Set<String> names=new HashSet<>(r.mongo.getCollectionNames());names.remove(Collections.JAVA_BOOKING_CLAIMS);when(r.mongo.getCollectionNames()).thenReturn(names);assertEquals("BOOKING_COLLECTION_REVIEW_REQUIRED",assertThrows(IllegalStateException.class,()->new SessionBookingSafetyGuard(r.store,true,true,true,"java",true).activation()).getMessage());verify(r.mongo,never()).createCollection(anyString());}
    @Test void bookingCannotBeAdmittedWithoutItsDurableFormConsumer(){assertThrows(IllegalStateException.class,()->new SessionBookingSafetyGuard(r.store,true,true,true,"java",false).requireEnabled());verify(r.store,never()).verifySafety();}
    @Test void ttlOnSharedFinancialIdempotencyClaimsCannotBeEnabled(){r.indexes.add(new Document("key",new Document("expiresAt",1)).append("expireAfterSeconds",0));assertEquals("BOOKING_CLAIM_RETENTION_REVIEW_REQUIRED",assertThrows(IllegalStateException.class,r.store::verifySafety).getMessage());}
    @Test void serviceChecksAdmissionBeforeAnyIdentityOrStoreWork(){doThrow(new IllegalStateException("disabled")).when(r.guard).requireEnabled();clearInvocations(r.store,r.chat);assertThrows(IllegalStateException.class,()->r.service.book(r.user(),r.request()));verifyNoInteractions(r.store,r.chat);}
    @Test void genericLeaseTtlValidationCannotCreateAnUnboundedLock(){for(Duration ttl:List.of(Duration.ZERO,Duration.ofNanos(-1),Duration.ofMinutes(6)))assertThrows(IllegalArgumentException.class,()->r.store.acquire("user:synthetic",ttl));assertTrue(r.rows(Collections.JAVA_BOOKING_CLAIMS).isEmpty());}
    @Test void stillLiveLeaseCannotBeReclaimed(){var first=r.store.acquire("user:synthetic",Duration.ofMinutes(2));assertNotNull(first);assertNull(r.store.acquire("user:synthetic",Duration.ofMinutes(2)));}
    @Test void malformedCleanupCannotDeleteDurableOriginUsingNullTokenEquality(){String key="BOOKING_INTAKE:synthetic";r.rows(Collections.JAVA_BOOKING_CLAIMS).add(new Document("_id",key).append("purpose",BookingIntakeOrder.ORIGIN_POLICY));assertThrows(IllegalArgumentException.class,()->r.store.release(new SessionBookingStore.Lease(key,null)));assertThrows(IllegalArgumentException.class,()->r.store.release(new SessionBookingStore.Lease(key,"")));assertEquals(1,r.rows(Collections.JAVA_BOOKING_CLAIMS).size());}
    @Test void leaseReclaimAtExpiryGetsNewTokenAndOldReleaseCannotDeleteIt(){var first=r.store.acquire("user:synthetic",Duration.ofMinutes(2));r.clock.at=r.clock.at.plusSeconds(120);var second=r.store.acquire("user:synthetic",Duration.ofMinutes(2));assertNotNull(second);assertNotEquals(first.token(),second.token());r.store.release(first);assertEquals(second.token(),r.rows(Collections.JAVA_BOOKING_CLAIMS).get(0).get("token"));}
    @Test void bothCleanupAttemptsStillRunWhenOneReleaseFailsAfterCommit(){doThrow(new IllegalStateException("synthetic release outage")).when(r.store).release(argThat(l->l!=null&&l.key().startsWith("consultant:")));Document result=r.service.book(r.user(),r.request()).data();assertEquals("waiting",result.get("status"));verify(r.store).release(argThat(l->l!=null&&l.key().equals("user:"+BookingCommitFixture.USER)));assertEquals(1,r.rows(Collections.WAITLISTS).size());}
    @Test void cleanupFailureCannotMaskUnknownCommitOutcome(){com.mongodb.MongoException unknown=new com.mongodb.MongoException("synthetic uncertain commit");unknown.addLabel("UnknownTransactionCommitResult");doThrow(unknown).when(r.store).persist(any(),any(),any(),anyBoolean(),anyString(),anyString(),any());doThrow(new IllegalStateException("synthetic cleanup outage")).when(r.store).release(any());assertEquals("BOOKING_COMMIT_OUTCOME_UNKNOWN",assertThrows(IllegalStateException.class,()->r.service.book(r.user(),r.request())).getMessage());verify(r.store,times(2)).release(any());}
}
