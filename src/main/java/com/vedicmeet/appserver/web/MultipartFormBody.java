package com.vedicmeet.appserver.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractGenericHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdvice;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lets every {@code @RequestBody} route accept multipart/form-data, as Node did.
 *
 * Node mounted express-fileupload globally, so the text fields of a FormData request reached every
 * route as {@code req.body}. The mobile apps rely on that for logout, follow, feedback and others.
 * Without this class such a request fails with "Content-Type ... is not supported", which
 * {@link GlobalExceptionHandler} reports as HTTP 200 and the apps silently ignore.
 *
 * Routes that declare their own {@code consumes = multipart/form-data} handler are not affected.
 * File parts are left out of the body, like {@code req.files} in Node.
 */
@ControllerAdvice
public class MultipartFormBody extends AbstractGenericHttpMessageConverter<Object> implements RequestBodyAdvice {

    private final ObjectMapper mapper;

    public MultipartFormBody(ObjectMapper mapper) {
        super(MediaType.MULTIPART_FORM_DATA);
        this.mapper = mapper;
    }

    // An absent Content-Type must keep its current handling, so only an explicit multipart type matches.
    @Override
    public boolean canRead(Type type, Class<?> contextClass, MediaType mediaType) {
        return mediaType != null && MediaType.MULTIPART_FORM_DATA.isCompatibleWith(mediaType)
                && !mediaType.isWildcardType();
    }

    @Override
    public boolean canRead(Class<?> clazz, MediaType mediaType) {
        return canRead((Type) clazz, null, mediaType);
    }

    @Override public boolean canWrite(Class<?> clazz, MediaType mediaType) { return false; }
    @Override public boolean canWrite(Type type, Class<?> clazz, MediaType mediaType) { return false; }

    @Override
    public Object read(Type type, Class<?> contextClass, HttpInputMessage message) throws IOException {
        return body(type, message);
    }

    @Override
    protected Object readInternal(Class<?> clazz, HttpInputMessage message) throws IOException {
        return body(clazz, message);
    }

    @Override
    protected void writeInternal(Object value, Type type, HttpOutputMessage message) {
        throw new HttpMessageNotWritableException("Writing multipart/form-data is not supported");
    }

    /** The servlet container has already consumed the stream into parts, so Spring sees an empty body. */
    @Override
    public Object handleEmptyBody(Object body, HttpInputMessage message, MethodParameter parameter, Type type,
                                  Class<? extends HttpMessageConverter<?>> converterType) {
        if (converterType != getClass()) return body;
        try {
            return body(type, message);
        } catch (IOException unreadable) {
            throw new HttpMessageNotReadableException("Invalid form data", unreadable, message);
        }
    }

    @Override
    public boolean supports(MethodParameter parameter, Type type, Class<? extends HttpMessageConverter<?>> converter) {
        return converter == getClass();
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage message, MethodParameter parameter, Type type,
                                           Class<? extends HttpMessageConverter<?>> converterType) {
        return message;
    }

    @Override
    public Object afterBodyRead(Object body, HttpInputMessage message, MethodParameter parameter, Type type,
                                Class<? extends HttpMessageConverter<?>> converterType) {
        return body;
    }

    private Object body(Type type, HttpInputMessage message) throws IOException {
        Map<String, Object> fields = fields();
        try {
            return mapper.convertValue(fields, mapper.constructType(type));
        } catch (IllegalArgumentException mismatch) {
            throw new HttpMessageNotReadableException("Invalid form data", mismatch, message);
        }
    }

    private Map<String, Object> fields() throws IOException {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            throw new IOException("No current request");
        }
        HttpServletRequest request = attributes.getRequest();
        Map<String, Object> fields = new LinkedHashMap<>();
        try {
            for (Part part : request.getParts()) {
                if (part.getSubmittedFileName() != null) continue;
                String value = new String(part.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                // express-fileupload keeps one value as text and turns a repeated name into an array.
                fields.merge(part.getName(), value, MultipartFormBody::append);
            }
        } catch (ServletException malformed) {
            throw new IOException(malformed);
        }
        return fields;
    }

    @SuppressWarnings("unchecked")
    private static Object append(Object existing, Object next) {
        List<Object> values = existing instanceof List<?> list ? (List<Object>) list : new ArrayList<>(List.of(existing));
        values.add(next);
        return values;
    }
}
