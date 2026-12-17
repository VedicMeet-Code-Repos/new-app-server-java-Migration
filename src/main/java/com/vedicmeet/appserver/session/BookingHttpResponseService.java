package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.Date;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Source HTTP-fulfillment boundary; not a saved-message ACK or proof of mobile receipt. */
@Service
public class BookingHttpResponseService {
    public static final long MAX_WAIT_MILLIS=20_000;
    public static final class Failure extends IllegalStateException {
        public Failure(String safeCode){super(safeCode);}
    }
    @FunctionalInterface interface Wait {void pause(long millis)throws InterruptedException;}
    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    private final BookingChatFormDeliveryService forms;
    private final LongSupplier nanos;
    private final Wait wait;
    @Autowired public BookingHttpResponseService(MongoTemplate mongo,CallIntegrationOutboxService outbox,BookingChatFormDeliveryService forms){
        this(mongo,outbox,forms,System::nanoTime,Thread::sleep);
    }
    BookingHttpResponseService(MongoTemplate mongo,CallIntegrationOutboxService outbox,BookingChatFormDeliveryService forms,LongSupplier nanos,Wait wait){
        this.mongo=mongo;this.outbox=outbox;this.forms=forms;this.nanos=nanos;this.wait=wait;
    }

    public void complete(Document booked,String authenticatedUserId){
        try{completeBound(booked,authenticatedUserId);}
        catch(Failure failure){throw failure;}
        catch(RuntimeException failure){throw new Failure("BOOKING_RESPONSE_NOT_PROVEN");}
    }
    private void completeBound(Document booked,String authenticatedUserId){
        forms.requireEnabled();
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new Failure("BOOKING_RESPONSE_TRANSACTION_FORBIDDEN");
        if(booked==null||!(booked.get("_id") instanceof ObjectId id)||!ObjectId.isValid(String.valueOf(authenticatedUserId))
                ||!authenticatedUserId.equals(booked.get("user_id"))||!(booked.get("consultant_id") instanceof String consultant)
                ||!ObjectId.isValid(consultant))throw new Failure("BOOKING_RESPONSE_BINDING_INVALID");
        String room=id.toHexString();long start=nanos.getAsLong();boolean dispatchAttempted=false;
        while(true){
            if(Thread.currentThread().isInterrupted())throw new Failure("BOOKING_RESPONSE_INTERRUPTED");
            Document row=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",id)).first();
            if(row==null||!authenticatedUserId.equals(row.get("user_id"))||!consultant.equals(row.get("consultant_id"))
                    ||!Objects.equals(booked.get("threadId"),row.get("threadId")))throw new Failure("BOOKING_RESPONSE_BINDING_INVALID");
            Document form=work("BOOKING_CHAT_FORM:"+room),call=work("CALL_INITIATE:"+room),post=work("BOOKING_POST:"+room);
            Document origin=mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find(new Document("_id","BOOKING_INTAKE:"+room)).first();
            try{
                var proof=BookingIntakeOrder.evaluateRegistered(row,form,call,post,origin,room,authenticatedUserId,consultant,new Date());
                if(proof!=null)return;
                throw new Failure("BOOKING_RESPONSE_RECEIPT_MISSING");
            }catch(BookingIntakeOrder.Waiting expected){/* Another consumer may own the original POST. */}
            if(nanos.getAsLong()-start>=TimeUnit.MILLISECONDS.toNanos(MAX_WAIT_MILLIS))throw new Failure("BOOKING_RESPONSE_WAIT_EXPIRED");
            if(!dispatchAttempted&&form!=null){
                var job=outbox.claimBookingForm(room,form.get("payload",Document.class),form.getDate("createdAt"));
                dispatchAttempted=true;
                if(job!=null){
                    try{forms.deliver(job);outbox.markCompleted(job);}
                    catch(BookingChatFormDeliveryService.Paused paused){outbox.deferBookingForm(job);throw new Failure("BOOKING_RESPONSE_DELIVERY_PAUSED");}
                    catch(RuntimeException uncertain){
                        // The canonical return receipt below, not an exception, decides HTTP success.
                        // If checkpointing lost the lease, keep the durable dispatch marker untouched.
                        try{outbox.retainBookingFormReview(job);}catch(RuntimeException ignored){}
                    }
                    continue;
                }
            }
            long remaining=TimeUnit.MILLISECONDS.toNanos(MAX_WAIT_MILLIS)-(nanos.getAsLong()-start);
            if(remaining<=0)throw new Failure("BOOKING_RESPONSE_WAIT_EXPIRED");
            try{wait.pause(Math.max(1,Math.min(500,TimeUnit.NANOSECONDS.toMillis(remaining))));}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new Failure("BOOKING_RESPONSE_INTERRUPTED");}
        }
    }
    private Document work(String id){return mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",id)).first();}
}
