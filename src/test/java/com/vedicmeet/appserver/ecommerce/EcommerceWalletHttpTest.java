package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
class EcommerceWalletHttpTest {
    static final String BASE="/v2/v1/ecommerce/payment/wallet";EcommerceWalletService service=mock(EcommerceWalletService.class);AuthUserService users=mock(AuthUserService.class);TokenRevocationService revoked=mock(TokenRevocationService.class);AuthPrincipal user=new AuthPrincipal(Map.of("role","user"));
    @BeforeEach void setup(){when(users.loadForHttp(any())).thenReturn(new Document("_id",USER));when(service.pay(anyMap(),any())).thenReturn(Map.of("paymentMethod","WALLET","walletBalance",10));}
    MockMvc http(boolean writes){return MockMvcBuilders.standaloneSetup(new EcommerceWalletController(service,users,revoked)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(writes,new ObjectMapper())).build();}
    @Test void globalWriteGateStopsBeforeAnyAuthenticationOrFinancialIO()throws Exception{http(false).perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));verifyNoInteractions(service,users);}
    @Test void guestsBodyOwnersConsultantsAndAdminsCannotSpendAUserWallet()throws Exception{var app=http(true);app.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content("{\"userId\":\""+USER+"\"}")).andExpect(jsonPath("$.message").value("USER_NOT_FOUND"));for(String role:List.of("consultant","admin"))app.perform(post(BASE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role))).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(jsonPath("$.message").value("USER_NOT_FOUND"));verifyNoInteractions(service);}
    @Test void blockedRevokedAndVersionInvalidActorsNeverPay()throws Exception{var app=http(true);when(revoked.isRevoked(user)).thenReturn(true);app.perform(post(BASE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(jsonPath("$.success").value(false));when(revoked.isRevoked(user)).thenReturn(false);when(users.loadForHttp(any())).thenReturn(null);app.perform(post(BASE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void onlyShippingScreenAndTrustedPlatformReachTheService()throws Exception{http(true).perform(post(BASE).param("platform","ios").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"Test\",\"userId\":\"fake\",\"total\":1,\"couponCode\":\"FAKE\",\"paymentMethod\":\"COD\",\"platform\":\"android\",\"__paymentVerified\":true,\"__couponUsageConsumed\":true,\"walletTransactionId\":\"fake\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Paid with wallet coins. Order placed successfully"));verify(service).pay(Map.of("fullName","Test","platform","ios"),new EcommerceCartEngine.Actor(USER,"user"));}
    @Test void insufficientBalanceHasExactRichSoftErrorContract()throws Exception{when(service.pay(anyMap(),any())).thenThrow(new EcommerceWalletPlan.Insufficient(10,118));http(true).perform(post(BASE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(content().json("{\"code\":400,\"success\":false,\"message\":\"INSUFFICIENT_WALLET_BALANCE\",\"result\":{\"errorCode\":\"INSUFFICIENT_WALLET_BALANCE\",\"walletBalance\":10,\"requiredAmount\":118,\"shortfall\":108}}",true));}
    @Test void knownErrorsPreservedButPrivateStorageErrorsAreRedacted()throws Exception{when(service.pay(anyMap(),any())).thenThrow(new EcommerceValues.Rejected("CART_EMPTY")).thenThrow(new IllegalStateException("synthetic private query"));var app=http(true);app.perform(post(BASE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(jsonPath("$.message").value("CART_EMPTY"));app.perform(post(BASE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(jsonPath("$.message").value("Unable to pay with wallet"));}
    @Test void malformedOrWrongTopLevelJsonNeverCallsFinancialService()throws Exception{for(String body:List.of("{","[]","null"))http(true).perform(post(BASE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());verifyNoInteractions(service);}
}
