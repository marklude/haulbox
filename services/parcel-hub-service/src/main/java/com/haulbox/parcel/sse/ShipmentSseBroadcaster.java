package com.haulbox.parcel.sse;

import com.haulbox.common.event.ShipmentUpdateEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * High-concurrency Server-Sent Events (SSE) broadcaster for customer shipment visibility
 * and global hub cross-dock live event streams.
 */
@Component
public class ShipmentSseBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(ShipmentSseBroadcaster.class);
    private static final long SSE_TIMEOUT_MS = 0L; // Managed by client reconnect / container timeout

    private final Map<String, List<SseEmitter>> trackingSubscribers = new ConcurrentHashMap<>();
    private final List<SseEmitter> hubSubscribers = new CopyOnWriteArrayList<>();

    public SseEmitter subscribeTracking(String trackingNumber) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        trackingSubscribers.computeIfAbsent(trackingNumber, k -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeTrackingEmitter(trackingNumber, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("trackingNumber", trackingNumber, "status", "SUBSCRIBED")));
        } catch (IOException ex) {
            cleanup.run();
        }
        return emitter;
    }

    public SseEmitter subscribeHubFeed() {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        hubSubscribers.add(emitter);

        Runnable cleanup = () -> hubSubscribers.remove(emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("stream", "hub-events", "status", "SUBSCRIBED")));
        } catch (IOException ex) {
            cleanup.run();
        }
        return emitter;
    }

    public void publish(ShipmentUpdateEvent event) {
        List<SseEmitter> specific = trackingSubscribers.get(event.trackingNumber());
        if (specific != null) {
            for (SseEmitter emitter : specific) {
                sendEvent(emitter, "shipment-update", event, () -> removeTrackingEmitter(event.trackingNumber(), emitter));
            }
        }
        for (SseEmitter emitter : hubSubscribers) {
            sendEvent(emitter, "hub-event", event, () -> hubSubscribers.remove(emitter));
        }
    }

    public int activeSubscribers() {
        int trackingCount = trackingSubscribers.values().stream().mapToInt(List::size).sum();
        return trackingCount + hubSubscribers.size();
    }

    private void sendEvent(SseEmitter emitter, String eventName, ShipmentUpdateEvent event, Runnable onFailure) {
        try {
            emitter.send(SseEmitter.event()
                    .id(event.eventId())
                    .name(eventName)
                    .data(event));
        } catch (IOException ex) {
            log.debug("Removing disconnected SSE client: {}", ex.getMessage());
            onFailure.run();
        }
    }

    private void removeTrackingEmitter(String trackingNumber, SseEmitter emitter) {
        List<SseEmitter> emitters = trackingSubscribers.get(trackingNumber);
        if (emitters != null) {
            emitters.remove(emitter);
            if (emitters.isEmpty()) {
                trackingSubscribers.remove(trackingNumber);
            }
        }
    }
}
