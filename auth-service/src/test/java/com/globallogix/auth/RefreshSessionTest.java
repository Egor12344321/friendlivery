package com.globallogix.auth;

import com.globallogix.auth.dto.request.AuthRequest;
import com.globallogix.auth.entity.User;
import com.globallogix.auth.entity.enums.VerificationDocumentsStatus;
import com.globallogix.auth.exception.RefreshTokenConflictException;
import com.globallogix.auth.exception.TokenNotFoundException;
import com.globallogix.auth.repository.UserRepository;
import com.globallogix.auth.security.JwtUtil;
import com.globallogix.auth.service.authorization.AuthService;
import com.globallogix.auth.service.refresh.RefreshTokenService;
import com.globallogix.auth.service.refresh.RefreshTokenStore;
import com.globallogix.auth.service.refresh.RefreshTokenStore.RotationResult;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RefreshSessionTest {
    private static final String TEST_KEY = "local-session-test-key-not-for-production";
    private static final String USERNAME = "test-user";
    private final JwtUtil tokens = new JwtUtil(TEST_KEY, 60_000L, 120_000L);
    private final User user = User.builder().id(1L).username(USERNAME).email("test@example.com")
            .verificationStatus(VerificationDocumentsStatus.NOT_VERIFIED).build();
    private final UserRepository users = mock(UserRepository.class);
    private final RefreshTokenStore store = mock(RefreshTokenStore.class);
    private final RefreshTokenService refresh = new RefreshTokenService(store, users, tokens);

    @Test
    void logoutOnOneDeviceLeavesTheOtherDeviceSignedIn() {
        Map<UUID, String> sessions = new HashMap<>();
        simulateSessionStore(sessions);
        when(users.findByUsername(USERNAME)).thenReturn(Optional.of(user));
        AuthenticationManager authentication = request -> new UsernamePasswordAuthenticationToken(user, null);
        AuthService auth = new AuthService(users, mock(PasswordEncoder.class), tokens, authentication, store);
        AuthRequest login = new AuthRequest();
        login.setUsername(USERNAME);
        login.setPassword("test-password");

        String phoneToken = auth.authenticate(login).getRefreshToken();
        String laptopToken = auth.authenticate(login).getRefreshToken();
        UUID phoneSession = sessionId(phoneToken);
        UUID laptopSession = sessionId(laptopToken);

        String updatedPhoneToken = refresh.updateTokens(phoneToken).getRefreshToken();
        String updatedLaptopToken = refresh.updateTokens(laptopToken).getRefreshToken();

        assertNotEquals(phoneSession, laptopSession);
        assertEquals(phoneSession, sessionId(updatedPhoneToken));
        assertEquals(laptopSession, sessionId(updatedLaptopToken));
        assertThrows(RefreshTokenConflictException.class, () -> refresh.updateTokens(phoneToken));

        // Запрос выхода мог уйти с телефона до того, как браузер получил обновлённую cookie.
        auth.logout(phoneToken);

        assertThrows(TokenNotFoundException.class, () -> refresh.updateTokens(updatedPhoneToken));
        assertEquals(laptopSession, sessionId(refresh.updateTokens(updatedLaptopToken).getRefreshToken()));
    }

    private UUID sessionId(String refreshToken) {
        return tokens.findRefreshIdentity(refreshToken).orElseThrow().sessionId();
    }

    private void simulateSessionStore(Map<UUID, String> sessions) {
        doAnswer(call -> {
            sessions.put(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(store).saveSession(any(UUID.class), anyString());

        when(store.rotateIfMatches(any(UUID.class), anyString(), anyString())).thenAnswer(call -> {
            UUID session = call.getArgument(0);
            String current = sessions.get(session);
            if (current == null) {
                return RotationResult.MISSING;
            }
            if (!current.equals(call.getArgument(1))) {
                return RotationResult.MISMATCH;
            }
            sessions.put(session, call.getArgument(2));
            return RotationResult.REPLACED;
        });

        doAnswer(call -> {
            sessions.remove(call.getArgument(0));
            return null;
        }).when(store).deleteSession(any(UUID.class));
    }
}
