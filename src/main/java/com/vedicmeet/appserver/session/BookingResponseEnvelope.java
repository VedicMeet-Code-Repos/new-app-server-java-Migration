package com.vedicmeet.appserver.session;

import org.bson.Document;
import java.util.*;

/** Map entries are the unchanged public contract. The opaque ticket is NOT a JSON entry. */
public final class BookingResponseEnvelope extends AbstractMap<String,Object> {
    private final Document data;private final BookingResponsePublication.Ticket ticket;
    BookingResponseEnvelope(Document data,BookingResponsePublication.Ticket ticket){this.data=Document.parse(data.toJson());this.ticket=Objects.requireNonNull(ticket);}
    BookingResponsePublication.Ticket ticket(){return ticket;}
    @Override public Set<Entry<String,Object>> entrySet(){
        Map<String,Object> entries=new LinkedHashMap<>();entries.put("success",true);entries.put("data",Document.parse(data.toJson()));
        return Collections.unmodifiableMap(entries).entrySet();
    }
}
