package com.globallogix.auth;

import com.globallogix.auth.controller.AuthController;
import com.globallogix.auth.controller.RefreshCookies;
import com.globallogix.auth.controller.UserController;
import com.globallogix.auth.dto.request.RegisterRequest;
import com.globallogix.auth.dto.response.authorization.AuthResponse;
import com.globallogix.auth.exception.GlobalExceptionHandler;
import com.globallogix.auth.exception.RefreshTokenConflictException;
import com.globallogix.auth.service.authorization.AuthOperations;
import com.globallogix.auth.service.kyc.UserOperations;
import com.globallogix.auth.service.refresh.RefreshTokenOperations;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerBoundaryTest {

    @Test
    void invalidLoginReturnsBadRequestWithMissingFields() throws Exception {
        var cookies = new RefreshCookies(true, 604_800_000L);
        var controller = new AuthController(mock(AuthOperations.class), mock(RefreshTokenOperations.class), cookies);

        MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(cookies))
                .build()
                .perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields", containsInAnyOrder("username", "password")));
    }

    @Test
    void registrationKeepsTheRefreshTokenInAnHttpOnlyCookie() {
        AuthOperations auth = mock(AuthOperations.class);
        var controller = new AuthController(auth, mock(RefreshTokenOperations.class),
                new RefreshCookies(true, 604_800_000L));
        var request = new RegisterRequest();
        when(auth.register(request)).thenReturn(AuthResponse.builder()
                .accessToken("access-value")
                .refreshToken("refresh-value")
                .build());

        var response = controller.register(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        String cookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        assertTrue(cookie.startsWith("refresh=refresh-value"));
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("Secure"));
        assertTrue(cookie.contains("SameSite=Lax"));
        assertTrue(cookie.contains("Max-Age=604800"));
        assertNotNull(response.getBody());
        assertEquals("access-value", response.getBody().getAccessToken());
        assertNull(response.getBody().getRefreshToken());
    }

    @Test
    void refreshConflictDoesNotClearTheCookieSetByAnotherRequest() {
        var handler = new GlobalExceptionHandler(new RefreshCookies(true, 604_800_000L));

        var response = handler.handleRefreshConflict(new RefreshTokenConflictException("Session changed"));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNull(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE));
    }

    @Test
    void mapsTheEmailLookupToOkOrNotFound() {
        UserOperations users = mock(UserOperations.class);
        var controller = new UserController(users);
        when(users.findUserEmail(7L)).thenReturn(Optional.of("user@example.test"));
        when(users.findUserEmail(8L)).thenReturn(Optional.empty());

        var found = controller.getUserEmail(7L);
        assertEquals(HttpStatus.OK, found.getStatusCode());
        assertEquals("user@example.test", found.getBody());
        assertEquals(HttpStatus.NOT_FOUND, controller.getUserEmail(8L).getStatusCode());
    }
}
