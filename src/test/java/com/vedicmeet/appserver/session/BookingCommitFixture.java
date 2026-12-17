package com.vedicmeet.appserver.session;

import com.mongodb.*;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.*;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Modeled BSON interaction seams only. NO native transactions,rollback or snapshot isolation. */
final class BookingCommitFixture {
    static final ObjectId USER=new ObjectId("000000000000000000000001"),CONSULTANT=new ObjectId("000000000000000000000002");
    static final class MutableClock extends Clock {Instant at=Instant.parse("2026-11-16T15:00:00Z");public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}public Instant instant(){return at;}}
    static class Rig implements AutoCloseable {
        final MongoTemplate mongo=mock(MongoTemplate.class);final MongoDatabaseFactory factory=mock(MongoDatabaseFactory.class);
        final Map<String,List<Document>> data=new HashMap<>();final Map<String,MongoCollection<Document>> ports=new HashMap<>();
        final List<String> writes=new ArrayList<>();final MutableClock clock=new MutableClock();final List<Document> indexes=new ArrayList<>(List.of(new Document("key",new Document("_id",1))));
        final CallIntegrationOutboxService outbox=mock(CallIntegrationOutboxService.class);final SessionOfferStore offers=mock(SessionOfferStore.class);final SessionBookingPricingService pricing=new SessionBookingPricingService(offers);
        final ChatServerClient chat=mock(ChatServerClient.class);final SessionBookingSafetyGuard guard=mock(SessionBookingSafetyGuard.class);final MongoSessionBookingStore store;final SessionBookingService service;
        Rig(){
            when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));when(mongo.getMongoDatabaseFactory()).thenReturn(factory);
            when(mongo.getCollectionNames()).thenAnswer(i->new HashSet<>(List.of(Collections.JAVA_BOOKING_CLAIMS,Collections.USERS,Collections.CONSULTANTS,Collections.USER_CONS_RELS,Collections.WAITLISTS,Collections.CONSULTANT_SLOTS_BOOKS,Collections.WALLET_TRANSACTIONS,Collections.JAVA_INTEGRATION_OUTBOX)));
            rows(Collections.USERS).add(new Document("_id",USER).append("wallet",200).append("status",true).append("isDeleted",false).append("subscription","none").append("name","Synthetic User").append("details",new Document("phone","7000000001")));
            rows(Collections.CONSULTANTS).add(new Document("_id",CONSULTANT).append("status",true).append("isDeleted",false).append("isAdminVerify",true).append("accountName","Synthetic Consultant").append("price",new Document("default",10).append("platformShare",60)).append("sessionsStatus",new Document("isChatLive",true).append("isVoiceLive",true).append("isVideoLive",true)));
            when(chat.createThread(anyMap())).thenReturn(Map.of("success",true,"data","synthetic-chat-thread"));when(chat.feedFirstMessageForm(anyMap())).thenReturn(Map.of("success",true));
            store=spy(new MongoSessionBookingStore(mongo,pricing,outbox,clock));service=new SessionBookingService(store,pricing,chat,"",guard);
            TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(factory,new Object());
        }
        @Override public void close(){if(TransactionSynchronizationManager.hasResource(factory))TransactionSynchronizationManager.unbindResource(factory);TransactionSynchronizationManager.setActualTransactionActive(false);}
        List<Document> rows(String collection){return data.computeIfAbsent(collection,k->new ArrayList<>());}Document user(){return rows(Collections.USERS).get(0);}Document consultant(){return rows(Collections.CONSULTANTS).get(0);}
        Map<String,Object> request(){return Map.of("sessionMeta",Map.of("consultantId",CONSULTANT.toHexString(),"mode","chat"));}
        Date now(){return Date.from(clock.instant());}
        BookingCommitAuthority authority(){return BookingCommitAuthority.capture(store.acquire("user:"+USER,Duration.ofMinutes(2)),store.acquire("consultant:"+CONSULTANT,Duration.ofMinutes(2)),user(),consultant());}
        Document waitlist(){return new Document("_id",new ObjectId()).append("user_id",USER.toHexString()).append("consultant_id",CONSULTANT.toHexString()).append("status","waiting").append("used_for","private_call").append("threadId","synthetic-thread").append("session_info",new Document("mode","chat").append("requestedMode","chat"));}
        SessionBookingPricingService.Quote quote(){return pricing.quote("chat",user(),consultant(),true,"");}
        @SuppressWarnings("unchecked") MongoCollection<Document> collection(String name){return ports.computeIfAbsent(name,n->{MongoCollection<Document> c=mock(MongoCollection.class);
            when(c.find(any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0);FindIterable<Document> find=mock(FindIterable.class,RETURNS_SELF);when(find.first()).thenAnswer(x->rows(n).stream().filter(d->matches(d,q)).findFirst().map(BookingCommitFixture::copy).orElse(null));return find;});
            when(c.countDocuments(any(Bson.class))).thenAnswer(i->rows(n).stream().filter(d->matches(d,i.getArgument(0))).count());
            doAnswer(i->{Document row=i.getArgument(0);if(rows(n).stream().anyMatch(d->Objects.equals(d.get("_id"),row.get("_id"))))throw new MongoWriteException(new WriteError(11000,"synthetic duplicate",new org.bson.BsonDocument()),new ServerAddress());writes.add("insert:"+n);rows(n).add(copy(row));return null;}).when(c).insertOne(any(Document.class));
            when(c.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0),u=i.getArgument(1);Document row=rows(n).stream().filter(d->matches(d,q)).findFirst().orElse(null);if(row==null)return UpdateResult.acknowledged(0,0L,null);writes.add("update:"+n+":"+q.get("_id"));apply(row,u);return UpdateResult.acknowledged(1,1L,null);});
            when(c.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{Document q=i.getArgument(0),u=i.getArgument(1);Document row=rows(n).stream().filter(d->matches(d,q)).findFirst().orElse(null);if(row==null)return null;Document before=copy(row);writes.add("update:"+n+":"+q.get("_id"));apply(row,u);return ((FindOneAndUpdateOptions)i.getArgument(2)).getReturnDocument()==ReturnDocument.AFTER?copy(row):before;});
            when(c.deleteOne(any(Bson.class))).thenAnswer(i->{int size=rows(n).size();rows(n).removeIf(d->matches(d,i.getArgument(0)));return DeleteResult.acknowledged(size-rows(n).size());});
            ListIndexesIterable<Document> all=mock(ListIndexesIterable.class);when(c.listIndexes()).thenReturn(all);when(all.iterator()).thenAnswer(i->{var it=indexes.iterator();MongoCursor<Document> cursor=mock(MongoCursor.class);when(cursor.hasNext()).thenAnswer(x->it.hasNext());when(cursor.next()).thenAnswer(x->it.next());return cursor;});return c;
        });}
    }
    static Object value(Document row,String key){Object current=row;for(String part:key.split("\\."))current=current instanceof Map<?,?> map?map.get(part):null;return current;}
    static boolean matches(Document row,Document q){for(var e:q.entrySet()){if("$or".equals(e.getKey())){if(((List<?>)e.getValue()).stream().noneMatch(x->matches(row,(Document)x)))return false;continue;}Object actual=value(row,e.getKey()),wanted=e.getValue();if(wanted instanceof Document operators&&operators.keySet().stream().anyMatch(k->k.startsWith("$"))){for(var op:operators.entrySet()){int compare=actual instanceof Date a&&op.getValue() instanceof Date b?a.compareTo(b):actual instanceof Number a&&op.getValue() instanceof Number b?Double.compare(a.doubleValue(),b.doubleValue()):0;switch(op.getKey()){case "$in"->{if(!((List<?>)op.getValue()).contains(actual))return false;}case "$ne"->{if(Objects.equals(actual,op.getValue()))return false;}case "$gt"->{if(actual==null||compare<=0)return false;}case "$gte"->{if(actual==null||compare<0)return false;}case "$lte"->{if(actual==null||compare>0)return false;}default->throw new AssertionError("Unmodeled query "+op.getKey());}}}else if(!Objects.equals(actual,wanted))return false;}return true;}
    static void apply(Document row,Document update){for(var e:update.entrySet())for(var field:((Document)e.getValue()).entrySet())if("$inc".equals(e.getKey())){Number before=row.get(field.getKey()) instanceof Number n?n:0;row.put(field.getKey(),before.doubleValue()+((Number)field.getValue()).doubleValue());}else if("$set".equals(e.getKey())){String[] parts=field.getKey().split("\\.");Document current=row;for(int i=0;i<parts.length-1;i++){if(!(current.get(parts[i]) instanceof Document))current.put(parts[i],new Document());current=(Document)current.get(parts[i]);}current.put(parts[parts.length-1],field.getValue());}else throw new AssertionError("Unmodeled update "+e.getKey());}
    static Document copy(Document row){Document result=new Document();row.forEach((k,v)->result.put(k,v instanceof Document d?copy(d):v instanceof List<?> l?new ArrayList<>(l):v));return result;}
}
