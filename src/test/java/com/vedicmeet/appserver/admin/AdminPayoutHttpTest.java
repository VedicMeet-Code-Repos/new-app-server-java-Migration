package com.vedicmeet.appserver.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminPayoutHttpTest {
    private final AdminPayoutService service=mock(AdminPayoutService.class);
    private final AuthPrincipal admin=new AuthPrincipal(Map.of("role",Role.ADMIN));
    private MockMvc mvc(boolean writes){AuthUserService users=mock(AuthUserService.class);when(users.loadForHttp(any())).thenReturn(new Document("status",true));return MockMvcBuilders.standaloneSetup(new AdminPayoutController(service)).addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(writes,new ObjectMapper())).build();}
    @Test void exportReturnsBinaryWorkbookAndAttachmentNotEmptyCsv()throws Exception{
        when(service.export(anyMap())).thenReturn(new AdminPayoutWorkbookService.Export(new byte[]{1,2,3},"test.xlsx"));
        mvc(false).perform(get("/v2/admin/payout/export").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.containsString("test.xlsx"))).andExpect(content().bytes(new byte[]{1,2,3}));
    }
    @Test void bankExportsAndSettlementAreNoLongerPublic()throws Exception{
        mvc(true).perform(get("/v2/admin/payout/export")).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        mvc(true).perform(multipart("/v2/admin/payout/upload-with-settlement").file(new MockMultipartFile("payOut",new byte[]{1}))).andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(service);
    }
    @Test void userRoleCannotAccessBankInformation()throws Exception{
        mvc(true).perform(get("/v2/admin/payout").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",Role.USER)))).andExpect(jsonPath("$.message").value("Invalid token"));verifyNoInteractions(service);
    }
    @Test void globalGateStopsMultipartBeforeReadingFileOrMovingMoney()throws Exception{
        mvc(false).perform(multipart("/v2/admin/payout/upload-with-settlement").file(new MockMultipartFile("payOut",new byte[]{1})).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));verifyNoInteractions(service);
    }
    @Test void realMultipartFileIsForwardedAndSuccessEnvelopeRetainsNodeShape()throws Exception{
        var file=new MockMultipartFile("payOut","test.xlsx","application/octet-stream",new byte[]{1});when(service.uploadWithSettlement(anyMap(),any())).thenReturn(Map.of("totalProcessed",1,"totalSettled",0));
        mvc(true).perform(multipart("/v2/admin/payout/upload-with-settlement").file(file).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.result.totalProcessed").value(1));verify(service).uploadWithSettlement(anyMap(),eq(file));
    }
    @Test void duplicateFilePartsNeverReachTheService()throws Exception{
        mvc(true).perform(multipart("/v2/admin/payout/upload-with-settlement").file(new MockMultipartFile("payOut",new byte[]{1})).file(new MockMultipartFile("payOut",new byte[]{2})).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500));verifyNoInteractions(service);
    }
    @Test void infrastructureErrorsAreRedactedWhileBodyAndHttpFailureContractsRemain()throws Exception{
        when(service.uploadWithSettlement(anyMap())).thenThrow(new IllegalStateException("synthetic internal address or credential detail"));
        mvc(true).perform(post("/v2/admin/payout/upload-with-settlement").contentType(MediaType.APPLICATION_JSON).content("{}").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("Internal server error")).andExpect(jsonPath("$.result").isMap());
    }
    @Test void listValidatorRetainsJoiHttp400Envelope()throws Exception{
        mvc(false).perform(get("/v2/admin/payout/export").param("limit","").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(false)).andExpect(jsonPath("$.result").isArray());verifyNoInteractions(service);
    }
    @Test void periodExportForwardsItsFilterAndReturnsWorkbookBytes()throws Exception{
        when(service.exportWithPeriod(anyMap())).thenReturn(new AdminPayoutWorkbookService.Export(new byte[]{3,2,1},"period.xlsx"));
        mvc(false).perform(get("/v2/admin/payout/export-with-period").param("filter","lastmonth").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(content().bytes(new byte[]{3,2,1}));
        verify(service).exportWithPeriod(Map.of("filter","lastmonth"));
    }
    @Test void listAndSpecificMonthKeepTheCompleteLegacyResultEnvelopesIncludingNullTrack()throws Exception{
        when(service.list(anyMap())).thenReturn(Map.of("finalList",List.of(),"total",0));
        Map<String,Object> month=new LinkedHashMap<>();month.put("finalList",List.of());month.put("total",0);month.put("prevPayoutTrack",null);
        when(service.specificMonth(anyMap())).thenReturn(month);
        mvc(false).perform(get("/v2/admin/payout").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(content().json("{code:200,success:true,message:'Payout list fetched successfully',result:{finalList:[],total:0}}",true));
        mvc(false).perform(get("/v2/admin/payout/specific-month").param("month","November").param("year","2026").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(content().json("{code:200,success:true,message:'Payout list fetched successfully',result:{finalList:[],total:0,prevPayoutTrack:null}}",true));
        verify(service).specificMonth(Map.of("month","November","year","2026"));
    }
    @Test void activeSubAdminCanReadButUnknownListKeysStillFailValidation()throws Exception{
        AuthPrincipal subAdmin=new AuthPrincipal(Map.of("role",Role.SUB_ADMIN));when(service.list(anyMap())).thenReturn(Map.of("finalList",List.of(),"total",0));
        mvc(false).perform(get("/v2/admin/payout").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,subAdmin)).andExpect(jsonPath("$.success").value(true));
        mvc(false).perform(get("/v2/admin/payout").param("wallet","999").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,subAdmin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("\"wallet\" is not allowed"));
    }
}
