package com.vedicmeet.appserver.updates;

import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.nio.file.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual MVC/interceptors with synthetic principals/account lookup; JWT transport checked separately. */
class UpdatesMvcTest {
    @TempDir Path temporary;
    MockMvc mvc(boolean global,boolean ota){var cache=mock(CacheService.class);var storage=new UpdatesService(cache,temporary.resolve("update-bundles").toString(),"",false,"ota","","","","");var ops=new UpdatesOperationsService(storage,cache,ota,ota,global,"java",false,"qa");var users=mock(AuthUserService.class);when(users.loadForHttp(any())).thenReturn(new Document("_id","synthetic-admin"));return MockMvcBuilders.standaloneSetup(new UpdatesController(storage),new UpdatesOperationsController(ops)).setMessageConverters(new ByteArrayHttpMessageConverter(),new org.springframework.http.converter.StringHttpMessageConverter(java.nio.charset.StandardCharsets.UTF_8),new MappingJackson2HttpMessageConverter(UpdatesNodeParityTest.wire())).addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(global,UpdatesNodeParityTest.wire())).build();}
    static String[] writes={"/generate-manifest","/upload-android-bundle","/upload-ios-bundle","/theme/upload","/clear"};
    static MockHttpServletRequestBuilder write(String path){return (path.equals("/clear")?delete("/v2/updates"+path):post("/v2/updates"+path)).contentType(MediaType.APPLICATION_JSON).content("{}");}
    static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request,String role){return request.requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role,"_id","synthetic-admin")));}
    @Test void anonymousCallersCannotReachAnyReleaseMutation()throws Exception{var mvc=mvc(true,true);for(String path:writes)mvc.perform(write(path)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));assertFalse(Files.exists(temporary.resolve("update-bundles")));}
    @ParameterizedTest @ValueSource(strings={"null","\"hello\"","\"\""})void rawJsonSurvivesAStandardStringWriterBeforeJackson(String raw)throws Exception{Path root=temporary.resolve("update-bundles");Files.createDirectories(root.resolve("themes"));Files.writeString(root.resolve("manifest.json"),raw);Files.writeString(root.resolve("themes/theme.json"),raw);var mvc=mvc(false,false);for(String route:new String[]{"/v2/updates/manifest.json","/v2/updates/theme/theme.json"})mvc.perform(get(route)).andExpect(status().isOk()).andExpect(content().string(raw)).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));}
    @ParameterizedTest @ValueSource(strings={Role.USER,Role.CONSULTANT,Role.SUB_ADMIN})void nonAdminCannotReleaseOrClear(String role)throws Exception{var mvc=mvc(true,true);for(String path:writes)mvc.perform(as(write(path),role)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));assertFalse(Files.exists(temporary.resolve("update-bundles")));}
    @Test void globalAndOtaGatesIndependentlyPreventAuthenticatedMutation()throws Exception{var globalOff=mvc(false,true);var otaOff=mvc(true,false);for(String path:writes){globalOff.perform(as(write(path),Role.ADMIN)).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));otaOff.perform(as(write(path),Role.ADMIN)).andExpect(jsonPath("$.code").value("OTA_DISABLED"));}assertFalse(Files.exists(temporary.resolve("update-bundles")));}
    @Test void completeLocalReleaseReadAndThemeJourneyKeepsSourceEnvelopes()throws Exception{var mvc=mvc(true,true);mvc.perform(as(multipart("/v2/updates/upload-android-bundle").file(new MockMultipartFile("bundle","release.bundle","application/octet-stream","bundle".getBytes())),Role.ADMIN)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));mvc.perform(get("/v2/updates/index.android.bundle")).andExpect(status().isOk()).andExpect(header().string("Content-Type","application/javascript")).andExpect(header().string("Cache-Control","no-cache")).andExpect(content().bytes("bundle".getBytes()));mvc.perform(as(post("/v2/updates/generate-manifest").header("Host","ota.test").contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"2\"}"),Role.ADMIN)).andExpect(jsonPath("$.manifest.version").value("2"));mvc.perform(get("/v2/updates/manifest.json")).andExpect(jsonPath("$.version").value("2")).andExpect(jsonPath("$.manifest").doesNotExist());mvc.perform(as(post("/v2/updates/theme/upload").header("Host","ota.test").contentType(MediaType.APPLICATION_JSON).content("{\"themeConfig\":{\"color\":\"red\"},\"version\":\"2\"}"),Role.ADMIN)).andExpect(jsonPath("$.success").value(true));mvc.perform(get("/v2/updates/theme/theme.json")).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)).andExpect(jsonPath("$.color").value("red"));mvc.perform(get("/v2/updates/theme/manifest.json").header("Host","ota.test")).andExpect(jsonPath("$.themeUrl").value("http://ota.test/api/updates/theme/theme.json"));}
    @Test void validJsonArraysHaveSourceMissingPropertyValidation()throws Exception{var mvc=mvc(true,true);mvc.perform(as(post("/v2/updates/generate-manifest").contentType(MediaType.APPLICATION_JSON).content("[]"),Role.ADMIN)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Version is required"));mvc.perform(as(post("/v2/updates/theme/upload").contentType(MediaType.APPLICATION_JSON).content("[]"),Role.ADMIN)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Theme configuration is required"));}
    @Test void repeatedMultipartFieldCannotSilentlyPickOneBundle()throws Exception{var mvc=mvc(true,true);mvc.perform(as(multipart("/v2/updates/upload-android-bundle").file(new MockMultipartFile("bundle","a.bundle","text/plain",new byte[]{1})).file(new MockMultipartFile("bundle","b.bundle","text/plain",new byte[]{2})),Role.ADMIN)).andExpect(status().isInternalServerError()).andExpect(jsonPath("$.message").value("Error uploading Android bundle")).andExpect(jsonPath("$.error").value("OTA_OPERATION_FAILED"));assertFalse(Files.exists(temporary.resolve("update-bundles")));}
}
