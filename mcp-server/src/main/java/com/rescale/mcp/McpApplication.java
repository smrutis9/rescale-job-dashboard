package com.rescale.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import java.util.Map;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.json.JsonMapper;

@SpringBootApplication
public class McpApplication {
    public static void main(String[] args) {
        SpringApplication.run(McpApplication.class, args);
    }

    // Carry the permission of this HTTP request into the MCP callback, never the token.
    @Bean
    WebMvcStreamableServerTransportProvider transport(JsonMapper mapper,
            @Value("${spring.ai.mcp.server.streamable-http.mcp-endpoint}") String endpoint) {
        return WebMvcStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(mapper))
                .mcpEndpoint(endpoint)
                .contextExtractor(request -> McpTransportContext.create(
                        Map.of("canCreate", request.attribute("canCreate").orElse(false))))
                .build();
    }
}
