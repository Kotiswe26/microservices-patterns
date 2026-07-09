package com.key.userservice.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

// url points to auth-service in K8s. Falls back to localhost for local dev.
@FeignClient(name = "auth-service", url = "${auth.service.url:http://auth-service:8090}")
public interface AuthServiceClient {

    @PostMapping("/internal/users")
    ResponseEntity<Void> createAuthUser(@RequestBody CreateAuthUserRequest request);

    record CreateAuthUserRequest(String username, String rawPassword, String roles, Long userId) {}
}
