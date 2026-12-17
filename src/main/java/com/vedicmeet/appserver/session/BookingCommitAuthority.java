package com.vedicmeet.appserver.session;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.math.BigDecimal;
import java.util.*;

/** Server-only ephemeral proof. Never deserialize this from a request or include it in a DTO. */
public record BookingCommitAuthority(SessionBookingStore.Lease userLease,SessionBookingStore.Lease consultantLease,
                                     Document userInputs,Document consultantInputs,Document chatForm) {
    private static final List<String> USER=List.of("_id","wallet","subscription");
    private static final List<String> CONSULTANT=List.of("_id","price.default","price.platformShare",
            "sessionsStatus.isChatLive","sessionsStatus.isVoiceLive","sessionsStatus.isVideoLive","sessionsStatus.canEndTheCall",
            "boostSessionsStatus.isChatLive","boostSessionsStatus.isVoiceLive","boostSessionsStatus.isVideoLive");
    public BookingCommitAuthority {userInputs=copy(userInputs);consultantInputs=copy(consultantInputs);chatForm=formCopy(chatForm);}
    public BookingCommitAuthority(SessionBookingStore.Lease user,SessionBookingStore.Lease consultant,Document userInputs,Document consultantInputs){this(user,consultant,userInputs,consultantInputs,new Document());}
    @Override public Document userInputs(){return copy(userInputs);}
    @Override public Document consultantInputs(){return copy(consultantInputs);}
    @Override public Document chatForm(){return formCopy(chatForm);}
    @Override public String toString(){return "BookingCommitAuthority[redacted]";}
    public static BookingCommitAuthority capture(SessionBookingStore.Lease user,SessionBookingStore.Lease consultant,Document userRow,Document consultantRow){return new BookingCommitAuthority(user,consultant,inputs(userRow,USER),inputs(consultantRow,CONSULTANT));}
    public static BookingCommitAuthority capture(SessionBookingStore.Lease user,SessionBookingStore.Lease consultant,Document userRow,Document consultantRow,Document form){return new BookingCommitAuthority(user,consultant,inputs(userRow,USER),inputs(consultantRow,CONSULTANT),form);}
    public void requireBinding(Document row){
        String user=text(row.get("user_id")),consultant=text(row.get("consultant_id"));
        if(!ObjectId.isValid(user)||!ObjectId.isValid(consultant)||!(row.get("_id") instanceof ObjectId)||!user.equals(userInputs.get("_id"))||!consultant.equals(consultantInputs.get("_id")))throw failure("BOOKING_AUTHORITY_INVALID");
        requireLease(userLease,"user:"+user);requireLease(consultantLease,"consultant:"+consultant);
    }
    public void requireCurrent(Document user,Document consultant){
        if(!userInputs.equals(inputs(user,USER))||!consultantInputs.equals(inputs(consultant,CONSULTANT)))throw failure("BOOKING_INPUTS_CHANGED_RETRY");
    }
    private static void requireLease(SessionBookingStore.Lease lease,String key){if(lease==null||!key.equals(lease.key())||lease.token()==null||lease.token().isBlank()||lease.token().length()>128)throw failure("BOOKING_AUTHORITY_INVALID");}
    private static Document inputs(Document row,List<String> paths){if(row==null)throw failure("BOOKING_AUTHORITY_INVALID");Document out=new Document();for(String path:paths){Object value=row;for(String part:path.split("\\."))value=value instanceof Map<?,?> map?map.get(part):null;out.put(path,normalize(value));}return out;}
    private static Object normalize(Object value){if(value instanceof ObjectId id)return id.toHexString();if(value instanceof Number n){if(!Double.isFinite(n.doubleValue()))throw failure("BOOKING_STATE_REVIEW_REQUIRED");return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();}if(value==null||value instanceof String||value instanceof Boolean)return value;throw failure("BOOKING_STATE_REVIEW_REQUIRED");}
    private static Document copy(Document value){return value==null?new Document():new Document(value);}
    private static Document formCopy(Document value){return value==null?new Document():Document.parse(value.toJson());}
    private static String text(Object value){return value==null?"":String.valueOf(value);}
    static IllegalStateException failure(String code){return new IllegalStateException(code);}
}
