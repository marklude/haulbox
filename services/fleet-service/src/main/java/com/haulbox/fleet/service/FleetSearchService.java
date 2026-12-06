package com.haulbox.fleet.service;

import com.haulbox.common.concurrency.VirtualThreadExecutors;
import com.haulbox.fleet.domain.FreightItemEntity;
import com.haulbox.fleet.domain.FreightSkidEntity;
import com.haulbox.fleet.domain.TrailerEntity;
import com.haulbox.fleet.domain.TrailerManifestEntity;
import com.haulbox.fleet.domain.WarehouseEntity;
import com.haulbox.fleet.repository.FreightItemRepository;
import com.haulbox.fleet.repository.FreightSkidRepository;
import com.haulbox.fleet.repository.TrailerManifestRepository;
import com.haulbox.fleet.repository.TrailerRepository;
import com.haulbox.fleet.repository.WarehouseRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * High-concurrency domain search across trailers, manifests (BOL/seal),
 * freights (code/SKU/description/bay/OS&D), skids (number/SSCC barcode), and warehouses.
 */
@Service
public class FleetSearchService {

    private final TrailerRepository trailerRepository;
    private final TrailerManifestRepository manifestRepository;
    private final FreightItemRepository freightItemRepository;
    private final FreightSkidRepository freightSkidRepository;
    private final WarehouseRepository warehouseRepository;

    public FleetSearchService(
            TrailerRepository trailerRepository,
            TrailerManifestRepository manifestRepository,
            FreightItemRepository freightItemRepository,
            FreightSkidRepository freightSkidRepository,
            WarehouseRepository warehouseRepository
    ) {
        this.trailerRepository = trailerRepository;
        this.manifestRepository = manifestRepository;
        this.freightItemRepository = freightItemRepository;
        this.freightSkidRepository = freightSkidRepository;
        this.warehouseRepository = warehouseRepository;
    }

    public FleetSearchResult search(String rawQuery, String statusFilter) {
        String q = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        String status = statusFilter == null ? "" : statusFilter.trim().toUpperCase(Locale.ROOT);

        if (q.isEmpty() && status.isEmpty()) {
            return new FleetSearchResult(rawQuery, 0, List.of(), List.of(), List.of(), List.of(), List.of());
        }

        try (ExecutorService vt = VirtualThreadExecutors.newNamedVirtualExecutor("fleet-search-vt")) {
            CompletableFuture<List<TrailerEntity>> trailersFuture = VirtualThreadExecutors.supplyAsync(vt, () ->
                    trailerRepository.findAllByOrderByUpdatedAtDesc().stream()
                            .filter(t -> matchesStatus(t.getStatus().name(), status))
                            .filter(t -> q.isEmpty() || containsAny(q,
                                    t.getTrailerCode(), t.getCarrier(), t.getDockDoor(),
                                    t.getOriginHub(), t.getDestinationHub(), t.getStatus().name()))
                            .limit(15)
                            .toList()
            );

            CompletableFuture<List<TrailerManifestEntity>> manifestsFuture = VirtualThreadExecutors.supplyAsync(vt, () ->
                    manifestRepository.findAll().stream()
                            .filter(m -> matchesStatus(m.getStatus(), status))
                            .filter(m -> q.isEmpty() || containsAny(q,
                                    m.getManifestNumber(), m.getBillOfLading(), m.getSealNumber(), m.getStatus()))
                            .limit(15)
                            .toList()
            );

            CompletableFuture<List<FreightItemEntity>> freightsFuture = VirtualThreadExecutors.supplyAsync(vt, () ->
                    freightItemRepository.findAll().stream()
                            .filter(f -> status.isEmpty()
                                    || status.equalsIgnoreCase(f.getHandlingStatus())
                                    || status.equalsIgnoreCase(f.getOsdStatus()))
                            .filter(f -> q.isEmpty() || containsAny(q,
                                    f.getFreightCode(), f.getSku(), f.getDescription(),
                                    f.getFreightType(), f.getBayLocation(), f.getHandlingStatus(),
                                    f.getOsdStatus(), f.getDestinationHub(), f.getScannedBy()))
                            .limit(20)
                            .toList()
            );

            CompletableFuture<List<FreightSkidEntity>> skidsFuture = VirtualThreadExecutors.supplyAsync(vt, () ->
                    freightSkidRepository.findAll().stream()
                            .filter(s -> matchesStatus(s.getHandlingStatus(), status))
                            .filter(s -> q.isEmpty() || containsAny(q,
                                    s.getSkidNumber(), s.getBarcode(), s.getBayLocation(), s.getHandlingStatus()))
                            .limit(20)
                            .toList()
            );

            CompletableFuture<List<WarehouseEntity>> warehousesFuture = VirtualThreadExecutors.supplyAsync(vt, () ->
                    status.isEmpty()
                            ? warehouseRepository.findAllByOrderByWarehouseCodeAsc().stream()
                                    .filter(w -> q.isEmpty() || containsAny(q, w.getWarehouseCode(), w.getName(), w.getCity()))
                                    .limit(10)
                                    .toList()
                            : List.of()
            );

            List<TrailerEntity> trailers = trailersFuture.join();
            List<TrailerManifestEntity> manifests = manifestsFuture.join();
            List<FreightItemEntity> freights = freightsFuture.join();
            List<FreightSkidEntity> skids = skidsFuture.join();
            List<WarehouseEntity> warehouses = warehousesFuture.join();

            int total = trailers.size() + manifests.size() + freights.size() + skids.size() + warehouses.size();
            return new FleetSearchResult(rawQuery, total, trailers, manifests, freights, skids, warehouses);
        }
    }

    private boolean matchesStatus(String actual, String filter) {
        return filter.isEmpty() || (actual != null && actual.equalsIgnoreCase(filter));
    }

    private boolean containsAny(String needle, String... fields) {
        for (String field : fields) {
            if (field != null && field.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    public record FleetSearchResult(
            String query,
            int totalMatches,
            List<TrailerEntity> trailers,
            List<TrailerManifestEntity> manifests,
            List<FreightItemEntity> freights,
            List<FreightSkidEntity> skids,
            List<WarehouseEntity> warehouses
    ) {}
}
