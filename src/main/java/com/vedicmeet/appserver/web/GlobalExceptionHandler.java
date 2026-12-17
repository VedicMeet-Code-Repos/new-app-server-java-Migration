package com.vedicmeet.appserver.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

/**
 * Preserves the Node error contract:
 *   - Joi validateRequest failures       -> HTTP 400 { code:400, success:false, message, result:[] }
 *   - auth / business logical failures   -> HTTP 200 { success:false, message }
 *   - invalid/expired token (thrown)     -> HTTP 401 { success:false, message }
 *
 * Node returns res.status(400) only from validateRequest (utils/validators/index.js),
 * res.json({success:false,...}) (HTTP 200) for most logical failures, and
 * res.status(401) inside the auth middleware catch block. The handlers below mirror
 * request-binding failures (missing/typed query params) use the Joi-shaped 400 body.
 * NodeBodyParserFilter separately rejects malformed JSON before authentication.
 * Uncaught Node next(error) paths may use HTTP 500 and need endpoint-specific handling;
 * the generic legacy HTTP-200 fallback below is not proof of parity for every handler.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class,
            HttpRequestMethodNotSupportedException.class})
    public ResponseEntity<Map<String, Object>> handleUnmatchedRoute(Exception ex, HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean migrated = path.equals("/v2") || path.startsWith("/v2/");
        return ResponseEntity.status(migrated ? HttpStatus.OK : HttpStatus.NOT_FOUND)
                .body(Map.of("success", false, "message", "Incorrect route"));
    }

    /** Joi-style programmatic validation (see {@link JoiValidation}) -> Node's 400 body. */
    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ApiResponse<Object>> handleJoi(ValidationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.validationFail(400, ex.getMessage()));
    }

    /**
     * A required @RequestParam that Node validates with Joi.required(). Node reports
     * {@code "<name>" is required}; reproduce that verbatim with HTTP 400.
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Object>> handleMissingParam(MissingServletRequestParameterException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.validationFail(400, JoiValidation.required(ex.getParameterName()).getMessage()));
    }

    /**
     * A @RequestParam whose value will not bind to the target type (e.g. page=abc for
     * an Integer). Node's Joi.number() would report {@code "<name>" must be a number}.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        Class<?> target = ex.getRequiredType();
        String expected;
        if (target != null && Number.class.isAssignableFrom(target)) {
            expected = "a number";
        } else if (target != null && (target == Boolean.class || target == boolean.class)) {
            expected = "a boolean";
        } else {
            expected = "valid";
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.validationFail(400, JoiValidation.mustBe(ex.getName(), expected).getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Object>> handleValidation(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldError() != null
                ? ex.getBindingResult().getFieldError().getDefaultMessage()
                : "Validation failed";
        // Node returns 200 with success:false for validation problems.
        return ResponseEntity.ok(ApiResponse.fail(msg));
    }

    @ExceptionHandler(TokenException.class)
    public ResponseEntity<ApiResponse<Object>> handleToken(TokenException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.fail(401, ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleGeneric(Exception ex) {
        // Node's catch blocks generally return 200 { success:false, message }.
        return ResponseEntity.ok(ApiResponse.fail(ex.getMessage() == null ? "Internal error" : ex.getMessage()));
    }

    /** Marker exception for token failures that should map to HTTP 401. */
    public static class TokenException extends RuntimeException {
        public TokenException(String message) { super(message); }
    }
}
