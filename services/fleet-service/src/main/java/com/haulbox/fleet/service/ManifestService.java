package com.haulbox.fleet.service;

import com.haulbox.fleet.domain.DistributionCenterEntity;
import com.haulbox.fleet.domain.FreightItemEntity;
import com.haulbox.fleet.domain.FreightSkidEntity;
import com.haulbox.fleet.domain.TrailerDirection;
import com.haulbox.fleet.domain.TrailerEntity;
import com.haulbox.fleet.domain.TrailerManifestEntity;
import com.haulbox.fleet.domain.TrailerStatus;
import com.haulbox.fleet.domain.WarehouseEntity;
import com.haulbox.fleet.repository.DistributionCenterRepository;
import com.haulbox.fleet.repository.FreightItemRepository;
import com.haulbox.fleet.repository.FreightSkidRepository;
import com.haulbox.fleet.repository.TrailerManifestRepository;
import com.haulbox.fleet.repository.TrailerRepository;
import com.haulbox.fleet.repository.WarehouseRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Manages distribution centers, warehouses, trailer manifests, freight items, and multi-skid handling.
 * Enforces that every trailer is docked in a warehouse before freight or skids can be loaded/unloaded.
 */
@Service
public class ManifestService {

    private final DistributionCenterRepository centerRepository;
    private final WarehouseRepository warehouseRepository;
    private final TrailerRepository trailerRepository;
    private final TrailerManifestRepository manifestRepository;
    private final FreightItemRepository freightItemRepository;
    private final FreightSkidRepository freightSkidRepository;
    private final FleetDomainService fleetDomainService;
    private final HandlerAnalyticsService handlerAnalyticsService;
    private final Counter freightUnloadedCounter;
    private final Counter freightLoadedCounter;

    public ManifestService(
            DistributionCenterRepository centerRepository,
            WarehouseRepository warehouseRepository,
            TrailerRepository trailerRepository,
            TrailerManifestRepository manifestRepository,
            FreightItemRepository freightItemRepository,
            FreightSkidRepository freightSkidRepository,
            FleetDomainService fleetDomainService,
            HandlerAnalyticsService handlerAnalyticsService,
            MeterRegistry meterRegistry
    ) {
        this.centerRepository = centerRepository;
        this.warehouseRepository = warehouseRepository;
        this.trailerRepository = trailerRepository;
        this.manifestRepository = manifestRepository;
        this.freightItemRepository = freightItemRepository;
        this.freightSkidRepository = freightSkidRepository;
        this.fleetDomainService = fleetDomainService;
        this.handlerAnalyticsService = handlerAnalyticsService;
        this.freightUnloadedCounter = Counter.builder("haulbox.fleet.freight.unloaded")
                .description("Freight items or skids unloaded from docked inbound trailers")
                .register(meterRegistry);
        this.freightLoadedCounter = Counter.builder("haulbox.fleet.freight.loaded")
                .description("Freight items or skids loaded onto docked outbound trailers")
                .register(meterRegistry);
    }

    public List<DistributionCenterEntity> listCenters() {
        return centerRepository.findAllByOrderByCenterCodeAsc();
    }

    public List<WarehouseView> listWarehouses(String centerId) {
        List<WarehouseEntity> warehouses = (centerId != null && !centerId.isBlank())
                ? warehouseRepository.findByCenterIdOrderByWarehouseCodeAsc(centerId)
                : warehouseRepository.findAllByOrderByWarehouseCodeAsc();

        Map<String, DistributionCenterEntity> centersById = centerRepository.findAll().stream()
                .collect(Collectors.toMap(DistributionCenterEntity::getId, c -> c));

        return warehouses.stream()
                .map(wh -> {
                    DistributionCenterEntity center = centersById.get(wh.getCenterId());
                    return new WarehouseView(
                            wh.getId(),
                            wh.getWarehouseCode(),
                            wh.getName(),
                            wh.getCenterId(),
                            center != null ? center.getCenterCode() : null,
                            center != null ? center.getName() : null,
                            wh.getCity(),
                            wh.getMaxDockDoors()
                    );
                })
                .toList();
    }

    @Transactional
    public WarehouseEntity createWarehouse(String warehouseCode, String name, String centerId, String city, int maxDockDoors) {
        centerRepository.findById(centerId)
                .orElseThrow(() -> new IllegalArgumentException("Distribution center not found: " + centerId));
        WarehouseEntity warehouse = new WarehouseEntity();
        warehouse.setWarehouseCode(warehouseCode.trim().toUpperCase());
        warehouse.setName(name.trim());
        warehouse.setCenterId(centerId);
        warehouse.setCity(city.trim());
        warehouse.setMaxDockDoors(maxDockDoors > 0 ? maxDockDoors : 10);
        return warehouseRepository.save(warehouse);
    }

    @Transactional
    public ManifestDetails getOrCreateManifest(String trailerId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseGet(() -> createDefaultManifest(trailer));

        List<FreightItemEntity> items = freightItemRepository.findByManifestIdOrderByCreatedAtAsc(manifest.getId());
        List<String> freightIds = items.stream().map(FreightItemEntity::getId).toList();
        Map<String, List<FreightSkidEntity>> skidsByFreight = freightIds.isEmpty()
                ? Map.of()
                : freightSkidRepository.findByFreightIdInOrderBySkidNumberAsc(freightIds)
                        .stream()
                        .collect(Collectors.groupingBy(FreightSkidEntity::getFreightId));

        List<FreightWithSkids> freightsWithSkids = items.stream()
                .map(item -> {
                    List<FreightSkidEntity> skids = skidsByFreight.getOrDefault(item.getId(), List.of());
                    String doneStatus = "UNLOADING".equals(manifest.getOperationType()) ? "UNLOADED" : "LOADED";
                    int doneSkids = (int) skids.stream().filter(s -> doneStatus.equals(s.getHandlingStatus())).count();
                    return new FreightWithSkids(
                            item.getId(),
                            item.getManifestId(),
                            item.getTrailerId(),
                            item.getFreightCode(),
                            item.getSku(),
                            item.getDescription(),
                            item.getFreightType(),
                            item.getQuantity(),
                            item.getWeightKg(),
                            item.getDestinationHub(),
                            item.getHandlingStatus(),
                            item.getDamageNotes(),
                            item.getBayLocation(),
                            item.getRemediationAction(),
                            item.getExpectedSkidCount(),
                            item.getActualSkidCount(),
                            item.getOsdStatus(),
                            item.getOsdNotes(),
                            item.getScannedBy(),
                            item.getScannedAt(),
                            skids.size(),
                            doneSkids,
                            skids
                    );
                })
                .toList();

        WarehouseEntity warehouse = manifest.getWarehouseId() != null
                ? warehouseRepository.findById(manifest.getWarehouseId()).orElse(null)
                : null;
        DistributionCenterEntity center = (warehouse != null && warehouse.getCenterId() != null)
                ? centerRepository.findById(warehouse.getCenterId()).orElse(null)
                : null;

        return new ManifestDetails(trailer, warehouse, center, manifest, freightsWithSkids);
    }

    @Transactional
    public ManifestDetails addFreightItem(
            String trailerId,
            String freightCode,
            String sku,
            String description,
            String freightType,
            int quantity,
            double weightKg,
            String destinationHub
    ) {
        return addFreightItem(trailerId, freightCode, sku, description, freightType, quantity, weightKg, destinationHub, 1);
    }

    @Transactional
    public ManifestDetails addFreightItem(
            String trailerId,
            String freightCode,
            String sku,
            String description,
            String freightType,
            int quantity,
            double weightKg,
            String destinationHub,
            int skidCount
    ) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseGet(() -> createDefaultManifest(trailer));

        String initialStatus = trailer.getDirection() == TrailerDirection.INBOUND ? "ON_TRAILER" : "STAGED";
        String resolvedCode = (freightCode != null && !freightCode.isBlank())
                ? freightCode.trim().toUpperCase()
                : "FRT-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        FreightItemEntity item = new FreightItemEntity();
        item.setManifestId(manifest.getId());
        item.setTrailerId(trailer.getId());
        item.setFreightCode(resolvedCode);
        item.setSku(sku.trim().toUpperCase());
        item.setDescription(description.trim());
        item.setFreightType((freightType != null && !freightType.isBlank()) ? freightType.trim().toUpperCase() : "PALLET");
        item.setQuantity(Math.max(1, quantity));
        item.setWeightKg(weightKg);
        item.setDestinationHub((destinationHub != null && !destinationHub.isBlank())
                ? destinationHub.trim().toUpperCase()
                : trailer.getDestinationHub());
        item.setHandlingStatus(initialStatus);

        int count = Math.max(1, Math.min(20, skidCount));
        item.setExpectedSkidCount(count);
        item.setActualSkidCount(count);
        item.setOsdStatus("MATCHED");

        FreightItemEntity savedItem = freightItemRepository.save(item);

        double perSkidWeight = Math.round((weightKg / count) * 10.0) / 10.0;
        for (int i = 1; i <= count; i++) {
            FreightSkidEntity skid = new FreightSkidEntity();
            skid.setFreightId(savedItem.getId());
            skid.setSkidNumber(resolvedCode.replace("FRT-", "SKD-") + "-" + String.format("%02d", i));
            skid.setBarcode("SSCC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
            skid.setWeightKg(perSkidWeight);
            skid.setDimensionsCm("120x100x140");
            skid.setStackable(!"COLD_CHAIN".equals(savedItem.getFreightType()) && !"HAZMAT".equals(savedItem.getFreightType()));
            skid.setHandlingStatus(initialStatus);
            freightSkidRepository.save(skid);
        }

        recalculateManifest(manifest);
        fleetDomainService.publishTrailerEvent("TRAILER_MANIFEST_UPDATED", trailer);
        return getOrCreateManifest(trailerId);
    }

    @Transactional
    public ManifestDetails addSkidToFreight(
            String trailerId,
            String freightId,
            double weightKg,
            String dimensionsCm,
            boolean stackable
    ) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        List<FreightSkidEntity> existing = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        int nextSeq = existing.size() + 1;
        String initialStatus = trailer.getDirection() == TrailerDirection.INBOUND ? "ON_TRAILER" : "STAGED";

        FreightSkidEntity skid = new FreightSkidEntity();
        skid.setFreightId(item.getId());
        skid.setSkidNumber(item.getFreightCode().replace("FRT-", "SKD-") + "-" + String.format("%02d", nextSeq));
        skid.setBarcode("SSCC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        skid.setWeightKg(weightKg);
        skid.setDimensionsCm((dimensionsCm != null && !dimensionsCm.isBlank()) ? dimensionsCm.trim() : "120x100x140");
        skid.setStackable(stackable);
        skid.setHandlingStatus(initialStatus);
        freightSkidRepository.save(skid);

        // Update parent freight weight and reset status if it had already been marked complete
        item.setWeightKg(item.getWeightKg() + weightKg);
        if ("UNLOADED".equals(item.getHandlingStatus()) || "LOADED".equals(item.getHandlingStatus())) {
            item.setHandlingStatus(initialStatus);
        }
        freightItemRepository.save(item);

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);
        fleetDomainService.publishTrailerEvent("TRAILER_MANIFEST_UPDATED", trailer);
        return getOrCreateManifest(trailerId);
    }

    /**
     * Unloads an entire freight item (and all of its remaining skids) from a docked INBOUND trailer.
     */
    @Transactional
    public ManifestDetails unloadFreight(String trailerId, String freightId, String operatorId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        ensureDockedInWarehouse(trailer);
        if (trailer.getDirection() != TrailerDirection.INBOUND) {
            throw new IllegalStateException("Only INBOUND trailers can be unloaded (trailer is " + trailer.getDirection() + ")");
        }

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        if ("UNLOADED".equals(item.getHandlingStatus())) {
            return getOrCreateManifest(trailerId);
        }

        String op = (operatorId != null && !operatorId.isBlank()) ? operatorId : "DOCK-OP-01";
        Instant now = Instant.now();

        List<FreightSkidEntity> skids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        double remainingWeight = 0.0;
        if (!skids.isEmpty()) {
            for (FreightSkidEntity skid : skids) {
                if (!"UNLOADED".equals(skid.getHandlingStatus()) && !"MISSING".equals(skid.getHandlingStatus())) {
                    skid.setHandlingStatus("UNLOADED");
                    skid.setScannedBy(op);
                    skid.setScannedAt(now);
                    freightSkidRepository.save(skid);
                    remainingWeight += skid.getWeightKg();
                }
            }
        } else {
            remainingWeight = item.getWeightKg();
        }

        item.setHandlingStatus("UNLOADED");
        item.setScannedBy(op);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        if (trailer.getStatus() == TrailerStatus.DOCKED) {
            trailer.setStatus(TrailerStatus.UNLOADING);
        }
        trailer.setParcelCount(Math.max(0, trailer.getParcelCount() - item.getQuantity()));
        trailer.setCurrentWeightKg(Math.max(0.0, trailer.getCurrentWeightKg() - remainingWeight));

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        if ("COMPLETED".equals(manifest.getStatus())) {
            trailer.setStatus(TrailerStatus.EMPTY);
            trailer.setParcelCount(0);
            trailer.setCurrentWeightKg(0.0);
        }
        TrailerEntity savedTrailer = trailerRepository.save(trailer);

        freightUnloadedCounter.increment();
        fleetDomainService.publishTrailerEvent(
                savedTrailer.getStatus() == TrailerStatus.EMPTY ? "TRAILER_EMPTY" : "TRAILER_FREIGHT_UNLOADED",
                savedTrailer
        );
        return getOrCreateManifest(trailerId);
    }

    /**
     * Unloads a single skid of a freight item from a docked INBOUND trailer.
     */
    @Transactional
    public ManifestDetails unloadSkid(String trailerId, String freightId, String skidId, String operatorId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        ensureDockedInWarehouse(trailer);
        if (trailer.getDirection() != TrailerDirection.INBOUND) {
            throw new IllegalStateException("Only INBOUND trailers can be unloaded");
        }

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        FreightSkidEntity skid = freightSkidRepository.findById(skidId)
                .filter(s -> s.getFreightId().equals(freightId))
                .orElseThrow(() -> new IllegalArgumentException("Skid not found on freight: " + skidId));

        if ("UNLOADED".equals(skid.getHandlingStatus())) {
            return getOrCreateManifest(trailerId);
        }

        String op = (operatorId != null && !operatorId.isBlank()) ? operatorId : "DOCK-OP-01";
        Instant now = Instant.now();

        skid.setHandlingStatus("UNLOADED");
        skid.setScannedBy(op);
        skid.setScannedAt(now);
        freightSkidRepository.save(skid);

        if (trailer.getStatus() == TrailerStatus.DOCKED) {
            trailer.setStatus(TrailerStatus.UNLOADING);
        }
        trailer.setCurrentWeightKg(Math.max(0.0, trailer.getCurrentWeightKg() - skid.getWeightKg()));

        List<FreightSkidEntity> allSkids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        boolean allUnloaded = allSkids.stream()
                .filter(s -> !"MISSING".equals(s.getHandlingStatus()))
                .allMatch(s -> "UNLOADED".equals(s.getHandlingStatus()));
        if (allUnloaded) {
            item.setHandlingStatus("UNLOADED");
            item.setScannedBy(op);
            item.setScannedAt(now);
            freightItemRepository.save(item);
            trailer.setParcelCount(Math.max(0, trailer.getParcelCount() - item.getQuantity()));
        }

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        if ("COMPLETED".equals(manifest.getStatus())) {
            trailer.setStatus(TrailerStatus.EMPTY);
            trailer.setParcelCount(0);
            trailer.setCurrentWeightKg(0.0);
        }
        TrailerEntity savedTrailer = trailerRepository.save(trailer);

        freightUnloadedCounter.increment();
        fleetDomainService.publishTrailerEvent(
                savedTrailer.getStatus() == TrailerStatus.EMPTY ? "TRAILER_EMPTY" : "TRAILER_SKID_UNLOADED",
                savedTrailer
        );
        return getOrCreateManifest(trailerId);
    }

    /**
     * Loads an entire freight item (and all of its remaining skids) onto a docked OUTBOUND trailer.
     */
    @Transactional
    public ManifestDetails loadFreight(String trailerId, String freightId, String operatorId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        ensureDockedInWarehouse(trailer);
        if (trailer.getDirection() != TrailerDirection.OUTBOUND) {
            throw new IllegalStateException("Only OUTBOUND trailers can be loaded (trailer is " + trailer.getDirection() + ")");
        }

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        if ("DAMAGED".equals(item.getHandlingStatus())) {
            throw new IllegalStateException("Cannot load damaged freight " + item.getFreightCode() + " onto outbound trailer");
        }
        if ("LOADED".equals(item.getHandlingStatus())) {
            return getOrCreateManifest(trailerId);
        }

        List<FreightSkidEntity> skids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        double weightToAdd = skids.isEmpty()
                ? item.getWeightKg()
                : skids.stream().filter(s -> !"LOADED".equals(s.getHandlingStatus())).mapToDouble(FreightSkidEntity::getWeightKg).sum();

        if (trailer.getCurrentWeightKg() + weightToAdd > trailer.getMaxWeightKg()) {
            throw new IllegalStateException("Exceeds trailer max weight capacity (" + trailer.getMaxWeightKg() + " kg)");
        }

        String op = (operatorId != null && !operatorId.isBlank()) ? operatorId : "DOCK-OP-01";
        Instant now = Instant.now();

        for (FreightSkidEntity skid : skids) {
            if (!"LOADED".equals(skid.getHandlingStatus())) {
                skid.setHandlingStatus("LOADED");
                skid.setBayLocation(null);
                skid.setScannedBy(op);
                skid.setScannedAt(now);
                freightSkidRepository.save(skid);
            }
        }

        item.setHandlingStatus("LOADED");
        item.setBayLocation(null);
        item.setScannedBy(op);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        if (trailer.getStatus() == TrailerStatus.DOCKED || trailer.getStatus() == TrailerStatus.EMPTY) {
            trailer.setStatus(TrailerStatus.LOADING);
        }
        trailer.setParcelCount(trailer.getParcelCount() + item.getQuantity());
        trailer.setCurrentWeightKg(trailer.getCurrentWeightKg() + weightToAdd);
        TrailerEntity savedTrailer = trailerRepository.save(trailer);

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        freightLoadedCounter.increment();
        handlerAnalyticsService.recordBillLoaded(op);
        fleetDomainService.publishTrailerEvent("TRAILER_FREIGHT_LOADED", savedTrailer);
        return getOrCreateManifest(trailerId);
    }

    /**
     * Loads a single skid of a freight item onto a docked OUTBOUND trailer.
     */
    @Transactional
    public ManifestDetails loadSkid(String trailerId, String freightId, String skidId, String operatorId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        ensureDockedInWarehouse(trailer);
        if (trailer.getDirection() != TrailerDirection.OUTBOUND) {
            throw new IllegalStateException("Only OUTBOUND trailers can be loaded");
        }

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        FreightSkidEntity skid = freightSkidRepository.findById(skidId)
                .filter(s -> s.getFreightId().equals(freightId))
                .orElseThrow(() -> new IllegalArgumentException("Skid not found on freight: " + skidId));

        if ("DAMAGED".equals(skid.getHandlingStatus()) || "DAMAGED".equals(item.getHandlingStatus())) {
            throw new IllegalStateException("Cannot load damaged skid " + skid.getSkidNumber() + " onto outbound trailer");
        }
        if ("LOADED".equals(skid.getHandlingStatus())) {
            return getOrCreateManifest(trailerId);
        }

        if (trailer.getCurrentWeightKg() + skid.getWeightKg() > trailer.getMaxWeightKg()) {
            throw new IllegalStateException("Exceeds trailer max weight capacity (" + trailer.getMaxWeightKg() + " kg)");
        }

        String op = (operatorId != null && !operatorId.isBlank()) ? operatorId : "DOCK-OP-01";
        Instant now = Instant.now();

        skid.setHandlingStatus("LOADED");
        skid.setBayLocation(null);
        skid.setScannedBy(op);
        skid.setScannedAt(now);
        freightSkidRepository.save(skid);

        if (trailer.getStatus() == TrailerStatus.DOCKED || trailer.getStatus() == TrailerStatus.EMPTY) {
            trailer.setStatus(TrailerStatus.LOADING);
        }
        trailer.setCurrentWeightKg(trailer.getCurrentWeightKg() + skid.getWeightKg());

        List<FreightSkidEntity> allSkids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        boolean allLoaded = allSkids.stream().allMatch(s -> "LOADED".equals(s.getHandlingStatus()));
        if (allLoaded) {
            item.setHandlingStatus("LOADED");
            item.setBayLocation(null);
            item.setScannedBy(op);
            item.setScannedAt(now);
            freightItemRepository.save(item);
            trailer.setParcelCount(trailer.getParcelCount() + item.getQuantity());
            handlerAnalyticsService.recordBillLoaded(op);
        }

        TrailerEntity savedTrailer = trailerRepository.save(trailer);

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        freightLoadedCounter.increment();
        handlerAnalyticsService.recordSkidHandled(op);
        fleetDomainService.publishTrailerEvent("TRAILER_SKID_LOADED", savedTrailer);
        return getOrCreateManifest(trailerId);
    }

    /**
     * Marks a freight item (and its non-completed skids) as DAMAGED and flags the manifest as DISCREPANCY.
     */
    @Transactional
    public ManifestDetails reportFreightDamaged(String trailerId, String freightId, String reason, String operatorId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        String op = (operatorId != null && !operatorId.isBlank()) ? operatorId : "DOCK-OP-01";
        String notes = (reason != null && !reason.isBlank()) ? reason.trim() : "Freight damage reported at dock";
        Instant now = Instant.now();

        item.setHandlingStatus("DAMAGED");
        item.setDamageNotes(notes);
        if (item.getDamagedAt() == null) {
            item.setDamagedAt(now);
        }
        item.setScannedBy(op);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        List<FreightSkidEntity> skids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        for (FreightSkidEntity skid : skids) {
            if (!"UNLOADED".equals(skid.getHandlingStatus()) && !"LOADED".equals(skid.getHandlingStatus())) {
                skid.setHandlingStatus("DAMAGED");
                skid.setDamageNotes(notes);
                skid.setScannedBy(op);
                skid.setScannedAt(now);
                freightSkidRepository.save(skid);
            }
        }

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        fleetDomainService.publishTrailerEvent("TRAILER_FREIGHT_DAMAGED", trailer);
        handlerAnalyticsService.refreshGauges();
        return getOrCreateManifest(trailerId);
    }

    /**
     * Marks a single skid as DAMAGED and flags its parent freight and manifest as DISCREPANCY.
     */
    @Transactional
    public ManifestDetails reportSkidDamaged(String trailerId, String freightId, String skidId, String reason, String operatorId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        FreightSkidEntity skid = freightSkidRepository.findById(skidId)
                .filter(s -> s.getFreightId().equals(freightId))
                .orElseThrow(() -> new IllegalArgumentException("Skid not found on freight: " + skidId));

        String op = (operatorId != null && !operatorId.isBlank()) ? operatorId : "DOCK-OP-01";
        String notes = (reason != null && !reason.isBlank()) ? reason.trim() : "Skid damage reported at dock";
        Instant now = Instant.now();

        skid.setHandlingStatus("DAMAGED");
        skid.setDamageNotes(notes);
        skid.setScannedBy(op);
        skid.setScannedAt(now);
        freightSkidRepository.save(skid);

        item.setHandlingStatus("DAMAGED");
        item.setDamageNotes("Skid " + skid.getSkidNumber() + ": " + notes);
        if (item.getDamagedAt() == null) {
            item.setDamagedAt(now);
        }
        item.setScannedBy(op);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        fleetDomainService.publishTrailerEvent("TRAILER_SKID_DAMAGED", trailer);
        handlerAnalyticsService.refreshGauges();
        return getOrCreateManifest(trailerId);
    }

    /**
     * Package handler rewraps or repalletizes a DAMAGED freight item so it can be staged, bayed, or loaded.
     */
    @Transactional
    public ManifestDetails remediateFreight(
            String trailerId,
            String freightId,
            String action,
            String bayLocation,
            String handlerId
    ) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        if (!"DAMAGED".equals(item.getHandlingStatus())) {
            throw new IllegalStateException("Freight " + item.getFreightCode() + " is not damaged");
        }

        String normalizedAction = normalizeRemediationAction(action);
        String handler = (handlerId != null && !handlerId.isBlank()) ? handlerId : "PKG-HANDLER-01";
        String resolvedBay = (bayLocation != null && !bayLocation.isBlank()) ? bayLocation.trim().toUpperCase() : null;
        String nextStatus = resolvedBay != null ? "BAYED" : "STAGED";
        Instant now = Instant.now();

        item.setHandlingStatus(nextStatus);
        item.setRemediationAction(normalizedAction);
        item.setBayLocation(resolvedBay);
        item.setDamageNotes(null);
        item.setRemediatedAt(now);
        item.setScannedBy(handler);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        List<FreightSkidEntity> skids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        for (FreightSkidEntity skid : skids) {
            if ("DAMAGED".equals(skid.getHandlingStatus())) {
                skid.setHandlingStatus(nextStatus);
                skid.setRemediationAction(normalizedAction);
                skid.setBayLocation(resolvedBay);
                skid.setDamageNotes(null);
                skid.setScannedBy(handler);
                skid.setScannedAt(now);
                freightSkidRepository.save(skid);
            }
        }

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        fleetDomainService.publishTrailerEvent("TRAILER_FREIGHT_" + normalizedAction, trailer);
        handlerAnalyticsService.refreshGauges();
        return getOrCreateManifest(trailerId);
    }

    /**
     * Package handler rewraps or repalletizes a single DAMAGED skid.
     */
    @Transactional
    public ManifestDetails remediateSkid(
            String trailerId,
            String freightId,
            String skidId,
            String action,
            String bayLocation,
            String handlerId
    ) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        FreightSkidEntity skid = freightSkidRepository.findById(skidId)
                .filter(s -> s.getFreightId().equals(freightId))
                .orElseThrow(() -> new IllegalArgumentException("Skid not found on freight: " + skidId));

        if (!"DAMAGED".equals(skid.getHandlingStatus())) {
            throw new IllegalStateException("Skid " + skid.getSkidNumber() + " is not damaged");
        }

        String normalizedAction = normalizeRemediationAction(action);
        String handler = (handlerId != null && !handlerId.isBlank()) ? handlerId : "PKG-HANDLER-01";
        String resolvedBay = (bayLocation != null && !bayLocation.isBlank()) ? bayLocation.trim().toUpperCase() : null;
        String nextStatus = resolvedBay != null ? "BAYED" : "STAGED";
        Instant now = Instant.now();

        skid.setHandlingStatus(nextStatus);
        skid.setRemediationAction(normalizedAction);
        skid.setBayLocation(resolvedBay);
        skid.setDamageNotes(null);
        skid.setScannedBy(handler);
        skid.setScannedAt(now);
        freightSkidRepository.save(skid);

        List<FreightSkidEntity> allSkids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        boolean anyStillDamaged = allSkids.stream().anyMatch(s -> "DAMAGED".equals(s.getHandlingStatus()));
        if (!anyStillDamaged && "DAMAGED".equals(item.getHandlingStatus())) {
            item.setHandlingStatus(nextStatus);
            item.setRemediationAction(normalizedAction);
            item.setBayLocation(resolvedBay);
            item.setDamageNotes(null);
            item.setRemediatedAt(now);
            item.setScannedBy(handler);
            item.setScannedAt(now);
            freightItemRepository.save(item);
        }

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        fleetDomainService.publishTrailerEvent("TRAILER_SKID_" + normalizedAction, trailer);
        handlerAnalyticsService.refreshGauges();
        return getOrCreateManifest(trailerId);
    }

    /**
     * Marks a damaged/rejected freight item as RETURNED to origin/shipper and records return timestamp.
     */
    @Transactional
    public ManifestDetails markFreightReturned(String trailerId, String freightId, String reason, String handlerId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        String handler = (handlerId != null && !handlerId.isBlank()) ? handlerId : "PKG-HANDLER-01";
        Instant now = Instant.now();

        item.setHandlingStatus("RETURNED");
        item.setReturnedAt(now);
        if (reason != null && !reason.isBlank()) {
            item.setDamageNotes(reason.trim());
        }
        item.setScannedBy(handler);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        fleetDomainService.publishTrailerEvent("TRAILER_FREIGHT_RETURNED", trailer);
        handlerAnalyticsService.refreshGauges();
        return getOrCreateManifest(trailerId);
    }

    /**
     * Package handler moves a freight item (and its skids) into a warehouse staging bay for later loading.
     */
    @Transactional
    public ManifestDetails bayFreight(String trailerId, String freightId, String bayLocation, String handlerId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        if ("DAMAGED".equals(item.getHandlingStatus())) {
            throw new IllegalStateException("Damaged freight must be rewrapped or repalletized before baying");
        }
        if ("LOADED".equals(item.getHandlingStatus())) {
            throw new IllegalStateException("Freight is already loaded onto the trailer");
        }

        String bay = (bayLocation != null && !bayLocation.isBlank()) ? bayLocation.trim().toUpperCase() : "BAY-A1";
        String handler = (handlerId != null && !handlerId.isBlank()) ? handlerId : "PKG-HANDLER-01";
        Instant now = Instant.now();

        item.setHandlingStatus("BAYED");
        item.setBayLocation(bay);
        item.setScannedBy(handler);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        List<FreightSkidEntity> skids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        for (FreightSkidEntity skid : skids) {
            if (!"LOADED".equals(skid.getHandlingStatus())) {
                skid.setHandlingStatus("BAYED");
                skid.setBayLocation(bay);
                skid.setScannedBy(handler);
                skid.setScannedAt(now);
                freightSkidRepository.save(skid);
            }
        }

        fleetDomainService.publishTrailerEvent("TRAILER_FREIGHT_BAYED", trailer);
        return getOrCreateManifest(trailerId);
    }

    /**
     * Package handler moves a single skid into a warehouse staging bay for later loading.
     */
    @Transactional
    public ManifestDetails baySkid(String trailerId, String freightId, String skidId, String bayLocation, String handlerId) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightSkidEntity skid = freightSkidRepository.findById(skidId)
                .filter(s -> s.getFreightId().equals(freightId))
                .orElseThrow(() -> new IllegalArgumentException("Skid not found on freight: " + skidId));

        if ("DAMAGED".equals(skid.getHandlingStatus())) {
            throw new IllegalStateException("Damaged skid must be rewrapped or repalletized before baying");
        }
        if ("LOADED".equals(skid.getHandlingStatus())) {
            throw new IllegalStateException("Skid is already loaded onto the trailer");
        }

        String bay = (bayLocation != null && !bayLocation.isBlank()) ? bayLocation.trim().toUpperCase() : "BAY-A1";
        String handler = (handlerId != null && !handlerId.isBlank()) ? handlerId : "PKG-HANDLER-01";
        Instant now = Instant.now();

        skid.setHandlingStatus("BAYED");
        skid.setBayLocation(bay);
        skid.setScannedBy(handler);
        skid.setScannedAt(now);
        freightSkidRepository.save(skid);

        fleetDomainService.publishTrailerEvent("TRAILER_SKID_BAYED", trailer);
        return getOrCreateManifest(trailerId);
    }

    /**
     * Records physical skid count vs manifest expected skid count (OS&D: Overage, Shortage, or Matched).
     * Example: manifest lists 5 skids, only 2 found -> SHORTAGE (-3), marks 3 skids MISSING.
     * Example: manifest lists 3 skids, 5 found -> OVERAGE (+2), creates 2 overage skid records.
     */
    @Transactional
    public ManifestDetails recordSkidVariance(
            String trailerId,
            String freightId,
            int actualSkidCount,
            String notes,
            String handlerId
    ) {
        if (actualSkidCount < 0) {
            throw new IllegalArgumentException("Actual skid count cannot be negative");
        }
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        FreightItemEntity item = freightItemRepository.findById(freightId)
                .filter(f -> f.getTrailerId().equals(trailerId))
                .orElseThrow(() -> new IllegalArgumentException("Freight item not found on trailer: " + freightId));

        String handler = (handlerId != null && !handlerId.isBlank()) ? handlerId : "PKG-HANDLER-01";
        Instant now = Instant.now();

        int expected = Math.max(1, item.getExpectedSkidCount());
        int delta = actualSkidCount - expected;
        String osdStatus;
        if (delta < 0) {
            osdStatus = "SHORTAGE";
        } else if (delta > 0) {
            osdStatus = "OVERAGE";
        } else {
            osdStatus = "MATCHED";
        }

        String defaultNote = switch (osdStatus) {
            case "SHORTAGE" -> "Manifest lists " + expected + " skids; only " + actualSkidCount + " found (" + Math.abs(delta) + " short)";
            case "OVERAGE" -> "Manifest lists " + expected + " skids; " + actualSkidCount + " found (+" + delta + " overage)";
            default -> "Physical skid count matches manifest (" + expected + " skids)";
        };

        item.setActualSkidCount(actualSkidCount);
        item.setOsdStatus(osdStatus);
        item.setOsdNotes((notes != null && !notes.isBlank()) ? notes.trim() : defaultNote);
        item.setScannedBy(handler);
        item.setScannedAt(now);
        freightItemRepository.save(item);

        // Reconcile skid records to reflect shortage (MISSING) or overage (extra skids)
        List<FreightSkidEntity> existingSkids = freightSkidRepository.findByFreightIdOrderBySkidNumberAsc(freightId);
        String defaultStatus = trailer.getDirection() == TrailerDirection.INBOUND ? "ON_TRAILER" : "STAGED";

        if ("SHORTAGE".equals(osdStatus)) {
            int keepPresent = actualSkidCount;
            for (int i = 0; i < existingSkids.size(); i++) {
                FreightSkidEntity skid = existingSkids.get(i);
                if (i >= keepPresent && !"UNLOADED".equals(skid.getHandlingStatus()) && !"LOADED".equals(skid.getHandlingStatus())) {
                    skid.setHandlingStatus("MISSING");
                    skid.setScannedBy(handler);
                    skid.setScannedAt(now);
                    freightSkidRepository.save(skid);
                }
            }
        } else if ("OVERAGE".equals(osdStatus)) {
            // Restore any previously MISSING skids first
            for (FreightSkidEntity skid : existingSkids) {
                if ("MISSING".equals(skid.getHandlingStatus())) {
                    skid.setHandlingStatus(defaultStatus);
                    freightSkidRepository.save(skid);
                }
            }
            int toAdd = actualSkidCount - existingSkids.size();
            double avgWeight = existingSkids.isEmpty()
                    ? Math.round((item.getWeightKg() / Math.max(1, expected)) * 10.0) / 10.0
                    : existingSkids.getFirst().getWeightKg();
            for (int i = 1; i <= toAdd; i++) {
                FreightSkidEntity extra = new FreightSkidEntity();
                extra.setFreightId(item.getId());
                extra.setSkidNumber(item.getFreightCode().replace("FRT-", "SKD-") + "-OV" + i);
                extra.setBarcode("SSCC-OV" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase());
                extra.setWeightKg(avgWeight);
                extra.setDimensionsCm("120x100x140");
                extra.setStackable(true);
                extra.setHandlingStatus(defaultStatus);
                extra.setScannedBy(handler);
                extra.setScannedAt(now);
                freightSkidRepository.save(extra);
            }
        } else {
            for (FreightSkidEntity skid : existingSkids) {
                if ("MISSING".equals(skid.getHandlingStatus())) {
                    skid.setHandlingStatus(defaultStatus);
                    freightSkidRepository.save(skid);
                }
            }
        }

        TrailerManifestEntity manifest = manifestRepository.findByTrailerId(trailerId)
                .orElseThrow(() -> new IllegalStateException("Manifest missing for trailer: " + trailerId));
        recalculateManifest(manifest);

        fleetDomainService.publishTrailerEvent("TRAILER_FREIGHT_" + osdStatus, trailer);
        return getOrCreateManifest(trailerId);
    }

    private String normalizeRemediationAction(String action) {
        if (action == null || action.isBlank()) {
            return "REWRAPPED";
        }
        String upper = action.trim().toUpperCase();
        if (!"REWRAPPED".equals(upper) && !"REPALLETIZED".equals(upper)) {
            throw new IllegalArgumentException("Remediation action must be REWRAPPED or REPALLETIZED");
        }
        return upper;
    }

    private void ensureDockedInWarehouse(TrailerEntity trailer) {
        if (trailer.getWarehouseId() == null || trailer.getWarehouseId().isBlank()) {
            throw new IllegalStateException("Trailer " + trailer.getTrailerCode() + " is not assigned to a warehouse");
        }
        if (trailer.getDockDoor() == null || trailer.getDockDoor().isBlank()) {
            throw new IllegalStateException("Trailer " + trailer.getTrailerCode() + " must be docked at a warehouse dock door first");
        }
        if (trailer.getStatus() != TrailerStatus.DOCKED
                && trailer.getStatus() != TrailerStatus.UNLOADING
                && trailer.getStatus() != TrailerStatus.LOADING
                && trailer.getStatus() != TrailerStatus.EMPTY) {
            throw new IllegalStateException("Trailer " + trailer.getTrailerCode() + " cannot load/unload while in status " + trailer.getStatus());
        }
    }

    private TrailerManifestEntity createDefaultManifest(TrailerEntity trailer) {
        String warehouseId = trailer.getWarehouseId();
        if (warehouseId == null || warehouseId.isBlank()) {
            warehouseId = warehouseRepository.findAllByOrderByWarehouseCodeAsc()
                    .stream()
                    .findFirst()
                    .map(WarehouseEntity::getId)
                    .orElse("wh-ord-north");
            trailer.setWarehouseId(warehouseId);
            trailerRepository.save(trailer);
        }

        TrailerManifestEntity manifest = new TrailerManifestEntity();
        manifest.setManifestNumber("MNF-" + trailer.getTrailerCode().replace("HBX-TRL-", ""));
        manifest.setTrailerId(trailer.getId());
        manifest.setWarehouseId(warehouseId);
        manifest.setOperationType(trailer.getDirection() == TrailerDirection.INBOUND ? "UNLOADING" : "LOADING");
        manifest.setStatus("OPEN");
        manifest.setBillOfLading("BOL-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        manifest.setSealNumber(trailer.getDirection() == TrailerDirection.INBOUND
                ? "SEAL-" + UUID.randomUUID().toString().substring(0, 5).toUpperCase()
                : null);
        return manifestRepository.save(manifest);
    }

    private void recalculateManifest(TrailerManifestEntity manifest) {
        List<FreightItemEntity> items = freightItemRepository.findByManifestIdOrderByCreatedAtAsc(manifest.getId());
        int total = items.size();
        double totalWeight = items.stream().mapToDouble(FreightItemEntity::getWeightKg).sum();

        String doneStatus = "UNLOADING".equals(manifest.getOperationType()) ? "UNLOADED" : "LOADED";
        int processed = (int) items.stream().filter(i -> doneStatus.equals(i.getHandlingStatus())).count();
        double processedWeight = items.stream()
                .filter(i -> doneStatus.equals(i.getHandlingStatus()))
                .mapToDouble(FreightItemEntity::getWeightKg)
                .sum();

        manifest.setTotalPieces(total);
        manifest.setProcessedPieces(processed);
        manifest.setTotalWeightKg(totalWeight);
        manifest.setProcessedWeightKg(processedWeight);

        boolean hasDiscrepancy = items.stream().anyMatch(i ->
                "DAMAGED".equals(i.getHandlingStatus())
                        || "SHORTAGE".equals(i.getOsdStatus())
                        || "OVERAGE".equals(i.getOsdStatus())
        );
        if (hasDiscrepancy) {
            manifest.setStatus("DISCREPANCY");
        } else if (total > 0 && processed == total) {
            manifest.setStatus("COMPLETED");
        } else if (processed > 0) {
            manifest.setStatus("IN_PROGRESS");
        } else {
            manifest.setStatus("OPEN");
        }
        manifestRepository.save(manifest);
    }

    public record WarehouseView(
            String id,
            String warehouseCode,
            String name,
            String centerId,
            String centerCode,
            String centerName,
            String city,
            int maxDockDoors
    ) {}

    public record FreightWithSkids(
            String id,
            String manifestId,
            String trailerId,
            String freightCode,
            String sku,
            String description,
            String freightType,
            int quantity,
            double weightKg,
            String destinationHub,
            String handlingStatus,
            String damageNotes,
            String bayLocation,
            String remediationAction,
            int expectedSkidCount,
            int actualSkidCount,
            String osdStatus,
            String osdNotes,
            String scannedBy,
            Instant scannedAt,
            int skidCount,
            int processedSkidCount,
            List<FreightSkidEntity> skids
    ) {}

    public record ManifestDetails(
            TrailerEntity trailer,
            WarehouseEntity warehouse,
            DistributionCenterEntity center,
            TrailerManifestEntity manifest,
            List<FreightWithSkids> freights
    ) {}
}
