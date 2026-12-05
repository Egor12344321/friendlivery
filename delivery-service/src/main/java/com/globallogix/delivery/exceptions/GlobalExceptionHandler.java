package com.globallogix.delivery.exceptions;


import com.globallogix.delivery.dto.response.ErrorResponseDto;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryAccessDeniedException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotAvailableException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotFoundException;
import com.globallogix.delivery.exceptions.custom_exceptions.PaymentHoldUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDateTime;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler({
            MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponseDto> handleInvalidRequestArgument(Exception error) {
        log.info("Request argument rejected: errorType={}", error.getClass().getSimpleName());
        var response = new ErrorResponseDto("Bad request", "Required request value is missing or invalid",
                LocalDateTime.now());
        return ResponseEntity.badRequest().body(response);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponseDto> handleUnreadableBody(HttpMessageNotReadableException error) {
        log.info("Rejected unreadable request body: errorType={}", error.getClass().getSimpleName());
        var response = new ErrorResponseDto("Bad request", "Request body could not be read", LocalDateTime.now());
        return ResponseEntity.badRequest().body(response);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponseDto> handleInvalidBody(MethodArgumentNotValidException error) {
        var fields = error.getFieldErrors().stream().map(FieldError::getField).distinct().toList();
        log.info("Request body validation failed: fields={}", fields);
        String details = fields.isEmpty()
                ? "Request body failed validation"
                : "Validation failed for " + String.join(", ", fields);
        var response = new ErrorResponseDto("Bad request", details, LocalDateTime.now());
        return ResponseEntity.badRequest().body(response);
    }

    @ExceptionHandler(PaymentHoldUnavailableException.class)
    public ResponseEntity<ErrorResponseDto> handlePaymentHoldUnavailable(PaymentHoldUnavailableException error) {
        var response = new ErrorResponseDto("Payment verification unavailable", error.getMessage(), LocalDateTime.now());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponseDto> handleGenericException(
            Exception e
    ){
        log.error("Handle exception", e);
        var errorDto = new ErrorResponseDto(
                "Internal server error",
                "The request could not be completed",
                LocalDateTime.now()
        );
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(errorDto);
    }

    @ExceptionHandler(DeliveryAccessDeniedException.class)
    public ResponseEntity<ErrorResponseDto> handleAccessDenied(DeliveryAccessDeniedException error) {
        var response = new ErrorResponseDto("Forbidden", error.getMessage(), LocalDateTime.now());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
    }

    @ExceptionHandler(DeliveryNotFoundException.class)
    public ResponseEntity<ErrorResponseDto> handleDeliveryException(
            DeliveryNotFoundException e
    ) {
        log.error("Handle DeliveryNotFoundException");
        var errorDto = new ErrorResponseDto(
                "Delivery not found",
                e.getMessage(),
                LocalDateTime.now()
        );
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(errorDto);
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<ErrorResponseDto> handleBadRequest(
            Exception e
    ){
        log.error("Handle bad request", e);
        var errorDto = new ErrorResponseDto(
                "Bad request",
                e.getMessage(),
                LocalDateTime.now()
        );
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(errorDto);
    }


    @ExceptionHandler({DeliveryNotAvailableException.class})
    public ResponseEntity<ErrorResponseDto> handleDeliveryNotAvailableException(
            Exception e
    ){
        log.error("Handle delivery not available exception", e);
        var errorDto = new ErrorResponseDto(
                "Delivery not available exception",
                e.getMessage(),
                LocalDateTime.now()
        );
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(errorDto);
    }

}
