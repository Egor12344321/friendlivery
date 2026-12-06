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

@Service
@Slf4j
@RequiredArgsConstructor
public class RefreshTokenService implements RefreshTokenOperations {
    private final RefreshTokenStore redisServiceCrud;
    private final UserRepository userRepository;
    private final TokenService jwtUtil;

    @Override
    public UpdateTokens updateTokens(String refresh) {
        String username = jwtUtil.findRefreshSubject(refresh)
                .orElseThrow(() -> new InvalidTokenRefreshException("Недействительный refresh-токен"));
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UserNotFoundException("Пользователь с таким username не найден"));
        String updatedAccess = jwtUtil.generateToken(user);
        String updatedRefresh = jwtUtil.generateRefreshToken(user);
        return switch (redisServiceCrud.rotateIfMatches(username, refresh, updatedRefresh)) {
            case MISSING -> throw new TokenNotFoundException("Токен не найден");
            case MISMATCH -> {
                log.debug("Refresh session already changed");
                throw new RefreshTokenConflictException("Refresh-сессия уже обновлена");
            }
            case REPLACED -> {
                log.info("Tokens refreshed for userId={}", user.getId());
                yield UpdateTokens.builder()
                        .accessToken(updatedAccess)
                        .refreshToken(updatedRefresh)
                        .message("Токены обновлены")
                        .build();
            }
        };
    }
}
