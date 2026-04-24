package com.market.user.controller;

import com.market.common.response.Result;
import com.market.user.dto.LoginRequest;
import com.market.user.dto.RegisterRequest;
import com.market.user.entity.User;
import com.market.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @PostMapping("/register")
    public Result<Void> register(@Valid @RequestBody RegisterRequest req) {
        userService.register(req);
        return Result.ok();
    }

    @PostMapping("/login")
    public Result<Object> login(@Valid @RequestBody LoginRequest req) {
        return Result.ok(userService.login(req));
    }

    @GetMapping("/profile")
    public Result<User> profile(@RequestHeader("X-User-Id") Long userId) {
        return Result.ok(userService.getById(userId));
    }
}
