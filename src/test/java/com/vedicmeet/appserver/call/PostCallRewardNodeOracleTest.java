package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import static org.junit.jupiter.api.Assertions.*;

/** Fixture executes the pinned Node method, not a rewritten expected formula. */
class PostCallRewardNodeOracleTest {
    static Stream<Arguments> sourceCases()throws Exception{
        try(var input=PostCallRewardNodeOracleTest.class.getResourceAsStream("/post-call-node-735a12d.json")){
            assertNotNull(input);JsonNode root=new ObjectMapper().readTree(input);
            assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());
            return StreamSupport.stream(root.path("cases").spliterator(),false).map(c->Arguments.of(c.path("sessionType").asText(),
                    c.path("bookType").isNull()?null:c.path("bookType").asText(),c.path("seconds").asDouble(),c.path("expected").path("reward").asDouble()));
        }
    }
    @ParameterizedTest(name="{0}/{1}/{2}s") @MethodSource("sourceCases")
    void rewardMatchesActualPinnedNodeForEverySessionAndBookingType(String type,String book,double seconds,double expected){
        assertEquals(expected,CallPostCallMoneyService.reward(new Document("sessionType",type).append("bookType",book).append("callDurationSeconds",seconds)));
    }
}
