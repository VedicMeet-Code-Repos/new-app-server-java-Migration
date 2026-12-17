package com.vedicmeet.appserver.consultant;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class ConsultantHistoryServiceTest {
    ConsultantHistoryStore store=mock(ConsultantHistoryStore.class);ConsultantHistoryService service=new ConsultantHistoryService(store,new ObjectMapper(),new AppConstants("test","test"));ObjectId owner=new ObjectId();Document actor=new Document("_id",owner);
    @Test void requestKindsAndPagingAlwaysUseActorNotQueryIdentity(){when(store.requests(any(),anyBoolean(),any())).thenReturn(new ConsultantHistoryStore.Slice(List.of(),12));var result=service.requests(actor,true,Map.of("consultantId",new ObjectId(),"page","2","limit","3"));verify(store).requests(owner,true,new ConsultantHistoryInput.Page(2,3,3));assertEquals(12L,result.get("total"));assertEquals(2,result.get("page"));}
    @Test void actualRoleControlsHistoryAndSourceConsultantIgnoresListForUser(){when(store.followUps(any(),anyBoolean(),anyString(),any())).thenReturn(new ConsultantHistoryStore.Slice(List.of(),0));service.followUps(actor,"consultant",Map.of("listFor","user","search"," Name.* "));verify(store).followUps(owner,true,"Name.*",new ConsultantHistoryInput.Page(1,10,0));}
    @Test void sourceUnsafeUserOverrideCannotQueryConsultantWithCollidingId(){assertThrows(ConsultantHistoryInput.Rejected.class,()->service.followUps(actor,"user",Map.of("listFor","cons")));verifyNoInteractions(store);}
    @Test void userQueryCannotSelectAnotherUsersIdAndResponseHasNoExtraPaging(){when(store.followUps(any(),anyBoolean(),anyString(),any())).thenReturn(new ConsultantHistoryStore.Slice(List.of(),0));assertEquals(Set.of("total","list"),service.followUps(actor,"user",Map.of("userId",new ObjectId())).keySet());verify(store).followUps(eq(owner),eq(false),eq(""),any());}
    @Test void invalidActorRoleAndOversizedSearchDoNotTouchMongo(){assertThrows(ConsultantHistoryInput.Rejected.class,()->service.requests(new Document(),true,Map.of()));assertThrows(ConsultantHistoryInput.Rejected.class,()->service.followUps(actor,"admin",Map.of()));assertThrows(ConsultantHistoryInput.Rejected.class,()->service.followUps(actor,"user",Map.of("search","x".repeat(257))));verifyNoInteractions(store);}
    @Test void payloadDoesNotCopyRequestOwnerOrPrivateAdminFields(){var row=new Document("_id",new ObjectId()).append("consultantId",new ObjectId()).append("approveStatus",1).append("requestType","BANK").append("privateAdmin","must not leak");when(store.requests(any(),anyBoolean(),any())).thenReturn(new ConsultantHistoryStore.Slice(List.of(row),1));String json=service.requests(actor,true,Map.of()).toString();assertFalse(json.contains("privateAdmin"));assertFalse(json.contains("consultantId"));}
    @Test void nullRoleIsControlledRejectionNotAnUnexpectedNullPointer(){assertThrows(ConsultantHistoryInput.Rejected.class,()->service.followUps(actor,null,Map.of()));verifyNoInteractions(store);}
}
