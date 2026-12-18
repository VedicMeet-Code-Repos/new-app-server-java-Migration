package com.vedicmeet.appserver.master;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Node recharge-options-helper.js (production 554e0d9, 091602d). */
class RechargeOptionsServiceTest {

    private final ObjectId idA = new ObjectId(), idB = new ObjectId(), idC = new ObjectId(),
            idD = new ObjectId(), idE = new ObjectId();

    private Document plan(ObjectId id, int amount, Object tier) {
        return new Document("_id", id).append("rechargeAmount", amount).append("applicableOnConsultationComplete", tier);
    }

    private List<Document> plans() {
        return new ArrayList<>(List.of(
                plan(idD, 1000, "ALL"),
                plan(idA, 100, 0),
                plan(idC, 500, 2),
                plan(idB, 200, 1),
                plan(idE, 50, List.of(1, 2))));
    }

    private static List<Object> ids(List<Document> list) {
        return list.stream().map(d -> d.get("_id")).toList();
    }

    @Test
    void defaultsMatchNode() {
        Document stages = (Document) RechargeOptionsService.defaultConfig().get("stages");
        assertEquals(List.of("0", "1", "ongoing"), new ArrayList<>(stages.keySet()));
        Document ongoing = (Document) stages.get("ongoing");
        assertEquals(2, ongoing.get("minConsultations"));
        assertEquals(Arrays.asList(2, 3, "ongoing"), ongoing.get("tiers"));
        assertEquals(List.of(1), ongoing.get("fallbackTiers"));
        assertEquals(true, ongoing.get("includeGeneral"));
        assertEquals(true, ongoing.get("fallbackToAll"));
        assertNull(ongoing.get("maxOptions"));
        Document first = (Document) stages.get("0");
        assertEquals(List.of(0), first.get("tiers"));
        assertEquals(List.of(1), first.get("fallbackTiers"));
        assertEquals(false, first.get("includeGeneral"));
        assertEquals("tiers", first.get("selectionMode"));
    }

    @Test
    void stageZeroOffersOnlyFirstTimePlans() {
        assertEquals(List.of(idA), ids(RechargeOptionsService.filterForStage(plans(), 0, null)));
    }

    @Test
    void stageOneOffersTierOnePlansSortedCheapestFirst() {
        assertEquals(List.of(idE, idB), ids(RechargeOptionsService.filterForStage(plans(), 1, null)));
    }

    @Test
    void ongoingStageIncludesGeneralPlansAndAnyTierThatNamesTheCount() {
        assertEquals(List.of(idE, idC, idD), ids(RechargeOptionsService.filterForStage(plans(), 5, null)));
        // exactly 2 completed consultations is already the ongoing rule (no explicit stage "2")
        assertEquals(List.of(idE, idC, idD), ids(RechargeOptionsService.filterForStage(plans(), 2, null)));
    }

    @Test
    void emptyPrimaryMatchFallsBackToTheFallbackTiersThenToAll() {
        List<Document> onlyTierOne = new ArrayList<>(List.of(plan(idB, 200, 1), plan(idA, 100, 7)));
        // stage 0: tiers [0] has no match, fallback [1] does
        assertEquals(List.of(idB), ids(RechargeOptionsService.filterForStage(onlyTierOne, 0, null)));
        // stage 1: nothing for tier 1 except idB; remove it so only the fallbackToAll rule is left
        List<Document> unrelated = new ArrayList<>(List.of(plan(idC, 500, 9), plan(idA, 100, 7)));
        assertEquals(List.of(idA, idC), ids(RechargeOptionsService.filterForStage(unrelated, 1, null)));
        Document noFallback = new Document("stages", new Document("1", new Document("fallbackToAll", false)));
        assertEquals(List.of(), RechargeOptionsService.filterForStage(unrelated, 1, noFallback));
    }

    @Test
    void specificModeSelectsPlanIdsAndMaxOptionsCaps() {
        Document config = new Document("stages", new Document("1", new Document("selectionMode", "specific")
                .append("planIds", List.of(idD.toHexString(), idC.toHexString())).append("maxOptions", "1")));
        assertEquals(List.of(idC), ids(RechargeOptionsService.filterForStage(plans(), 1, config)));
        // specific ids that match nothing fall through to the tier rule
        Document missing = new Document("stages", new Document("1", new Document("selectionMode", "specific")
                .append("planIds", List.of(new ObjectId().toHexString()))));
        assertEquals(List.of(idE, idB), ids(RechargeOptionsService.filterForStage(plans(), 1, missing)));
    }

    @Test
    void normaliseKeepsDefaultsExplicitNumericStagesAndCleansMaxOptions() {
        Document raw = new Document("stages", new Document("3", new Document("tiers", List.of(3)).append("maxOptions", 2.9))
                .append("ongoing", new Document("maxOptions", 0)).append("junk", "not-an-object"));
        Document stages = (Document) RechargeOptionsService.normalizeConfig(raw).get("stages");
        assertTrue(stages.containsKey("3"));
        assertFalse(stages.containsKey("junk"));
        assertEquals(2, ((Document) stages.get("3")).get("maxOptions"));
        assertEquals(List.of(3), ((Document) stages.get("3")).get("tiers"));
        assertEquals(true, ((Document) stages.get("3")).get("includeGeneral")); // inherits ongoing defaults
        assertNull(((Document) stages.get("ongoing")).get("maxOptions"));
        assertEquals(List.of(1), ((Document) stages.get("1")).get("tiers"));
        assertEquals(1, RechargeOptionsService.normalizeConfig(null).get("stages", Document.class).get("1",
                Document.class).get("tiers", List.class).size());
    }

    @Test
    void deviceTypeNormalisationIsIosOrAndroid() {
        assertEquals("iOS", RechargeOptionsService.normalizeDeviceType("IOS"));
        assertEquals("ANDROID", RechargeOptionsService.normalizeDeviceType("android"));
        assertEquals("ANDROID", RechargeOptionsService.normalizeDeviceType(null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolveReadsPlansForTheDeviceAndAll_andDropsNullExpiry() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> plansCol = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.MEMBERSHIP_DISCOUNTS)).thenReturn(plansCol);
        FindIterable<Document> find = mock(FindIterable.class);
        when(plansCol.find(any(Bson.class))).thenReturn(find);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.into(any(List.class))).thenAnswer(i -> {
            ((List<Document>) i.getArgument(0)).add(plan(idA, 100, 0).append("rechargeOfferExpiry", null));
            return i.getArgument(0);
        });

        var resolved = new RechargeOptionsService(mongo).resolve(0, "ios", new Document("for", "rechargeOptionsConfig"));

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(plansCol).find(filter.capture());
        assertEquals(new Document("status", true).append("type", "recharge")
                .append("platform", new Document("$in", List.of("iOS", "ALL"))), filter.getValue());
        assertEquals(1, resolved.rechargeOptions().size());
        assertFalse(resolved.rechargeOptions().get(0).containsKey("rechargeOfferExpiry"));
        // a present seed row (even with no data) is used as is: no seeding write
        verify(mongo, never()).getCollection(Collections.SEED_MASTERS);
    }

    @Test
    @SuppressWarnings("unchecked")
    void missingSeedRowIsSeededIdempotentlyAndFailuresAreSwallowed() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> seed = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.SEED_MASTERS)).thenReturn(seed);

        Document config = new RechargeOptionsService(mongo).getOrInitConfig(null, true);

        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<UpdateOptions> options = ArgumentCaptor.forClass(UpdateOptions.class);
        verify(seed).updateOne(eq(new Document("for", "rechargeOptionsConfig")), update.capture(), options.capture());
        assertTrue(options.getValue().isUpsert());
        Document insert = (Document) ((Document) update.getValue()).get("$setOnInsert");
        assertEquals("rechargeOptionsConfig", insert.get("for"));
        assertEquals(RechargeOptionsService.defaultConfig(), insert.get("data"));
        assertEquals(RechargeOptionsService.defaultConfig().get("stages"), config.get("stages"));

        when(seed.updateOne(any(Bson.class), any(Bson.class), any(UpdateOptions.class)))
                .thenThrow(new IllegalStateException("read-only user"));
        assertDoesNotThrow(() -> new RechargeOptionsService(mongo).getOrInitConfig(null, true));
    }

    @Test
    @SuppressWarnings("unchecked")
    void masterListReadsTheSeedRowItself() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> seed = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.SEED_MASTERS)).thenReturn(seed);
        FindIterable<Document> find = mock(FindIterable.class);
        when(seed.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(new Document("for", "rechargeOptionsConfig").append("data",
                new Document("stages", new Document("0", new Document("maxOptions", 1)))));

        Document config = new RechargeOptionsService(mongo).getOrInitConfig(null, false);

        assertEquals(1, ((Document) ((Document) config.get("stages")).get("0")).get("maxOptions"));
        verify(seed, never()).updateOne(any(Bson.class), any(Bson.class), any(UpdateOptions.class));
    }

}
