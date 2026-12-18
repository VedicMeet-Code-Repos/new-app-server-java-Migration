package com.vedicmeet.appserver.call;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.vedicmeet.appserver.config.AudioCourierResolver;
import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;

/** Wires the pure call state machines to their concrete Mongo/Redis adapter. */
@Configuration
public class CallRuntimeConfiguration {

    @Bean CallOpenService callOpenService(CallOpeningPreparationStore store, ExotelConsultationDialService pstn,
            AudioCourierResolver courier) {
        return new CallOpenService(store, pstn, courier);
    }

    @Bean CallAcceptService callAcceptService(MongoRedisCallRuntimeStore store) {
        return new CallAcceptService(store);
    }

    @Bean CallEndService callEndService(MongoRedisCallRuntimeStore store) {
        return new CallEndService(store);
    }

    @Bean CallCancelService callCancelService(CallTerminalEntryService terminals) {
        return new CallCancelService(terminals);
    }

    @Bean CallExtendService callExtendService(MongoRedisCallRuntimeStore store) {
        return new CallExtendService(store);
    }

    @Bean CallQueueService callQueueService(MongoRedisCallRuntimeStore store) {
        return new CallQueueService(store);
    }
}
