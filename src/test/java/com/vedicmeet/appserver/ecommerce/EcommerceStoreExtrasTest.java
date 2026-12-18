package com.vedicmeet.appserver.ecommerce;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.migration.MigrationWrite;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Node 554e0d9 store: delivery options, saved addresses, and the admin delivery / section types. */
class EcommerceStoreExtrasTest {

    private final ObjectId userId = new ObjectId();
    private MongoCollection<Document> addresses;
    private MongoCollection<Document> deliveries;
    private EcommerceAddressService service;

    @BeforeEach
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        addresses = collection(mongo, EcommerceAddressService.ADDRESSES);
        deliveries = collection(mongo, EcommerceAddressService.DELIVERIES);
        service = new EcommerceAddressService(mongo, true, true, true, "java");
    }

    private static Map<String, Object> input(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void theRoutesFollowTheCartSwitchesSoTheyStayOffUntilJavaOwnsTheStore() {
        EcommerceAddressService off = new EcommerceAddressService(mock(MongoTemplate.class), true, true, true, "");
        assertEquals("Java e-commerce cart is disabled", assertThrows(EcommerceValues.Rejected.class,
                off::listDeliveryOptions).getMessage());
        assertNotNull(EcommerceAddressController.class.getAnnotation(MigrationWrite.class));
    }

    @Test
    void deliveryOptionsAreActiveOnesBySortOrderWithTheIdVirtual() {
        ObjectId id = new ObjectId();
        var stub1 = find(List.of(new Document("_id", id).append("title", "Express")));
        when(deliveries.find(any(Bson.class))).thenReturn(stub1);

        List<Document> out = service.listDeliveryOptions();

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(deliveries).find(filter.capture());
        assertEquals(new Document("status", true).append("isDeleted", false), filter.getValue());
        assertEquals(id.toHexString(), out.get(0).get("id"));
    }

    @Test
    void aGuestHasNoAddresses() {
        assertEquals(List.of(), service.listAddresses(null));
        verify(addresses, never()).find(any(Bson.class));
    }

    @Test
    void shippingTakesTopLevelFieldsThenTheShippingObjectAndFallsBackToHome() {
        Document s = EcommerceAddressService.normalizeShipping(input("fullName", "  Asha ", "city", "Pune",
                "shipping", input("fullName", "ignored", "address", " 12 MG Road", "pincode", "411001", "label", "work")));
        assertEquals("Asha", s.get("fullName"));
        assertEquals("12 MG Road", s.get("address"));
        assertEquals("Pune", s.get("city"));
        assertEquals("WORK", s.get("label"));
        assertEquals("HOME", EcommerceAddressService.normalizeShipping(input("label", "villa")).get("label"));
    }

    @Test
    void booleanParsingMatchesNode() {
        assertTrue(EcommerceAddressService.toBoolean("TRUE", false));
        assertEquals(false, EcommerceAddressService.toBoolean("yes", true));
        assertEquals(true, EcommerceAddressService.toBoolean("", true));
        assertEquals(false, EcommerceAddressService.toBoolean(null, false));
    }

    @Test
    void anAddressNeedsNameAddressCityAndPincodeAndAUser() {
        assertEquals("USER_NOT_FOUND", assertThrows(EcommerceValues.Rejected.class,
                () -> service.saveAddress(input(), null)).getMessage());
        assertEquals("SHIPPING_DETAILS_REQUIRED", assertThrows(EcommerceValues.Rejected.class,
                () -> service.saveAddress(input("fullName", "A", "address", "B", "city", "C"), userId)).getMessage());
        verify(addresses, never()).insertOne(any(Document.class));
    }

    @Test
    void theFirstAddressBecomesTheDefaultAndOthersAreUnset() {
        when(addresses.countDocuments(any(Bson.class))).thenReturn(0L);
        var stub2 = find(List.of());
        when(addresses.find(any(Bson.class))).thenReturn(stub2);

        service.saveAddress(input("fullName", "A", "address", "B", "city", "C", "pincode", "1"), userId);

        ArgumentCaptor<Document> created = ArgumentCaptor.forClass(Document.class);
        verify(addresses).insertOne(created.capture());
        Document row = created.getValue();
        assertEquals(true, row.get("isDefault"));
        assertEquals(userId, row.get("userId"));
        assertEquals(false, row.get("isDeleted"));
        assertEquals("HOME", row.get("label"));
        verify(addresses).updateMany(
                new Document("userId", userId).append("_id", new Document("$ne", row.get("_id"))).append("isDeleted", false),
                new Document("$set", new Document("isDefault", false)));
    }

    @Test
    void anExistingAddressOfTheCallerIsUpdatedById() {
        ObjectId id = new ObjectId();
        Document updated = new Document("_id", id).append("isDefault", false);
        when(addresses.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(updated);
        var stub3 = find(List.of(updated));
        when(addresses.find(any(Bson.class))).thenReturn(stub3);

        List<Document> out = service.saveAddress(input("id", id.toHexString(), "fullName", "A", "address", "B",
                "city", "C", "pincode", "1"), userId);

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(addresses).findOneAndUpdate(filter.capture(), any(Bson.class), any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("_id", id).append("userId", userId).append("isDeleted", false), filter.getValue());
        verify(addresses, never()).insertOne(any(Document.class));
        verify(addresses, never()).updateMany(any(Bson.class), any(Bson.class));
        assertEquals(List.of(updated), out);
    }

    @Test
    void adminCanWriteDeliveryOptionsAndHomeSections() {
        Date now = new Date();
        Map<String, Object> delivery = EcommerceAdminPlan.normalize("delivery",
                input("title", " Express ", "price", "-5", "sortOrder", "2", "subtitle", " 2 days "), now);
        assertEquals("Express", delivery.get("title"));
        assertEquals("2 days", delivery.get("subtitle"));
        assertEquals(0, delivery.get("price"));
        assertEquals(2, delivery.get("sortOrder"));
        assertEquals(true, delivery.get("status"));

        ObjectId product = new ObjectId();
        Map<String, Object> section = EcommerceAdminPlan.normalize("section", input("title", "Popular",
                "layout", "ranked", "productIds", Arrays.asList(product.toHexString(), "bad-id"), "status", "false"), now);
        assertEquals("RANKED", section.get("layout"));
        assertEquals(List.of(product.toHexString()), section.get("productIds"));
        assertEquals(false, section.get("status"));
        assertEquals("POPULAR", EcommerceAdminPlan.normalize("section", input("title", "x", "layout", "other"), now).get("layout"));
    }

    @Test
    void theStoredShapeFollowsTheNodeSchemas() {
        EcommerceAdminModels models = new EcommerceAdminModels("https://media/");
        Date now = new Date();
        Document row = models.create("section", EcommerceAdminPlan.normalize("section", input("title", "Popular"), now),
                new ObjectId(), now);
        assertEquals("ecommerce_sections", EcommerceAdminModels.collection("section"));
        assertEquals("ecommerce_deliveries", EcommerceAdminModels.collection("delivery"));
        assertEquals("POPULAR", row.get("layout"));
        assertEquals(false, row.get("isDeleted"));
        assertEquals(List.of(), row.get("productIds"));
        assertThrows(EcommerceValues.Rejected.class, () -> models.create("delivery",
                EcommerceAdminPlan.normalize("delivery", input("subtitle", "no title"), now), new ObjectId(), now));
    }

    @Test
    void theAdminValidatorAndRoutesKnowTheNewTypes() throws Exception {
        EcommerceAdminValidation validation = new EcommerceAdminValidation(mock(CryptoService.class));
        validation.validate("list", input("type", "section"));
        validation.validate("status", input("type", "delivery", "id", "1", "status", true));
        assertThrows(EcommerceAdminValidation.Invalid.class, () -> validation.validate("list", input("type", "nope")));
        assertTrue(EcommerceAdminPlan.WRITABLE.containsAll(List.of("delivery", "section")));
        assertTrue(EcommerceAdminPlan.WRITABLE.containsAll(EcommerceAdminPlan.CORE));
        var create = EcommerceAdminController.class.getMethod("create",
                com.vedicmeet.appserver.security.AuthPrincipal.class, Map.class, jakarta.servlet.http.HttpServletRequest.class);
        assertTrue(Arrays.asList(create.getAnnotation(PostMapping.class).value()).containsAll(List.of("/delivery", "/section")));
        var update = EcommerceAdminController.class.getMethod("update",
                com.vedicmeet.appserver.security.AuthPrincipal.class, Map.class, jakarta.servlet.http.HttpServletRequest.class);
        assertTrue(Arrays.asList(update.getAnnotation(PutMapping.class).value()).containsAll(List.of("/delivery", "/section")));
    }
}
