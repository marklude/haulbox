package com.haulbox.fleet.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.haulbox.common.event.TrailerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe WebSocket broadcaster pushing real-time yard & dock updates to connected UI clients.
 */
@Component
public class YardWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(YardWebSocketHandler.class);

    private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();
    private final ObjectMapper objectMapper;

    public YardWebSocketHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        sessions.add(session);
        log.info("Yard WebSocket connected: {} (active={})", session.getId(), sessions.size());
        String ack = objectMapper.writeValueAsString(Map.of(
                "type", "CONNECTED",
                "sessionId", session.getId(),
                "activeClients", sessions.size()
        ));
        session.sendMessage(new TextMessage(ack));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        if ("PING".equalsIgnoreCase(message.getPayload().trim())) {
            session.sendMessage(new TextMessage("{\"type\":\"PONG\"}"));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("Yard WebSocket disconnected: {} (active={})", session.getId(), sessions.size());
    }

    public void broadcast(TrailerEvent event) {
        if (sessions.isEmpty()) {
            return;
        }
        try {
            String payload = objectMapper.writeValueAsString(event);
            TextMessage message = new TextMessage(payload);
            for (WebSocketSession session : sessions) {
                if (session.isOpen()) {
                    try {
                        synchronized (session) {
                            session.sendMessage(message);
                        }
                    } catch (IOException ex) {
                        log.warn("Failed to push WS message to session {}: {}", session.getId(), ex.getMessage());
                        sessions.remove(session);
                    }
                } else {
                    sessions.remove(session);
                }
            }
        } catch (IOException ex) {
            log.error("Failed to serialize TrailerEvent for WebSocket broadcast", ex);
        }
    }

    public int activeConnectionCount() {
        return sessions.size();
    }
}
