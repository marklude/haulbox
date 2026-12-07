package com.haulbox.fleet.kafka;

import com.haulbox.common.event.OsdClaimEvent;
import com.haulbox.fleet.service.OsdClaimSagaService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Partition-parallel Kafka consumer for OS&D Saga events.
 * Uses manual immediate acknowledgment and delegates to the idempotent, monotonic Saga handler.
 */
@Component
@ConditionalOnProperty(name = "haulbox.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class OsdKafkaConsumer {

    private static final Logger log = LoggerFactory.getLogger(OsdKafkaConsumer.class);

    private final OsdClaimSagaService osdClaimSagaService;
    private final Timer processingTimer;

    public OsdKafkaConsumer(OsdClaimSagaService osdClaimSagaService, MeterRegistry meterRegistry) {
        this.osdClaimSagaService = osdClaimSagaService;
        this.processingTimer = Timer.builder("haulbox.osd.kafka.processing")
                .description("Kafka listener time through Saga processing and acknowledgment invocation")
                .publishPercentileHistogram()
                .register(meterRegistry);
    }

    @KafkaListener(
            topics = OsdClaimEvent.TOPIC,
            groupId = "fleet-osd-consumer",
            containerFactory = "osdKafkaListenerContainerFactory"
    )
    public void onOsdClaimEvent(
            OsdClaimEvent event,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset,
            Acknowledgment acknowledgment
    ) {
        processingTimer.record(() -> {
            OsdClaimSagaService.TransitionOutcome result = osdClaimSagaService.processKafkaEvent(event);
            log.info("Consumed OS&D event partition={} offset={} freight={} stage={} outcome={}",
                    partition, offset, event.freightId(), event.targetStage(), result.outcome());
            acknowledgment.acknowledge();
        });
    }
}
