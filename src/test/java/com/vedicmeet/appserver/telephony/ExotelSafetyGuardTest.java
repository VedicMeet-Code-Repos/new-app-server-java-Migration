package com.vedicmeet.appserver.telephony;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExotelSafetyGuardTest {
    @Test void safeDefaultsDoNotNeedProviderCredentialsOrAConnection() {
        assertDoesNotThrow(() -> new ExotelSafetyGuard(false, false, false, false, false, "", "").verify());
    }
    @Test void missingCallbackOrNodeOwnerPreventsDialingAtStartup() {
        assertThrows(IllegalStateException.class, () -> new ExotelSafetyGuard(true, true, true, true, false, "test-only-token-012345678901234567890123", "java").verify());
        assertThrows(IllegalStateException.class, () -> new ExotelSafetyGuard(true, true, true, true, true, "test-only-token-012345678901234567890123", "node").verify());
    }
    @Test void explicitlyAssignedJavaTestOwnershipWithAllGatesCanStart() {
        assertDoesNotThrow(() -> new ExotelSafetyGuard(true, true, true, true, true, "test-only-token-012345678901234567890123", "java").verify());
    }
}
