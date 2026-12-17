package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.JsonNode;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.ecommerce.CatalogFixture.*;

class NodeCatalogPricingContractTest {
    static Stream<JsonNode> prices(){return cases("priceCases");}
    @ParameterizedTest(name="{index} actual cached pricing/model") @MethodSource("prices")
    void actualMongooseAndSourceOfferCalculation(JsonNode c)throws Exception{var codec=new EcommerceCatalogModels(MEDIA);var raw=doc(c.get("raw"));var product=codec.render("product",raw,NOW,false);if(product.containsKey("categoryId")){Document category=references(c.get("categories")).get(EcommerceValues.id(raw.get("categoryId")));product.put("categoryId",category==null?null:codec.render("category",category,NOW,true));}var offers=rows(c.get("offers")).stream().map(o->codec.render("offer",o,NOW,false)).toList();assertEquals(c.get("expected"),canonical(EcommerceCatalogPricing.apply(product,offers,c.get("actor").asText(),c.get("platform").asText())),c.get("name").asText());}
    @Test void unknownBackofficeFieldsAreAnExplicitPrivacyDifference(){var policy=ROOT.get("policy");assertTrue(policy.get("source").has("privateBackofficeNote"));assertTrue(policy.get("source").has("device"));var publicDto=new EcommerceCatalogModels(MEDIA).render("product",doc(policy.get("raw")),NOW,false);assertFalse(publicDto.containsKey("privateBackofficeNote"));assertFalse(publicDto.containsKey("device"));assertTrue(publicDto.containsKey("userIds"),"Known Node targeting field is a separate privacy-review gate, not silently removed");}
}
