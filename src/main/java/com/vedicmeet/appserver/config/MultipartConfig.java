package com.vedicmeet.appserver.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;

/**
 * The apps send "Content-Type: multipart/form-data" on some GET requests that have no body, for example
 * the support question list. Node ignored the header there; Spring tried to parse the missing body and
 * failed the request. A multipart body cannot exist without a boundary, so such a header is ignored.
 */
@Configuration
public class MultipartConfig {

    @Bean
    public StandardServletMultipartResolver multipartResolver() {
        return new StandardServletMultipartResolver() {
            @Override
            public boolean isMultipart(HttpServletRequest request) {
                String type = request.getContentType();
                return super.isMultipart(request) && type.toLowerCase(java.util.Locale.ROOT).contains("boundary=");
            }
        };
    }
}
