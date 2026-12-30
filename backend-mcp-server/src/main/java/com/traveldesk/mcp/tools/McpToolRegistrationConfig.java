package com.traveldesk.mcp.tools;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpToolRegistrationConfig {

    @Bean
    public ToolCallbackProvider travelDeskToolCallbackProvider(
            BookingTransactionTool bookingTransactionTool,
            BookingStatusTool bookingStatusTool,
            EscalationTool escalationTool
    ) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(bookingTransactionTool, bookingStatusTool, escalationTool)
                .build();
    }
}
