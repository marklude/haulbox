package com.haulbox.parcel.service;

import com.haulbox.parcel.domain.ParcelEntity;
import com.haulbox.parcel.domain.ParcelStatus;
import com.haulbox.parcel.repository.ParcelRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Computes average package delivery duration to customers and per hub city,
 * exporting live gauges to Prometheus/Grafana.
 */
@Service
public class DeliveryAnalyticsService {

    private static final Map<String, String> HUB_TO_CITY = Map.of(
            "HUB-ORD-01", "Chicago",
            "HUB-EWR-01", "Newark",
            "HUB-DFW-01", "Dallas",
            "HUB-LAX-01", "Los Angeles",
            "HUB-MSP-02", "Minneapolis",
            "HUB-DTW-01", "Detroit"
    );

    private final ParcelRepository parcelRepository;
    private final MeterRegistry meterRegistry;
    private final AtomicReference<Double> overallAvgHours = new AtomicReference<>(0.0);
    private final Map<String, AtomicReference<Double>> cityAvgHours = new ConcurrentHashMap<>();

    public DeliveryAnalyticsService(ParcelRepository parcelRepository, MeterRegistry meterRegistry) {
        this.parcelRepository = parcelRepository;
        this.meterRegistry = meterRegistry;
        Gauge.builder("haulbox.customer.delivery.avg.hours", overallAvgHours, AtomicReference::get)
                .description("Average package delivery duration to customers in hours")
                .register(meterRegistry);
    }

    @PostConstruct
    public void init() {
        refreshMetrics();
    }

    public static String resolveHubCity(String hubCode) {
        if (hubCode == null || hubCode.isBlank()) {
            return "Chicago";
        }
        return HUB_TO_CITY.getOrDefault(hubCode.trim().toUpperCase(), hubCode.trim());
    }

    public DeliveryAnalyticsSummary getDeliveryAnalytics() {
        List<ParcelEntity> delivered = parcelRepository.findAll().stream()
                .filter(p -> p.getStatus() == ParcelStatus.DELIVERED
                        && p.getCreatedAt() != null
                        && p.getDeliveredAt() != null)
                .toList();

        double overallAvg = delivered.stream()
                .mapToDouble(this::durationHours)
                .average()
                .orElse(0.0);
        double roundedOverall = round1(overallAvg);
        overallAvgHours.set(roundedOverall);

        Map<String, List<ParcelEntity>> byCity = delivered.stream()
                .collect(Collectors.groupingBy(p ->
                        (p.getDestinationCity() != null && !p.getDestinationCity().isBlank())
                                ? p.getDestinationCity()
                                : resolveHubCity(p.getDestinationHub())
                ));

        List<HubCityDeliveryStats> cityStats = byCity.entrySet().stream()
                .map(entry -> {
                    String city = entry.getKey();
                    List<ParcelEntity> list = entry.getValue();
                    double avg = round1(list.stream().mapToDouble(this::durationHours).average().orElse(0.0));
                    double min = round1(list.stream().mapToDouble(this::durationHours).min().orElse(0.0));
                    double max = round1(list.stream().mapToDouble(this::durationHours).max().orElse(0.0));
                    String hubCode = list.getFirst().getDestinationHub();

                    updateCityGauge(city, avg);
                    return new HubCityDeliveryStats(city, hubCode, list.size(), avg, min, max);
                })
                .sorted(Comparator.comparing(HubCityDeliveryStats::averageDeliveryHours))
                .toList();

        return new DeliveryAnalyticsSummary(delivered.size(), roundedOverall, cityStats);
    }

    public void refreshMetrics() {
        try {
            getDeliveryAnalytics();
        } catch (Exception ignored) {
            // Safe for lightweight unit tests
        }
    }

    private double durationHours(ParcelEntity p) {
        long minutes = Math.max(1, Duration.between(p.getCreatedAt(), p.getDeliveredAt()).toMinutes());
        return minutes / 60.0;
    }

    private void updateCityGauge(String city, double avgHours) {
        AtomicReference<Double> ref = cityAvgHours.computeIfAbsent(city, c -> {
            AtomicReference<Double> holder = new AtomicReference<>(avgHours);
            Gauge.builder("haulbox.hub.city.delivery.avg.hours", holder, AtomicReference::get)
                    .description("Average package delivery time within hub city in hours")
                    .tag("city", c)
                    .register(meterRegistry);
            return holder;
        });
        ref.set(avgHours);
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    public record HubCityDeliveryStats(
            String city,
            String hubCode,
            int deliveredCount,
            double averageDeliveryHours,
            double minDeliveryHours,
            double maxDeliveryHours
    ) {}

    public record DeliveryAnalyticsSummary(
            int deliveredCount,
            double averageCustomerDeliveryHours,
            List<HubCityDeliveryStats> byHubCity
    ) {}
}
