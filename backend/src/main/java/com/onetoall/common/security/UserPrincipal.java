package com.onetoall.common.security;

public record UserPrincipal(Long id, String account, String role) {

    public boolean isAdmin() {
        return "admin".equals(role);
    }

    public boolean canAccess(Long ownerId) {
        return isAdmin() || id.equals(ownerId);
    }
}
