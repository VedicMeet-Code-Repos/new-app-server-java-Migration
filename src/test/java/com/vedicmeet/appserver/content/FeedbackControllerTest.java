package com.vedicmeet.appserver.content;

import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FeedbackControllerTest {

    @Test
    void ratingSentAsFormTextIsSavedAsANumber() {
        FeedbackService service = mock(FeedbackService.class);
        AuthUserService users = mock(AuthUserService.class);
        AuthPrincipal principal = mock(AuthPrincipal.class);
        Document actor = new Document("_id", "U");
        when(principal.getRole()).thenReturn(Role.USER);
        when(users.load(principal)).thenReturn(actor);

        assertTrue(new FeedbackController(service, users)
                .add(principal, Map.of("rating", "5", "review", "Good")).isSuccess());

        verify(service).add(Map.of("rating", 5, "review", "Good"), actor, "user");
    }
}
