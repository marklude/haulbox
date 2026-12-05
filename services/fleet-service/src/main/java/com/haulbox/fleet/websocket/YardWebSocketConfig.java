package com.haulbox.fleet.websocket;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class YardWebSocketConfig implements WebSocketConfigurer {

    private final YardWebSocketHandler yardWebSocketHandler;

    public YardWebSocketConfig(YardWebSocketHandler yardWebSocketHandler) {
        this.yardWebSocketHandler = yardWebSocketHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(yardWebSocketHandler, "/ws/yard")
                .setAllowedOriginPatterns("*");
    }
}
