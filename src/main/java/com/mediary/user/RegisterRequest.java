package com.mediary.user;

public record RegisterRequest(
        String username,
        String email,
        String password
) {
    @Override
    public String toString() {
        return "RegisterRequest[credentials redacted]";
    }
}
