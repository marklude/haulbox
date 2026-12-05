package com.haulbox.parcel.kafka;

import com.haulbox.common.event.TrailerEvent;
import com.haulbox.parcel.service.ParcelStateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Event-driven consumer reacting to fleet-service trailer lifecycle events.
 * Automatically dispatches loaded parcels when their outbound trailer departs.
 */
@Component
@ConditionalOnProperty(name = "haulbox.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class HubEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(HubEventConsumer.class);

    private final ParcelStateService parcelStateService;

    public HubEventConsumer(ParcelStateService parcelStateService) {
        this.parcelStateService = parcelStateService;
    }

    @KafkaListener(topics = TrailerEvent.TOPIC, groupId = "parcel-hub-service")
    public void onTrailerEvent(TrailerEvent event) {
        log.info("Consumed TrailerEvent type={} trailer={} status={}",
                event.eventType(), event.trailerCode(), event.status());
        if ("DEPARTED".equals(event.status())) {
            int dispatched = parcelStateService.dispatchParcelsForTrailer(event.trailerId(), event.trailerCode());
            if (dispatched > 0) {
                log.info("Auto-dispatched {} parcels aboard departing trailer {}", dispatched, event.trailerCode());
            }
        }
    }
}
