package com.mediary.user;

public record LoginRequest(
        String username,
        String password
) {}