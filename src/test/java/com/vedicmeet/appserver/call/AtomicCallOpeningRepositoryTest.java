package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.Date;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Command/response contracts. Actual Lua cases are separate real-datastore tests. */
class AtomicCallOpeningRepositoryTest {
    static CallOpeningAdmissionEvidence proof(){
        String room="6a"+"0".repeat(21)+"1",user="6a"+"0".repeat(21)+"2",cons="6a"+"0".repeat(21)+"3";
        return new CallOpeningAdmissionEvidence(CallOpeningPreparationStore.TYPE+":"+room+":A","OPEN_ADMISSION:test",room,user,cons,"A","a".repeat(64),new Date(1000),"cons");
    }
    @ParameterizedTest @EnumSource(AtomicCallOpeningRepository.Kind.class) @SuppressWarnings("unchecked")
    void phaseAndEvidenceComeFromOneAtomicExecution(AtomicCallOpeningRepository.Kind kind){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString()))
                .thenReturn(List.of(kind.name(),"owner","java","attemptId","A","status","partially_accepted"));
        var result=new AtomicCallOpeningRepository(redis).admit(proof(),2000);
        assertEquals(kind,result.kind());assertEquals("A",result.call().get("attemptId"));assertEquals("partially_accepted",result.call().get("status"));
        verify(redis,never()).opsForHash();verify(redis,never()).delete(anyString());
    }
    @Test @SuppressWarnings("unchecked") void admissionChecksRetirementAndUnknownLeasesWithoutRoomDeletionOrTtlRefresh(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);var proof=proof();
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString())).thenReturn(List.of("CREATED"));
        new AtomicCallOpeningRepository(redis).admit(proof,2000);
        ArgumentCaptor<DefaultRedisScript> script=ArgumentCaptor.forClass(DefaultRedisScript.class);
        verify(redis).execute(script.capture(),eq(List.of(proof.roomId(),"lock:consultant-call:"+proof.consultantId(),
                CallAcceptanceEvidence.retirementKey(proof.roomId(),"A"),AtomicCallOpeningRepository.runtimeProofKey(proof))),
                eq(proof.operationId()),eq(proof.userId()),eq(proof.consultantId()),eq("A"),eq(proof.admissionId()),eq(proof.planDigest()),eq("1000"),eq("2000"),eq(proof.token()),eq("cons"));
        String lua=script.getValue().getScriptAsString();
        assertFalse(lua.contains("'DEL'"));assertTrue(lua.contains("started+14400000-now"));
        assertTrue(lua.indexOf("EXISTS',KEYS[3]")<lua.indexOf("redis.call('HSET'"));
        assertTrue(lua.indexOf("if phase=='accepted'")<lua.indexOf("redis.call('HSET'"));
        assertTrue(lua.indexOf("if created then")<lua.indexOf("'PEXPIRE'"));
        verify(redis,never()).delete(anyString());
    }
    @Test void unknownRedisOutcomeIsNotPermissionToContinue(){
        var repo=new AtomicCallOpeningRepository(mock(StringRedisTemplate.class));
        assertThrows(IllegalStateException.class,()->repo.admit(proof(),2000));
    }
    @Test @SuppressWarnings("unchecked") void malformedAtomicReplyCannotBecomeAnInitiatedCall(){
        var redis=mock(StringRedisTemplate.class);
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString())).thenReturn(List.of("NOT_A_PHASE"));
        assertThrows(IllegalStateException.class,()->new AtomicCallOpeningRepository(redis).admit(proof(),2000));
    }
    @Test void admissionTokenBindsItsOriginalTime(){
        var one=proof();var two=new CallOpeningAdmissionEvidence(one.operationId(),one.admissionId(),one.roomId(),one.userId(),one.consultantId(),one.attemptId(),one.planDigest(),new Date(1001),one.callBy());
        assertNotEquals(one.token(),two.token());assertEquals(1000,one.startedAt().getTime());
    }
}
