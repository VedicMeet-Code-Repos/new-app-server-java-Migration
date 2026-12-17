package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class PostCallTemplateNodeOracleTest {
    @Test void walletAndCouponTemplatesMatchActualPinnedExportsIncludingEmojiAndSpaces()throws Exception{
        ObjectMapper mapper=new ObjectMapper();try(var input=getClass().getResourceAsStream("/post-call-node-735a12d.json")){
            assertNotNull(input);JsonNode templates=mapper.readTree(input).path("templates");
            check(mapper,templates,"WALLET_COINS_ADDED",PostCallNotificationTemplates.wallet(12.5,true));
            check(mapper,templates,"WALLET_COINS_DEDUCTED",PostCallNotificationTemplates.wallet(12.5,false));
            check(mapper,templates,"WELCOME_FIRST_COUPON_ADDED",PostCallNotificationTemplates.coupon(1,false));
            check(mapper,templates,"WELCOME_FIRST_COUPON_ADDED2",PostCallNotificationTemplates.coupon(1,true));
            check(mapper,templates,"WELCOME_SECOND_THIRD_COUPON_ADDED",PostCallNotificationTemplates.coupon(2,false));
            assertNull(PostCallNotificationTemplates.wallet(12.5,true).type());assertEquals("user",PostCallNotificationTemplates.coupon(1,true).type());
        }
    }
    private void check(ObjectMapper mapper,JsonNode expected,String name,PostCallNotificationTemplates.Notice actual){
        assertEquals(expected.path(name),mapper.valueToTree(Map.of("title",actual.title(),"body",actual.body(),"data",actual.data())));}
}
