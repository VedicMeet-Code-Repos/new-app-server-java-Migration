package com.vedicmeet.appserver.payment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import com.vedicmeet.appserver.cron.RedisLock;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PaymentReconciliationSafetyGuardTest {
    PhonePeGatewayClient phone=mock(PhonePeGatewayClient.class);PaytmGatewayClient paytm=mock(PaytmGatewayClient.class);
    @Test void defaultOffDoesNotCheckProvidersOrContactAnything(){new PaymentReconciliationSafetyGuard(phone,paytm,false,false,false,false,"","").verify();verifyNoInteractions(phone,paytm);}
    @ParameterizedTest @ValueSource(strings={"cron","writes","review","cronOwner","owner","phone","paytm"})
    void everyExplicitActivationRequirementIsMandatory(String absent){when(phone.isStatusReady()).thenReturn(!absent.equals("phone"));when(paytm.isStatusReady()).thenReturn(!absent.equals("paytm"));assertThrows(IllegalStateException.class,()->new PaymentReconciliationSafetyGuard(phone,paytm,true,!absent.equals("cron"),!absent.equals("writes"),!absent.equals("review"),absent.equals("cronOwner")?"node":"java",absent.equals("owner")?"":"java").verify());}
    @Test void reviewedReadyOwnerPassesWithoutProviderHttp(){when(phone.isStatusReady()).thenReturn(true);when(paytm.isStatusReady()).thenReturn(true);assertDoesNotThrow(()->new PaymentReconciliationSafetyGuard(phone,paytm,true,true,true,true,"java","java").verify());verify(phone).isStatusReady();verify(paytm).isStatusReady();verifyNoMoreInteractions(phone,paytm);}
    @Test void realBeanDefaultsHaveNoWorkerOrExecutorsAndNoRedis(){var redis=mock(RedisLock.class);new ApplicationContextRunner().withUserConfiguration(PaymentReconciliationSafetyGuard.class,PaymentReconciliationWorker.class)
            .withBean(PhonePeGatewayClient.class,()->phone).withBean(PaytmGatewayClient.class,()->paytm).withBean(RedisLock.class,()->redis)
            .withBean(PaymentReconciliationService.class,()->mock(PaymentReconciliationService.class)).withBean("ownershipGuard",Object.class,Object::new)
            .run(c->{assertNull(c.getStartupFailure());assertFalse(c.containsBean("paymentReconciliationWorker"));});verifyNoInteractions(redis,phone,paytm);}
    @Test void enabledMisconfiguredContextFailsBeforeWorkerResources(){var redis=mock(RedisLock.class);new ApplicationContextRunner().withUserConfiguration(PaymentReconciliationSafetyGuard.class,PaymentReconciliationWorker.class)
            .withPropertyValues("vedicmeet.cron.payment-reconcile-enabled=true").withBean(PhonePeGatewayClient.class,()->phone).withBean(PaytmGatewayClient.class,()->paytm)
            .withBean(RedisLock.class,()->redis).withBean(PaymentReconciliationService.class,()->mock(PaymentReconciliationService.class)).withBean("ownershipGuard",Object.class,Object::new)
            .run(c->assertNotNull(c.getStartupFailure()));verifyNoInteractions(redis,phone,paytm);}
}
