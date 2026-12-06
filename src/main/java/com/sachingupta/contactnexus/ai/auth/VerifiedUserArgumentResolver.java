package com.sachingupta.contactnexus.ai.auth;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Lets a controller method take the request's {@link VerifiedUser} as a parameter. */
public class VerifiedUserArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return VerifiedUser.class.equals(parameter.getParameterType());
    }

    @Override
    public VerifiedUser resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                        NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Object user = webRequest.getAttribute(VerifiedUser.ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (user == null) {
            // Only possible if the endpoint is outside /api/ or the filter is missing.
            throw new IllegalStateException("No verified user: is TokenVerificationFilter applied to "
                    + parameter.getExecutable().getName() + "?");
        }
        return (VerifiedUser) user;
    }
}
