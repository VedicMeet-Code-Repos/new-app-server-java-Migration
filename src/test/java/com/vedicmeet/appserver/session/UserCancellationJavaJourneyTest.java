package com.vedicmeet.appserver.session;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.call.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real Java MVC -> call-status service -> cancel facade -> ingress. Mongo/coordinator are
 * modeled; this is NOT replica-set rollback proof, a running Node diff or socket delivery.
 */
class UserCancellationJavaJourneyTest {
    final MongoTemplate mongo=mock(MongoTemplate.class);final MongoCallTerminalStore store=mock(MongoCallTerminalStore.class);
    final CallTerminalCoordinator coordinator=mock(CallTerminalCoordinator.class);final JavaCallTimerService timers=mock(JavaCallTimerService.class);
    final AuthUserService users=mock(AuthUserService.class);final AuthPrincipal principal=new AuthPrincipal(Map.of("role","user","phone","test-phone"));
    @SuppressWarnings("unchecked") final MongoCollection<Document> rings=mock(MongoCollection.class);
    @SuppressWarnings("unchecked") final FindIterable<Document> cursor=mock(FindIterable.class);
    final ObjectId ringId=new ObjectId();Document pending,row;boolean unknown;
    final AtomicReference<MongoCallTerminalStore.Request> captured=new AtomicReference<>();
    @BeforeEach void setup(){when(mongo.getCollection(Collections.CALL_INITIATED)).thenReturn(rings);when(rings.find(any(Bson.class))).thenReturn(cursor);
        pending=new Document("_id",ringId).append("owner","java").append("attemptId","A").append("userId","U").append("roomId","R")
                .append("userPayload",new Document("sessionId","R"));when(cursor.first()).thenAnswer(i->pending);
        row=new Document("_id","R").append("user_id","U").append("consultant_id","C").append("used_for","session").append("status","initiated")
                .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("price",10).append("sessionMeta",new Document("sessionTimeInMinutes",15)));
        when(store.waitlist("R")).thenAnswer(i->row);when(users.load(principal)).thenReturn(new Document("_id","U"));
        when(coordinator.submit(any())).thenAnswer(i->{var r=i.getArgument(0,MongoCallTerminalStore.Request.class);captured.set(r);
            if(unknown)throw new IllegalStateException("TERMINAL_COMMIT_NOT_PROVEN");
            return new Document("_id",MongoCallTerminalStore.intentId(r)).append("owner","java").append("kind",r.kind().name()).append("roomId",r.roomId())
                    .append("userId",r.userId()).append("consultantId",r.consultantId()).append("attemptId",r.attemptId()).append("callType",r.callType())
                    .append("beforeAcceptOnly",r.beforeAcceptOnly()).append("providerSid",r.providerSid()).append("timerProof",r.timerProof())
                    .append("state","COMMITTED").append("result",new Document("outcome","CANCELLED"));});}
    MockMvc mvc(boolean enabled){var entry=new CallTerminalEntryService(store,coordinator,timers);
        var service=new UserSessionCallService(mongo,mock(CallAcceptService.class),new CallCancelService(entry));
        return MockMvcBuilders.standaloneSetup(new UserSessionCallController(service,users,enabled)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).build();}
    @ParameterizedTest @ValueSource(strings={"/v2/user/session","/v2/v1/user/session"})
    void bothLegacyMountsReachTheSameBoundRefundIntentAndKeepExactResponse(String base)throws Exception{
        mvc(true).perform(post(base+"/call_status").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,principal).contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"cancel\",\"userId\":\"attacker\",\"attemptId\":\"forged\"}"))
                .andExpect(status().isOk()).andExpect(content().json("{\"success\":true,\"message\":\"Call status deleted successfully\"}",true));
        var r=captured.get();assertEquals("U",r.requestedUser());assertNull(r.requestedConsultant());assertEquals("C",r.consultantId());assertEquals("A",r.attemptId());assertTrue(r.beforeAcceptOnly());assertEquals("session",r.callType());
        var filter=ArgumentCaptor.forClass(Bson.class);verify(rings).findOneAndDelete(filter.capture());assertEquals(ringId,((Document)filter.getValue()).get("_id"));assertEquals("A",((Document)filter.getValue()).get("attemptId"));}
    @Test void unknownCommitKeepsHttp200FailureEnvelopeAndOriginalRecordForRetry()throws Exception{unknown=true;
        mvc(true).perform(post("/v2/user/session/call_status").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,principal).contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"cancel\"}"))
                .andExpect(status().isOk()).andExpect(content().json("{\"success\":false,\"message\":\"TERMINAL_COMMIT_NOT_PROVEN\"}",true));
        verify(rings,never()).findOneAndDelete(any(Bson.class));assertNotNull(pending);}
    @Test void stalePushAttemptCannotCancelANewerCall()throws Exception{pending.put("attemptId","old-A");
        mvc(true).perform(post("/v2/user/session/call_status").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,principal).contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"cancel\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));verifyNoInteractions(coordinator);assertNull(captured.get());
        verify(rings).findOneAndDelete(argThat((Bson filter)->"old-A".equals(((Document)filter).get("attemptId"))));}
    @Test void disabledCallExecutionCannotReadOrMutateAnything()throws Exception{
        mvc(false).perform(post("/v2/user/session/call_status").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,principal).contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"cancel\"}"))
                .andExpect(status().isOk()).andExpect(content().json("{\"success\":false,\"message\":\"Java call execution is disabled\"}",true));
        verifyNoInteractions(mongo,store,coordinator,users,timers);}
}
