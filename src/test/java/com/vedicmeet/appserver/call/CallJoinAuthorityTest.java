package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallJoinAuthorityTest {
    static final String R="6a0000000000000000000001",U="6a0000000000000000000002",C="6a0000000000000000000003";
    Document row;CallJoinAuthority authority;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        var mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class);
        when(mongo.getCollection(anyString())).thenReturn(rows);when(rows.find(any(Bson.class))).thenAnswer(i->CallOpeningPreparationStoreTest.found(row));
        row=new Document("_id",new ObjectId(R)).append("user_id",U).append("consultant_id",C).append("threadId","chat-thread").append("status","progress")
                .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("mode","chat"))
                .append("timeLap",new Document("startTime",new Date(1000)));
        authority=new CallJoinAuthority(mongo,new ObjectMapper());
    }
    Map<String,Object> payload(){return CallAcceptService.joinPayload(row,SessionAccessibilities.resolve(row));}
    @Test void ticketBindsInternalWaitlistButWireRoomRemainsChatThread(){
        var data=payload();var ticket=authority.bind(U,data);assertEquals(R,ticket.waitlistId());assertEquals("chat-thread",data.get("roomId"));
        assertEquals(ticket,CallJoinAuthority.Ticket.read(ticket.wire()));assertEquals("JoinAuthority[redacted]",ticket.toString());assertTrue(authority.current(ticket,data));
    }
    @ParameterizedTest @ValueSource(strings={"status","attempt","user","consultant","owner","start","thread","mode","terminal","completion","rejoin"})
    void staleAttemptOrChangedPayloadCannotAuthorizeNewSends(String field){
        var data=payload();var ticket=authority.bind(U,data);Document info=row.get("session_info",Document.class);
        switch(field){case "status"->row.put("status","completed");case "attempt"->info.put("callAttemptId","B");case "user"->row.put("user_id",C);
            case "consultant"->row.put("consultant_id",U);case "owner"->info.put("callOwner","node");case "start"->row.get("timeLap",Document.class).put("startTime",new Date(2000));
            case "thread"->row.put("threadId","wrong-thread");case "mode"->info.put("mode","video");case "terminal"->info.put("terminalEffectsPending",true);
            case "completion"->info.put("completionEffectsPending",true);case "rejoin"->info.put("scheduledRejoin",new Document());default->fail();}
        assertFalse(authority.current(ticket,data));
    }
    @Test void otherRecipientOrChangedAccessibilityCannotBeInjected(){
        var data=payload();assertThrows(IllegalStateException.class,()->authority.bind(R,data));data.put("accessbilities",List.of("video"));
        assertThrows(IllegalStateException.class,()->authority.bind(U,data));
    }
}
