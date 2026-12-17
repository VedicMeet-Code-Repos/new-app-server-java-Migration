package com.vedicmeet.appserver.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

/** Express parses JSON/forms before routing and authentication, with a 100 KiB inflated-body limit. */
public class NodeBodyParserFilter extends OncePerRequestFilter {
    public static final int LIMIT_BYTES = 100 * 1024;
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String contentType = request.getContentType();
        if (contentType == null) {
            chain.doFilter(request, response);
            return;
        }
        String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        boolean json = "application/json".equals(type);
        boolean form = "application/x-www-form-urlencoded".equals(type);
        if (!json && !form) {
            chain.doFilter(request, response);
            return;
        }
        Charset charset;
        try {
            charset = MediaType.parseMediaType(contentType).getCharset();
            if (charset == null) charset = StandardCharsets.UTF_8;
        } catch (IllegalArgumentException invalidType) {
            fail(response, 415, "unsupported charset");
            return;
        }
        String charsetName = charset.name().toLowerCase(Locale.ROOT);
        if ((json && !charsetName.startsWith("utf-")) || (form && !StandardCharsets.UTF_8.equals(charset))) {
            fail(response, 415, "unsupported charset \"" + charsetName.toUpperCase(Locale.ROOT) + "\"");
            return;
        }
        String encoding = request.getHeader("Content-Encoding");
        encoding = encoding == null ? "identity" : encoding.toLowerCase(Locale.ROOT);
        if (!List.of("identity", "gzip", "deflate").contains(encoding)) {
            fail(response, 415, "unsupported content encoding \"" + encoding + "\"");
            return;
        }
        if ("identity".equals(encoding) && request.getContentLengthLong() > LIMIT_BYTES) {
            fail(response, 413, "request entity too large");
            return;
        }
        byte[] body;
        try (InputStream input = decodedStream(request.getInputStream(), encoding)) {
            body = input.readNBytes(LIMIT_BYTES + 1);
        } catch (ZipException | EOFException corrupt) {
            fail(response, 400, corrupt.getMessage() == null ? "Invalid compressed body" : corrupt.getMessage());
            return;
        }
        if (body.length > LIMIT_BYTES) {
            fail(response, 413, "request entity too large");
            return;
        }
        String text = new String(body, charset);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        if (json && body.length > 0) {
            int first = 0;
            while (first < text.length() && " \t\r\n".indexOf(text.charAt(first)) >= 0) first++;
            if (first == text.length() || (text.charAt(first) != '{' && text.charAt(first) != '[')) {
                fail(response, 400, first == text.length() ? "Unexpected end of JSON input"
                        : "Unexpected token " + text.charAt(first) + " in JSON at position " + first);
                return;
            }
            try {
                mapper.readTree(text);
            } catch (JsonProcessingException malformed) {
                // V8's exact syntax-error wording varies with Node version; never return Jackson internals.
                fail(response, 400, "Invalid JSON");
                return;
            }
        }
        if (form && !text.isEmpty() && text.chars().filter(c -> c == '&').count() >= 1000) {
            fail(response, 413, "too many parameters");
            return;
        }
        chain.doFilter(new ParsedBodyRequest(request, body, charset, form ? text : null), response);
    }

    private InputStream decodedStream(InputStream input, String encoding) throws IOException {
        return switch (encoding) {
            case "gzip" -> new GZIPInputStream(input);
            case "deflate" -> new InflaterInputStream(input);
            default -> input;
        };
    }

    private void fail(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getWriter(), Map.of("success", false, "message", message));
    }

    private static final class ParsedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        private final Charset charset;
        private final String form;
        private Map<String, String[]> parameters;

        private ParsedBodyRequest(HttpServletRequest request, byte[] body, Charset charset, String form) {
            super(request);
            this.body = body;
            this.charset = charset;
            this.form = form;
        }

        @Override public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public int read(byte[] b, int off, int len) { return input.read(b, off, len); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("Asynchronous body reads are not supported");
                }
            };
        }

        @Override public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
        @Override public String getCharacterEncoding() { return charset.name(); }
        @Override public int getContentLength() { return body.length; }
        @Override public long getContentLengthLong() { return body.length; }

        @Override public Map<String, String[]> getParameterMap() {
            if (form == null) return super.getParameterMap();
            if (parameters == null) {
                Map<String, List<String>> values = new LinkedHashMap<>();
                super.getParameterMap().forEach((key, entries) ->
                        values.put(key, new ArrayList<>(List.of(entries))));
                if (!form.isEmpty()) {
                    for (String pair : form.split("&")) {
                        if (pair.isEmpty()) continue;
                        String[] parts = pair.split("=", 2);
                        String key = decode(parts[0]);
                        String value = parts.length == 1 ? "" : decode(parts[1]);
                        values.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
                    }
                }
                Map<String, String[]> result = new LinkedHashMap<>();
                values.forEach((key, entries) -> result.put(key, entries.toArray(String[]::new)));
                parameters = Collections.unmodifiableMap(result);
            }
            return parameters;
        }

        private String decode(String value) {
            // qs accepts malformed percent escapes literally instead of throwing.
            return URLDecoder.decode(value.replaceAll("%(?![0-9a-fA-F]{2})", "%25"), charset);
        }
        @Override public String getParameter(String name) {
            String[] values = getParameterMap().get(name);
            return values == null || values.length == 0 ? null : values[0];
        }
        @Override public String[] getParameterValues(String name) { return getParameterMap().get(name); }
        @Override public Enumeration<String> getParameterNames() {
            return Collections.enumeration(getParameterMap().keySet());
        }
    }
}
