package com.globallogix.auth.exception;


import com.globallogix.auth.controller.RefreshCookies;
import com.globallogix.auth.dto.response.authorization.AuthResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {
    private final RefreshCookies refreshCookies;

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidBody(MethodArgumentNotValidException error) {
        var fields = error.getFieldErrors().stream().map(FieldError::getField).distinct().toList();
        log.info("Проверка полей запроса не прошла: поля={}", fields);

        return ResponseEntity.badRequest()
                .body(Map.of("error", "Проверь поля запроса", "fields", fields));
    }

    @ExceptionHandler(RefreshTokenConflictException.class)
    public ResponseEntity<AuthResponse> handleRefreshConflict(RefreshTokenConflictException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(AuthResponse.builder().message(error.getMessage()).build());
    }

    @ExceptionHandler({TokenNotFoundException.class, InvalidTokenRefreshException.class})
    public ResponseEntity<AuthResponse> handleTokenNotFoundException(RuntimeException e){
        log.error("Handle token exception");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.SET_COOKIE, refreshCookies.clear())
                .body(AuthResponse.builder()
                        .message(e.getMessage())
                        .build());
    }
    @ExceptionHandler({RuntimeException.class})
    public ResponseEntity<?> handleRunTimeException(RuntimeException e){
        log.error("Handle runtime exception");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(e.getMessage());
    }

    @ExceptionHandler({EmailNotUniqueException.class})
    public ResponseEntity<?> handleEmailNotUniqueException(EmailNotUniqueException e){
          log.error("Handle email not unique exception");
          return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                  .body(e.getMessage());
    }

    @ExceptionHandler({UsernameNotUniqueException.class})
    public ResponseEntity<?> handleEmailNotUniqueException(UsernameNotUniqueException e){
        log.error("Handle username not unique exception");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(e.getMessage());
    }

    @ExceptionHandler({InternalClientException.class})
    public ResponseEntity<?> handleInternalClientException(InternalClientException e){
        log.error("Handle internalClientException");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(e.getMessage());
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<AuthResponse> handleUserNotFoundException(UserNotFoundException e){
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.SET_COOKIE, refreshCookies.clear())
                .body(AuthResponse.builder()
                        .message("Требуется повторный вход")
                        .build());
    }
}
