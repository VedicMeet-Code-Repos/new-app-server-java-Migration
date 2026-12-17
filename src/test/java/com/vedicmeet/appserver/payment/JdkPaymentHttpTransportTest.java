package com.vedicmeet.appserver.payment;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JdkPaymentHttpTransportTest {
    @Test @SuppressWarnings("unchecked")
    void trackingGetsTheSourceTenSecondDeadlineWithoutChangingOtherPaymentCalls() throws Exception {
        HttpClient client=mock(HttpClient.class);HttpResponse<String> response=mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);when(response.body()).thenReturn("{}");
        when(client.<String>send(any(HttpRequest.class),any())).thenReturn(response);
        var transport=new JdkPaymentHttpTransport(client);
        transport.exchange("POST","https://sidecar.test.invalid/payment/track-phonepe",Map.of(),"application/json","{}",Duration.ofSeconds(10));
        transport.exchange("POST","https://payment.test.invalid/create-order",Map.of(),"application/json","{}");
        var requests=ArgumentCaptor.forClass(HttpRequest.class);verify(client,times(2)).send(requests.capture(),any());
        assertEquals(Duration.ofSeconds(10),requests.getAllValues().get(0).timeout().orElseThrow());
        assertEquals(Duration.ofSeconds(30),requests.getAllValues().get(1).timeout().orElseThrow());
    }
}
