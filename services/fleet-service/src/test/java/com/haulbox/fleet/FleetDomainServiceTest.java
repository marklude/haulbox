package com.haulbox.fleet;

import com.haulbox.fleet.domain.DistributionCenterEntity;
import com.haulbox.fleet.domain.DockDoorEntity;
import com.haulbox.fleet.domain.TrailerDirection;
import com.haulbox.fleet.domain.TrailerEntity;
import com.haulbox.fleet.domain.TrailerStatus;
import com.haulbox.fleet.domain.WarehouseEntity;
import com.haulbox.fleet.repository.DistributionCenterRepository;
import com.haulbox.fleet.repository.DockDoorRepository;
import com.haulbox.fleet.service.FleetDomainService;
import com.haulbox.fleet.service.ManifestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:fleet_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "haulbox.kafka.enabled=false",
        "haulbox.grpc.port=0"
})
class FleetDomainServiceTest {

    @Autowired
    private FleetDomainService fleetDomainService;

    @Autowired
    private ManifestService manifestService;

    @Autowired
    private DistributionCenterRepository centerRepository;

    @Autowired
    private DockDoorRepository dockDoorRepository;

    @Test
    void checkInAndReserveOutboundCapacitySucceeds() {
        TrailerEntity trailer = fleetDomainService.checkInTrailer(
                "HBX-TRL-TEST-1",
                "Test Linehaul",
                TrailerDirection.OUTBOUND,
                "HUB-ORD-01",
                "HUB-SEA-01",
                null,
                100,
                5000.0
        );
        fleetDomainService.updateTrailerStatus(trailer.getId(), TrailerStatus.DOCKED, null);

        Optional<TrailerEntity> reserved = fleetDomainService.reserveOutboundCapacity("HUB-SEA-01", 12.5);
        assertThat(reserved).isPresent();
        assertThat(reserved.get().getParcelCount()).isEqualTo(1);
        assertThat(reserved.get().getCurrentWeightKg()).isEqualTo(12.5);
        assertThat(reserved.get().getStatus()).isEqualTo(TrailerStatus.LOADING);

        boolean released = fleetDomainService.releaseOutboundCapacity(trailer.getId(), 12.5);
        assertThat(released).isTrue();
    }

    @Test
    void dockedTrailerManifestSupportsFreightLoadingAndUnloadingWithinWarehouseCenter() {
        DistributionCenterEntity center = new DistributionCenterEntity();
        center.setId("ctr-test-1");
        center.setCenterCode("CTR-TEST");
        center.setName("Test Regional Center");
        center.setRegion("Midwest");
        center.setCity("Chicago");
        center.setState("IL");
        centerRepository.save(center);

        WarehouseEntity warehouse = manifestService.createWarehouse("WH-TEST-01", "Test Warehouse", center.getId(), "Chicago", 6);

        DockDoorEntity inDoor = new DockDoorEntity();
        inDoor.setId("dock-test-in-1");
        inDoor.setDoorCode("T-IN-01");
        inDoor.setDoorType("INBOUND");
        inDoor.setWarehouseId(warehouse.getId());
        inDoor.setOccupied(false);
        dockDoorRepository.save(inDoor);

        DockDoorEntity outDoor = new DockDoorEntity();
        outDoor.setId("dock-test-out-1");
        outDoor.setDoorCode("T-OUT-01");
        outDoor.setDoorType("OUTBOUND");
        outDoor.setWarehouseId(warehouse.getId());
        outDoor.setOccupied(false);
        dockDoorRepository.save(outDoor);

        // Inbound trailer auto-docks at T-IN-01 in WH-TEST-01
        TrailerEntity inbound = fleetDomainService.checkInTrailer(
                "HBX-TRL-IN-99", "Test Freight", TrailerDirection.INBOUND,
                "HUB-MSP-02", "HUB-ORD-01", null, warehouse.getId(), 400, 15000.0
        );
        assertThat(inbound.getDockDoor()).isEqualTo("T-IN-01");
        assertThat(inbound.getWarehouseId()).isEqualTo(warehouse.getId());

        ManifestService.ManifestDetails inboundManifest = manifestService.addFreightItem(
                inbound.getId(), "FRT-IN-1", "SKU-100", "Medical Pallet", "PALLET", 10, 250.0, "HUB-EWR-01", 2
        );
        assertThat(inboundManifest.center().getCenterCode()).isEqualTo("CTR-TEST");
        assertThat(inboundManifest.freights()).hasSize(1);
        assertThat(inboundManifest.freights().getFirst().skids()).hasSize(2);

        String inFreightId = inboundManifest.freights().getFirst().id();
        String firstSkidId = inboundManifest.freights().getFirst().skids().get(0).getId();
        String secondSkidId = inboundManifest.freights().getFirst().skids().get(1).getId();

        // Unload first skid -> freight still ON_TRAILER, trailer UNLOADING
        ManifestService.ManifestDetails partialUnload = manifestService.unloadSkid(inbound.getId(), inFreightId, firstSkidId, "OP-1");
        assertThat(partialUnload.freights().getFirst().processedSkidCount()).isEqualTo(1);
        assertThat(partialUnload.trailer().getStatus()).isEqualTo(TrailerStatus.UNLOADING);

        // Unload second skid -> freight UNLOADED, manifest COMPLETED, trailer EMPTY
        ManifestService.ManifestDetails unloaded = manifestService.unloadSkid(inbound.getId(), inFreightId, secondSkidId, "OP-1");
        assertThat(unloaded.manifest().getStatus()).isEqualTo("COMPLETED");
        assertThat(unloaded.trailer().getStatus()).isEqualTo(TrailerStatus.EMPTY);
        assertThat(unloaded.trailer().getParcelCount()).isEqualTo(0);
        assertThat(unloaded.trailer().getCurrentWeightKg()).isEqualTo(0.0);

        // Outbound trailer auto-docks at T-OUT-01 in WH-TEST-01
        TrailerEntity outbound = fleetDomainService.checkInTrailer(
                "HBX-TRL-OUT-99", "Test Linehaul", TrailerDirection.OUTBOUND,
                "HUB-ORD-01", "HUB-EWR-01", null, warehouse.getId(), 400, 15000.0
        );
        ManifestService.ManifestDetails outboundManifest = manifestService.addFreightItem(
                outbound.getId(), "FRT-OUT-1", "SKU-200", "Server Crate", "CRATE", 5, 300.0, "HUB-EWR-01", 2
        );
        String outFreightId = outboundManifest.freights().getFirst().id();
        ManifestService.ManifestDetails loaded = manifestService.loadFreight(outbound.getId(), outFreightId, "OP-2");
        assertThat(loaded.manifest().getStatus()).isEqualTo("COMPLETED");
        assertThat(loaded.freights().getFirst().processedSkidCount()).isEqualTo(2);
        assertThat(loaded.trailer().getStatus()).isEqualTo(TrailerStatus.LOADING);
        assertThat(loaded.trailer().getCurrentWeightKg()).isEqualTo(300.0);

        // Damaged freight flags manifest DISCREPANCY and cannot be loaded onto outbound trailer
        ManifestService.ManifestDetails damaged = manifestService.addFreightItem(
                outbound.getId(), "FRT-OUT-DMG", "SKU-209", "Fragile Glass", "CRATE", 2, 80.0, "HUB-EWR-01", 2
        );
        String damagedFreightId = damaged.freights().getLast().id();
        ManifestService.ManifestDetails reported = manifestService.reportFreightDamaged(
                outbound.getId(), damagedFreightId, "Crushed corner on skid 1", "OP-2"
        );
        assertThat(reported.manifest().getStatus()).isEqualTo("DISCREPANCY");
        assertThat(reported.freights().getLast().handlingStatus()).isEqualTo("DAMAGED");
        assertThatThrownBy(() -> manifestService.loadFreight(outbound.getId(), damagedFreightId, "OP-2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("damaged");

        // Package handler rewraps damaged freight and bays it for later loading, then loads it onto the outbound trailer
        ManifestService.ManifestDetails rewrapped = manifestService.remediateFreight(
                outbound.getId(), damagedFreightId, "REWRAPPED", "BAY-B2", "PKG-HANDLER-01"
        );
        assertThat(rewrapped.freights().getLast().handlingStatus()).isEqualTo("BAYED");
        assertThat(rewrapped.freights().getLast().remediationAction()).isEqualTo("REWRAPPED");
        assertThat(rewrapped.freights().getLast().bayLocation()).isEqualTo("BAY-B2");

        ManifestService.ManifestDetails loadedAfterBay = manifestService.loadFreight(
                outbound.getId(), damagedFreightId, "PKG-HANDLER-01"
        );
        assertThat(loadedAfterBay.freights().getLast().handlingStatus()).isEqualTo("LOADED");
        assertThat(loadedAfterBay.manifest().getStatus()).isEqualTo("COMPLETED");

        // Overage & Shortage (OS&D): manifest expects 5 skids, only 2 found -> SHORTAGE (-3)
        ManifestService.ManifestDetails osdAdded = manifestService.addFreightItem(
                inbound.getId(), "FRT-OSD-1", "SKU-500", "Retail Pallets", "PALLET", 50, 500.0, "HUB-EWR-01", 5
        );
        String osdFreightId = osdAdded.freights().getLast().id();
        ManifestService.ManifestDetails shortage = manifestService.recordSkidVariance(
                inbound.getId(), osdFreightId, 2, "Only 2 of 5 skids found on trailer", "PKG-HANDLER-01"
        );
        assertThat(shortage.freights().getLast().osdStatus()).isEqualTo("SHORTAGE");
        assertThat(shortage.freights().getLast().expectedSkidCount()).isEqualTo(5);
        assertThat(shortage.freights().getLast().actualSkidCount()).isEqualTo(2);
        assertThat(shortage.manifest().getStatus()).isEqualTo("DISCREPANCY");
        long missingCount = shortage.freights().getLast().skids().stream()
                .filter(s -> "MISSING".equals(s.getHandlingStatus()))
                .count();
        assertThat(missingCount).isEqualTo(3);

        // Overage: 6 skids found when 5 expected -> OVERAGE (+1) with extra skid created
        ManifestService.ManifestDetails overage = manifestService.recordSkidVariance(
                inbound.getId(), osdFreightId, 6, "Found 1 extra skid", "PKG-HANDLER-01"
        );
        assertThat(overage.freights().getLast().osdStatus()).isEqualTo("OVERAGE");
        assertThat(overage.freights().getLast().skids()).hasSize(6);

        // Undocked trailer cannot load freight
        fleetDomainService.updateTrailerStatus(outbound.getId(), TrailerStatus.DEPARTED, null);
        ManifestService.ManifestDetails extra = manifestService.addFreightItem(
                outbound.getId(), "FRT-OUT-2", "SKU-201", "Extra Box", "CARTON", 1, 20.0, "HUB-EWR-01", 1
        );
        String extraId = extra.freights().getLast().id();
        assertThatThrownBy(() -> manifestService.loadFreight(outbound.getId(), extraId, "OP-2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("docked");
    }
}
