package com.globallogix.auth.service.refresh;

import com.globallogix.auth.dto.response.authorization.UpdateTokens;
import com.globallogix.auth.entity.User;
import com.globallogix.auth.exception.InvalidTokenRefreshException;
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
        String storedRefresh = redisServiceCrud.getRefreshTokenFromCache(username)
                .orElseThrow(() -> new TokenNotFoundException("Токен не найден"));
        if (!refresh.equals(storedRefresh)) {
            log.debug("Refresh token does not match the stored session");
            throw new InvalidTokenRefreshException("Refresh-сессия недействительна");
        }

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UserNotFoundException("Пользователь с таким username не найден"));
        String updatedRefresh = jwtUtil.generateRefreshToken(user);
        redisServiceCrud.saveRefreshToCache(updatedRefresh, username);
        log.info("Tokens refreshed for userId={}", user.getId());

        return UpdateTokens.builder()
                .accessToken(jwtUtil.generateToken(user))
                .refreshToken(updatedRefresh)
                .message("Токены обновлены")
                .build();
    }
}
