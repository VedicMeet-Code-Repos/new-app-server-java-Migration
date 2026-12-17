package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;

/** Callback input is a routing hint, never provider/financial authority. */
public final class EcommerceShippingNoticePlan {
    public static final String COLLECTION="java_ecommerce_shipping_notices";
    private EcommerceShippingNoticePlan(){}
    public static final class Unauthorized extends RuntimeException {}
    public static void configuration(String token,String keyId){if(token==null||token.getBytes(StandardCharsets.UTF_8).length<32||token.length()>4096||keyId==null||!keyId.matches("[A-Za-z0-9._-]{1,64}"))throw new Rejected("SHIPPING_WEBHOOK_CONFIG_REQUIRED");}
    public static String authenticate(String configured,String keyId,Map<String,List<String>> supplied){
        configuration(configured,keyId);boolean found=false;List<String> kinds=new ArrayList<>();
        for(var entry:supplied.entrySet())for(String value:entry.getValue())if(value!=null&&!value.isBlank()){
            found=true;if(value.length()>4096||!MessageDigest.isEqual(hash(configured).getBytes(StandardCharsets.US_ASCII),hash(value).getBytes(StandardCharsets.US_ASCII)))throw new Unauthorized();
            if(!kinds.contains(entry.getKey()))kinds.add(entry.getKey());
        }
        if(!found)throw new Unauthorized();Collections.sort(kinds);return String.join(",",kinds);
    }
    public static Document clean(Map<String,Object> body){
        if(body==null)body=Map.of();Document safe=sanitized(body);if(canonical(safe).getBytes(StandardCharsets.UTF_8).length>65536)throw new Rejected("SHIPPING_WEBHOOK_BODY_INVALID");
        return safe;
    }
    public static String id(Document body){try{return "NOTICE:"+hash(new com.fasterxml.jackson.databind.ObjectMapper().configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,true).writeValueAsString(body));}catch(Exception invalid){throw new Rejected("SHIPPING_WEBHOOK_BODY_INVALID");}}
    static List<Map<String,Object>> envelopes(Document body){List<Map<String,Object>> result=new ArrayList<>();result.add(body);for(String key:List.of("payload","data"))if(body.get(key) instanceof Map<?,?> m)result.add(EcommerceOrderModels.object(m));return result;}
    public static Document identities(Document body){
        Document ids=new Document();Map<String,List<String>> fields=Map.of("awb",List.of("awb_code","awb","awbCode"),"shipment",List.of("shipment_id","shipmentId","shipment_id_pk"),"provider",List.of("sr_order_id","shiprocket_order_id"),"merchant",List.of("channel_order_id","channelOrderId"),"order",List.of("order_id","orderId"),"account",List.of("channel_id"));
        fields.forEach((kind,aliases)->{Set<String> values=new LinkedHashSet<>();for(var envelope:envelopes(body))for(String name:aliases){Object raw=envelope.get(name);if(raw==null||"".equals(raw))continue;if(!(raw instanceof Number||raw instanceof String))throw new Rejected("SHIPPING_WEBHOOK_ID_INVALID");String text=string(raw).strip();if(text.isEmpty())continue;
            if(Set.of("shipment","provider","account").contains(kind)){text=providerNumber(raw);if(text.isEmpty())throw new Rejected("SHIPPING_WEBHOOK_ID_INVALID");}
            else if(!text.matches("[A-Za-z0-9_-]{1,128}"))throw new Rejected("SHIPPING_WEBHOOK_ID_INVALID");values.add(text);}
            if(values.size()>1&&!"order".equals(kind))throw new Rejected("SHIPPING_WEBHOOK_ID_CONFLICT");ids.put(kind,new ArrayList<>(values));});
        if(List.of("awb","shipment","provider","merchant","order").stream().allMatch(k->list(ids.get(k)).isEmpty()))throw new Rejected("SHIPROCKET_WEBHOOK_ORDER_NOT_FOUND");return ids;
    }
    static List<Document> choices(Document ids){List<Document> or=new ArrayList<>();for(String k:List.of("awb","shipment","provider","merchant","order"))for(Object value:list(ids.get(k))){List<String> fields=switch(k){case "awb"->List.of("awbCode");case "shipment"->List.of("shiprocketShipmentId");case "provider"->List.of("shiprocketOrderId");case "merchant"->List.of("shiprocketChannelOrderId","orderNo");default->List.of("shiprocketOrderId","shiprocketChannelOrderId","orderNo");};for(String field:fields)or.add(new Document(field,value));}return or;}
    static void matches(Document ids,Document order,boolean provisional){
        for(Object v:list(ids.get("merchant")))if(!string(v).equals(EcommerceCancelPlan.channel(order)))throw new Rejected("SHIPPING_WEBHOOK_ID_CONFLICT");
        for(Object v:list(ids.get("order")))if(!List.of(string(first(order.get("orderNo"))),EcommerceCancelPlan.channel(order),string(first(order.get("shiprocketOrderId")))).contains(string(v))&&!(provisional&&!truthy(order.get("shiprocketOrderId"))&&string(v).matches("[1-9][0-9]{0,15}")))throw new Rejected("SHIPPING_WEBHOOK_ID_CONFLICT");
        for(var entry:Map.of("awb","awbCode","shipment","shiprocketShipmentId","provider","shiprocketOrderId").entrySet())for(Object v:list(ids.get(entry.getKey())))if(truthy(order.get(entry.getValue()))&&!string(v).equals(string(order.get(entry.getValue()))))throw new Rejected("SHIPPING_WEBHOOK_ID_CONFLICT");
    }
    static void proof(Document receipt,Document original,Document providerOrder,EcommerceShipmentGateway.Proof proof,Date now){
        if(proof==null||!"VERIFIED".equals(proof.state())||proof.observedAt()==null||proof.observedAt().before(new Date(now.getTime()-300000))||proof.observedAt().after(new Date(now.getTime()+10000))||!EcommerceCancelPlan.channel(original).equals(proof.channelId())||providerNumber(proof.providerId()).isEmpty()||providerNumber(proof.shipmentId()).isEmpty()||proof.awb()==null)throw new Rejected("SHIPPING_WEBHOOK_PROOF_MISMATCH");
        Document actual=EcommerceOnlinePlan.copy(providerOrder);actual.put("shiprocketOrderId",proof.providerId());actual.put("shiprocketShipmentId",proof.shipmentId());actual.put("awbCode",proof.awb());
        for(String field:List.of("shiprocketOrderId","shiprocketShipmentId","awbCode"))if(truthy(providerOrder.get(field))&&!Objects.equals(string(providerOrder.get(field)),string(actual.get(field))))throw new Rejected("SHIPPING_WEBHOOK_PROOF_MISMATCH");
        Document ids=new Document(EcommerceOrderModels.object(receipt.get("identities")));matches(ids,actual,false);
        for(Object account:list(ids.get("account")))if(!string(account).equals(string(first(proof.tracking().get("accountChannelId")))))throw new Rejected("SHIPPING_WEBHOOK_PROOF_MISMATCH");
        if(!proof.shipmentId().equals(string(proof.tracking().get("shipmentId")))||!proof.awb().equals(string(first(proof.tracking().get("awb")))))throw new Rejected("SHIPPING_WEBHOOK_PROOF_MISMATCH");
        String state=EcommerceShipmentPlan.status(verifiedStatus(proof.tracking().get("status"))).getString("orderStatus");if("CANCELLED".equals(state)&&!Boolean.TRUE.equals(proof.tracking().get("parentCancellationConfirmed")))throw new Rejected("SHIPMENT_CANCELLATION_UNCONFIRMED");
    }
    static Date eventDate(Object value){try{return EcommerceAdminModels.dateValue(value);}catch(RuntimeException bad){try{return Date.from(LocalDateTime.parse(string(value).replace(' ','T')).toInstant(ZoneOffset.UTC));}catch(RuntimeException invalid){throw new Rejected("SHIPPING_WEBHOOK_EVENT_DATE_INVALID");}}}
    static Document tracking(Document receipt,EcommerceShipmentGateway.Proof proof){
        Document result=proof.tracking(),extracted=EcommerceShipmentPlan.extract(EcommerceOrderModels.object(receipt.get("body")));
        if(truthy(extracted.get("status"))&&Objects.equals(EcommerceShipmentPlan.status(extracted.get("status")),EcommerceShipmentPlan.status(result.get("status")))){
            for(String field:List.of("message","location","activity"))if(truthy(extracted.get(field)))result.put(field,extracted.get(field));
            if(truthy(extracted.get("eventDate")))result.put("eventDate",eventDate(extracted.get("eventDate")));
            Object raw=first(EcommerceOrderModels.object(extracted.get("payload")).get("edd"),EcommerceOrderModels.object(extracted.get("payload")).get("etd"),extracted.get("estimatedDeliveryDate"));if(truthy(raw))try{result.put("estimatedDeliveryDate",eventDate(raw));}catch(Rejected ignored){}
        }return result;
    }
}
