package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Pure source translations only. Not provider proof, a transaction root, or permission to settle. */
public final class EcommerceShipmentPlan {
    public record Config(String pickup, Object channel, String defaultEmail,
                         double length, double breadth, double height, double weight) {}
    private EcommerceShipmentPlan() {}
    public static String normalized(Object value) {
        return string(first(value)).strip().toUpperCase(Locale.ROOT).replaceAll("\\s+", "_");
    }
    public static Document status(Object value) {
        String s=normalized(value), shipping=s, order="CONFIRMED";
        if (s.isEmpty()) shipping="CONFIRMED";
        else if ("DELIVERED".equals(s)) order="DELIVERED";
        else if (List.of("OUT_FOR_DELIVERY","OUT_FOR_DELIVERY_OTP_BASED").contains(s)) { shipping="OUT_FOR_DELIVERY"; order="OUT_FOR_DELIVERY"; }
        else if (List.of("SHIPPED","IN_TRANSIT","PICKED_UP","REACHED_DESTINATION_HUB").contains(s)) order="SHIPPED";
        else if (List.of("PICKUP_SCHEDULED","PICKUP_GENERATED","READY_TO_SHIP","PACKED").contains(s)) order="PACKED";
        else if (List.of("CANCELED","CANCELLED").contains(s)) { shipping="CANCELLED"; order="CANCELLED"; }
        else if (List.of("RTO","RTO_INITIATED","RTO_DELIVERED").contains(s)) order="RTO";
        else if ("RETURNED".equals(s)) order="RETURNED";
        return new Document("shippingStatus",shipping).append("orderStatus",order);
    }
    public static Document extract(Map<String,Object> data) {
        Object raw=first(data.get("payload"),data.get("data"),data);
        Map<String,Object> p=EcommerceOrderModels.object(raw);
        Object edd=first(p.get("edd"),p.get("etd"),p.get("expected_delivery_date"),p.get("estimated_delivery_date"));
        Date delivery=null;
        if (truthy(edd)) try { delivery=EcommerceAdminModels.dateValue(edd); } catch (RuntimeException invalidDate) { /* JS Invalid Date serializes null. */ }
        return new Document("payload",raw)
                .append("awb",first(p.get("awb_code"),p.get("awb"),p.get("awbCode"),data.get("awb_code")))
                .append("shipmentId",string(first(p.get("shipment_id"),p.get("shipmentId"),p.get("shipment_id_pk"),data.get("shipment_id"))))
                .append("orderId",string(first(p.get("order_id"),p.get("channel_order_id"),data.get("order_id"))))
                .append("status",first(p.get("current_status"),p.get("shipment_status"),p.get("status"),p.get("status_code"),data.get("current_status"),data.get("status")))
                .append("courierName",first(p.get("courier_name"),p.get("courier_company_name"),p.get("courier")))
                .append("courierCompanyId",first(p.get("courier_company_id"),p.get("courier_id")))
                .append("trackingUrl",first(p.get("track_url"),p.get("tracking_url"),p.get("public_url"),data.get("tracking_url")))
                .append("estimatedDeliveryDate",delivery)
                .append("location",first(p.get("location"),p.get("current_location")))
                .append("activity",first(p.get("activity"),p.get("scan"),p.get("scan_type")))
                .append("message",first(p.get("message"),p.get("remarks"),p.get("status")))
                .append("eventDate",truthy(first(p.get("event_time"),p.get("scan_date_time"),p.get("updated_at"),p.get("date"))) ? first(p.get("event_time"),p.get("scan_date_time"),p.get("updated_at"),p.get("date")) : null);
    }
    public static String phone(Object value) {
        String digits=string(first(value)).replaceAll("\\D", "");
        return digits.length()>10 ? digits.substring(digits.length()-10) : digits;
    }
    public static Document payload(Map<String,Object> order, Config config, Date now) {
        Map<String,Object> shipping=EcommerceOrderModels.object(order.get("shipping")),user=EcommerceOrderModels.object(order.get("userId")),details=EcommerceOrderModels.object(user.get("details"));
        List<Document> items=new ArrayList<>();
        for (Object raw : list(order.get("items"))) {
            Map<String,Object> item=EcommerceOrderModels.object(raw);
            items.add(new Document("name",first(item.get("title"),"Vedic Meet Product"))
                    .append("sku",string(first(item.get("productId"),item.get("sku"),order.get("orderNo"),"VEDIC-PRODUCT")))
                    .append("units",numeric(Math.max(1,number(first(item.get("quantity"),1)))))
                    // Source uses linePayable even with units>1. Do not silently divide it.
                    .append("selling_price",nonnegative(first(item.get("linePayable"),item.get("lineTotal"),item.get("finalPrice"),item.get("price"),0)))
                    .append("discount",numeric(Math.max(0,number(first(item.get("offerDiscountAmount"),0))+number(first(item.get("couponDiscountAmount"),0)))))
                    .append("tax",nonnegative(first(item.get("gstAmount"),0))));
        }
        Date created=truthy(order.get("createdAt")) ? EcommerceAdminModels.dateValue(order.get("createdAt")) : now;
        Document out=new Document("order_id",first(order.get("orderNo"),order.containsKey("_id")?string(order.get("_id")):"undefined"))
                .append("order_date",DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC).format(created.toInstant()))
                .append("pickup_location",config.pickup());
        if (truthy(config.channel())) out.put("channel_id",config.channel());
        out.append("billing_customer_name",first(shipping.get("fullName"),"Vedic Meet User"))
                .append("billing_last_name","").append("billing_address",first(shipping.get("address")))
                .append("billing_address_2",first(shipping.get("landmark"))).append("billing_city",first(shipping.get("city")))
                .append("billing_pincode",string(first(shipping.get("pincode"))))
                .append("billing_state",first(shipping.get("state"),shipping.get("city"),"NA"))
                .append("billing_country","India").append("billing_email",first(user.get("email"),details.get("email"),config.defaultEmail()))
                .append("billing_phone",phone(first(shipping.get("phone"),user.get("phone"),details.get("phone"))))
                .append("shipping_is_billing",true).append("order_items",items)
                .append("payment_method","COD".equals(order.get("paymentMethod"))?"COD":"Prepaid")
                .append("sub_total",nonnegative(first(order.get("total"),order.get("payableAmount"),0)))
                .append("length",numeric(config.length())).append("breadth",numeric(config.breadth()))
                .append("height",numeric(config.height())).append("weight",numeric(config.weight()));
        return out;
    }
    private static Number nonnegative(Object value) { return numeric(Math.max(0,number(value))); }

    /** Changes only; caller must supply fresh verified authority and an atomic native-order CAS. */
    public static Document changes(Document order, Map<String,Object> extracted, Object raw, Date now, EcommerceOrderModels models) {
        Document mapped=status(extracted.get("status"));
        if ("CANCELLED".equals(order.get("orderStatus")) && !"CANCELLED".equals(mapped.get("orderStatus"))) return new Document();
        Document changed=new Document();
        Map<String,String> fields=Map.of("shipmentId","shiprocketShipmentId","awb","awbCode","courierName","courierName","courierCompanyId","courierCompanyId","trackingUrl","trackingUrl");
        fields.forEach((from,to)-> { if(truthy(extracted.get(from))) changed.put(to,"courierCompanyId".equals(from)?string(extracted.get(from)):extracted.get(from)); });
        if (extracted.get("estimatedDeliveryDate")!=null) {
            try { changed.put("estimatedDeliveryDate",EcommerceAdminModels.dateValue(extracted.get("estimatedDeliveryDate"))); }
            catch (RuntimeException invalidDate) { /* Source ignores invalid estimated delivery dates. */ }
        }
        changed.putAll(mapped);
        if ("SHIPPED".equals(mapped.get("orderStatus")) && !truthy(order.get("shippedAt"))) changed.put("shippedAt",now);
        if ("DELIVERED".equals(mapped.get("orderStatus")) && !truthy(order.get("deliveredAt"))) changed.put("deliveredAt",now);
        Date event=truthy(extracted.get("eventDate"))?EcommerceAdminModels.dateValue(extracted.get("eventDate")):now;
        Document entry=new Document("status",mapped.get("shippingStatus")).append("message",first(extracted.get("message"),"Shipment status updated"))
                .append("location",first(extracted.get("location"))).append("activity",first(extracted.get("activity"))).append("date",event).append("raw",raw);
        List<Object> history=new ArrayList<>(list(order.get("statusHistory")));
        history.add(list(models.document(new Document("statusHistory",List.of(entry)),now).get("statusHistory")).get(0));
        changed.put("statusHistory",history);
        return changed;
    }
}
