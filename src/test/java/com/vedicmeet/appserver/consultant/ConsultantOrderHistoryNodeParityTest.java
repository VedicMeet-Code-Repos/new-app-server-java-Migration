package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUserArgumentResolver;
import com.vedicmeet.appserver.security.JwtAuthFilter;
import com.vedicmeet.appserver.security.RoleInterceptor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ConsultantOrderHistoryNodeParityTest {
    @ParameterizedTest
    @ValueSource(strings = {"user", "cons"})
    void currentNodeAuthorizationAllowsBothAccountTypesAndForwardsTheActualActor(String role) throws Exception {
        AuthUserService users = mock(AuthUserService.class);
        ConsultantMobileReadService reads = mock(ConsultantMobileReadService.class);
        ObjectId id = new ObjectId();
        AuthPrincipal principal = new AuthPrincipal(Map.of("_id", id.toHexString(), "role", role));
        Document actor = new Document("_id", id);
        when(users.loadForHttp(principal)).thenReturn(actor);
        when(users.load(any(AuthPrincipal.class))).thenReturn(actor);
        when(reads.orderHistory(eq(actor), eq(1), eq(10), isNull(), eq(role), eq("chat"), isNull()))
                .thenReturn(Map.of("totalOrder", 0, "totalOrderList", List.of()));

        MockMvcBuilders.standaloneSetup(new ConsultantMobileController(users, reads,
                        mock(ConsultantWalletReadService.class), mock(ConsultantMobileWriteService.class)))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .addInterceptors(new RoleInterceptor(users)).build()
                .perform(get("/v2/v1/cons/order/history").param("listFor", role)
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Order history"))
                .andExpect(jsonPath("$.result.totalOrder").value(0));
        verify(reads).orderHistory(actor, 1, 10, null, role, "chat", null);
    }
}
