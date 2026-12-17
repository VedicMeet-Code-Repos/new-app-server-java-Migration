package com.vedicmeet.appserver.session;

import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.*;
import org.springframework.http.converter.*;
import org.springframework.http.converter.json.*;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Actual configured JSON writer/MVC and modeled publication ports; no native DB claim. */
class BookingResponseConverterTest {
    static MappingJackson2HttpMessageConverter json(){var builder=new Jackson2ObjectMapperBuilder();new JacksonConfig().mongoJsonCustomizer().customize(builder);return new MappingJackson2HttpMessageConverter(builder.build());}
    static BookingResponseEnvelope body(BookingResponsePublicationTest.Rig r){return new BookingResponseEnvelope(r.http.f.row,r.ticket());}
    static final class Output implements HttpOutputMessage {
        final HttpHeaders headers=new HttpHeaders();final ByteArrayOutputStream data=new ByteArrayOutputStream();final List<String> phases=new ArrayList<>();final String fault;final BookingResponsePublicationTest.Rig r;boolean closed;
        Output(BookingResponsePublicationTest.Rig r,String fault){this.r=r;this.fault=fault;}
        @Override public HttpHeaders getHeaders(){return headers;}
        @Override public OutputStream getBody(){return new OutputStream(){
            @Override public void write(int value)throws IOException{if(fault.equals("write"))throw new IOException("synthetic write failure");data.write(value);}
            @Override public void write(byte[] value,int offset,int length)throws IOException{if(fault.equals("write"))throw new IOException("synthetic write failure");data.write(value,offset,length);}
            @Override public void flush()throws IOException{phases.add(String.valueOf(r.call.get("status")));if(fault.equals("flush"))throw new IOException("synthetic flush failure");}
            @Override public void close()throws IOException{phases.add(String.valueOf(r.call.get("status")));if(fault.equals("close"))throw new IOException("synthetic close failure");closed=true;}
        };}
    }
    @Test void successfulWriterFlushAndClosePrecedePublicationAndPublicJsonHasNoTicket()throws Exception{
        var r=new BookingResponsePublicationTest.Rig();r.converterTransactions();var output=new Output(r,"");
        new BookingResponseMessageConverter(json(),r.publication).write(body(r),MediaType.APPLICATION_JSON,output);
        assertTrue(output.closed);assertFalse(output.phases.isEmpty());assertTrue(output.phases.stream().allMatch("HELD"::equals));assertEquals("PENDING",r.call.get("status"));
        JsonNode data=new ObjectMapper().readTree(output.data.toByteArray());assertEquals(2,data.size());assertTrue(data.get("success").asBoolean());assertEquals(BookingResponsePublicationTest.W,data.get("data").get("_id").asText());
        String wire=output.data.toString(java.nio.charset.StandardCharsets.UTF_8);assertFalse(wire.contains("responseId"));assertFalse(wire.contains("responseCallHash"));assertFalse(wire.contains("Ticket"));
    }
    @ParameterizedTest @ValueSource(strings={"write","flush","close"})void failedServerWriteCannotReleaseOrCreateAReceipt(String fault){var r=new BookingResponsePublicationTest.Rig();r.converterTransactions();assertThrows(IOException.class,()->new BookingResponseMessageConverter(json(),r.publication).write(body(r),MediaType.APPLICATION_JSON,new Output(r,fault)));assertEquals("HELD",r.call.get("status"));assertFalse(r.origin.containsKey("responseReceipt"));verify(r.publication,never()).publish(any());}
    @Test void failedSerializerDoesNotPublishEvenIfWriterWasSelected()throws Exception{var r=new BookingResponsePublicationTest.Rig();@SuppressWarnings("unchecked") GenericHttpMessageConverter<Object> delegate=mock(GenericHttpMessageConverter.class);doThrow(new HttpMessageNotWritableException("synthetic serializer failure")).when(delegate).write(any(),any(),any(),any());assertThrows(HttpMessageNotWritableException.class,()->new BookingResponseMessageConverter(delegate,r.publication).write(body(r),MediaType.APPLICATION_JSON,new Output(r,"")));assertEquals("HELD",r.call.get("status"));verify(r.publication,never()).publish(any());}
    @Test void publicationFailureCannotAppendAnErrorOrReplaceTheSuccessAlreadyWritten()throws Exception{var r=new BookingResponsePublicationTest.Rig();doThrow(new IllegalStateException("SYNTHETIC_PRIVATE_DETAIL")).when(r.publication).publish(any());var output=new Output(r,"");new BookingResponseMessageConverter(json(),r.publication).write(body(r),MediaType.APPLICATION_JSON,output);JsonNode data=new ObjectMapper().readTree(output.data.toByteArray());assertTrue(data.get("success").asBoolean());assertFalse(output.data.toString().contains("PRIVATE_DETAIL"));assertEquals("HELD",r.call.get("status"));assertFalse(r.origin.containsKey("responseReceipt"));}
    @Test void streamingSetBodyIsNotMistakenForAnExecutedResponseWrite(){var r=new BookingResponsePublicationTest.Rig();var stream=mock(StreamingHttpOutputMessage.class);assertThrows(HttpMessageNotWritableException.class,()->new BookingResponseMessageConverter(json(),r.publication).write(body(r),MediaType.APPLICATION_JSON,stream));verifyNoInteractions(stream);verify(r.publication,never()).publish(any());}
    @Test void nonSuccessServletStatusCannotPublishEvenWithAnEnvelope()throws Exception{var r=new BookingResponsePublicationTest.Rig();var response=new MockHttpServletResponse();response.setStatus(503);new BookingResponseMessageConverter(json(),r.publication).write(body(r),MediaType.APPLICATION_JSON,new ServletServerHttpResponse(response));assertEquals("HELD",r.call.get("status"));verify(r.publication,never()).publish(any());}
    @Test void converterCannotConsumeOrdinaryResponsesOrInboundUserPayloads(){var r=new BookingResponsePublicationTest.Rig();var converter=new BookingResponseMessageConverter(json(),r.publication);assertFalse(converter.canWrite(Map.class,MediaType.APPLICATION_JSON));assertFalse(converter.canRead(BookingResponseEnvelope.class,MediaType.APPLICATION_JSON));assertTrue(converter.canWrite(BookingResponseEnvelope.class,MediaType.APPLICATION_JSON));assertThrows(UnsupportedOperationException.class,()->converter.read(Map.class,null));}
    @Test void converterRegistrationPreservesConfiguredJsonAndDoesNotDuplicate(){var r=new BookingResponsePublicationTest.Rig();List<HttpMessageConverter<?>> list=new ArrayList<>();var delegate=json();list.add(delegate);var config=new BookingResponseWebConfig(r.publication);config.extendMessageConverters(list);config.extendMessageConverters(list);assertEquals(2,list.size());assertInstanceOf(BookingResponseMessageConverter.class,list.get(0));assertSame(delegate,list.get(1));assertThrows(IllegalStateException.class,()->config.extendMessageConverters(new ArrayList<>()));}
    @Test void lateInstallerReordersTheExistingSharedListAfterAnotherJsonWriterWasPrepended(){var r=new BookingResponsePublicationTest.Rig();var adapter=new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter();List<HttpMessageConverter<?>> list=adapter.getMessageConverters();list.clear();var delegate=json();list.add(delegate);new BookingResponseWebConfig(r.publication).extendMessageConverters(list);var own=list.get(0);var late=json();list.add(0,late);@SuppressWarnings("unchecked") org.springframework.beans.factory.ObjectProvider<org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter> provider=mock(org.springframework.beans.factory.ObjectProvider.class);when(provider.orderedStream()).thenAnswer(i->java.util.stream.Stream.of(adapter));var installer=new BookingResponseConverterInstaller(provider,r.publication);installer.afterSingletonsInstantiated();installer.afterSingletonsInstantiated();assertSame(list,adapter.getMessageConverters());assertEquals(3,list.size());assertSame(own,list.get(0));assertSame(late,list.get(1));assertSame(delegate,list.get(2));}
    @Test void envelopeCopiesDocumentsAndCannotExposeMutableTicketFields(){var r=new BookingResponsePublicationTest.Rig();var envelope=body(r);((Document)envelope.get("data")).put("threadId","foreign");assertEquals(BookingHttpResponseTest.T,((Document)envelope.get("data")).get("threadId"));assertThrows(UnsupportedOperationException.class,()->envelope.put("success",false));assertEquals(Set.of("success","data"),envelope.keySet());}
    @Test void exotelReadyFlagFalseDoesNotDiscardTheSourcePlannedCall()throws Exception{var r=new BookingResponsePublicationTest.Rig();r.call.get("payload",Document.class).put("callMode","audio");BookingResponsePublication.bindCall(r.origin,r.call.get("payload",Document.class));r.http.f.row.put("isConsultantJustReadyToConnect",false);r.converterTransactions();var output=new Output(r,"");new BookingResponseMessageConverter(json(),r.publication).write(body(r),MediaType.APPLICATION_JSON,output);assertFalse(new ObjectMapper().readTree(output.data.toByteArray()).get("data").get("isConsultantJustReadyToConnect").asBoolean());assertEquals("PENDING",r.call.get("status"));}
    @ParameterizedTest @ValueSource(strings={"/v2/user/session/book","/v2/v1/user/session/book"})void actualMvcUsesThePublicationWriterOnBothAliases(String alias)throws Exception{
        var r=new BookingResponsePublicationTest.Rig();r.converterTransactions();r.http.f.row.put("isConsultantJustReadyToConnect",true);
        var bookings=mock(SessionBookingService.class);when(bookings.chatServerReady()).thenReturn(true);when(bookings.book(any(),any())).thenReturn(new SessionBookingService.BookingResult(r.http.f.row,true));
        var controller=BookingHttpResponseTest.controller(r.http.service,bookings,r.publication);List<HttpMessageConverter<?>> converters=new ArrayList<>(List.of(json()));new BookingResponseWebConfig(r.publication).extendMessageConverters(converters);
        var mvc=MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).setMessageConverters(converters.toArray(HttpMessageConverter[]::new)).build();
        var response=mvc.perform(post(alias).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,BookingHttpResponseTest.principal()).contentType(MediaType.APPLICATION_JSON).content("{\"sessionMeta\":{\"mode\":\"chat\"}}")).andReturn().getResponse();
        assertEquals(200,response.getStatus());assertTrue(new ObjectMapper().readTree(response.getContentAsString()).get("success").asBoolean());assertTrue(response.isCommitted());assertEquals("PENDING",r.call.get("status"));assertEquals("PUBLISHED",r.origin.get("responseState"));verify(r.publication).publish(any());
    }
}
