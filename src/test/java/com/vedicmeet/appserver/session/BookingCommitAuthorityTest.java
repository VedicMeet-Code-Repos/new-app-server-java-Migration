package com.vedicmeet.appserver.session;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.session.BookingCommitFixture.*;

class BookingCommitAuthorityTest {
    Rig r;@BeforeEach void setup(){r=new Rig();}@AfterEach void cleanup(){r.close();}
    @Test void capturesBothOriginalLeaseKeysAndParties(){var a=r.authority();assertDoesNotThrow(()->a.requireBinding(r.waitlist()));assertEquals("user:"+USER,a.userLease().key());assertEquals("consultant:"+CONSULTANT,a.consultantLease().key());}
    @Test void cannotRebindAnotherUserOrConsultant(){var a=r.authority();for(String field:List.of("user_id","consultant_id"))assertThrows(IllegalStateException.class,()->a.requireBinding(r.waitlist().append(field,new org.bson.types.ObjectId().toHexString())));}
    @Test void absentAndSwappedLeasesAreNotAuthority(){var a=r.authority();assertThrows(IllegalStateException.class,()->new BookingCommitAuthority(null,a.consultantLease(),a.userInputs(),a.consultantInputs()).requireBinding(r.waitlist()));assertThrows(IllegalStateException.class,()->new BookingCommitAuthority(a.consultantLease(),a.userLease(),a.userInputs(),a.consultantInputs()).requireBinding(r.waitlist()));}
    @Test void emptyTokenCannotAuthorizeCommit(){var a=r.authority();var bad=new SessionBookingStore.Lease(a.userLease().key(),"");assertThrows(IllegalStateException.class,()->new BookingCommitAuthority(bad,a.consultantLease(),a.userInputs(),a.consultantInputs()).requireBinding(r.waitlist()));}
    @Test void toStringDoesNotExposeLeaseTokensWalletOrPartyIds(){var a=r.authority();String text=a.toString();assertFalse(text.contains(a.userLease().token()));assertFalse(text.contains(USER.toHexString()));assertEquals("BookingCommitAuthority[redacted]",text);}
    @Test void capturedBindingAndAccessorCopiesCannotBeMutatedByCaller(){var a=r.authority();r.user().put("wallet",1);a.userInputs().put("wallet","1");assertThrows(IllegalStateException.class,()->a.requireCurrent(r.user(),r.consultant()));}
    @Test void equivalentNumericStorageTypesDoNotCreateFalseConflicts(){var a=r.authority();r.user().put("wallet",200.0);r.consultant().get("price",Document.class).put("default",10L);assertDoesNotThrow(()->a.requireCurrent(r.user(),r.consultant()));}
    @Test void unrelatedProfileAndFcmChangesDoNotInvalidateFinancialSnapshot(){var a=r.authority();r.user().append("name","Changed display").append("device",new Document("fcmToken",List.of("synthetic"))).append("updatedAt",new Date());assertDoesNotThrow(()->a.requireCurrent(r.user(),r.consultant()));}
    @ParameterizedTest @ValueSource(strings={"wallet","subscription"})void changedUserPricingInputsRequireRetry(String field){var a=r.authority();r.user().put(field,"wallet".equals(field)?500:"platinum");assertEquals("BOOKING_INPUTS_CHANGED_RETRY",assertThrows(IllegalStateException.class,()->a.requireCurrent(r.user(),r.consultant())).getMessage());}
    @ParameterizedTest @ValueSource(strings={"default","platformShare"})void changedConsultantPriceInputsRequireRetry(String field){var a=r.authority();r.consultant().get("price",Document.class).put(field,99);assertThrows(IllegalStateException.class,()->a.requireCurrent(r.user(),r.consultant()));}
    @ParameterizedTest @ValueSource(strings={"isChatLive","isVoiceLive","isVideoLive","canEndTheCall"})void changedModeOrConsultantEndPermissionRequiresRetry(String field){var a=r.authority();r.consultant().get("sessionsStatus",Document.class).put(field,"canEndTheCall".equals(field));assertThrows(IllegalStateException.class,()->a.requireCurrent(r.user(),r.consultant()));}
    @Test void changedBoostSnapshotRequiresRetry(){var a=r.authority();r.consultant().put("boostSessionsStatus",new Document("isChatLive",true));assertThrows(IllegalStateException.class,()->a.requireCurrent(r.user(),r.consultant()));}
    @ParameterizedTest @ValueSource(strings={"NaN","Infinity","-Infinity"})void nonFiniteFinancialInputsCannotBecomeAuthority(String number){r.user().put("wallet",Double.parseDouble(number));assertThrows(IllegalStateException.class,r::authority);}
}
