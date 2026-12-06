package com.haulbox.fleet.service;

import com.haulbox.fleet.domain.FreightItemEntity;
import com.haulbox.fleet.domain.FreightSkidEntity;
import com.haulbox.fleet.repository.FreightItemRepository;
import com.haulbox.fleet.repository.FreightSkidRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Tracks package handler loading productivity:
 * - Bills per hour loaded
 * - Bill handles (skids) per hour loaded & avg skids per bill
 * - Damages recorded, average time to fix damages, and average return processing time
 */
@Service
public class HandlerAnalyticsService {

    private final FreightItemRepository freightItemRepository;
    private final FreightSkidRepository freightSkidRepository;
    private final MeterRegistry meterRegistry;
    private final Map<String, AtomicReference<Double>> billsPerHourGauges = new ConcurrentHashMap<>();
    private final Map<String, AtomicReference<Double>> handlesPerHourGauges = new ConcurrentHashMap<>();
    private final AtomicReference<Double> damagesRecordedGauge = new AtomicReference<>(0.0);
    private final AtomicReference<Double> avgFixMinutesGauge = new AtomicReference<>(0.0);
    private final AtomicReference<Double> avgReturnHoursGauge = new AtomicReference<>(0.0);

    public HandlerAnalyticsService(
            FreightItemRepository freightItemRepository,
            FreightSkidRepository freightSkidRepository,
            MeterRegistry meterRegistry
    ) {
        this.freightItemRepository = freightItemRepository;
        this.freightSkidRepository = freightSkidRepository;
        this.meterRegistry = meterRegistry;
        Gauge.builder("haulbox.damages.recorded", damagesRecordedGauge, AtomicReference::get)
                .description("Total freight damages recorded")
                .register(meterRegistry);
        Gauge.builder("haulbox.damage.avg.fix.minutes", avgFixMinutesGauge, AtomicReference::get)
                .description("Average time in minutes to fix (rewrap/repalletize) damaged freight")
                .register(meterRegistry);
        Gauge.builder("haulbox.return.avg.hours", avgReturnHoursGauge, AtomicReference::get)
                .description("Average time in hours to process freight returns")
                .register(meterRegistry);
    }

    @PostConstruct
    public void initializeMetrics() {
        refreshGauges();
    }

    public void recordBillLoaded(String handlerId) {
        String handler = normalizeHandler(handlerId);
        Counter.builder("haulbox.handler.bills.loaded")
                .description("Total freight bills loaded by package handler")
                .tag("handler", handler)
                .register(meterRegistry)
                .increment();
        refreshGauges();
    }

    public void recordSkidHandled(String handlerId) {
        String handler = normalizeHandler(handlerId);
        Counter.builder("haulbox.handler.skids.handled")
                .description("Total bill handles (skids) loaded by package handler")
                .tag("handler", handler)
                .register(meterRegistry)
                .increment();
        refreshGauges();
    }

    public List<HandlerProductivity> getHandlerProductivity() {
        List<FreightItemEntity> loadedBills = freightItemRepository.findAll().stream()
                .filter(f -> "LOADED".equals(f.getHandlingStatus()))
                .toList();

        List<FreightSkidEntity> loadedSkids = freightSkidRepository.findAll().stream()
                .filter(s -> "LOADED".equals(s.getHandlingStatus()))
                .toList();

        Map<String, List<FreightItemEntity>> billsByHandler = loadedBills.stream()
                .collect(Collectors.groupingBy(f -> normalizeHandler(f.getScannedBy())));

        Map<String, List<FreightSkidEntity>> skidsByHandler = loadedSkids.stream()
                .collect(Collectors.groupingBy(s -> normalizeHandler(s.getScannedBy())));

        Set<String> freightIdsWithExplicitSkids = loadedSkids.stream()
                .map(FreightSkidEntity::getFreightId)
                .collect(Collectors.toSet());

        Set<String> handlers = new HashSet<>();
        handlers.addAll(billsByHandler.keySet());
        handlers.addAll(skidsByHandler.keySet());
        handlers.addAll(List.of("PKG-HANDLER-01", "PKG-HANDLER-02", "PKG-HANDLER-03"));

        Instant now = Instant.now();
        return handlers.stream()
                .map(handler -> {
                    List<FreightItemEntity> bills = billsByHandler.getOrDefault(handler, List.of());
                    List<FreightSkidEntity> skids = skidsByHandler.getOrDefault(handler, List.of());

                    int totalBills = bills.size();
                    // Bill handles = explicit loaded skids + fallback skid count for loaded bills without explicit skid rows
                    int fallbackSkids = bills.stream()
                            .filter(b -> !freightIdsWithExplicitSkids.contains(b.getId()))
                            .mapToInt(b -> Math.max(1, b.getActualSkidCount()))
                            .sum();
                    int totalHandles = skids.size() + fallbackSkids;

                    double totalWeightKg = bills.stream().mapToDouble(FreightItemEntity::getWeightKg).sum();
                    int totalUnits = bills.stream().mapToInt(FreightItemEntity::getQuantity).sum();

                    double elapsedHours = computeElapsedHours(bills, skids, now);
                    double billsPerHour = totalBills > 0 ? totalBills / elapsedHours : 0.0;
                    double handlesPerHour = totalHandles > 0 ? totalHandles / elapsedHours : 0.0;
                    double avgSkidsPerBill = totalBills > 0 ? (double) totalHandles / totalBills : 0.0;

                    double roundedBillsHr = round1(billsPerHour);
                    double roundedHandlesHr = round1(handlesPerHour);
                    updateBillsGauge(handler, roundedBillsHr);
                    updateHandlesGauge(handler, roundedHandlesHr);

                    return new HandlerProductivity(
                            handler,
                            totalBills,
                            totalHandles,
                            totalUnits,
                            round1(totalWeightKg),
                            roundedBillsHr,
                            roundedHandlesHr,
                            round1(avgSkidsPerBill)
                    );
                })
                .sorted(Comparator.comparing(HandlerProductivity::handlerId))
                .toList();
    }

    public DamageReturnAnalytics getDamageReturnAnalytics() {
        List<FreightItemEntity> all = freightItemRepository.findAll();

        List<FreightItemEntity> damagedRecords = all.stream()
                .filter(f -> f.getDamagedAt() != null || "DAMAGED".equals(f.getHandlingStatus()))
                .toList();
        int totalDamages = damagedRecords.size();
        int activeDamaged = (int) all.stream()
                .filter(f -> "DAMAGED".equals(f.getHandlingStatus()))
                .count();

        List<FreightItemEntity> fixed = all.stream()
                .filter(f -> f.getDamagedAt() != null && f.getRemediatedAt() != null)
                .toList();
        double avgFixMinutes = fixed.stream()
                .mapToDouble(f -> Math.max(1.0, Duration.between(f.getDamagedAt(), f.getRemediatedAt()).toMinutes()))
                .average()
                .orElse(0.0);

        List<FreightItemEntity> returned = all.stream()
                .filter(f -> f.getReturnedAt() != null)
                .toList();
        double avgReturnHours = returned.stream()
                .mapToDouble(f -> {
                    Instant start = f.getDamagedAt() != null ? f.getDamagedAt() : f.getCreatedAt();
                    long mins = start != null ? Math.max(1, Duration.between(start, f.getReturnedAt()).toMinutes()) : 60;
                    return mins / 60.0;
                })
                .average()
                .orElse(0.0);

        double roundedFix = round1(avgFixMinutes);
        double roundedReturn = round1(avgReturnHours);

        damagesRecordedGauge.set((double) totalDamages);
        avgFixMinutesGauge.set(roundedFix);
        avgReturnHoursGauge.set(roundedReturn);

        return new DamageReturnAnalytics(
                totalDamages,
                activeDamaged,
                fixed.size(),
                returned.size(),
                roundedFix,
                roundedReturn
        );
    }

    public void refreshGauges() {
        try {
            getHandlerProductivity();
            getDamageReturnAnalytics();
        } catch (Exception ignored) {
            // Safe during lightweight tests
        }
    }

    private double computeElapsedHours(List<FreightItemEntity> bills, List<FreightSkidEntity> skids, Instant now) {
        Instant earliestBill = bills.stream()
                .map(FreightItemEntity::getScannedAt)
                .filter(t -> t != null)
                .min(Instant::compareTo)
                .orElse(null);
        Instant earliestSkid = skids.stream()
                .map(FreightSkidEntity::getScannedAt)
                .filter(t -> t != null)
                .min(Instant::compareTo)
                .orElse(null);

        Instant earliest;
        if (earliestBill != null && earliestSkid != null) {
            earliest = earliestBill.isBefore(earliestSkid) ? earliestBill : earliestSkid;
        } else if (earliestBill != null) {
            earliest = earliestBill;
        } else if (earliestSkid != null) {
            earliest = earliestSkid;
        } else {
            earliest = now.minus(Duration.ofMinutes(30));
        }

        double elapsedMinutes = Math.max(15.0, Duration.between(earliest, now).toMinutes());
        return Math.min(8.0, elapsedMinutes / 60.0);
    }

    private void updateBillsGauge(String handler, double value) {
        AtomicReference<Double> ref = billsPerHourGauges.computeIfAbsent(handler, h -> {
            AtomicReference<Double> holder = new AtomicReference<>(value);
            Gauge.builder("haulbox.handler.bills.per.hour", holder, AtomicReference::get)
                    .description("Bills per hour loaded by package handler")
                    .tag("handler", h)
                    .register(meterRegistry);
            return holder;
        });
        ref.set(value);
    }

    private void updateHandlesGauge(String handler, double value) {
        AtomicReference<Double> ref = handlesPerHourGauges.computeIfAbsent(handler, h -> {
            AtomicReference<Double> holder = new AtomicReference<>(value);
            Gauge.builder("haulbox.handler.handles.per.hour", holder, AtomicReference::get)
                    .description("Bill handles (skids) per hour loaded by package handler")
                    .tag("handler", h)
                    .register(meterRegistry);
            return holder;
        });
        ref.set(value);
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private String normalizeHandler(String handlerId) {
        return (handlerId == null || handlerId.isBlank()) ? "PKG-HANDLER-01" : handlerId.trim().toUpperCase();
    }

    public record HandlerProductivity(
            String handlerId,
            int billsLoaded,
            int skidsHandled,
            int totalUnitsLoaded,
            double totalWeightKg,
            double billsPerHour,
            double handlesPerHour,
            double avgSkidsPerBill
    ) {}

    public record DamageReturnAnalytics(
            int totalDamagesRecorded,
            int activeDamagedCount,
            int fixedCount,
            int returnedCount,
            double avgFixTimeMinutes,
            double avgReturnTimeHours
    ) {}
}
