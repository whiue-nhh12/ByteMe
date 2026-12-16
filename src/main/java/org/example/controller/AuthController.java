package org.example.controller;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.example.dto.*;
import org.example.service.*;
import org.example.platform.security.LoginRateLimiter;
import org.example.platform.security.AuthBulkhead;

@RestController
public class AuthController {
    private final RegisterService register;
    private final LoginService login;
    private final LoginRateLimiter limiter;
    private final AuthBulkhead bulkhead;

    public AuthController(RegisterService register, LoginService login, LoginRateLimiter limiter, AuthBulkhead bulkhead) {
        this.register = register;
        this.login = login;
        this.limiter = limiter;
        this.bulkhead = bulkhead;
    }

    @PostMapping(path = "/api/auth/register", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountRecord> register(@RequestBody RegisterRequest request) {
        var command = AuthValidation.registration(new RegisterCommand(request.fullName(), request.email(), request.phone(), request.password(), request.confirmPassword()));
        var result = bulkhead.execute(() -> register.register(command));
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(result);
    }

    @PostMapping(path = "/api/auth/token", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TokenResponse> login(@RequestBody LoginRequest request) {
        String email = AuthValidation.email(request.email());
        AuthValidation.password(request.password(), "password", 1);
        limiter.email(email);
        var result = bulkhead.execute(() -> login.login(new LoginCommand(email, request.password())));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new TokenResponse(result.token().value(), "Bearer", result.token().expiresIn(), result.user()));
    }
}
