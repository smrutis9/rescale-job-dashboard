package com.rescale.mcp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@SpringBootApplication
public class McpApplication {
    public static void main(String[] args) {
        SpringApplication.run(McpApplication.class, args);
    }
}

@Component
@Order(0)
class LocalAccess extends OncePerRequestFilter {
    private static final Set<String> HOSTS = Set.of("localhost:8081", "127.0.0.1:8081", "[::1]:8081");
    private final byte[] expected;

    LocalAccess(@Value("${MCP_TOKEN}") String token) {
        if (!token.matches("[A-Za-z0-9._~-]{32,256}")) {
            throw new IllegalStateException("Configure a strong MCP_TOKEN (32-256 URL-safe characters)");
        }
        expected = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String host = request.getHeader("Host");
        var origins = Collections.list(request.getHeaders("Origin"));
        if (host == null || !HOSTS.contains(host) ||
                (!origins.isEmpty() && !origins.equals(List.of("http://" + host)))) {
            response.setStatus(403);
            return;
        }
        var auth = Collections.list(request.getHeaders("Authorization"));
        if (auth.size() != 1 || !MessageDigest.isEqual(expected, auth.getFirst().getBytes(StandardCharsets.UTF_8))) {
            response.setHeader("WWW-Authenticate", "Bearer");
            response.setStatus(401);
            return;
        }
        chain.doFilter(request, response);
    }
}
