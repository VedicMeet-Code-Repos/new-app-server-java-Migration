package com.vedicmeet.appserver.session;
import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class BookingChatSourceContractTest {
    final ObjectMapper mapper=new ObjectMapper();
    JsonNode fixtures()throws Exception{try(var in=getClass().getResourceAsStream("/booking-chat-node-contracts.json")){assertNotNull(in);return mapper.readTree(in);}}
    @TestFactory List<DynamicTest> actualPinnedNodeRawFormMatchesTheDurableJavaSnapshot()throws Exception{List<DynamicTest> tests=new ArrayList<>();for(JsonNode c:fixtures().get("forms"))tests.add(DynamicTest.dynamicTest(c.get("name").asText(),()->{try(var r=new BookingCommitFixture.Rig()){
        Map<String,Object> request=mapper.convertValue(c.get("input"),Map.class);request.put("sessionMeta",Map.of("consultantId",BookingCommitFixture.CONSULTANT.toHexString(),"mode","chat"));
        r.service.book(r.user(),request);var payload=ArgumentCaptor.forClass(Document.class);verify(r.outbox).enqueue(startsWith("BOOKING_CHAT_FORM:"),eq(BookingChatFormDeliveryService.TYPE),payload.capture());
        assertEquals(c.get("expected"),mapper.valueToTree(payload.getValue().get("form")));assertEquals(1,payload.getValue().get("deliveryVersion"));
        assertEquals(r.user().get("details",Document.class).get("phone"),r.rows(Collections.WAITLISTS).get(0).get("request_form",Document.class).get("phoneNumber"));
        verify(r.chat,never()).feedFirstMessageForm(anyMap());}}));return tests;}
    @Test void actualChatHandlerShowsWhyUnknownPostCannotBeBlindlyRetried()throws Exception{JsonNode root=fixtures();assertEquals("367678b2e047a1d0904be65c30fba18e535ae3c4",root.get("chatRef").asText());for(JsonNode c:root.get("append")){String name=c.get("name").asText();if(name.equals("repeat same append")||name.equals("idempotency extra ignored")){assertEquals(2,c.get("saved").size());assertNotEquals(c.get("responses").get(0).get("data"),c.get("responses").get(1).get("data"));}if(name.equals("save outcome uncertain")){assertEquals(1,c.get("saved").size());assertFalse(c.get("responses").get(0).get("success").asBoolean());}if(name.equals("success")){assertTrue(c.get("responses").get(0).get("success").asBoolean());assertTrue(org.bson.types.ObjectId.isValid(c.get("responses").get(0).get("data").asText()));}}}
    @Test void formObligationIsStagedBeforeAnyCallOrPostBookingJob(){try(var r=new BookingCommitFixture.Rig()){r.service.book(r.user(),r.request());var order=inOrder(r.outbox);order.verify(r.outbox).enqueue(startsWith("BOOKING_CHAT_FORM:"),eq(BookingChatFormDeliveryService.TYPE),any());order.verify(r.outbox).enqueue(startsWith("CALL_INITIATE:"),eq("CALL_INITIATE"),any());order.verify(r.outbox).enqueue(startsWith("BOOKING_POST:"),eq("BOOKING_POST_PROCESSING"),any());}}
}
