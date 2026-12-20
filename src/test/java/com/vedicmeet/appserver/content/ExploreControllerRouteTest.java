package com.vedicmeet.appserver.content;

import com.vedicmeet.appserver.banner.BannerController;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From PR #5 on GitHub; the banner check now follows the user-branch read / consultant-branch write split. */
class ExploreControllerRouteTest {

    @Test
    void exploreRoutesAreNamespacedAndAuthenticatedAndWritesRemainGated() {
        assertArrayEquals(new String[]{"/v2/v1/explore"}, ExploreController.class
                .getAnnotation(RequestMapping.class).value());
        Set<String> routes = Arrays.stream(ExploreController.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(GetMapping.class)
                        || method.isAnnotationPresent(PutMapping.class))
                .map(method -> method.isAnnotationPresent(GetMapping.class)
                        ? "GET:" + String.join(",", method.getAnnotation(GetMapping.class).value())
                        : "PUT:" + String.join(",", method.getAnnotation(PutMapping.class).value()))
                .collect(Collectors.toSet());
        assertEquals(Set.of("GET:", "GET:/comments", "GET:/bookmark_list", "GET:/counts", "PUT:/action", "PUT:/view"),
                routes);
        for (Method method : ExploreController.class.getDeclaredMethods()) {
            if (method.isAnnotationPresent(GetMapping.class) || method.isAnnotationPresent(PutMapping.class)) {
                assertNotNull(method.getAnnotation(RequireRole.class), method.getName());
                assertArrayEquals(new String[]{Role.USER, Role.CONSULTANT},
                        method.getAnnotation(RequireRole.class).value());
            }
        }
        Method action = Arrays.stream(ExploreController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("action")).findFirst().orElseThrow();
        assertNotNull(action.getAnnotation(MigrationWrite.class));
    }

    @Test
    void bannerHomeIsAuthenticatedAndOnlyItsConsultantBranchFollowsTheWriteSwitch() {
        Method home = Arrays.stream(BannerController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("home")).findFirst().orElseThrow();
        // The user branch is a read. BannerController checks the write switch itself for userType=cons
        // (covered by BannerControllerTest), so the whole route is not annotated.
        assertNull(home.getAnnotation(MigrationWrite.class));
        assertNotNull(home.getAnnotation(RequireRole.class));
        assertTrue(Arrays.asList(home.getAnnotation(RequireRole.class).value())
                .containsAll(Arrays.asList(Role.USER, Role.CONSULTANT)));
    }
}
