package com.sachingupta.contactnexus.ai.chat;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Chat errors as {"error": "..."}:
 * <ul>
 *   <li>400 {@code invalid_request}: blank, too long, missing or unparseable body</li>
 *   <li>503 {@code model_unavailable}: the model call failed or returned nothing; retry</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
public class ChatErrorHandler {

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalidRequest() {
        return Map.of("error", "invalid_request");
    }

    @ExceptionHandler(ModelUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> modelUnavailable(ModelUnavailableException e) {
        log.warn("{}", e.getMessage(), e.getCause());
        return Map.of("error", "model_unavailable");
    }
}
