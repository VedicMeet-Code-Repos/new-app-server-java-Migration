package com.vedicmeet.appserver.discovery;

import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import java.util.stream.Stream;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual HTTP serialization/status + mocked decryption/actor/membership. Not an auth/Joi test. */
class DiscoveryListHttpContractTest {
    static Stream<Arguments> routes(){return Stream.of("/v2/user","/v2/v1/user").flatMap(base->Stream.of("consultant_list","top_consultant_list").map(name->Arguments.of(base+"/"+name,name.startsWith("top_")?"Top consultant list fetched successfully":"Consultant list fetched successfully")));}
    @ParameterizedTest @MethodSource("routes") void successRetainsEnvelopeAndDecryptedInput(String path,String message)throws Exception {check(path,message,false);}
    @ParameterizedTest @MethodSource("routes") void failuresUseNodeMainHandlerHttp500NotNestedHttp200(String path,String message)throws Exception {check(path,message,true);}
    void check(String path,String message,boolean fail)throws Exception {
        var list=mock(ConsultantListService.class);var auth=mock(AuthUserService.class);var membership=mock(MembershipService.class);var crypto=mock(CryptoService.class);
        var principal=new AuthPrincipal(Map.of("role","user","phone","7000000001","phonePrefix","91"));
        var user=new Document("isMembership",false);Map<String,Object> input=Map.of("page","2","ConsultType","CALL");
        when(auth.load(principal)).thenReturn(user);when(crypto.decryptToMap("synthetic-cipher")).thenReturn(input);
        if(fail)when(list.consultantList(input,user)).thenThrow(new IllegalStateException("SYNTHETIC_LIST_FAILURE"));
        else when(list.consultantList(input,user)).thenReturn(Map.of("list",List.of(),"total",0,"userMembership",Map.of("isMembership",false)));
        var controller=new UserDiscoveryController(mock(ConsultantDetailsService.class),list,auth,membership,crypto);
        HandlerMethodArgumentResolver actor=new HandlerMethodArgumentResolver(){
            public boolean supportsParameter(MethodParameter p){return p.getParameterType()==AuthPrincipal.class;}
            public Object resolveArgument(MethodParameter p,ModelAndViewContainer m,NativeWebRequest r,WebDataBinderFactory b){return principal;}
        };
        var mvc=MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(actor).build();
        var result=mvc.perform(post(path).contentType("application/json").content("{\"reqData\":\"synthetic-cipher\"}"))
            .andExpect(status().is(fail?500:200)).andExpect(jsonPath("$.success").value(!fail))
            .andExpect(jsonPath("$.code").value(fail?500:200)).andExpect(jsonPath("$.message").value(fail?"SYNTHETIC_LIST_FAILURE":message));
        if(fail)result.andExpect(jsonPath("$.result").isMap()).andExpect(jsonPath("$.trace").doesNotExist());
        else result.andExpect(jsonPath("$.result.list").isArray()).andExpect(jsonPath("$.result.total").value(0));
        verify(crypto).decryptToMap("synthetic-cipher");verify(auth).load(principal);verify(membership).applyMembership(user);verify(list).consultantList(input,user);
    }
}
