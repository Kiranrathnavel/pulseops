package io.pulseops.common.security;

public final class GatewaySecurityHeaders {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_ROLES = "X-Roles";
    public static final String HEADER_API_KEY = "X-PulseOps-Api-Key";
    public static final String ROLE_PREFIX = "ROLE_";

    private GatewaySecurityHeaders() {
    }
}
