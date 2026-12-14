package com.neusoft.cloudclinic.common.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

public class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

    private final JwtTokenProvider jwtTokenProvider;

    public CurrentUserArgumentResolver(JwtTokenProvider jwtTokenProvider) {
        this.jwtTokenProvider = jwtTokenProvider;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUser.class)
                && parameter.getParameterType().equals(CurrentUserInfo.class);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        if (request == null) {
            return null;
        }

        String authHeader = request.getHeader(SecurityConstants.AUTHORIZATION_HEADER);
        if (authHeader == null || !authHeader.regionMatches(true, 0,
                SecurityConstants.BEARER_PREFIX, 0, SecurityConstants.BEARER_PREFIX_LENGTH)) {
            return null;
        }

        String token = authHeader.substring(SecurityConstants.BEARER_PREFIX_LENGTH).trim();
        if (token.isBlank()) {
            return null;
        }
        try {
            Claims claims = jwtTokenProvider.parseClaims(token);
            CurrentUserInfo userInfo = new CurrentUserInfo(
                    jwtTokenProvider.getAccountId(claims),
                    jwtTokenProvider.getActiveRole(claims),
                    jwtTokenProvider.getRoles(claims),
                    jwtTokenProvider.getPatientId(claims),
                    jwtTokenProvider.getStaffId(claims),
                    jwtTokenProvider.getDepartmentId(claims),
                    jwtTokenProvider.getProfileId(claims),
                    jwtTokenProvider.getTenant(claims),
                    jwtTokenProvider.getPermissionsVersion(claims),
                    jwtTokenProvider.getTokenVersion(claims)
            );
            CurrentUserHolder.set(userInfo);
            return userInfo;
        } catch (Exception e) {
            return null;
        }
    }
}
