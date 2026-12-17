package com.vedicmeet.appserver.security;

import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Resolves @CurrentUser using the verified token and, on protected HTTP routes,
 * the account already checked by RoleInterceptor (Node's req.user._id).
 */
@Component
public class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUser.class)
                && AuthPrincipal.class.isAssignableFrom(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter,
                                  ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest,
                                  WebDataBinderFactory binderFactory) {
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        if (request == null) return null;
        Object value = request.getAttribute(JwtAuthFilter.PRINCIPAL_ATTR);
        if (!(value instanceof AuthPrincipal principal)) return null;
        Object checked = request.getAttribute(AuthUserService.AUTH_DOCUMENT_ATTR);
        if (!(checked instanceof Document account)) return principal;
        Object id = account.get("_id");
        // No JWT/body/query fallback once an account has been resolved. Preserve raw claims,
        // including any stale signed _id, for token-version/revocation and audit semantics.
        String accountId = id == null ? null : String.valueOf(id);
        return principal.withAccountId(accountId == null || accountId.isBlank() ? null : accountId);
    }
}
