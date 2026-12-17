package com.vedicmeet.appserver.web;

/**
 * Thrown by {@link JoiValidation} to reproduce Node's {@code validateRequest(schema)}
 * (utils/validators/index.js). In Node a Joi failure short-circuits the handler and
 * responds HTTP 400 with:
 *
 *   { code: 400, success: false, error: false, message: <joi message>, result: [] }
 *
 * {@link GlobalExceptionHandler} maps this exception to that exact status/body (minus
 * the non-contract {@code error:false}, which the apps do not read). The carried
 * message is the verbatim Joi default message, e.g. {@code "musicId" is required} or
 * {@code "type" must be one of [week, day]}.
 */
public class ValidationException extends RuntimeException {
    public ValidationException(String message) {
        super(message);
    }
}
