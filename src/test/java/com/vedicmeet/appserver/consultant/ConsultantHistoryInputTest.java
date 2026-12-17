package com.vedicmeet.appserver.consultant;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.LinkedMultiValueMap;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ConsultantHistoryInputTest {
    CryptoService crypto=mock(CryptoService.class);ConsultantHistoryInput input=new ConsultantHistoryInput(crypto);
    @Test void queryWinsBodyValidationButDecryptedValuesDoNotReplaceOriginalQueryPagination(){when(crypto.dataDecryption("TEST")).thenReturn(Map.of("page","8","limit","4"));Map<String,Object> query=Map.of("reqData","TEST");input.validateRequestHistory(Map.of("extra","ignored after decrypt"),query);assertEquals(new ConsultantHistoryInput.Page(1,20,0),ConsultantHistoryInput.page(query,false));}
    @Test void bodyValidationDoesNotChangeQueryPaging(){input.validateRequestHistory(Map.of("page","8","limit","2"),Map.of());assertEquals(1,ConsultantHistoryInput.page(Map.of(),false).page());assertDoesNotThrow(()->input.validateRequestHistory(Map.of("page",2),Map.of("page","1")));}
    @Test void decryptedNonObjectAndInvalidCipherHaveDistinctLegacyStatuses(){when(crypto.dataDecryption("EMPTY")).thenReturn("");assertEquals(400,assertThrows(ConsultantHistoryInput.Invalid.class,()->input.validateRequestHistory(null,Map.of("reqData","EMPTY"))).status);when(crypto.dataDecryption("BROKEN")).thenThrow(new IllegalArgumentException("private-error"));var e=assertThrows(ConsultantHistoryInput.Invalid.class,()->input.validateRequestHistory(null,Map.of("reqData","BROKEN")));assertEquals(500,e.status);assertTrue(e.error);assertFalse(e.getMessage().contains("private"));}
    @Test void repeatedAndNestedExpressQueryCannotBecomeAllowedString(){for(String key:List.of("page[]","page[x]")){var q=new LinkedMultiValueMap<String,String>();q.add(key,"1");assertEquals("\"page\" must be a string",assertThrows(ConsultantHistoryInput.Invalid.class,()->input.validateRequestHistory(null,ConsultantHistoryInput.query(q))).getMessage());}var q=new LinkedMultiValueMap<String,String>();q.add("limit","1");q.add("limit","2");assertThrows(ConsultantHistoryInput.Invalid.class,()->input.validateRequestHistory(null,ConsultantHistoryInput.query(q)));}
    @Test void unknownAndArrayBodyErrorsKeepJoiOrdering(){assertEquals("\"page\" is not allowed to be empty",assertThrows(ConsultantHistoryInput.Invalid.class,()->input.validateRequestHistory(Map.of("other",1,"page",""),Map.of())).getMessage());assertEquals("\"0\" is not allowed",assertThrows(ConsultantHistoryInput.Invalid.class,()->input.validateRequestHistory(List.of("x"),Map.of())).getMessage());}
    @Test void pagingPreservesSourceZeroHexPrefixAndNegativeFollowUpClamping(){assertEquals(new ConsultantHistoryInput.Page(1,20,0),ConsultantHistoryInput.page(Map.of("page","0x2","limit","0"),false));assertEquals(new ConsultantHistoryInput.Page(2,10,10),ConsultantHistoryInput.page(Map.of("page","0x2","limit","0"),true));assertEquals(new ConsultantHistoryInput.Page(1,1,0),ConsultantHistoryInput.page(Map.of("page","-2","limit","-3"),true));assertEquals(new ConsultantHistoryInput.Page(2,3,3),ConsultantHistoryInput.page(Map.of("page","2more","limit","3.5"),false));}
    @ParameterizedTest @ValueSource(strings={"1001","2147483648","999999999999999999999999"})void oversizedLimitIsRejectedNotSilentlyClamped(String limit){assertThrows(ConsultantHistoryInput.Rejected.class,()->ConsultantHistoryInput.page(Map.of("limit",limit),false));}
    @Test void negativeBankAndOverflowSkipAreExplicitSafetyRejections(){assertThrows(ConsultantHistoryInput.Rejected.class,()->ConsultantHistoryInput.page(Map.of("page","-1"),false));assertThrows(ConsultantHistoryInput.Rejected.class,()->ConsultantHistoryInput.page(Map.of("page","2147483647","limit","2"),true));}
}
