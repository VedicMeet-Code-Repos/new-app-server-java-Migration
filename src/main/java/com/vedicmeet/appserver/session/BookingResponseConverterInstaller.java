package com.vedicmeet.appserver.session;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/** Spring Data can prepend a projecting JSON converter after WebMvcConfigurer runs. */
@Component
public class BookingResponseConverterInstaller implements SmartInitializingSingleton {
    private final ObjectProvider<RequestMappingHandlerAdapter> adapters;
    private final BookingResponsePublication publication;
    public BookingResponseConverterInstaller(ObjectProvider<RequestMappingHandlerAdapter> adapters,BookingResponsePublication publication){this.adapters=adapters;this.publication=publication;}
    @Override public void afterSingletonsInstantiated(){
        // Mutate the shared list in place: already-built return-value handlers hold that list.
        // This phase precedes lifecycle/web-server startup, not the first live request.
        adapters.orderedStream().forEach(adapter->{
            var converters=adapter.getMessageConverters();new BookingResponseWebConfig(publication).extendMessageConverters(converters);
            var own=converters.stream().filter(BookingResponseMessageConverter.class::isInstance).findFirst()
                    .orElseThrow(()->new IllegalStateException("BOOKING_RESPONSE_CONVERTER_REQUIRED"));
            converters.remove(own);converters.add(0,own);
        });
    }
}
