package com.bidtakeoff.extraction;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Proves the whole path works: browser, gateway, registry lookup, this service, token check. */
@RestController
@RequestMapping("/api/extraction")
class PingController {

    static final String SERVICE = "extraction-service";

    @GetMapping("/ping")
    Map<String, Object> ping(Authentication authentication) {
        List<String> roles = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList();
        return Map.of("service", SERVICE, "user", authentication.getName(), "roles", roles);
    }
}
