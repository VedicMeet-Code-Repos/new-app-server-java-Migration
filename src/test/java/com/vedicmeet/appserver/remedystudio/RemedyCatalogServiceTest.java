package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.ecommerce.EcommerceCatalogService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RemedyCatalogServiceTest {
    RemedyTestSupport t;
    RemedyStudioStore store;
    EcommerceCatalogService ecommerce = mock(EcommerceCatalogService.class);
    RemedyCatalogService service;

    @BeforeEach
    void setup() {
        t = new RemedyTestSupport();
        store = t.store;
        service = new RemedyCatalogService(store, new RemedyModels("https://cdn.test/"), ecommerce);
    }

    private static Document cons(ObjectId id, String name, Object status, Object share) {
        Document d = new Document("_id", id).append("accountName", name).append("primarySkills", List.of("Vedic", "Tarot"))
                .append("language", "Hindi,English").append("ratingAverage", new Document("average", 4.5))
                .append("price", new Document("remedyPlatformShare", share));
        if (status != null) d.append("status", status);
        return d;
    }

    @Test
    void eligibilityIsFalseWithoutValidIdsAndNeverTouchesMongo() {
        Map<String, Object> out = service.checkEligibility("bad", new ObjectId(), 100);
        assertEquals(false, out.get("eligible"));
        assertEquals(900, out.get("remainingSeconds"));
        assertEquals(0, out.get("totalSeconds"));
        verify(store, org.mockito.Mockito.never()).c(any());
    }

    @Test
    void eligibilityAddsLiveSecondsToCompletedAndReportsRemaining() {
        RemedyCatalogService spy = org.mockito.Mockito.spy(service);
        org.mockito.Mockito.doReturn(600L).when(spy).completedSeconds(any(), any());
        Map<String, Object> short1 = spy.checkEligibility(new ObjectId(), new ObjectId(), 200);
        assertEquals(false, short1.get("eligible"));
        assertEquals(800L, short1.get("totalSeconds"));
        assertEquals(100L, short1.get("remainingSeconds"));
        Map<String, Object> enough = spy.checkEligibility(new ObjectId(), new ObjectId(), 300);
        assertEquals(true, enough.get("eligible"));
        assertEquals(0L, enough.get("remainingSeconds"));
        assertEquals(900, enough.get("requiredSeconds"));
    }

    @Test
    void dailyLimitDefaultsTo120AndHonoursMasterValueOfAtLeastOne() {
        when(store.findOne(eq("masters"), any(), any(), any())).thenReturn(null);
        assertEquals(120, service.dailyCallLimitMinutes());
        when(store.findOne(eq("masters"), any(), any(), any())).thenReturn(new Document("remedy_dailyTimeLimitOfSession", 45.9));
        assertEquals(45, service.dailyCallLimitMinutes());
        when(store.findOne(eq("masters"), any(), any(), any())).thenReturn(new Document("remedy_dailyTimeLimitOfSession", 0));
        assertEquals(120, service.dailyCallLimitMinutes());
    }

    @Test
    void customPriceRangeDefaultsAndMaxNeverBelowMin() {
        when(store.findOne(eq("masters"), any(), any(), any())).thenReturn(null);
        assertEquals(Map.of("min", 0L, "max", 5000L), Map.copyOf(service.customPriceGuardrails()));
        when(store.findOne(eq("masters"), any(), any(), any())).thenReturn(
                new Document("remedyCustomPriceRange", new Document("min", 200).append("max", 100)));
        Map<String, Object> range = service.customPriceGuardrails();
        assertEquals(200L, range.get("min"));
        assertEquals(200L, range.get("max"));
    }

    @Test
    void performersPutAdminSuggestedFirstSortedByPriorityAndExcludeTheReferrer() {
        ObjectId category = new ObjectId(), a = new ObjectId(), b = new ObjectId(), referrer = new ObjectId(), gone = new ObjectId();
        Document categoryDoc = new Document("_id", category).append("suggestedConsultants", List.of(
                new Document("consultantId", b).append("priority", 2).append("note", "second"),
                new Document("consultantId", a).append("priority", 1).append("note", "first"),
                new Document("consultantId", referrer).append("priority", 0),
                new Document("consultantId", gone).append("priority", 3)));
        when(store.findOne(eq("remedy_categories"), any(), any(), any())).thenReturn(categoryDoc);
        when(store.byIds(eq("consultants"), any(), any())).thenReturn(Map.of(
                a.toHexString(), cons(a, "Asha", true, 35), b.toHexString(), cons(b, "Bala", false, 30),
                referrer.toHexString(), cons(referrer, "Me", true, 30)));
        when(store.find(eq("consultants"), any(), any(), anyInt(), any())).thenReturn(List.of(cons(new ObjectId(), "Other", true, null)));

        Map<String, Object> out = service.categoryPerformers(category, "", referrer);
        List<?> suggested = (List<?>) out.get("suggestedConsultants");
        assertEquals(1, suggested.size());
        Map<?, ?> first = (Map<?, ?>) suggested.get(0);
        assertEquals("Asha", first.get("name"));
        assertEquals("first", first.get("note"));
        assertEquals(true, first.get("isAdminSuggested"));
        assertEquals(35L, first.get("remedyPlatformShare"));
        assertEquals(List.of("Vedic", "Tarot"), first.get("skills"));
        assertEquals(List.of("Hindi", "English"), first.get("languages"));
        Map<?, ?> other = (Map<?, ?>) ((List<?>) out.get("otherConsultants")).get(0);
        assertEquals(30L, other.get("remedyPlatformShare"));
        assertEquals(false, other.get("isAdminSuggested"));

        ArgumentCaptor<Document> filter = ArgumentCaptor.forClass(Document.class);
        verify(store).find(eq("consultants"), filter.capture(), any(), eq(30), any());
        Document nin = (Document) filter.getValue().get("_id");
        assertEquals(2, ((List<?>) nin.get("$nin")).size());
        assertEquals(true, filter.getValue().get("status"));
    }

    @Test
    void oversizedOrInvalidSearchIsRejectedBeforeQuerying() {
        assertThrows(RemedyFailure.class, () -> RemedyCatalogService.searchRegex("x".repeat(257), "title"));
        assertThrows(RemedyFailure.class, () -> RemedyCatalogService.searchRegex("(unclosed", "title"));
        Document ok = RemedyCatalogService.searchRegex("  rudra ", "title", "tags");
        assertEquals(2, ((List<?>) ok.get("$or")).size());
        assertEquals("rudra", ((Document) ((Document) ((List<?>) ok.get("$or")).get(0)).get("title")).get("$regex"));
    }

    @Test
    void previewCommissionComputesPerItemBreakdownAndTotals() {
        ObjectId me = new ObjectId(), other = new ObjectId();
        when(store.byId(eq("consultants"), eq(me), any())).thenReturn(new Document("_id", me).append("accountName", "Me")
                .append("price", new Document("remedyPlatformShare", 40).append("remedyPlatformReferShare", 10)));
        when(store.byIds(eq("consultants"), any(), any())).thenReturn(Map.of(other.toHexString(),
                new Document("_id", other).append("accountName", "Other").append("price", new Document("remedyPlatformShare", 30))));
        List<Object> items = List.of(
                Map.of("title", "Self", "itemKind", "REMEDY_ITEM", "performerMode", "SELF", "quotedPrice", 1000),
                Map.of("title", "Ref", "itemKind", "CUSTOM_REMEDY", "performerMode", "OTHER",
                        "performerConsultantId", other.toHexString(), "quotedPrice", 1000),
                Map.of("title", "Product", "itemKind", "ECOMMERCE_PRODUCT", "price", 500));
        Map<String, Object> out = service.previewCommission(me, items);
        List<?> rows = (List<?>) out.get("breakdown");
        assertEquals(3, rows.size());
        Map<?, ?> self = (Map<?, ?>) rows.get(0);
        assertEquals("Me", self.get("performerName"));
        assertEquals(400L, self.get("referrerAmount"));
        Map<?, ?> ref = (Map<?, ?>) rows.get(1);
        assertEquals("Other", ref.get("performerName"));
        assertEquals(100L, ref.get("referrerAmount"));
        assertEquals(270L, ref.get("performerAmount"));
        Map<?, ?> product = (Map<?, ?>) rows.get(2);
        assertEquals("NONE", product.get("performerMode"));
        assertEquals("Store Delivery", product.get("performerName"));
        Map<?, ?> totals = (Map<?, ?>) out.get("totals");
        assertEquals(2500L, totals.get("totalValue"));
        assertEquals(500L, totals.get("totalReferrerEarning"));
        assertEquals(270L, totals.get("totalPerformerEarning"));
        assertEquals(1230L, totals.get("totalPlatformShare"));
    }

    @Test
    void previewCommissionRequiresAKnownReferrer() {
        when(store.byId(eq("consultants"), any(), any())).thenReturn(null);
        RemedyFailure failure = assertThrows(RemedyFailure.class, () -> service.previewCommission(new ObjectId(), List.of()));
        assertEquals("CONSULTANT_NOT_FOUND", failure.getMessage());
    }

    @Test
    void studioHomeAlwaysPrependsBestSellersAndReportsShareConfig() {
        ObjectId me = new ObjectId();
        when(store.find(eq("remedy_types"), any(), any(), anyInt(), any())).thenReturn(List.of(
                new Document("_id", new ObjectId()).append("title", "Puja").append("image", "p.png")));
        when(store.byId(eq("consultants"), eq(me), any())).thenReturn(new Document("price", new Document("remedyPlatformShare", 45)));
        when(store.findOne(eq("masters"), any(), any(), any())).thenReturn(null);
        Map<String, Object> out = service.studioHome(new Document("_id", me), null, null);
        List<?> types = (List<?>) out.get("types");
        assertEquals(2, types.size());
        assertEquals("BEST_SELLERS", ((Map<?, ?>) types.get(0)).get("_id"));
        assertEquals(false, ((Map<?, ?>) types.get(1)).get("isEcommerce"));
        assertEquals("https://cdn.test/p.png", ((Map<?, ?>) types.get(1)).get("imageUrl"));
        assertNull(out.get("eligibility"));
        Map<?, ?> share = (Map<?, ?>) out.get("shareConfig");
        assertEquals(45L, share.get("remedyPlatformShare"));
        assertEquals(10L, share.get("remedyPlatformReferShare"));
    }

    @Test
    void bestSellersCatalogMapsStorefrontProducts() {
        ObjectId cat = new ObjectId();
        Map<String, Object> product = new java.util.LinkedHashMap<>();
        product.put("_id", "p1");
        product.put("title", "Rudraksha");
        product.put("shortDescription", "Bead");
        product.put("images", List.of("r.png"));
        product.put("finalPrice", 99);
        product.put("compareAtPrice", 150);
        product.put("badge", "New");
        product.put("categoryId", Map.of("_id", "c1", "title", "Beads"));
        when(ecommerce.storefront(any(), any())).thenReturn(Map.of("categories",
                List.of(Map.of("_id", "c1", "title", "Beads", "slug", "beads", "image", "b.png")), "products", List.of(product)));
        Map<String, Object> out = service.categoriesAndItems("BEST_SELLERS", cat.toHexString(), "bead", null, "android");
        assertEquals(true, out.get("isEcommerce"));
        Map<?, ?> category = (Map<?, ?>) ((List<?>) out.get("categories")).get(0);
        assertEquals("BEST_SELLERS", category.get("remedyTypeId"));
        assertEquals("https://cdn.test/b.png", category.get("imageUrl"));
        Map<?, ?> item = (Map<?, ?>) ((List<?>) out.get("items")).get(0);
        assertEquals("ECOMMERCE_PRODUCT", item.get("itemKind"));
        assertEquals("Beads", item.get("remedyCategoryTitle"));
        assertEquals(99L, item.get("minPrice"));
        assertEquals(150L, item.get("compareAtPrice"));
        assertEquals("https://cdn.test/r.png", item.get("primaryImageUrl"));
        ArgumentCaptor<Map<String, Object>> input = ArgumentCaptor.forClass(Map.class);
        verify(ecommerce).storefront(input.capture(), any());
        assertEquals("android", input.getValue().get("platform"));
        assertEquals("bead", input.getValue().get("search"));
    }

    @Test
    void realTypeRequiresValidIdAndExistingType() {
        assertEquals("Invalid Remedy Type ID", assertThrows(RemedyFailure.class,
                () -> service.categoriesAndItems("nope", "", "", "", "default")).getMessage());
        when(store.findOne(eq("remedy_types"), any(), any(), any())).thenReturn(null);
        when(store.find(eq("remedy_categories"), any(), any(), anyInt(), any())).thenReturn(List.of());
        assertEquals("REMEDY_TYPE_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.categoriesAndItems(new ObjectId().toHexString(), "", "", "", "default")).getMessage());
    }

    @Test
    void userStorefrontDropsInactiveSuggestedConsultantsAndComputesDisplayPrice() {
        ObjectId type = new ObjectId(), cat = new ObjectId(), good = new ObjectId(), inactive = new ObjectId();
        when(store.find(eq("remedy_types"), any(), any(), anyInt(), any())).thenReturn(List.of(new Document("_id", type).append("title", "T")));
        when(store.find(eq("remedy_categories"), any(), any(), anyInt(), any())).thenReturn(List.of(new Document("_id", cat)
                .append("title", "C").append("suggestedConsultants", List.of(
                        new Document("consultantId", inactive).append("priority", 1), new Document("consultantId", good).append("priority", 2)))));
        when(store.find(eq("remedy_items"), any(), any(), anyInt(), any())).thenReturn(List.of(
                new Document("_id", new ObjectId()).append("title", "Priced").append("remedyTypeId", type)
                        .append("remedyCategoryId", cat).append("defaultPrice", 0).append("minPrice", 250).append("maxPrice", 900),
                new Document("_id", new ObjectId()).append("title", "Default").append("remedyTypeId", type)
                        .append("remedyCategoryId", cat).append("defaultPrice", 400).append("minPrice", 250).append("maxPrice", 900)));
        when(store.byIds(eq("consultants"), any(), any())).thenReturn(Map.of(
                good.toHexString(), cons(good, "Good", true, 30), inactive.toHexString(), cons(inactive, "Off", false, 30)));
        when(store.byIds(eq("remedy_types"), any(), any())).thenReturn(Map.of(type.toHexString(), new Document("_id", type).append("title", "T")));
        when(store.byIds(eq("remedy_categories"), any(), any())).thenReturn(Map.of(cat.toHexString(), new Document("_id", cat).append("title", "C")));

        Map<String, Object> out = service.userStorefront("", "", "");
        Map<?, ?> category = (Map<?, ?>) ((List<?>) out.get("categories")).get(0);
        List<?> suggested = (List<?>) category.get("suggestedConsultants");
        assertEquals(1, suggested.size());
        assertEquals("Good", ((Map<?, ?>) suggested.get(0)).get("name"));
        assertFalse(((Map<?, ?>) suggested.get(0)).containsKey("remedyPlatformShare"));
        List<?> items = (List<?>) out.get("items");
        assertEquals(250L, ((Map<?, ?>) items.get(0)).get("displayPrice"));
        assertEquals(400L, ((Map<?, ?>) items.get(1)).get("displayPrice"));
        assertEquals("T", ((Map<?, ?>) items.get(0)).get("remedyTypeTitle"));
        assertTrue((Boolean) ((Map<?, ?>) items.get(0)).get("isBooking"));
    }

    @Test
    void serviceDetailRejectsBadIdsAndMissingItems() {
        assertEquals("Invalid service ID", assertThrows(RemedyFailure.class,
                () -> service.userServiceDetail("x", "", "", null)).getMessage());
        when(store.findOne(eq("remedy_items"), any(), any(), any())).thenReturn(null);
        assertEquals("REMEDY_ITEM_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.userServiceDetail(new ObjectId().toHexString(), "", "", null)).getMessage());
    }

    @Test
    void suggestedServiceDetailLocksThePerformer() {
        ObjectId user = new ObjectId(), sug = new ObjectId(), item = new ObjectId(), perf = new ObjectId(), ref = new ObjectId();
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(new Document("_id", sug)
                .append("userId", user).append("referringConsultantId", ref).append("deliveryNote", "note")
                .append("items", List.of(new Document("_id", item).append("itemKind", "REMEDY_ITEM").append("title", "Puja")
                        .append("quotedPrice", 700).append("performerConsultantId", perf).append("performerName", "P"))));
        when(store.byId(eq("consultants"), eq(perf), any())).thenReturn(cons(perf, "Perf", true, 30));
        when(store.byId(eq("consultants"), eq(ref), any())).thenReturn(new Document("_id", ref).append("accountName", "Ref"));
        Map<String, Object> out = service.userServiceDetail("", sug.toHexString(), item.toHexString(), user);
        Map<?, ?> svc = (Map<?, ?>) out.get("service");
        assertEquals("SUGGESTION", svc.get("sourceType"));
        assertEquals(700L, svc.get("displayPrice"));
        assertEquals(true, svc.get("performerLocked"));
        assertEquals("Ref", ((Map<?, ?>) svc.get("suggestedBy")).get("name"));
        assertEquals("note", svc.get("deliveryNote"));
        Map<?, ?> locked = (Map<?, ?>) svc.get("lockedPerformer");
        assertEquals("Perf", locked.get("name"));
        assertEquals(true, locked.get("isLockedPerformer"));
        assertEquals(1, ((List<?>) ((Map<?, ?>) out.get("performers")).get("suggestedConsultants")).size());
    }
}
