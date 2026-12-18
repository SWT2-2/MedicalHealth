package com.neusoft.cloudclinic.ai.security;

import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class AiAuthenticationToken extends AbstractAuthenticationToken {

    private final CurrentUserInfo principal;

    public AiAuthenticationToken(CurrentUserInfo principal) {
        // The active role is the only role that grants access, mirroring AiController.requireAdmin
        // and the AiSecurityConfig MCP rules. A token without an active role keeps no authority
        // instead of failing, so the request is rejected as "authenticated but not authorized".
        super(authorities(principal));
        this.principal = principal;
        setAuthenticated(true);
    }

    private static List<GrantedAuthority> authorities(CurrentUserInfo principal) {
        String activeRole = principal == null ? null : principal.getActiveRole();
        if (activeRole == null || activeRole.isBlank()) {
            return List.of();
        }
        return List.of(new SimpleGrantedAuthority("ROLE_" + activeRole.trim()));
    }

    @Override
    public Object getCredentials() {
        return "";
    }

    @Override
    public CurrentUserInfo getPrincipal() {
        return principal;
    }
}