package com.vedicmeet.appserver.session;

import org.slf4j.Logger;import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.http.converter.*;
import org.springframework.http.server.ServletServerHttpResponse;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.List;

/** End the booking response before publishing its continuation; flush alone leaves chunk framing open. */
public final class BookingResponseMessageConverter implements GenericHttpMessageConverter<Object> {
    private static final Logger log=LoggerFactory.getLogger(BookingResponseMessageConverter.class);
    private final GenericHttpMessageConverter<Object> json;private final BookingResponsePublication publication;
    public BookingResponseMessageConverter(GenericHttpMessageConverter<Object> json,BookingResponsePublication publication){this.json=json;this.publication=publication;}
    @Override public boolean canRead(Class<?> type,MediaType media){return false;}
    @Override public boolean canRead(Type type,Class<?> context,MediaType media){return false;}
    @Override public Object read(Class<?> type,HttpInputMessage input){throw new UnsupportedOperationException("BOOKING_RESPONSE_WRITE_ONLY");}
    @Override public Object read(Type type,Class<?> context,HttpInputMessage input){throw new UnsupportedOperationException("BOOKING_RESPONSE_WRITE_ONLY");}
    @Override public boolean canWrite(Class<?> type,MediaType media){return BookingResponseEnvelope.class.isAssignableFrom(type)&&json.canWrite(type,media);}
    @Override public boolean canWrite(Type type,Class<?> context,MediaType media){return BookingResponseEnvelope.class.isAssignableFrom(context)&&json.canWrite(type,context,media);}
    @Override public List<MediaType> getSupportedMediaTypes(){return json.getSupportedMediaTypes();}
    @Override public void write(Object body,MediaType media,HttpOutputMessage output)throws IOException{write(body,null,media,output);}
    @Override public void write(Object body,Type type,MediaType media,HttpOutputMessage output)throws IOException{
        if(!(body instanceof BookingResponseEnvelope response)||output instanceof StreamingHttpOutputMessage)throw new HttpMessageNotWritableException("BOOKING_RESPONSE_SYNCHRONOUS_WRITE_REQUIRED");
        json.write(body,type,media,output); // Exception or deferred streaming can NEVER authorize publication.
        if(output instanceof ServletServerHttpResponse servlet&&servlet.getServletResponse().getStatus()!=200)return;
        // Jackson flushes without closing the servlet stream. With chunked HTTP the client
        // cannot finish the body until the terminating frame is sent. This is our res.end
        // boundary, not a device ACK. Close failure must retain HELD authority.
        output.getBody().close();
        try{publication.publish(response.ticket());}
        catch(RuntimeException failed){
            // Node detached work cannot replace the response already sent. Retain original HELD/
            // published authority for review, never append an error body or start a second call.
            log.error("Booking response publication requires review room={} type={}",response.ticket().room(),failed.getClass().getSimpleName());
        }
    }
}
