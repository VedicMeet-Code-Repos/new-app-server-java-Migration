package com.vedicmeet.appserver.session;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.*;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.util.List;

/** Reuse the application's JSON configuration; do not replace converters for ordinary routes. */
@Configuration
public class BookingResponseWebConfig implements WebMvcConfigurer {
    private final BookingResponsePublication publication;
    public BookingResponseWebConfig(BookingResponsePublication publication){this.publication=publication;}
    @Override @SuppressWarnings("unchecked") public void extendMessageConverters(List<HttpMessageConverter<?>> converters){
        if(converters.stream().anyMatch(BookingResponseMessageConverter.class::isInstance))return;
        var jackson=converters.stream().filter(MappingJackson2HttpMessageConverter.class::isInstance).findFirst()
                .orElseThrow(()->new IllegalStateException("BOOKING_RESPONSE_JSON_CONVERTER_REQUIRED"));
        converters.add(0,new BookingResponseMessageConverter((GenericHttpMessageConverter<Object>)jackson,publication));
    }
}
