package com.vedicmeet.appserver.ecommerce;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;
import static com.vedicmeet.appserver.ecommerce.ShipmentFixture.*;

class EcommerceShippingControlTest {
    final ShipmentFixture.Rig r=new ShipmentFixture.Rig();
    @Test void closedAdmissionCannotReachNativePreparationOrProvider(){var s=new EcommerceShipmentService(r.store,r.gateway,r.models,r.owner,true,true,true,"java","LEGACY_SYNC",CLOCK,new EcommerceShipmentControl(false,false));assertThrows(EcommerceValues.Rejected.class,()->s.execute(Operation.CREATE,Map.of("id",ORDER),null,r.admin()));assertNull(r.command());verifyNoInteractions(r.gateway);}
    @Test void stoppedDispatchDoesNotConsumeReadyWorkRecoveryAttempts(){r.existingShipment();r.store.prepare(ORDER,"SHIPMENT:ready",input(Operation.AWB,Map.of()),r.admin(),NOW);var s=new EcommerceShipmentService(r.store,r.gateway,r.models,r.owner,true,true,true,"java","LEGACY_SYNC",CLOCK,new EcommerceShipmentControl(false,false));for(int i=0;i<50;i++)s.reconcileOne();assertEquals(0,((Number)r.command().get("attempts")).intValue());assertEquals("READY",r.command().get("phase"));verifyNoInteractions(r.gateway);}
    @Test void stoppedDispatchStillRecoversUnknownExternalOutcomeByReadOnly(){r.existingShipment();r.store.prepare(ORDER,"SHIPMENT:unknown",input(Operation.AWB,Map.of()),r.admin(),NOW);r.command().put("phase","UNKNOWN");var s=new EcommerceShipmentService(r.store,r.gateway,r.models,r.owner,true,true,true,"java","LEGACY_SYNC",CLOCK,new EcommerceShipmentControl(false,false));s.reconcileOne();assertEquals("COMPLETED",r.command().get("phase"));verify(r.gateway,never()).dispatch(any(),any(),any());verify(r.gateway).inspect(any(),any());}
    @Test void nativeAdminCanRetireOnlyNeverDispatchedReadyWorkWithoutDeletingEvidence(){r.store.prepare(ORDER,"SHIPMENT:ready",input(Operation.CREATE,Map.of()),r.admin(),NOW);r.store.retireReady("SHIPMENT:ready",r.admin(),NOW);assertEquals("RETIRED",r.command().get("phase"));assertEquals(ADMIN,r.command().get("retiredBy"));assertFalse(r.order().containsKey(POINTER));assertTrue(r.core.rows("wallet_transactions").isEmpty());}
    @ParameterizedTest @ValueSource(strings={"READY","DISPATCHING","UNKNOWN","VERIFIED","REVIEW"})void dispatchedMarkerPreventsGuessedRetirement(String phase){r.store.prepare(ORDER,"SHIPMENT:ready",input(Operation.CREATE,Map.of()),r.admin(),NOW);r.command().put("phase",phase);r.command().put("dispatchAt",NOW);assertThrows(EcommerceValues.Rejected.class,()->r.store.retireReady("SHIPMENT:ready",r.admin(),NOW));assertNotNull(r.order().get(POINTER));}
    @Test void revokedAdminCannotRetireWork(){r.store.prepare(ORDER,"SHIPMENT:ready",input(Operation.CREATE,Map.of()),r.admin(),NOW);r.core.first("admins").put("status",false);assertThrows(EcommerceValues.Rejected.class,()->r.store.retireReady("SHIPMENT:ready",r.admin(),NOW));assertEquals("READY",r.command().get("phase"));}
    @Test void liveWorkerLeasePreventsRetirement(){r.store.prepare(ORDER,"SHIPMENT:ready",input(Operation.CREATE,Map.of()),r.admin(),NOW);r.store.claim(NOW);assertThrows(EcommerceValues.Rejected.class,()->r.store.retireReady("SHIPMENT:ready",r.admin(),NOW));}
    @Test void webhookOwnershipAndReviewsCannotBeInferredFromShippingOwnership(){var f=new ShippingNoticeFixture.Rig();for(int i=0;i<5;i++){var s=new EcommerceShippingNoticeService(f.store,f.base.gateway,f.base.owner,f.base.models,i!=0,i!=1,i!=2,i==3?"node":"java",i==4?"node":"java",ShippingNoticeFixture.TOKEN,"qa",CLOCK);assertThrows(EcommerceShippingNoticeService.Unavailable.class,()->s.receive(ShippingNoticeFixture.body(),ShippingNoticeFixture.credentials()));}verifyNoInteractions(f.base.gateway);assertNull(f.receipt());}
}
