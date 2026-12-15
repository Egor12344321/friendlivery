package com.globallogix.auth.service.refresh;

import com.globallogix.auth.dto.response.authorization.UpdateTokens;
import com.globallogix.auth.entity.User;
import com.globallogix.auth.exception.InvalidTokenRefreshException;
import com.globallogix.auth.exception.RefreshTokenConflictException;
import com.globallogix.auth.exception.TokenNotFoundException;
import com.globallogix.auth.exception.UserNotFoundException;
import com.globallogix.auth.repository.UserRepository;
import com.globallogix.auth.security.TokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class RefreshTokenService implements RefreshTokenOperations {
    private final RefreshTokenStore refreshTokenStore;
    private final UserRepository userRepository;
    private final TokenService jwtUtil;

    @Override
    public UpdateTokens updateTokens(String refresh) {
        TokenService.RefreshIdentity identity = jwtUtil.findRefreshIdentity(refresh)
                .orElseThrow(() -> new InvalidTokenRefreshException("Недействительный refresh-токен"));
        User user = userRepository.findByUsername(identity.username())
                .orElseThrow(() -> new UserNotFoundException("Пользователь с таким username не найден"));

        UUID sessionId = identity.sessionId();
        String updatedAccess = jwtUtil.generateToken(user, sessionId);
        String updatedRefresh = jwtUtil.generateRefreshToken(user, sessionId);

        // Новый refresh получает прежний sid. Хеш меняется в той же записи Redis.
        RefreshTokenStore.RotationResult result = refreshTokenStore.rotateIfMatches(sessionId, refresh, updatedRefresh);

        return switch (result) {
            case MISSING -> throw new TokenNotFoundException("Токен не найден");
            case MISMATCH -> {
                log.debug("Refresh-токен этой сессии уже заменён: userId={}", user.getId());
                throw new RefreshTokenConflictException("Refresh-сессия уже обновлена");
            }
            case REPLACED -> {
                log.info("Токены сессии обновлены: userId={}", user.getId());
                yield UpdateTokens.builder()
                        .accessToken(updatedAccess)
                        .refreshToken(updatedRefresh)
                        .message("Токены обновлены")
                        .build();
            }
        };
    }
}
