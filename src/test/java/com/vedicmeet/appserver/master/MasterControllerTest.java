package com.vedicmeet.appserver.master;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Faithful-behaviour test for the dead-route GET /master/getCategory. Node calls
 * MasterService.getCategory(req) which does not exist, so every request yields the
 * TypeError 500-envelope. We assert that exact envelope here.
 */
class MasterControllerTest {

    private final MasterService masterService = mock(MasterService.class);
    private final MasterController controller = new MasterController(masterService);

    @Test
    void getCategoryIsAlwaysTheTypeErrorEnvelope() {
        var res = controller.getCategory();
        assertFalse(res.isSuccess());
        assertEquals(500, res.getCode());
        assertEquals("MasterService.getCategory is not a function", res.getMessage());
        assertEquals(Map.of(), res.getResult());
    }
}
