package com.vedicmeet.appserver.testsupport;

import com.vedicmeet.appserver.offer.MongoDiscountWriteFence;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockito.MockedStatic;
import static org.mockito.Mockito.mockStatic;

/** Explicit dependency isolation for source-query and in-memory HTTP fixtures only. Native/guard tests NEVER use it. */
public final class DiscountFenceUnitStub implements BeforeEachCallback, AfterEachCallback {
    private MockedStatic<MongoDiscountWriteFence> stub;
    @Override public void beforeEach(ExtensionContext context) { stub = mockStatic(MongoDiscountWriteFence.class); }
    @Override public void afterEach(ExtensionContext context) { if (stub != null) stub.close(); }
}
