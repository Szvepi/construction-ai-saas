package com.buildassist.controller;

import com.buildassist.exception.InvalidCredentialsException;
import com.buildassist.service.GmailBackfillException;
import com.buildassist.service.QuoteSetupIncompleteException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(err -> validationMessage(err.getDefaultMessage()))
                .orElse("A megadott adatok ellenőrzése sikertelen.");
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleMaxUploadSizeExceeded(
            MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(Map.of("error", "A hangfelvétel túl nagy. Próbálj rövidebb felvételt készíteni."));
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    public ResponseEntity<Map<String, String>> handleNotImplemented(UnsupportedOperationException ex) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                .body(Map.of("error", "Ez a funkció jelenleg nem érhető el."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of(
                "error", clientMessage(ex.getMessage(), "A megadott adatok érvénytelenek. Ellenőrizd a mezőket.")));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<Map<String, String>> handleInvalidCredentials(InvalidCredentialsException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                "error", clientMessage(ex.getMessage(), "Helytelen felhasználónév vagy jelszó.")));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleResponseStatus(ResponseStatusException ex) {
        String message = clientMessage(ex.getReason(), "A kérés feldolgozása nem sikerült.");
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error", message));
    }

    @ExceptionHandler(GmailBackfillException.class)
    public ResponseEntity<Map<String, String>> handleGmailBackfill(GmailBackfillException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(Map.of("error", clientMessage(
                                ex.getMessage(), "A Gmail-szinkronizálás nem sikerült. Próbáld újra később."),
                        "code", ex.getCode()));
    }

    @ExceptionHandler(QuoteSetupIncompleteException.class)
    public ResponseEntity<Map<String, Object>> handleQuoteSetupIncomplete(
            QuoteSetupIncompleteException ex) {
        return ResponseEntity.unprocessableEntity().body(Map.of(
                "error", clientMessage(ex.getMessage(), "Az ajánlat beállításai még nem teljesek."),
                "code", "QUOTE_SETUP_INCOMPLETE",
                "missingRequirements", ex.getMissingRequirements()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleUnexpected(
            Exception ex,
            HttpServletRequest request) {
        log.error("Unhandled exception for {} {}", request.getMethod(), request.getRequestURI(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "Váratlan hiba történt a kérés feldolgozása közben. Kérlek próbáld meg újra."));
    }

    private String validationMessage(String message) {
        if (message == null) {
            return "A megadott adat érvénytelen.";
        }
        String normalized = message.toLowerCase(Locale.ROOT);
        if (normalized.contains("must not be blank") || normalized.contains("must not be empty")) {
            return "A mező kitöltése kötelező.";
        }
        if (normalized.contains("must not be null")) {
            return "A mező megadása kötelező.";
        }
        if (normalized.contains("well-formed email")) {
            return "Adj meg érvényes e-mail-címet.";
        }
        if (normalized.startsWith("size must be between")) {
            return "A mező hossza nem felel meg az előírt korlátnak.";
        }
        if (normalized.startsWith("must be greater than or equal to")) {
            return "Az érték kisebb a megengedett minimumnál.";
        }
        if (normalized.contains("must be less than or equal to")) {
            return "Az érték nagyobb a megengedett maximumnál.";
        }
        return clientMessage(message, "A megadott adat érvénytelen.");
    }

    private String clientMessage(String message, String fallback) {
        if (message == null || message.isBlank() || containsEnglishErrorTerms(message)) {
            return fallback;
        }
        return message;
    }

    private boolean containsEnglishErrorTerms(String message) {
        return message.matches("(?is).*\\b(the|must|cannot|could not|required|requires?|not found|invalid|"
                + "unsupported|failed|unable|request|user|catalog|output|input|quantity|calculation|email|"
                + "draft|unit|quote|work|step|identifier|internal server error|no active|not authorized|"
                + "not configured|not connected|is unavailable|has expired|expired|has not|does not|"
                + "is not|are not|at least|greater than|less than|choose|select|recognized|persisted|"
                + "reserved|serialize)\\b.*")
                || message.matches("(?s).*\\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\\b.*");
    }
}
