package com.rescale.mcp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(0)
class LocalAccess extends OncePerRequestFilter {
    private static final Set<String> HOSTS = Set.of("localhost:8081", "127.0.0.1:8081", "[::1]:8081");
    private final byte[] writer;
    private final byte[] reader;

    LocalAccess(@Value("${MCP_TOKEN}") String token, @Value("${MCP_READ_TOKEN:}") String readToken) {
        if (token.equals(readToken)) throw new IllegalStateException("Use distinct read and write tokens");
        writer = bearer(token);
        reader = readToken.isEmpty() ? null : bearer(readToken);
    }

    private static byte[] bearer(String token) {
        if (!token.matches("[A-Za-z0-9._~-]{32,256}")) {
            throw new IllegalStateException("Configure strong MCP tokens (32-256 URL-safe characters)");
        }
        return ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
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
        byte[] credential = auth.size() == 1 ? auth.getFirst().getBytes(StandardCharsets.UTF_8) : new byte[0];
        boolean canCreate = MessageDigest.isEqual(writer, credential);
        if (!canCreate && (reader == null || !MessageDigest.isEqual(reader, credential))) {
            response.setHeader("WWW-Authenticate", "Bearer");
            response.setStatus(401);
            return;
        }
        request.setAttribute("canCreate", canCreate);
        chain.doFilter(request, response);
    }
}
