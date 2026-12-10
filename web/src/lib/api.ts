import {
  BenchmarkSuiteReport,
  ConcurrencyMode,
  DamageReturnAnalytics,
  DeliveryAnalyticsSummary,
  DistributionCenter,
  DockDoor,
  FleetSearchResult,
  HandlerProductivity,
  KafkaChaosReport,
  ManifestDetails,
  OsdClaim,
  OsdClaimStage,
  OsdOverview,
  OutboxStatusResponse,
  Parcel,
  ParcelSearchResult,
  ShipmentVisibility,
  Trailer,
  TrailerDirection,
  TrailerStatus,
  Warehouse,
} from "./types";

export const FLEET_API =
  process.env.NEXT_PUBLIC_FLEET_API_URL || "http://localhost:8081";
export const FLEET_WS =
  process.env.NEXT_PUBLIC_FLEET_WS_URL || "ws://localhost:8081/ws/yard";
export const PARCEL_API =
  process.env.NEXT_PUBLIC_PARCEL_API_URL || "http://localhost:8082";
export const GRAFANA_URL =
  process.env.NEXT_PUBLIC_GRAFANA_URL || "http://localhost:3001";
export const TEMPORAL_UI_URL =
  process.env.NEXT_PUBLIC_TEMPORAL_UI_URL || "http://localhost:8080";
export const KAFKA_UI_URL =
  process.env.NEXT_PUBLIC_KAFKA_UI_URL || "http://localhost:8085";

async function jsonFetch<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    ...init,
    headers: {
      "Content-Type": "application/json",
      ...(init?.headers || {}),
    },
  });
  if (!res.ok) {
    const body = await res.text();
    try {
      const parsed = JSON.parse(body) as { error?: string; message?: string };
      throw new Error(parsed.error || parsed.message || `Request failed (${res.status})`);
    } catch (e) {
      if (e instanceof Error && e.message !== body) throw e;
      throw new Error(body || `Request failed (${res.status})`);
    }
  }
  return res.json() as Promise<T>;
}

export const fleetApi = {
  listCenters: () => jsonFetch<DistributionCenter[]>(`${FLEET_API}/api/v1/centers`),
  listWarehouses: (centerId?: string) =>
    jsonFetch<Warehouse[]>(
      `${FLEET_API}/api/v1/warehouses${centerId ? `?centerId=${encodeURIComponent(centerId)}` : ""}`
    ),
  listTrailers: (warehouseId?: string) =>
    jsonFetch<Trailer[]>(
      `${FLEET_API}/api/v1/trailers${warehouseId ? `?warehouseId=${encodeURIComponent(warehouseId)}` : ""}`
    ),
  listDocks: (warehouseId?: string) =>
    jsonFetch<DockDoor[]>(
      `${FLEET_API}/api/v1/docks${warehouseId ? `?warehouseId=${encodeURIComponent(warehouseId)}` : ""}`
    ),
  checkInTrailer: (payload: {
    trailerCode: string;
    carrier: string;
    direction: TrailerDirection;
    originHub: string;
    destinationHub: string;
    dockDoor?: string;
    warehouseId?: string;
  }) =>
    jsonFetch<Trailer>(`${FLEET_API}/api/v1/trailers`, {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  updateStatus: (id: string, status: TrailerStatus, dockDoor?: string) =>
    jsonFetch<Trailer>(`${FLEET_API}/api/v1/trailers/${id}/status`, {
      method: "PATCH",
      body: JSON.stringify({ status, dockDoor }),
    }),
  getManifest: (trailerId: string) =>
    jsonFetch<ManifestDetails>(`${FLEET_API}/api/v1/trailers/${trailerId}/manifest`),
  addFreight: (
    trailerId: string,
    payload: {
      freightCode?: string;
      sku: string;
      description: string;
      freightType: string;
      quantity: number;
      weightKg: number;
      destinationHub?: string;
      skidCount?: number;
    }
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights`,
      {
        method: "POST",
        body: JSON.stringify(payload),
      }
    ),
  addSkid: (
    trailerId: string,
    freightId: string,
    payload: { weightKg: number; dimensionsCm?: string; stackable?: boolean }
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/skids`,
      {
        method: "POST",
        body: JSON.stringify(payload),
      }
    ),
  unloadFreight: (trailerId: string, freightId: string, operatorId = "DOCK-OP-01") =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/unload`,
      {
        method: "POST",
        body: JSON.stringify({ operatorId }),
      }
    ),
  unloadSkid: (
    trailerId: string,
    freightId: string,
    skidId: string,
    operatorId = "DOCK-OP-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/skids/${skidId}/unload`,
      {
        method: "POST",
        body: JSON.stringify({ operatorId }),
      }
    ),
  loadFreight: (trailerId: string, freightId: string, operatorId = "DOCK-OP-01") =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/load`,
      {
        method: "POST",
        body: JSON.stringify({ operatorId }),
      }
    ),
  loadSkid: (
    trailerId: string,
    freightId: string,
    skidId: string,
    operatorId = "DOCK-OP-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/skids/${skidId}/load`,
      {
        method: "POST",
        body: JSON.stringify({ operatorId }),
      }
    ),
  reportFreightDamaged: (
    trailerId: string,
    freightId: string,
    reason: string,
    operatorId = "DOCK-OP-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/damage`,
      {
        method: "POST",
        body: JSON.stringify({ reason, operatorId }),
      }
    ),
  reportSkidDamaged: (
    trailerId: string,
    freightId: string,
    skidId: string,
    reason: string,
    operatorId = "PKG-HANDLER-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/skids/${skidId}/damage`,
      {
        method: "POST",
        body: JSON.stringify({ reason, operatorId }),
      }
    ),
  remediateFreight: (
    trailerId: string,
    freightId: string,
    action: "REWRAPPED" | "REPALLETIZED",
    handlerId = "PKG-HANDLER-01",
    bayLocation?: string
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/remediate`,
      {
        method: "POST",
        body: JSON.stringify({ action, bayLocation, handlerId }),
      }
    ),
  remediateSkid: (
    trailerId: string,
    freightId: string,
    skidId: string,
    action: "REWRAPPED" | "REPALLETIZED",
    handlerId = "PKG-HANDLER-01",
    bayLocation?: string
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/skids/${skidId}/remediate`,
      {
        method: "POST",
        body: JSON.stringify({ action, bayLocation, handlerId }),
      }
    ),
  bayFreight: (
    trailerId: string,
    freightId: string,
    bayLocation: string,
    handlerId = "PKG-HANDLER-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/bay`,
      {
        method: "POST",
        body: JSON.stringify({ bayLocation, handlerId }),
      }
    ),
  baySkid: (
    trailerId: string,
    freightId: string,
    skidId: string,
    bayLocation: string,
    handlerId = "PKG-HANDLER-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/skids/${skidId}/bay`,
      {
        method: "POST",
        body: JSON.stringify({ bayLocation, handlerId }),
      }
    ),
  recordSkidVariance: (
    trailerId: string,
    freightId: string,
    actualSkidCount: number,
    notes: string,
    handlerId = "PKG-HANDLER-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/osd`,
      {
        method: "POST",
        body: JSON.stringify({ actualSkidCount, notes, handlerId }),
      }
    ),
  getHandlerProductivity: () =>
    jsonFetch<HandlerProductivity[]>(
      `${FLEET_API}/api/v1/analytics/handler-productivity`
    ),
  getDamageReturnAnalytics: () =>
    jsonFetch<DamageReturnAnalytics>(
      `${FLEET_API}/api/v1/analytics/damages-returns`
    ),
  search: (q: string, status?: string) => {
    const params = new URLSearchParams();
    if (q) params.set("q", q);
    if (status) params.set("status", status);
    return jsonFetch<FleetSearchResult>(`${FLEET_API}/api/v1/search?${params.toString()}`);
  },
  returnFreight: (
    trailerId: string,
    freightId: string,
    reason: string,
    operatorId = "PKG-HANDLER-01"
  ) =>
    jsonFetch<ManifestDetails>(
      `${FLEET_API}/api/v1/trailers/${trailerId}/manifest/freights/${freightId}/return`,
      {
        method: "POST",
        body: JSON.stringify({ reason, operatorId }),
      }
    ),
  getOsdOverview: () => jsonFetch<OsdOverview>(`${FLEET_API}/api/v1/osd/claims`),
  createOsdClaim: (payload: {
    freightId: string;
    trailerId?: string;
    claimType: string;
    refundAmountUsd: number;
    notes?: string;
  }) =>
    jsonFetch<OsdClaim>(`${FLEET_API}/api/v1/osd/claims`, {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  transitionOsdClaim: (
    claimId: string,
    payload: {
      targetStage?: OsdClaimStage;
      hubCode?: string;
      trailerCode?: string;
      liableParty?: string;
      refundAmountUsd?: number;
      notes?: string;
      idempotencyKey?: string;
      mode?: ConcurrencyMode;
      incrementScan?: boolean;
    }
  ) =>
    jsonFetch<{ claim: OsdClaim; outcome: string; retries: number; dbLockHoldMs: number }>(
      `${FLEET_API}/api/v1/osd/claims/${claimId}/transition`,
      {
        method: "POST",
        body: JSON.stringify(payload),
      }
    ),
  compensateOsdClaim: (claimId: string, reason: string) =>
    jsonFetch<{ claim: OsdClaim; outcome: string }>(
      `${FLEET_API}/api/v1/osd/claims/${claimId}/compensate`,
      {
        method: "POST",
        body: JSON.stringify({ reason }),
      }
    ),
  simulateKafkaChaos: (claimId: string) =>
    jsonFetch<KafkaChaosReport>(
      `${FLEET_API}/api/v1/osd/claims/${claimId}/simulate-kafka-chaos`,
      { method: "POST" }
    ),
  runConcurrencyBenchmark: (scanBurstSize = 48, refundBurstSize = 16) =>
    jsonFetch<BenchmarkSuiteReport>(`${FLEET_API}/api/v1/osd/benchmark`, {
      method: "POST",
      body: JSON.stringify({ scanBurstSize, refundBurstSize }),
    }),
  runSinglePhaseBenchmark: (
    mode: ConcurrencyMode,
    scanBurstSize = 48,
    refundBurstSize = 16
  ) =>
    jsonFetch<BenchmarkSuiteReport["results"][number]>(
      `${FLEET_API}/api/v1/osd/benchmark/${mode}`,
      {
        method: "POST",
        body: JSON.stringify({ scanBurstSize, refundBurstSize }),
      }
    ),
  getLatestBenchmark: () =>
    jsonFetch<BenchmarkSuiteReport>(`${FLEET_API}/api/v1/osd/benchmark/latest`),
  getOutboxStatus: () => jsonFetch<OutboxStatusResponse>(`${FLEET_API}/api/v1/outbox`),
  flushOutbox: () =>
    jsonFetch<{ relayedCount: number }>(`${FLEET_API}/api/v1/outbox/flush`, {
      method: "POST",
    }),
};

export const parcelApi = {
  listParcels: () => jsonFetch<Parcel[]>(`${PARCEL_API}/api/v1/parcels`),
  intakeParcel: (payload: {
    trackingNumber?: string;
    customerName: string;
    originHub: string;
    destinationHub: string;
    weightKg: number;
    priority: string;
    inboundDockDoor: string;
  }) =>
    jsonFetch<Parcel>(`${PARCEL_API}/api/v1/parcels/intake`, {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  confirmLoad: (id: string, operatorId = "DOCK-OP-01") =>
    jsonFetch<Parcel>(`${PARCEL_API}/api/v1/parcels/${id}/confirm-load`, {
      method: "POST",
      body: JSON.stringify({ operatorId }),
    }),
  cancelCrossDock: (id: string, reason = "Cancelled by operator") =>
    jsonFetch<Parcel>(`${PARCEL_API}/api/v1/parcels/${id}/cancel`, {
      method: "POST",
      body: JSON.stringify({ reason }),
    }),
  getShipment: (trackingNumber: string) =>
    jsonFetch<ShipmentVisibility>(
      `${PARCEL_API}/api/v1/shipments/${encodeURIComponent(trackingNumber)}`
    ),
  getDeliveryAnalytics: () =>
    jsonFetch<DeliveryAnalyticsSummary>(`${PARCEL_API}/api/v1/analytics/delivery`),
  markDelivered: (id: string) =>
    jsonFetch<Parcel>(`${PARCEL_API}/api/v1/parcels/${id}/deliver`, {
      method: "POST",
    }),
  search: (q: string, status?: string) => {
    const params = new URLSearchParams();
    if (q) params.set("q", q);
    if (status) params.set("status", status);
    return jsonFetch<ParcelSearchResult>(`${PARCEL_API}/api/v1/search?${params.toString()}`);
  },
  hubEventsStreamUrl: () => `${PARCEL_API}/api/v1/hub/events/stream`,
  shipmentStreamUrl: (trackingNumber: string) =>
    `${PARCEL_API}/api/v1/shipments/${encodeURIComponent(trackingNumber)}/stream`,
};
