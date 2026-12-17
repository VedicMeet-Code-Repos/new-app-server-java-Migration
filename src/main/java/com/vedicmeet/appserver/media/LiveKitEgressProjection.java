package com.vedicmeet.appserver.media;

import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.Message;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.util.JsonFormat;
import livekit.LivekitEgress;
import org.bson.Document;

import java.util.*;

/** Docker/npm-locked Node protocol 1.46.6 contract; explicit credential redactions, no provider I/O. */
public final class LiveKitEgressProjection {
    private static final JsonFormat.Printer JSON=JsonFormat.printer().alwaysPrintFieldsWithNoPresence().omittingInsignificantWhitespace();
    private static final Descriptors.Descriptor SOURCE=loadSourceDescriptor();
    private static final Map<String,Set<String>> PRIVATE=Map.of(
            "livekit.S3Upload",Set.of("access_key","secret","session_token","assume_role_external_id","metadata","proxy"),
            "livekit.GCPUpload",Set.of("credentials","proxy"),
            "livekit.AzureBlobUpload",Set.of("account_key"),
            "livekit.AliOSSUpload",Set.of("access_key","secret"),
            "livekit.ProxyConfig",Set.of("url","username","password"),
            "livekit.WebhookConfig",Set.of("url","signing_key"),
            "livekit.StreamOutput",Set.of("urls"),
            "livekit.StreamInfo",Set.of("url"));
    private LiveKitEgressProjection(){}

    public static Document document(LivekitEgress.EgressInfo info){
        Objects.requireNonNull(info,"EGRESS_INFO_REQUIRED");
        try {
            // Never materialize the original credential-bearing protobuf as JSON, even temporarily for logging.
            // Known fields move by semantic name (Node uses JSON RPC), not the older SDK's wire numbers.
            // New fields retained by the SDK's UnknownFieldSet decode with the source descriptor.
            Document result=Document.parse(JSON.print(clearPrivate(bridge(clearPrivate(info),SOURCE))));
            removeDefaultPrivate(result,SOURCE);
            return result;
        }catch(com.google.protobuf.InvalidProtocolBufferException failure){
            throw new IllegalStateException("LIVEKIT_EGRESS_RESPONSE_INVALID");
        }
    }
    static Descriptors.Descriptor sourceDescriptor(){return SOURCE;}
    private static Descriptors.Descriptor loadSourceDescriptor(){
        try(var in=LiveKitEgressProjection.class.getResourceAsStream("/livekit-egress-descriptor-node-735a12d.json")){
            if(in==null)throw new IllegalStateException("LIVEKIT_SOURCE_SCHEMA_MISSING");
            Document root=Document.parse(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            Document versions=root.get("versions",Document.class);
            if(!"735a12d3fe1001453d4e97cc58448fa77a7cd2f1".equals(root.getString("sourceCommit"))||versions==null
                    ||!"2.15.4".equals(versions.getString("livekit-server-sdk"))||!"1.46.6".equals(versions.getString("@livekit/protocol")))
                throw new IllegalStateException("LIVEKIT_SOURCE_SCHEMA_VERSION_INVALID");
            var set=DescriptorProtos.FileDescriptorSet.newBuilder();
            JsonFormat.parser().merge(root.get("descriptorSet",Document.class).toJson(),set);
            if(set.getFileCount()!=1||!"livekit".equals(set.getFile(0).getPackage())||!"proto3".equals(set.getFile(0).getSyntax()))
                throw new IllegalStateException("LIVEKIT_SOURCE_SCHEMA_INVALID");
            var file=Descriptors.FileDescriptor.buildFrom(set.getFile(0),new Descriptors.FileDescriptor[0]);
            return Objects.requireNonNull(file.findMessageTypeByName("EgressInfo"),"LIVEKIT_SOURCE_SCHEMA_INVALID");
        }catch(java.io.IOException|Descriptors.DescriptorValidationException failure){
            throw new IllegalStateException("LIVEKIT_SOURCE_SCHEMA_INVALID");
        }
    }
    private static DynamicMessage bridge(Message input,Descriptors.Descriptor target)throws com.google.protobuf.InvalidProtocolBufferException {
        // Merge into an unbuilt builder: building an empty map-entry message materializes
        // default key/value fields and would misclassify genuine supplied entries as conflicts.
        var out=DynamicMessage.newBuilder(target).mergeFrom(input.getUnknownFields().toByteArray());
        for(var entry:input.getAllFields().entrySet()){
            var from=entry.getKey();var to=target.findFieldByName(from.getName());
            if(to==null)continue; // Node SDK ignores response JSON fields absent from its locked schema.
            if(from.isRepeated()!=to.isRepeated()||from.getType()!=to.getType())throw new IllegalStateException("LIVEKIT_EGRESS_SCHEMA_INCOMPATIBLE");
            var group=to.getRealContainingOneof();
            if((to.isRepeated()?out.getRepeatedFieldCount(to)>0:out.hasField(to))
                    ||group!=null&&out.hasOneof(group)&&out.getOneofFieldDescriptor(group)!=to)
                throw new IllegalStateException("LIVEKIT_EGRESS_AMBIGUOUS_SCHEMA");
            if(to.isRepeated())for(Object item:(List<?>)entry.getValue())out.addRepeatedField(to,bridgeValue(item,to));
            else out.setField(to,bridgeValue(entry.getValue(),to));
        }
        return out.build();
    }
    private static Object bridgeValue(Object value,FieldDescriptor target)throws com.google.protobuf.InvalidProtocolBufferException {
        if(target.getJavaType()==FieldDescriptor.JavaType.MESSAGE)return bridge((Message)value,target.getMessageType());
        if(target.getJavaType()==FieldDescriptor.JavaType.ENUM){
            var original=(Descriptors.EnumValueDescriptor)value;var named=target.getEnumType().findValueByName(original.getName());
            return named!=null?named:target.getEnumType().findValueByNumberCreatingIfUnknown(original.getNumber());
        }
        return value;
    }
    private static boolean isPrivate(com.google.protobuf.Descriptors.Descriptor type,FieldDescriptor field){
        return PRIVATE.getOrDefault(type.getFullName(),Set.of()).contains(field.getName());
    }
    private static Message clearPrivate(Message source){
        var copy=source.toBuilder();
        for(var field:source.getDescriptorForType().getFields()){
            if(isPrivate(source.getDescriptorForType(),field)){copy.clearField(field);continue;}
            if(field.getJavaType()!=FieldDescriptor.JavaType.MESSAGE)continue;
            if(field.isRepeated())for(int i=0;i<source.getRepeatedFieldCount(field);i++)
                copy.setRepeatedField(field,i,clearPrivate((Message)source.getRepeatedField(field,i)));
            else if(source.hasField(field))copy.setField(field,clearPrivate((Message)source.getField(field)));
        }
        return copy.build();
    }
    @SuppressWarnings("unchecked")
    private static void removeDefaultPrivate(Map<String,Object> value,com.google.protobuf.Descriptors.Descriptor type){
        for(var field:type.getFields()){
            String name=field.getJsonName();
            if(isPrivate(type,field)){value.remove(name);continue;}
            Object nested=value.get(name);
            if(nested==null||field.getJavaType()!=FieldDescriptor.JavaType.MESSAGE)continue;
            if(field.isMapField()){
                var item=field.getMessageType().findFieldByNumber(2);
                if(item.getJavaType()==FieldDescriptor.JavaType.MESSAGE&&nested instanceof Map<?,?> map)
                    for(Object entry:map.values())if(entry instanceof Map<?,?> child)removeDefaultPrivate((Map<String,Object>)child,item.getMessageType());
            }else if(field.isRepeated()&&nested instanceof List<?> list){
                for(Object entry:list)if(entry instanceof Map<?,?> child)removeDefaultPrivate((Map<String,Object>)child,field.getMessageType());
            }else if(nested instanceof Map<?,?> child)removeDefaultPrivate((Map<String,Object>)child,field.getMessageType());
        }
    }

    /** Source SDK getter view for URL derivation only. Never add these aliases to the public response. */
    public static Document sourceAccessors(Document source){
        if(source==null)return new Document();
        return sdkObject(source,SOURCE);
    }
    private static Document sdkObject(Map<?,?> source,com.google.protobuf.Descriptors.Descriptor type){
        Document view=new Document();source.forEach((key,value)->view.put(String.valueOf(key),value));
        for(var field:type.getFields()){
            if(!source.containsKey(field.getJsonName()))continue;
            Object raw=source.get(field.getJsonName()),value;
            if(field.isMapField()&&raw instanceof Map<?,?> values){
                Document map=new Document();var item=field.getMessageType().findFieldByNumber(2);
                values.forEach((key,v)->map.put(String.valueOf(key),sdkValue(v,item)));value=map;
            }else if(field.isRepeated()&&raw instanceof List<?> values)value=values.stream().map(v->sdkValue(v,field)).toList();
            else value=sdkValue(raw,field);
            var oneof=field.getRealContainingOneof();
            if(oneof==null)view.put(field.getJsonName(),value);
            else {
                view.remove(field.getJsonName());
                // Preserve explicitly SDK-shaped legacy test/provider documents; actual JSON has no group key.
                if(!source.containsKey(oneof.getName()))view.put(oneof.getName(),new Document("case",field.getJsonName()).append("value",value));
            }
        }
        return view;
    }
    private static Object sdkValue(Object value,FieldDescriptor field){
        if(field.getJavaType()==FieldDescriptor.JavaType.MESSAGE&&value instanceof Map<?,?> map)return sdkObject(map,field.getMessageType());
        if(field.getJavaType()==FieldDescriptor.JavaType.ENUM&&value instanceof String name){
            var member=field.getEnumType().findValueByName(name);if(member!=null)return member.getNumber();
        }
        return value;
    }
}
