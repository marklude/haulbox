"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Activity,
  AlertTriangle,
  ArrowDownToLine,
  ArrowRightLeft,
  ArrowUpFromLine,
  BarChart3,
  Box,
  Building2,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ClipboardList,
  ExternalLink,
  Layers,
  Package,
  Plus,
  Radio,
  RefreshCw,
  Search,
  ShieldAlert,
  ShieldCheck,
  Truck,
  X,
  XCircle,
} from "lucide-react";
import OsdSagaLab from "@/components/OsdSagaLab";
import {
  FLEET_WS,
  GRAFANA_URL,
  KAFKA_UI_URL,
  TEMPORAL_UI_URL,
  fleetApi,
  parcelApi,
} from "@/lib/api";
import {
  DamageReturnAnalytics,
  DeliveryAnalyticsSummary,
  DistributionCenter,
  DockDoor,
  FleetSearchResult,
  HandlerProductivity,
  ManifestDetails,
  Parcel,
  ParcelSearchResult,
  ShipmentTimelineEvent,
  ShipmentVisibility,
  Trailer,
  TrailerDirection,
  TrailerLiveEvent,
  TrailerStatus,
  Warehouse,
} from "@/lib/types";

type ActiveTab = "yard" | "crossdock" | "tracking" | "analytics" | "osd-lab";

const STATUS_BADGE: Record<string, string> = {
  EN_ROUTE: "bg-slate-800 text-slate-300 border-slate-700",
  ARRIVED: "bg-amber-950/60 text-amber-300 border-amber-700/50",
  DOCKED: "bg-sky-950/60 text-sky-300 border-sky-700/50",
  UNLOADING: "bg-indigo-950/60 text-indigo-300 border-indigo-700/50",
  LOADING: "bg-cyan-950/60 text-cyan-300 border-cyan-700/50",
  EMPTY: "bg-zinc-800/80 text-zinc-200 border-zinc-600/70",
  SEALED: "bg-purple-950/60 text-purple-300 border-purple-700/50",
  DEPARTED: "bg-emerald-950/60 text-emerald-300 border-emerald-700/50",
  RECEIVED: "bg-slate-800 text-slate-200 border-slate-600",
  SORTING: "bg-amber-950/60 text-amber-300 border-amber-700/50",
  CROSS_DOCK_ASSIGNED: "bg-sky-950/60 text-sky-300 border-sky-700/50",
  LOADED_ON_TRAILER: "bg-indigo-950/60 text-indigo-300 border-indigo-700/50",
  DISPATCHED: "bg-emerald-950/60 text-emerald-300 border-emerald-700/50",
  HOLD_NO_CAPACITY: "bg-orange-950/60 text-orange-300 border-orange-700/50",
  CANCELLED: "bg-rose-950/60 text-rose-300 border-rose-700/50",
  OPEN: "bg-slate-800 text-slate-300 border-slate-700",
  IN_PROGRESS: "bg-sky-950/60 text-sky-300 border-sky-700/50",
  COMPLETED: "bg-emerald-950/60 text-emerald-300 border-emerald-700/50",
  DISCREPANCY: "bg-rose-950/70 text-rose-300 border-rose-600/60",
  DAMAGED: "bg-rose-950/70 text-rose-300 border-rose-600/60",
  RETURNED: "bg-amber-950/70 text-amber-300 border-amber-600/60",
  BAYED: "bg-teal-950/70 text-teal-300 border-teal-600/60",
  SHORTAGE: "bg-orange-950/70 text-orange-300 border-orange-500/60",
  OVERAGE: "bg-purple-950/70 text-purple-300 border-purple-500/60",
  MISSING: "bg-rose-950/50 text-rose-300 border-rose-700/50",
  ON_TRAILER: "bg-amber-950/60 text-amber-300 border-amber-700/50",
  STAGED: "bg-sky-950/60 text-sky-300 border-sky-700/50",
  UNLOADED: "bg-emerald-950/60 text-emerald-300 border-emerald-700/50",
  LOADED: "bg-emerald-950/60 text-emerald-300 border-emerald-700/50",
};

function formatTime(iso?: string | null) {
  if (!iso) return "—";
  try {
    return new Date(iso).toLocaleTimeString([], {
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
    });
  } catch {
    return iso;
  }
}

export default function HaulBoxConsole() {
  const [activeTab, setActiveTab] = useState<ActiveTab>("yard");
  const [centers, setCenters] = useState<DistributionCenter[]>([]);
  const [warehouses, setWarehouses] = useState<Warehouse[]>([]);
  const [selectedWarehouseId, setSelectedWarehouseId] = useState<string>("");
  const [trailers, setTrailers] = useState<Trailer[]>([]);
  const [docks, setDocks] = useState<DockDoor[]>([]);
  const [parcels, setParcels] = useState<Parcel[]>([]);
  const [handlerStats, setHandlerStats] = useState<HandlerProductivity[]>([]);
  const [damageStats, setDamageStats] = useState<DamageReturnAnalytics | null>(null);
  const [deliveryStats, setDeliveryStats] = useState<DeliveryAnalyticsSummary | null>(null);
  const [wsConnected, setWsConnected] = useState(false);
  const [sseConnected, setSseConnected] = useState(false);
  const [liveFeed, setLiveFeed] = useState<
    Array<{ id: string; source: "WS" | "SSE"; summary: string; time: string }>
  >([]);
  const [errorBanner, setErrorBanner] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  // Selected Trailer Manifest state
  const [activeManifest, setActiveManifest] = useState<ManifestDetails | null>(null);
  const [manifestError, setManifestError] = useState<string | null>(null);
  const [packageHandlerId, setPackageHandlerId] = useState("PKG-HANDLER-01");
  const [expandedFreightIds, setExpandedFreightIds] = useState<Record<string, boolean>>({});
  const [freightForm, setFreightForm] = useState({
    sku: "",
    description: "",
    freightType: "PALLET",
    quantity: "10",
    weightKg: "250",
    skidCount: "2",
    destinationHub: "HUB-EWR-01",
  });

  // Customer Shipment Visibility state
  const [trackingQuery, setTrackingQuery] = useState("HBX-2026-9001");
  const [shipment, setShipment] = useState<ShipmentVisibility | null>(null);
  const [trackingError, setTrackingError] = useState<string | null>(null);
  const [trackingStreamLive, setTrackingStreamLive] = useState(false);

  // Global Search state
  const [searchQuery, setSearchQuery] = useState("");
  const [searchStatus, setSearchStatus] = useState("");
  const [searching, setSearching] = useState(false);
  const [fleetSearch, setFleetSearch] = useState<FleetSearchResult | null>(null);
  const [parcelSearch, setParcelSearch] = useState<ParcelSearchResult | null>(null);

  // Native <dialog> refs
  const trailerDialogRef = useRef<HTMLDialogElement>(null);
  const parcelDialogRef = useRef<HTMLDialogElement>(null);
  const manifestDialogRef = useRef<HTMLDialogElement>(null);

  // Trailer check-in form state
  const [trailerForm, setTrailerForm] = useState({
    trailerCode: "",
    carrier: "Midwest Freight Lines",
    direction: "OUTBOUND" as TrailerDirection,
    originHub: "HUB-ORD-01",
    destinationHub: "HUB-EWR-01",
    warehouseId: "wh-ord-north",
    dockDoor: "",
  });

  // Parcel intake form state
  const [parcelForm, setParcelForm] = useState({
    trackingNumber: "",
    customerName: "Summit Healthcare Logistics",
    originHub: "HUB-MSP-02",
    destinationHub: "HUB-EWR-01",
    weightKg: "14.5",
    priority: "EXPRESS",
    inboundDockDoor: "IN-01",
  });

  const pushLiveFeed = useCallback((source: "WS" | "SSE", summary: string) => {
    setLiveFeed((prev) =>
      [
        {
          id: `${Date.now()}-${Math.random()}`,
          source,
          summary,
          time: new Date().toLocaleTimeString(),
        },
        ...prev,
      ].slice(0, 12)
    );
  }, []);

  const refreshAll = useCallback(async () => {
    setLoading(true);
    setErrorBanner(null);
    try {
      const [c, w, t, d, p] = await Promise.all([
        fleetApi.listCenters(),
        fleetApi.listWarehouses(),
        fleetApi.listTrailers(),
        fleetApi.listDocks(),
        parcelApi.listParcels(),
      ]);
      setCenters(c);
      setWarehouses(w);
      setTrailers(t);
      setDocks(d);
      setParcels(p);

      // Load analytics opportunistically (safe if services are mid-upgrade)
      Promise.allSettled([
        fleetApi.getHandlerProductivity(),
        fleetApi.getDamageReturnAnalytics(),
        parcelApi.getDeliveryAnalytics(),
      ]).then(([hRes, dmgRes, delRes]) => {
        if (hRes.status === "fulfilled") setHandlerStats(hRes.value);
        if (dmgRes.status === "fulfilled") setDamageStats(dmgRes.value);
        if (delRes.status === "fulfilled") setDeliveryStats(delRes.value);
      });
    } catch (err) {
      setErrorBanner(
        err instanceof Error
          ? `Backend unreachable: ${err.message}. Start services via "docker compose up".`
          : "Unable to reach HaulBox microservices."
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    refreshAll();
  }, [refreshAll]);

  // Debounced Global Search across fleet-service & parcel-hub-service
  useEffect(() => {
    const q = searchQuery.trim();
    if (!q && !searchStatus) {
      setFleetSearch(null);
      setParcelSearch(null);
      return;
    }
    const timer = setTimeout(async () => {
      setSearching(true);
      try {
        const [fRes, pRes] = await Promise.allSettled([
          fleetApi.search(q, searchStatus || undefined),
          parcelApi.search(q, searchStatus || undefined),
        ]);
        setFleetSearch(fRes.status === "fulfilled" ? fRes.value : null);
        setParcelSearch(pRes.status === "fulfilled" ? pRes.value : null);
      } finally {
        setSearching(false);
      }
    }, 220);
    return () => clearTimeout(timer);
  }, [searchQuery, searchStatus]);

  // WebSocket subscription to fleet-service (/ws/yard)
  useEffect(() => {
    let ws: WebSocket | null = null;
    let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
    let cancelled = false;

    const connect = () => {
      if (cancelled) return;
      try {
        ws = new WebSocket(FLEET_WS);
        ws.onopen = () => setWsConnected(true);
        ws.onclose = () => {
          setWsConnected(false);
          if (!cancelled) {
            reconnectTimer = setTimeout(connect, 4000);
          }
        };
        ws.onerror = () => setWsConnected(false);
        ws.onmessage = (evt) => {
          try {
            const payload = JSON.parse(evt.data) as TrailerLiveEvent & {
              type?: string;
            };
            if (payload.type === "CONNECTED" || payload.type === "PONG") return;
            pushLiveFeed(
              "WS",
              `${payload.eventType || "TRAILER"} · ${payload.trailerCode} → ${
                payload.status
              }${payload.dockDoor ? ` (${payload.dockDoor})` : ""}`
            );
            refreshAll();
          } catch {
            // ignore non-JSON frames
          }
        };
      } catch {
        setWsConnected(false);
      }
    };

    connect();
    return () => {
      cancelled = true;
      if (reconnectTimer) clearTimeout(reconnectTimer);
      ws?.close();
    };
  }, [pushLiveFeed, refreshAll]);

  // Global SSE subscription to parcel-hub-service (/api/v1/hub/events/stream)
  useEffect(() => {
    const es = new EventSource(parcelApi.hubEventsStreamUrl());
    es.addEventListener("connected", () => setSseConnected(true));
    es.addEventListener("hub-event", (evt) => {
      try {
        const data = JSON.parse((evt as MessageEvent).data) as ShipmentTimelineEvent;
        pushLiveFeed(
          "SSE",
          `${data.trackingNumber} · ${data.status} — ${data.message}`
        );
        refreshAll();
      } catch {
        // ignore malformed event
      }
    });
    es.onerror = () => setSseConnected(false);
    return () => es.close();
  }, [pushLiveFeed, refreshAll]);

  // Customer Shipment Lookup + dedicated SSE stream
  const lookupShipment = useCallback(async (code: string) => {
    const trimmed = code.trim().toUpperCase();
    if (!trimmed) return;
    setTrackingError(null);
    try {
      const data = await parcelApi.getShipment(trimmed);
      setShipment(data);
    } catch {
      setShipment(null);
      setTrackingError(`No shipment found for tracking number "${trimmed}".`);
    }
  }, []);

  useEffect(() => {
    if (activeTab === "tracking" && trackingQuery) {
      lookupShipment(trackingQuery);
    }
  }, [activeTab, lookupShipment, trackingQuery]);

  useEffect(() => {
    if (activeTab !== "tracking" || !shipment?.parcel.trackingNumber) {
      setTrackingStreamLive(false);
      return;
    }
    const tracking = shipment.parcel.trackingNumber;
    const es = new EventSource(parcelApi.shipmentStreamUrl(tracking));
    es.addEventListener("connected", () => setTrackingStreamLive(true));
    es.addEventListener("shipment-update", (evt) => {
      try {
        const update = JSON.parse((evt as MessageEvent).data) as ShipmentTimelineEvent;
        setShipment((prev) => {
          if (!prev || prev.parcel.trackingNumber !== update.trackingNumber) {
            return prev;
          }
          return {
            parcel: {
              ...prev.parcel,
              status: update.status,
              outboundDockDoor: update.dockDoor || prev.parcel.outboundDockDoor,
              outboundTrailerCode:
                update.trailerCode || prev.parcel.outboundTrailerCode,
            },
            timeline: [update, ...prev.timeline],
          };
        });
      } catch {
        // ignore
      }
    });
    es.onerror = () => setTrackingStreamLive(false);
    return () => es.close();
  }, [activeTab, shipment?.parcel.trackingNumber]);

  const openManifest = async (trailerId: string) => {
    setManifestError(null);
    try {
      const details = await fleetApi.getManifest(trailerId);
      setActiveManifest(details);
      setFreightForm((prev) => ({
        ...prev,
        destinationHub: details.trailer.destinationHub,
      }));
      manifestDialogRef.current?.showModal();
    } catch (err) {
      setErrorBanner(
        err instanceof Error ? err.message : "Failed to load trailer manifest"
      );
    }
  };

  const handleUnloadFreight = async (freightId: string) => {
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.unloadFreight(
        activeManifest.trailer.id,
        freightId,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Unload failed");
    }
  };

  const handleLoadFreight = async (freightId: string) => {
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.loadFreight(
        activeManifest.trailer.id,
        freightId,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Load failed");
    }
  };

  const handleAddFreight = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.addFreight(activeManifest.trailer.id, {
        sku: freightForm.sku,
        description: freightForm.description,
        freightType: freightForm.freightType,
        quantity: Number(freightForm.quantity) || 1,
        weightKg: Number(freightForm.weightKg) || 100,
        skidCount: Number(freightForm.skidCount) || 1,
        destinationHub: freightForm.destinationHub,
      });
      setActiveManifest(updated);
      setFreightForm((prev) => ({ ...prev, sku: "", description: "" }));
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Failed to add freight");
    }
  };

  const handleUnloadSkid = async (freightId: string, skidId: string) => {
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.unloadSkid(
        activeManifest.trailer.id,
        freightId,
        skidId,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Skid unload failed");
    }
  };

  const handleLoadSkid = async (freightId: string, skidId: string) => {
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.loadSkid(
        activeManifest.trailer.id,
        freightId,
        skidId,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Skid load failed");
    }
  };

  const handleAddSkid = async (freightId: string) => {
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.addSkid(activeManifest.trailer.id, freightId, {
        weightKg: 150,
        dimensionsCm: "120x100x140",
        stackable: true,
      });
      setActiveManifest(updated);
      setExpandedFreightIds((prev) => ({ ...prev, [freightId]: true }));
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Failed to add skid");
    }
  };

  const handleReportFreightDamaged = async (freightId: string) => {
    if (!activeManifest) return;
    const reason =
      window.prompt("Describe freight damage:", "Crushed carton / forklift damage") ||
      "Freight damage reported at dock";
    setManifestError(null);
    try {
      const updated = await fleetApi.reportFreightDamaged(
        activeManifest.trailer.id,
        freightId,
        reason,
        "DOCK-OP-01"
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Failed to flag damage");
    }
  };

  const handleReportSkidDamaged = async (freightId: string, skidId: string) => {
    if (!activeManifest) return;
    const reason =
      window.prompt("Describe skid damage:", "Broken pallet / crushed corner") ||
      "Skid damage reported at dock";
    setManifestError(null);
    try {
      const updated = await fleetApi.reportSkidDamaged(
        activeManifest.trailer.id,
        freightId,
        skidId,
        reason,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Failed to flag skid damage");
    }
  };

  const handleRemediateFreight = async (
    freightId: string,
    action: "REWRAPPED" | "REPALLETIZED"
  ) => {
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.remediateFreight(
        activeManifest.trailer.id,
        freightId,
        action,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Remediation failed");
    }
  };

  const handleReturnFreight = async (freightId: string) => {
    if (!activeManifest) return;
    const reason =
      window.prompt("Reason for return to shipper:", "Unrepairable damage — returned to origin") ||
      "Returned to shipper";
    setManifestError(null);
    try {
      const updated = await fleetApi.returnFreight(
        activeManifest.trailer.id,
        freightId,
        reason,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Return failed");
    }
  };

  const handleRemediateSkid = async (
    freightId: string,
    skidId: string,
    action: "REWRAPPED" | "REPALLETIZED"
  ) => {
    if (!activeManifest) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.remediateSkid(
        activeManifest.trailer.id,
        freightId,
        skidId,
        action,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Skid remediation failed");
    }
  };

  const handleBayFreight = async (freightId: string) => {
    if (!activeManifest) return;
    const bay = window.prompt("Assign warehouse staging bay:", "BAY-A1");
    if (!bay) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.bayFreight(
        activeManifest.trailer.id,
        freightId,
        bay,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Failed to bay freight");
    }
  };

  const handleBaySkid = async (freightId: string, skidId: string) => {
    if (!activeManifest) return;
    const bay = window.prompt("Assign warehouse staging bay:", "BAY-A1");
    if (!bay) return;
    setManifestError(null);
    try {
      const updated = await fleetApi.baySkid(
        activeManifest.trailer.id,
        freightId,
        skidId,
        bay,
        packageHandlerId
      );
      setActiveManifest(updated);
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Failed to bay skid");
    }
  };

  const handleRecordOsd = async (freightId: string, expectedSkids: number) => {
    if (!activeManifest) return;
    const input = window.prompt(
      `Manifest expects ${expectedSkids} skid(s). Enter actual physical skids found on trailer:`,
      String(expectedSkids)
    );
    if (input === null) return;
    const actualCount = Number.parseInt(input, 10);
    if (Number.isNaN(actualCount) || actualCount < 0) {
      setManifestError("Please enter a valid non-negative integer for actual skid count.");
      return;
    }
    const notes =
      actualCount !== expectedSkids
        ? window.prompt(
            "OS&D Notes (optional):",
            actualCount < expectedSkids
              ? `Manifest lists ${expectedSkids} skids; only ${actualCount} found on trailer`
              : `Manifest lists ${expectedSkids} skids; ${actualCount} found on trailer (overage)`
          ) || ""
        : "";
    setManifestError(null);
    try {
      const updated = await fleetApi.recordSkidVariance(
        activeManifest.trailer.id,
        freightId,
        actualCount,
        notes,
        packageHandlerId
      );
      setActiveManifest(updated);
      setExpandedFreightIds((prev) => ({ ...prev, [freightId]: true }));
      await refreshAll();
    } catch (err) {
      setManifestError(err instanceof Error ? err.message : "Failed to record OS&D count");
    }
  };

  const handleCheckInTrailer = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await fleetApi.checkInTrailer({
        trailerCode:
          trailerForm.trailerCode.trim() ||
          `HBX-TRL-${Math.floor(1000 + Math.random() * 9000)}`,
        carrier: trailerForm.carrier,
        direction: trailerForm.direction,
        originHub: trailerForm.originHub,
        destinationHub: trailerForm.destinationHub,
        warehouseId: trailerForm.warehouseId || undefined,
        dockDoor: trailerForm.dockDoor || undefined,
      });
      trailerDialogRef.current?.close();
      setTrailerForm((prev) => ({ ...prev, trailerCode: "", dockDoor: "" }));
      await refreshAll();
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : "Failed to check in trailer");
    }
  };

  const handleIntakeParcel = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const created = await parcelApi.intakeParcel({
        trackingNumber: parcelForm.trackingNumber.trim() || undefined,
        customerName: parcelForm.customerName,
        originHub: parcelForm.originHub,
        destinationHub: parcelForm.destinationHub,
        weightKg: Number(parcelForm.weightKg) || 10,
        priority: parcelForm.priority,
        inboundDockDoor: parcelForm.inboundDockDoor,
      });
      parcelDialogRef.current?.close();
      setParcelForm((prev) => ({ ...prev, trackingNumber: "" }));
      setTrackingQuery(created.trackingNumber);
      await refreshAll();
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : "Failed to intake parcel");
    }
  };

  const handleTrailerStatus = async (id: string, status: TrailerStatus) => {
    try {
      await fleetApi.updateStatus(id, status);
      await refreshAll();
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : "Status update failed");
    }
  };

  const handleConfirmLoad = async (parcelId: string) => {
    try {
      await parcelApi.confirmLoad(parcelId, "DOCK-OP-01");
      await refreshAll();
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : "Confirm load failed");
    }
  };

  const handleCancelCrossDock = async (parcelId: string) => {
    try {
      await parcelApi.cancelCrossDock(parcelId, "Cancelled by hub operator");
      await refreshAll();
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : "Cancel failed");
    }
  };

  const warehouseById = Object.fromEntries(warehouses.map((w) => [w.id, w]));

  const visibleDocks = selectedWarehouseId
    ? docks.filter((d) => d.warehouseId === selectedWarehouseId)
    : docks;
  const visibleTrailers = selectedWarehouseId
    ? trailers.filter((t) => t.warehouseId === selectedWarehouseId)
    : trailers;

  const activeInbound = visibleTrailers.filter(
    (t) => t.direction === "INBOUND" && t.status !== "DEPARTED"
  ).length;
  const activeOutbound = visibleTrailers.filter(
    (t) => t.direction === "OUTBOUND" && t.status !== "DEPARTED"
  ).length;
  const occupiedDocks = visibleDocks.filter((d) => d.occupied).length;
  const inCrossDock = parcels.filter((p) =>
    ["RECEIVED", "SORTING", "CROSS_DOCK_ASSIGNED"].includes(p.status)
  ).length;

  const isManifestTrailerDocked = Boolean(
    activeManifest?.trailer.dockDoor &&
      activeManifest?.trailer.warehouseId &&
      ["DOCKED", "UNLOADING", "LOADING", "EMPTY"].includes(activeManifest.trailer.status)
  );

  return (
    <div className="min-h-screen bg-[#090d16] text-slate-100">
      {/* Top Bar */}
      <header className="sticky top-0 z-20 border-b border-slate-800/80 bg-[#090d16]/90 backdrop-blur">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4 px-4 py-3.5 sm:px-6">
          <div className="flex items-center gap-3">
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-sky-500/15 ring-1 ring-sky-500/40">
              <Box className="h-5 w-5 text-sky-400" />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-base font-semibold tracking-tight text-white">
                  HaulBox Hub Control
                </h1>
                <span className="rounded bg-slate-800 px-2 py-0.5 text-[11px] font-medium text-slate-300">
                  {centers.length} Centers · {warehouses.length} Warehouses
                </span>
              </div>
              <p className="text-xs text-slate-400">
                Warehouse, Fleet &amp; Parcel Hub Operations
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2 text-xs">
            <span
              className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 font-medium ${
                wsConnected
                  ? "border-emerald-500/30 bg-emerald-500/10 text-emerald-300"
                  : "border-slate-700 bg-slate-900 text-slate-400"
              }`}
            >
              <Radio className="h-3 w-3" />
              Yard Feed: {wsConnected ? "Live" : "Offline"}
            </span>
            <span
              className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 font-medium ${
                sseConnected
                  ? "border-sky-500/30 bg-sky-500/10 text-sky-300"
                  : "border-slate-700 bg-slate-900 text-slate-400"
              }`}
            >
              <Activity className="h-3 w-3" />
              Hub Feed: {sseConnected ? "Live" : "Offline"}
            </span>
            <a
              href={GRAFANA_URL}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-slate-300 hover:border-slate-500 hover:text-white"
            >
              Grafana <ExternalLink className="h-3 w-3" />
            </a>
            <a
              href={TEMPORAL_UI_URL}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-slate-300 hover:border-slate-500 hover:text-white"
            >
              Temporal UI <ExternalLink className="h-3 w-3" />
            </a>
            <a
              href={KAFKA_UI_URL}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-slate-300 hover:border-slate-500 hover:text-white"
            >
              Kafka UI <ExternalLink className="h-3 w-3" />
            </a>
            <button
              type="button"
              onClick={refreshAll}
              className="inline-flex items-center gap-1 rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-slate-200 hover:bg-slate-800"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
              Sync
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-7xl space-y-6 px-4 py-6 sm:px-6">
        {/* Global Indexed Search Bar */}
        <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-3.5">
          <div className="flex flex-wrap items-center gap-2.5">
            <div className="relative flex-1 min-w-[260px]">
              <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
              <input
                type="search"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Search trailers, BOLs, freights, SKUs, skids/SSCC barcodes, bays, tracking #..."
                className="w-full rounded-lg border border-slate-700 bg-slate-950 py-2 pl-9 pr-8 text-sm text-white placeholder-slate-500 focus:border-sky-500 focus:outline-none"
              />
              {(searchQuery || searchStatus) && (
                <button
                  type="button"
                  onClick={() => {
                    setSearchQuery("");
                    setSearchStatus("");
                  }}
                  className="absolute right-2.5 top-2.5 text-slate-400 hover:text-white"
                  aria-label="Clear search"
                >
                  <X className="h-4 w-4" />
                </button>
              )}
            </div>
            <div className="flex flex-wrap items-center gap-1.5 text-xs">
              {["", "DAMAGED", "SHORTAGE", "OVERAGE", "BAYED", "EMPTY"].map((st) => (
                <button
                  key={st || "ALL"}
                  type="button"
                  onClick={() => setSearchStatus(st)}
                  className={`rounded-md border px-2.5 py-1.5 text-[11px] font-medium transition ${
                    searchStatus === st
                      ? "border-sky-500/60 bg-sky-500/15 text-sky-300"
                      : "border-slate-700 bg-slate-950 text-slate-400 hover:text-slate-200"
                  }`}
                >
                  {st || "All Statuses"}
                </button>
              ))}
            </div>
          </div>

          {(searchQuery.trim() || searchStatus) && (
            <div className="mt-3 border-t border-slate-800 pt-3">
              {searching ? (
                <p className="text-xs text-slate-400">Searching indexed records...</p>
              ) : (
                <div className="space-y-3 text-xs">
                  <div className="flex items-center justify-between text-[11px] text-slate-400">
                    <span>
                      Found{" "}
                      <strong className="text-white">
                        {(fleetSearch?.totalMatches ?? 0) + (parcelSearch?.totalMatches ?? 0)}
                      </strong>{" "}
                      matches across trailers, manifests, freights, skids, and shipments
                    </span>
                  </div>

                  <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
                    {(fleetSearch?.trailers || []).map((t) => (
                      <button
                        key={t.id}
                        type="button"
                        onClick={() => openManifest(t.id)}
                        className="rounded-lg border border-slate-800 bg-slate-950/80 p-2.5 text-left hover:border-sky-500/60"
                      >
                        <div className="flex items-center justify-between">
                          <span className="font-mono font-semibold text-sky-300">
                            Trailer · {t.trailerCode}
                          </span>
                          <span className="rounded bg-slate-800 px-1.5 py-0.5 text-[10px] text-slate-300">
                            {t.status}
                          </span>
                        </div>
                        <p className="mt-1 text-[11px] text-slate-400">
                          {t.carrier} · Dock {t.dockDoor || "YARD"} · {t.originHub} → {t.destinationHub}
                        </p>
                      </button>
                    ))}

                    {(fleetSearch?.manifests || []).map((m) => (
                      <button
                        key={m.id}
                        type="button"
                        onClick={() => openManifest(m.trailerId)}
                        className="rounded-lg border border-slate-800 bg-slate-950/80 p-2.5 text-left hover:border-amber-500/60"
                      >
                        <div className="flex items-center justify-between">
                          <span className="font-mono font-semibold text-amber-300">
                            Manifest · {m.manifestNumber}
                          </span>
                          <span className="rounded bg-slate-800 px-1.5 py-0.5 text-[10px] text-slate-300">
                            {m.status}
                          </span>
                        </div>
                        <p className="mt-1 font-mono text-[11px] text-slate-400">
                          BOL: {m.billOfLading}
                          {m.sealNumber ? ` · Seal: ${m.sealNumber}` : ""}
                        </p>
                      </button>
                    ))}

                    {(fleetSearch?.freights || []).map((f) => (
                      <button
                        key={f.id}
                        type="button"
                        onClick={() => {
                          setExpandedFreightIds((prev) => ({ ...prev, [f.id]: true }));
                          openManifest(f.trailerId);
                        }}
                        className="rounded-lg border border-slate-800 bg-slate-950/80 p-2.5 text-left hover:border-indigo-500/60"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-mono font-semibold text-indigo-300">
                            Freight · {f.freightCode} ({f.sku})
                          </span>
                          <span className="rounded bg-slate-800 px-1.5 py-0.5 text-[10px] text-slate-300">
                            {f.osdStatus && f.osdStatus !== "MATCHED"
                              ? f.osdStatus
                              : f.handlingStatus}
                          </span>
                        </div>
                        <p className="mt-1 truncate text-[11px] text-slate-400">
                          {f.description}
                          {f.bayLocation ? ` · Bay ${f.bayLocation}` : ""}
                        </p>
                      </button>
                    ))}

                    {(fleetSearch?.skids || []).map((s) => (
                      <div
                        key={s.id}
                        className="rounded-lg border border-slate-800 bg-slate-950/80 p-2.5 text-left"
                      >
                        <div className="flex items-center justify-between">
                          <span className="font-mono font-semibold text-cyan-300">
                            Skid · {s.skidNumber}
                          </span>
                          <span className="rounded bg-slate-800 px-1.5 py-0.5 text-[10px] text-slate-300">
                            {s.handlingStatus}
                          </span>
                        </div>
                        <p className="mt-1 font-mono text-[11px] text-slate-400">
                          {s.barcode} · {s.weightKg} kg
                          {s.bayLocation ? ` · ${s.bayLocation}` : ""}
                        </p>
                      </div>
                    ))}

                    {(parcelSearch?.parcels || []).map((p) => (
                      <button
                        key={p.id}
                        type="button"
                        onClick={() => {
                          setTrackingQuery(p.trackingNumber);
                          setActiveTab("tracking");
                          setSearchQuery("");
                          setSearchStatus("");
                        }}
                        className="rounded-lg border border-slate-800 bg-slate-950/80 p-2.5 text-left hover:border-emerald-500/60"
                      >
                        <div className="flex items-center justify-between">
                          <span className="font-mono font-semibold text-emerald-300">
                            Shipment · {p.trackingNumber}
                          </span>
                          <span className="rounded bg-slate-800 px-1.5 py-0.5 text-[10px] text-slate-300">
                            {p.status}
                          </span>
                        </div>
                        <p className="mt-1 text-[11px] text-slate-400">
                          {p.customerName} · {p.originHub} → {p.destinationHub}
                        </p>
                      </button>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}
        </section>

        {errorBanner && (
          <div
            role="alert"
            className="flex items-center justify-between rounded-lg border border-amber-500/40 bg-amber-950/40 px-4 py-3 text-sm text-amber-200"
          >
            <span>{errorBanner}</span>
            <button
              type="button"
              onClick={() => setErrorBanner(null)}
              className="text-amber-300 hover:text-white"
              aria-label="Dismiss alert"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        )}

        {/* KPI Cards */}
        <section className="grid grid-cols-2 gap-4 lg:grid-cols-4">
          <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Active Inbound Trailers</span>
              <Truck className="h-4 w-4 text-sky-400" />
            </div>
            <p className="mt-2 text-2xl font-semibold tabular-nums text-white">
              {activeInbound}
            </p>
            <p className="mt-1 text-xs text-slate-500">Docked for freight unloading</p>
          </div>
          <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Active Outbound Trailers</span>
              <Truck className="h-4 w-4 text-emerald-400" />
            </div>
            <p className="mt-2 text-2xl font-semibold tabular-nums text-white">
              {activeOutbound}
            </p>
            <p className="mt-1 text-xs text-slate-500">Docked for freight loading</p>
          </div>
          <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Dock Door Utilization</span>
              <ShieldCheck className="h-4 w-4 text-indigo-400" />
            </div>
            <p className="mt-2 text-2xl font-semibold tabular-nums text-white">
              {occupiedDocks} / {visibleDocks.length}
            </p>
            <p className="mt-1 text-xs text-slate-500">Live dock door occupancy</p>
          </div>
          <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Parcels in Cross-Dock</span>
              <ArrowRightLeft className="h-4 w-4 text-amber-400" />
            </div>
            <p className="mt-2 text-2xl font-semibold tabular-nums text-white">
              {inCrossDock}
            </p>
            <p className="mt-1 text-xs text-slate-500">
              Active sortation &amp; transfer queue
            </p>
          </div>
        </section>

        {/* Navigation Tabs & Primary Actions */}
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-800 pb-3">
          <nav className="flex gap-2" aria-label="Operations sections">
            {[
              { id: "yard" as const, label: "Warehouses, Docks & Manifests", icon: Truck },
              { id: "crossdock" as const, label: "Cross-Docking Hub", icon: ArrowRightLeft },
              { id: "tracking" as const, label: "Customer Shipment Visibility", icon: Package },
              { id: "analytics" as const, label: "Delivery & Handler Analytics", icon: BarChart3 },
              { id: "osd-lab" as const, label: "OS&D Claims & Refunds", icon: ShieldAlert },
            ].map((tab) => {
              const Icon = tab.icon;
              const isActive = activeTab === tab.id;
              return (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setActiveTab(tab.id)}
                  className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-sm font-medium transition ${
                    isActive
                      ? "bg-sky-500/15 text-sky-300 ring-1 ring-sky-500/40"
                      : "text-slate-400 hover:bg-slate-900 hover:text-slate-200"
                  }`}
                >
                  <Icon className="h-4 w-4" />
                  {tab.label}
                </button>
              );
            })}
          </nav>

          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => trailerDialogRef.current?.showModal()}
              className="inline-flex items-center gap-1.5 rounded-lg bg-slate-800 px-3 py-2 text-xs font-medium text-white hover:bg-slate-700"
            >
              <Plus className="h-3.5 w-3.5" />
              Check-In Trailer
            </button>
            <button
              type="button"
              onClick={() => parcelDialogRef.current?.showModal()}
              className="inline-flex items-center gap-1.5 rounded-lg bg-sky-600 px-3 py-2 text-xs font-medium text-white hover:bg-sky-500"
            >
              <Plus className="h-3.5 w-3.5" />
              Intake Cross-Dock Parcel
            </button>
          </div>
        </div>

        {/* TAB 1: WAREHOUSES, CENTERS, DOCKS & TRAILER MANIFESTS */}
        {activeTab === "yard" && (
          <div className="space-y-6">
            {/* Warehouse & Distribution Center Selector */}
            <section className="rounded-xl border border-slate-800 bg-slate-900/50 p-4">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <Building2 className="h-4 w-4 text-sky-400" />
                  <h2 className="text-sm font-semibold text-slate-200">
                    Warehouses &amp; Distribution Centers
                  </h2>
                </div>
                <span className="text-xs text-slate-400">
                  Every trailer docks inside a warehouse belonging to a regional center
                </span>
              </div>
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => setSelectedWarehouseId("")}
                  className={`rounded-lg border px-3 py-2 text-left text-xs transition ${
                    selectedWarehouseId === ""
                      ? "border-sky-500/60 bg-sky-500/15 text-white"
                      : "border-slate-800 bg-slate-950/60 text-slate-300 hover:border-slate-600"
                  }`}
                >
                  <div className="font-semibold">All Warehouses</div>
                  <div className="text-[11px] text-slate-400">
                    {centers.length} Centers · {docks.length} Docks
                  </div>
                </button>
                {warehouses.map((wh) => (
                  <button
                    key={wh.id}
                    type="button"
                    onClick={() => setSelectedWarehouseId(wh.id)}
                    className={`rounded-lg border px-3 py-2 text-left text-xs transition ${
                      selectedWarehouseId === wh.id
                        ? "border-sky-500/60 bg-sky-500/15 text-white"
                        : "border-slate-800 bg-slate-950/60 text-slate-300 hover:border-slate-600"
                    }`}
                  >
                    <div className="flex items-center gap-1.5 font-semibold">
                      <span className="font-mono text-sky-300">{wh.warehouseCode}</span>
                      <span>· {wh.name}</span>
                    </div>
                    <div className="mt-0.5 text-[11px] text-slate-400">
                      Center: {wh.centerName || wh.centerCode} ({wh.city})
                    </div>
                  </button>
                ))}
              </div>
            </section>

            {/* Dock Doors Grid */}
            <section>
              <h2 className="mb-3 text-sm font-semibold text-slate-200">
                Warehouse Dock Doors
              </h2>
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-7">
                {visibleDocks.map((door) => {
                  const dockedTrailer = trailers.find(
                    (t) => t.id === door.currentTrailerId
                  );
                  const wh = door.warehouseId ? warehouseById[door.warehouseId] : null;
                  return (
                    <div
                      key={door.id}
                      className={`rounded-lg border p-3 ${
                        door.occupied
                          ? "border-sky-500/40 bg-sky-950/25"
                          : "border-slate-800 bg-slate-900/40"
                      }`}
                    >
                      <div className="flex items-center justify-between">
                        <span className="font-mono text-sm font-semibold text-white">
                          {door.doorCode}
                        </span>
                        <span
                          className={`h-2 w-2 rounded-full ${
                            door.occupied ? "bg-sky-400" : "bg-emerald-500"
                          }`}
                        />
                      </div>
                      <p className="mt-1 text-[10px] uppercase tracking-wide text-slate-400">
                        {door.doorType} · {wh ? wh.warehouseCode : "HUB"}
                      </p>
                      <p className="mt-2 truncate font-mono text-xs text-slate-200">
                        {dockedTrailer ? dockedTrailer.trailerCode : "Available"}
                      </p>
                    </div>
                  );
                })}
              </div>
            </section>

            {/* Trailers Table */}
            <section className="overflow-hidden rounded-xl border border-slate-800 bg-slate-900/50">
              <div className="border-b border-slate-800 px-4 py-3">
                <h2 className="text-sm font-semibold text-slate-200">
                  Inbound &amp; Outbound Trailers (Click Manifest to Load/Unload Freights)
                </h2>
              </div>
              <div className="overflow-x-auto">
                <table className="w-full text-left text-sm">
                  <thead className="border-b border-slate-800 bg-slate-950/60 text-xs uppercase text-slate-400">
                    <tr>
                      <th className="px-4 py-3">Trailer</th>
                      <th className="px-4 py-3">Warehouse / Center</th>
                      <th className="px-4 py-3">Direction &amp; Dock</th>
                      <th className="px-4 py-3">Load Capacity</th>
                      <th className="px-4 py-3">Status</th>
                      <th className="px-4 py-3 text-right">Actions</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800/70">
                    {visibleTrailers.map((t) => {
                      const pct = Math.min(
                        100,
                        Math.round((t.parcelCount / Math.max(1, t.maxParcelCapacity)) * 100)
                      );
                      const wh = t.warehouseId ? warehouseById[t.warehouseId] : null;
                      return (
                        <tr key={t.id} className="hover:bg-slate-800/30">
                          <td className="px-4 py-3">
                            <div className="font-mono font-medium text-white">
                              {t.trailerCode}
                            </div>
                            <div className="text-xs text-slate-400">
                              {t.carrier} · {t.originHub} → {t.destinationHub}
                            </div>
                          </td>
                          <td className="px-4 py-3 text-xs">
                            <div className="font-medium text-slate-200">
                              {wh ? wh.name : "Unassigned"}
                            </div>
                            <div className="text-[11px] text-slate-400">
                              {wh?.centerName || wh?.centerCode || "—"}
                            </div>
                          </td>
                          <td className="px-4 py-3">
                            <div className="flex items-center gap-2">
                              <span
                                className={`rounded px-2 py-0.5 text-xs font-medium ${
                                  t.direction === "INBOUND"
                                    ? "bg-indigo-500/15 text-indigo-300"
                                    : "bg-emerald-500/15 text-emerald-300"
                                }`}
                              >
                                {t.direction}
                              </span>
                              <span className="font-mono text-xs text-slate-200">
                                {t.dockDoor || "YARD"}
                              </span>
                            </div>
                          </td>
                          <td className="px-4 py-3">
                            <div className="flex items-center gap-2 text-xs tabular-nums text-slate-300">
                              <span>
                                {t.parcelCount}/{t.maxParcelCapacity} pcs
                              </span>
                              <span className="text-slate-500">
                                ({Math.round(t.currentWeightKg)} kg)
                              </span>
                            </div>
                            <div className="mt-1 h-1.5 w-32 overflow-hidden rounded-full bg-slate-800">
                              <div
                                className="h-full bg-sky-500"
                                style={{ width: `${pct}%` }}
                              />
                            </div>
                          </td>
                          <td className="px-4 py-3">
                            <span
                              className={`inline-flex rounded-full border px-2.5 py-0.5 text-xs font-medium ${
                                STATUS_BADGE[t.status] || "bg-slate-800 text-slate-300"
                              }`}
                            >
                              {t.status}
                            </span>
                          </td>
                          <td className="px-4 py-3 text-right">
                            <div className="inline-flex flex-wrap justify-end gap-1.5">
                              <button
                                type="button"
                                onClick={() => openManifest(t.id)}
                                className="inline-flex items-center gap-1 rounded bg-amber-500/15 px-2.5 py-1 text-xs font-medium text-amber-300 hover:bg-amber-500/30"
                              >
                                <ClipboardList className="h-3.5 w-3.5" />
                                Manifest
                              </button>
                              {t.status === "DOCKED" && (
                                <button
                                  type="button"
                                  onClick={() =>
                                    handleTrailerStatus(
                                      t.id,
                                      t.direction === "INBOUND"
                                        ? "UNLOADING"
                                        : "LOADING"
                                    )
                                  }
                                  className="rounded bg-sky-600/20 px-2.5 py-1 text-xs text-sky-300 hover:bg-sky-600/35"
                                >
                                  {t.direction === "INBOUND"
                                    ? "Start Unload"
                                    : "Start Load"}
                                </button>
                              )}
                              {(t.status === "DOCKED" || t.status === "UNLOADING") && (
                                <button
                                  type="button"
                                  onClick={() => handleTrailerStatus(t.id, "EMPTY")}
                                  className="rounded bg-zinc-700/60 px-2.5 py-1 text-xs text-zinc-200 hover:bg-zinc-600/70"
                                >
                                  Mark Empty
                                </button>
                              )}
                              {(t.status === "LOADING" ||
                                t.status === "UNLOADING") && (
                                <button
                                  type="button"
                                  onClick={() => handleTrailerStatus(t.id, "SEALED")}
                                  className="rounded bg-purple-600/20 px-2.5 py-1 text-xs text-purple-300 hover:bg-purple-600/35"
                                >
                                  Seal
                                </button>
                              )}
                              {t.status !== "DEPARTED" && (
                                <button
                                  type="button"
                                  onClick={() =>
                                    handleTrailerStatus(t.id, "DEPARTED")
                                  }
                                  className="rounded bg-emerald-600/20 px-2.5 py-1 text-xs text-emerald-300 hover:bg-emerald-600/35"
                                >
                                  Depart
                                </button>
                              )}
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </section>
          </div>
        )}

        {/* TAB 2: CROSS-DOCKING HUB */}
        {activeTab === "crossdock" && (
          <section className="overflow-hidden rounded-xl border border-slate-800 bg-slate-900/50">
            <div className="flex items-center justify-between border-b border-slate-800 px-4 py-3">
              <div>
                <h2 className="text-sm font-semibold text-slate-200">
                  Cross-Docking Sortation Queue
                </h2>
                <p className="text-xs text-slate-400">
                  Incoming parcels are automatically routed to outbound trailers and await
                  physical dock load confirmation.
                </p>
              </div>
            </div>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-slate-800 bg-slate-950/60 text-xs uppercase text-slate-400">
                  <tr>
                    <th className="px-4 py-3">Tracking / Customer</th>
                    <th className="px-4 py-3">Route &amp; Weight</th>
                    <th className="px-4 py-3">Cross-Dock Transfer</th>
                    <th className="px-4 py-3">Outbound Trailer</th>
                    <th className="px-4 py-3">Status</th>
                    <th className="px-4 py-3 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70">
                  {parcels.map((p) => (
                    <tr key={p.id} className="hover:bg-slate-800/30">
                      <td className="px-4 py-3">
                        <button
                          type="button"
                          onClick={() => {
                            setTrackingQuery(p.trackingNumber);
                            setActiveTab("tracking");
                          }}
                          className="font-mono font-medium text-sky-400 hover:underline"
                        >
                          {p.trackingNumber}
                        </button>
                        <div className="text-xs text-slate-400">{p.customerName}</div>
                      </td>
                      <td className="px-4 py-3 text-xs">
                        <div className="font-mono text-slate-200">
                          {p.originHub} → {p.destinationHub}
                        </div>
                        <div className="text-slate-400">
                          {p.weightKg} kg · {p.priority}
                        </div>
                      </td>
                      <td className="px-4 py-3 font-mono text-xs text-slate-200">
                        {p.inboundDockDoor || "IN"} → {p.outboundDockDoor || "Pending"}
                      </td>
                      <td className="px-4 py-3 font-mono text-xs text-slate-300">
                        {p.outboundTrailerCode || "Unassigned"}
                      </td>
                      <td className="px-4 py-3">
                        <span
                          className={`inline-flex rounded-full border px-2.5 py-0.5 text-xs font-medium ${
                            STATUS_BADGE[p.status] || "bg-slate-800 text-slate-300"
                          }`}
                        >
                          {p.status}
                        </span>
                      </td>
                      <td className="px-4 py-3 text-right">
                        {p.status === "CROSS_DOCK_ASSIGNED" ? (
                          <div className="inline-flex gap-1.5">
                            <button
                              type="button"
                              onClick={() => handleConfirmLoad(p.id)}
                              className="inline-flex items-center gap-1 rounded bg-emerald-600/20 px-2.5 py-1 text-xs text-emerald-300 hover:bg-emerald-600/35"
                            >
                              <CheckCircle2 className="h-3.5 w-3.5" />
                              Confirm Load
                            </button>
                            <button
                              type="button"
                              onClick={() => handleCancelCrossDock(p.id)}
                              className="inline-flex items-center gap-1 rounded bg-rose-600/20 px-2.5 py-1 text-xs text-rose-300 hover:bg-rose-600/35"
                            >
                              <XCircle className="h-3.5 w-3.5" />
                              Cancel
                            </button>
                          </div>
                        ) : (
                          <span className="font-mono text-[11px] text-slate-500">
                            {p.workflowId || "—"}
                          </span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        )}

        {/* TAB 3: CUSTOMER SHIPMENT VISIBILITY (SSE) */}
        {activeTab === "tracking" && (
          <section className="space-y-4">
            <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-base font-semibold text-white">
                    Customer Shipment Visibility
                  </h2>
                  <p className="text-xs text-slate-400">
                    Real-time shipment milestones and hub scan updates.
                  </p>
                </div>
                {trackingStreamLive && (
                  <span className="inline-flex items-center gap-1.5 rounded-full border border-emerald-500/30 bg-emerald-500/10 px-3 py-1 text-xs text-emerald-300">
                    <span className="h-2 w-2 animate-pulse rounded-full bg-emerald-400" />
                    Live Updates Active
                  </span>
                )}
              </div>

              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  lookupShipment(trackingQuery);
                }}
                className="mt-4 flex flex-wrap gap-2"
              >
                <div className="relative flex-1 min-w-[240px]">
                  <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                  <input
                    type="text"
                    value={trackingQuery}
                    onChange={(e) => setTrackingQuery(e.target.value)}
                    placeholder="Enter tracking number (e.g. HBX-2026-9001)"
                    className="w-full rounded-lg border border-slate-700 bg-slate-950 py-2 pl-9 pr-3 font-mono text-sm text-white placeholder-slate-500 focus:border-sky-500 focus:outline-none"
                  />
                </div>
                <button
                  type="submit"
                  className="rounded-lg bg-sky-600 px-4 py-2 text-sm font-medium text-white hover:bg-sky-500"
                >
                  Track Shipment
                </button>
              </form>

              <div className="mt-3 flex flex-wrap items-center gap-2 text-xs">
                <span className="text-slate-500">Quick demo:</span>
                {["HBX-2026-9001", "HBX-2026-9002", "HBX-2026-9003"].map((sample) => (
                  <button
                    key={sample}
                    type="button"
                    onClick={() => {
                      setTrackingQuery(sample);
                      lookupShipment(sample);
                    }}
                    className="rounded border border-slate-700 bg-slate-950 px-2 py-0.5 font-mono text-slate-300 hover:border-sky-500 hover:text-sky-300"
                  >
                    {sample}
                  </button>
                ))}
              </div>
            </div>

            {trackingError && (
              <div className="rounded-lg border border-rose-500/30 bg-rose-950/30 p-4 text-sm text-rose-200">
                {trackingError}
              </div>
            )}

            {shipment && (
              <div className="grid gap-4 lg:grid-cols-3">
                <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5 space-y-3">
                  <div className="flex items-center justify-between">
                    <span className="font-mono text-lg font-semibold text-white">
                      {shipment.parcel.trackingNumber}
                    </span>
                    <span
                      className={`rounded-full border px-2.5 py-0.5 text-xs font-medium ${
                        STATUS_BADGE[shipment.parcel.status] ||
                        "bg-slate-800 text-slate-300"
                      }`}
                    >
                      {shipment.parcel.status}
                    </span>
                  </div>
                  <dl className="space-y-2 text-xs">
                    <div className="flex justify-between">
                      <dt className="text-slate-400">Customer</dt>
                      <dd className="text-slate-200">{shipment.parcel.customerName}</dd>
                    </div>
                    <div className="flex justify-between">
                      <dt className="text-slate-400">Origin → Destination</dt>
                      <dd className="font-mono text-slate-200">
                        {shipment.parcel.originHub} → {shipment.parcel.destinationHub}
                      </dd>
                    </div>
                    <div className="flex justify-between">
                      <dt className="text-slate-400">Outbound Trailer</dt>
                      <dd className="font-mono text-slate-200">
                        {shipment.parcel.outboundTrailerCode || "Assigning..."}
                      </dd>
                    </div>
                    <div className="flex justify-between">
                      <dt className="text-slate-400">Dock Transfer</dt>
                      <dd className="font-mono text-slate-200">
                        {shipment.parcel.inboundDockDoor || "—"} →{" "}
                        {shipment.parcel.outboundDockDoor || "—"}
                      </dd>
                    </div>
                    <div className="flex justify-between">
                      <dt className="text-slate-400">Est. Departure</dt>
                      <dd className="text-slate-200">
                        {formatTime(shipment.parcel.estimatedDeparture)}
                      </dd>
                    </div>
                  </dl>
                </div>

                <div className="lg:col-span-2 rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                  <h3 className="mb-4 text-sm font-semibold text-slate-200">
                    Real-Time Scan &amp; Hub Event Timeline
                  </h3>
                  <ol className="space-y-4 border-l border-slate-700 pl-4" aria-live="polite">
                    {shipment.timeline.map((evt, idx) => (
                      <li key={evt.id || evt.eventId || idx} className="relative">
                        <span className="absolute -left-[21px] top-1.5 h-2.5 w-2.5 rounded-full bg-sky-400 ring-4 ring-slate-900" />
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-xs font-semibold text-white">
                            {evt.status}
                          </span>
                          <span className="font-mono text-[11px] text-slate-400">
                            {evt.facility}
                            {evt.dockDoor ? ` · Dock ${evt.dockDoor}` : ""}
                            {evt.trailerCode ? ` · ${evt.trailerCode}` : ""}
                          </span>
                          <time className="ml-auto font-mono text-[11px] text-slate-500">
                            {formatTime(evt.occurredAt)}
                          </time>
                        </div>
                        <p className="mt-1 text-xs text-slate-300">{evt.message}</p>
                      </li>
                    ))}
                  </ol>
                </div>
              </div>
            )}
          </section>
        )}

        {/* TAB 4: DELIVERY & PACKAGE HANDLER ANALYTICS */}
        {activeTab === "analytics" && (
          <section className="space-y-6">
            <div className="grid gap-4 md:grid-cols-3">
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <p className="text-xs text-slate-400">Avg Customer Delivery Time</p>
                <p className="mt-2 text-3xl font-semibold tabular-nums text-emerald-400">
                  {deliveryStats ? `${deliveryStats.averageCustomerDeliveryHours} hrs` : "—"}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Across {deliveryStats?.deliveredCount ?? 0} completed deliveries
                </p>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <p className="text-xs text-slate-400">Top Handler Rate (Bills &amp; Handles)</p>
                <p className="mt-2 text-2xl font-semibold tabular-nums text-sky-400">
                  {handlerStats.length > 0
                    ? `${Math.max(...handlerStats.map((h) => h.billsPerHour))} bills/hr · ${Math.max(...handlerStats.map((h) => h.handlesPerHour || 0))} handles/hr`
                    : "—"}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Peak outbound bills &amp; skid handles per hour
                </p>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <p className="text-xs text-slate-400">Fastest Hub City Delivery</p>
                <p className="mt-2 text-3xl font-semibold tabular-nums text-indigo-400">
                  {deliveryStats && deliveryStats.byHubCity.length > 0
                    ? `${deliveryStats.byHubCity[0].city} (${deliveryStats.byHubCity[0].averageDeliveryHours}h)`
                    : "—"}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Intra-hub city transit average
                </p>
              </div>
            </div>

            <div className="grid gap-4 md:grid-cols-3">
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <p className="text-xs text-slate-400">Damages Recorded</p>
                <p className="mt-2 text-3xl font-semibold tabular-nums text-rose-400">
                  {damageStats ? damageStats.totalDamagesRecorded : "—"}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  {damageStats
                    ? `${damageStats.fixedCount} fixed · ${damageStats.returnedCount} returned · ${damageStats.activeDamagedCount} open`
                    : "Total freight damage incidents"}
                </p>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <p className="text-xs text-slate-400">Avg Time to Fix Damage</p>
                <p className="mt-2 text-3xl font-semibold tabular-nums text-amber-400">
                  {damageStats ? `${damageStats.avgFixTimeMinutes} min` : "—"}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Rewrap &amp; repalletize turnaround time
                </p>
              </div>
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <p className="text-xs text-slate-400">Avg Time for Returns</p>
                <p className="mt-2 text-3xl font-semibold tabular-nums text-orange-400">
                  {damageStats ? `${damageStats.avgReturnTimeHours} hrs` : "—"}
                </p>
                <p className="mt-1 text-xs text-slate-500">
                  Average time to process freight returns
                </p>
              </div>
            </div>

            <div className="grid gap-6 lg:grid-cols-2">
              {/* Bills & Bill Handles (Skids) per hour by package handler */}
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <h2 className="text-sm font-semibold text-white">
                  Bills &amp; Bill Handles (Skids) / Hour by Package Handler
                </h2>
                <p className="mt-0.5 text-xs text-slate-400">
                  Tracks both bills loaded per hour and total bill handles (skids) for multi-skid freight.
                </p>
                <div className="mt-4 space-y-3.5">
                  {handlerStats.map((h) => {
                    const maxHandles = Math.max(
                      10,
                      ...handlerStats.map((x) => Math.max(x.billsPerHour, x.handlesPerHour || 0))
                    );
                    const billsPct = Math.min(100, Math.round((h.billsPerHour / maxHandles) * 100));
                    const handlesPct = Math.min(
                      100,
                      Math.round(((h.handlesPerHour || 0) / maxHandles) * 100)
                    );
                    return (
                      <div key={h.handlerId} className="space-y-1.5">
                        <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                          <span className="font-mono font-medium text-slate-200">
                            {h.handlerId}
                          </span>
                          <span className="font-mono text-[11px] text-slate-300">
                            <span className="text-sky-300">{h.billsPerHour} bills/hr</span>
                            {" · "}
                            <span className="text-indigo-300">
                              {h.handlesPerHour ?? 0} handles/hr
                            </span>
                            {" · "}
                            <span className="text-slate-400">
                              {h.billsLoaded} bills / {h.skidsHandled ?? 0} skids (
                              {h.avgSkidsPerBill ?? 0} skids/bill · {h.totalWeightKg} kg)
                            </span>
                          </span>
                        </div>
                        <div className="space-y-1">
                          <div className="h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
                            <div
                              className="h-full bg-sky-500 transition-all"
                              style={{ width: `${billsPct}%` }}
                            />
                          </div>
                          <div className="h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
                            <div
                              className="h-full bg-indigo-400 transition-all"
                              style={{ width: `${handlesPct}%` }}
                            />
                          </div>
                        </div>
                      </div>
                    );
                  })}
                  {handlerStats.length === 0 && (
                    <p className="text-xs text-slate-500">
                      Rebuild fleet-service to enable live handler productivity metrics.
                    </p>
                  )}
                </div>
              </div>

              {/* Average delivery time within hub cities */}
              <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-5">
                <h2 className="text-sm font-semibold text-white">
                  Average Delivery Time Within Hub Cities
                </h2>
                <p className="mt-0.5 text-xs text-slate-400">
                  End-to-end delivery duration broken down by destination hub city.
                </p>
                <div className="mt-4 overflow-x-auto">
                  <table className="w-full text-left text-xs">
                    <thead className="border-b border-slate-800 text-[11px] uppercase text-slate-400">
                      <tr>
                        <th className="py-2">Hub City</th>
                        <th className="py-2">Delivered</th>
                        <th className="py-2">Avg Time</th>
                        <th className="py-2 text-right">Min / Max</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-800/70">
                      {(deliveryStats?.byHubCity || []).map((c) => (
                        <tr key={c.city}>
                          <td className="py-2.5">
                            <div className="font-medium text-white">{c.city}</div>
                            <div className="font-mono text-[10px] text-slate-500">
                              {c.hubCode}
                            </div>
                          </td>
                          <td className="py-2.5 font-mono text-slate-300">
                            {c.deliveredCount} pkgs
                          </td>
                          <td className="py-2.5 font-mono font-semibold text-emerald-300">
                            {c.averageDeliveryHours} hrs
                          </td>
                          <td className="py-2.5 text-right font-mono text-slate-400">
                            {c.minDeliveryHours}h / {c.maxDeliveryHours}h
                          </td>
                        </tr>
                      ))}
                      {(!deliveryStats || deliveryStats.byHubCity.length === 0) && (
                        <tr>
                          <td colSpan={4} className="py-6 text-center text-slate-500">
                            Rebuild parcel-hub-service to load hub city delivery analytics.
                          </td>
                        </tr>
                      )}
                    </tbody>
                  </table>
                </div>
              </div>
            </div>
          </section>
        )}

        {/* TAB 5: OS&D CLAIMS SAGA, OUTBOX & CONCURRENCY BENCHMARK LAB */}
        {activeTab === "osd-lab" && <OsdSagaLab />}

        {/* Live Telemetry Ticker (WebSocket + SSE unified feed) */}
        <section className="rounded-xl border border-slate-800 bg-slate-900/40 p-4">
          <div className="mb-2 flex items-center justify-between">
            <h2 className="text-xs font-semibold uppercase tracking-wider text-slate-400">
              Live Hub Activity Feed
            </h2>
            <span className="text-[11px] text-slate-500">
              {liveFeed.length} recent events
            </span>
          </div>
          {liveFeed.length === 0 ? (
            <p className="text-xs text-slate-500">
              Listening for live trailer dock updates and parcel cross-dock activity...
            </p>
          ) : (
            <ul className="space-y-1.5 font-mono text-xs" aria-live="polite">
              {liveFeed.map((item) => (
                <li
                  key={item.id}
                  className="flex items-center gap-2 text-slate-300"
                >
                  <span
                    className={`rounded px-1.5 py-0.5 text-[10px] font-semibold ${
                      item.source === "WS"
                        ? "bg-emerald-500/15 text-emerald-300"
                        : "bg-sky-500/15 text-sky-300"
                    }`}
                  >
                    {item.source}
                  </span>
                  <span className="text-slate-500">{item.time}</span>
                  <span className="truncate">{item.summary}</span>
                </li>
              ))}
            </ul>
          )}
        </section>
      </main>

      {/* Native <dialog>: Trailer Manifest & Freight Loading / Unloading */}
      <dialog
        ref={manifestDialogRef}
        className="w-full max-w-4xl rounded-xl border border-slate-700 bg-slate-900 p-6 text-slate-100 shadow-2xl"
      >
        {activeManifest && (
          <div className="space-y-5">
            <div className="flex flex-wrap items-start justify-between gap-3 border-b border-slate-800 pb-4">
              <div>
                <div className="flex items-center gap-2">
                  <ClipboardList className="h-5 w-5 text-amber-400" />
                  <h3 className="font-mono text-base font-semibold text-white">
                    {activeManifest.manifest.manifestNumber} ·{" "}
                    {activeManifest.trailer.trailerCode}
                  </h3>
                  <span
                    className={`rounded-full border px-2.5 py-0.5 text-xs font-medium ${
                      STATUS_BADGE[activeManifest.manifest.status] ||
                      "bg-slate-800 text-slate-300"
                    }`}
                  >
                    {activeManifest.manifest.status}
                  </span>
                </div>
                <p className="mt-1 text-xs text-slate-400">
                  BOL: <span className="font-mono text-slate-200">{activeManifest.manifest.billOfLading}</span>
                  {activeManifest.manifest.sealNumber && (
                    <>
                      {" · "}Seal:{" "}
                      <span className="font-mono text-slate-200">
                        {activeManifest.manifest.sealNumber}
                      </span>
                    </>
                  )}
                  {" · "}Warehouse:{" "}
                  <span className="text-sky-300">
                    {activeManifest.warehouse?.name || "Unassigned"}
                  </span>{" "}
                  ({activeManifest.center?.name || "—"}) · Dock:{" "}
                  <span className="font-mono text-white">
                    {activeManifest.trailer.dockDoor || "NOT DOCKED"}
                  </span>
                </p>
              </div>
              <div className="flex items-center gap-3">
                <label className="flex items-center gap-1.5 text-xs text-slate-400">
                  <span>Package Handler:</span>
                  <select
                    value={packageHandlerId}
                    onChange={(e) => setPackageHandlerId(e.target.value)}
                    className="rounded border border-slate-700 bg-slate-950 px-2 py-1 font-mono text-xs text-white"
                  >
                    <option value="PKG-HANDLER-01">PKG-HANDLER-01</option>
                    <option value="PKG-HANDLER-02">PKG-HANDLER-02</option>
                    <option value="PKG-HANDLER-03">PKG-HANDLER-03</option>
                  </select>
                </label>
                <button
                  type="button"
                  onClick={() => manifestDialogRef.current?.close()}
                  className="text-slate-400 hover:text-white"
                  aria-label="Close manifest"
                >
                  <X className="h-5 w-5" />
                </button>
              </div>
            </div>

            {manifestError && (
              <div className="rounded-lg border border-rose-500/40 bg-rose-950/40 px-3 py-2 text-xs text-rose-200">
                {manifestError}
              </div>
            )}

            {!isManifestTrailerDocked && (
              <div className="rounded-lg border border-amber-500/40 bg-amber-950/30 px-3 py-2 text-xs text-amber-200">
                Trailer is currently <strong>{activeManifest.trailer.status}</strong> (Dock:{" "}
                {activeManifest.trailer.dockDoor || "None"}). A trailer must be docked at a
                warehouse dock door to load or unload freights.
              </div>
            )}

            {/* Manifest Progress Bar */}
            <div className="rounded-lg border border-slate-800 bg-slate-950/60 p-3">
              <div className="flex items-center justify-between text-xs">
                <span className="font-medium text-slate-300">
                  {activeManifest.manifest.operationType === "UNLOADING"
                    ? "Inbound Freight Unloading Progress"
                    : "Outbound Freight Loading Progress"}
                </span>
                <span className="font-mono text-slate-200">
                  {activeManifest.manifest.processedPieces} /{" "}
                  {activeManifest.manifest.totalPieces} freights ·{" "}
                  {Math.round(activeManifest.manifest.processedWeightKg)} /{" "}
                  {Math.round(activeManifest.manifest.totalWeightKg)} kg
                </span>
              </div>
              <div className="mt-2 h-2 w-full overflow-hidden rounded-full bg-slate-800">
                <div
                  className="h-full bg-emerald-500 transition-all"
                  style={{
                    width: `${
                      activeManifest.manifest.totalPieces > 0
                        ? Math.round(
                            (activeManifest.manifest.processedPieces /
                              activeManifest.manifest.totalPieces) *
                              100
                          )
                        : 0
                    }%`,
                  }}
                />
              </div>
            </div>

            {/* Freight Items Table */}
            <div className="max-h-72 overflow-y-auto rounded-lg border border-slate-800">
              <table className="w-full text-left text-xs">
                <thead className="sticky top-0 border-b border-slate-800 bg-slate-950 text-[11px] uppercase text-slate-400">
                  <tr>
                    <th className="px-3 py-2.5">Freight / SKU</th>
                    <th className="px-3 py-2.5">Description</th>
                    <th className="px-3 py-2.5">Type</th>
                    <th className="px-3 py-2.5">Qty / Weight</th>
                    <th className="px-3 py-2.5">Status</th>
                    <th className="px-3 py-2.5 text-right">Dock Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70">
                  {activeManifest.freights.map((f) => {
                    const isInbound = activeManifest.trailer.direction === "INBOUND";
                    const canUnload =
                      isInbound && isManifestTrailerDocked && f.handlingStatus !== "UNLOADED";
                    const canLoad =
                      !isInbound &&
                      isManifestTrailerDocked &&
                      f.handlingStatus !== "LOADED" &&
                      f.handlingStatus !== "DAMAGED";
                    const skids = f.skids || [];
                    const isExpanded = Boolean(expandedFreightIds[f.id]);
                    return (
                      <React.Fragment key={f.id}>
                        <tr className="hover:bg-slate-800/30">
                          <td className="px-3 py-2.5 font-mono">
                            <div className="flex items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() =>
                                  setExpandedFreightIds((prev) => ({
                                    ...prev,
                                    [f.id]: !prev[f.id],
                                  }))
                                }
                                className="rounded p-0.5 text-slate-400 hover:bg-slate-800 hover:text-white"
                                aria-label="Toggle skids"
                              >
                                {isExpanded ? (
                                  <ChevronDown className="h-3.5 w-3.5" />
                                ) : (
                                  <ChevronRight className="h-3.5 w-3.5" />
                                )}
                              </button>
                              <div>
                                <div className="font-medium text-white">{f.freightCode}</div>
                                <div className="text-[11px] text-slate-400">{f.sku}</div>
                              </div>
                            </div>
                          </td>
                          <td className="px-3 py-2.5 text-slate-200">
                            <div>{f.description}</div>
                            {f.damageNotes && (
                              <div className="mt-0.5 flex items-center gap-1 text-[11px] text-rose-300">
                                <AlertTriangle className="h-3 w-3 shrink-0" />
                                <span>{f.damageNotes}</span>
                              </div>
                            )}
                            {f.osdStatus && f.osdStatus !== "MATCHED" && (
                              <div className="mt-0.5 flex flex-wrap items-center gap-1.5 text-[11px]">
                                <span
                                  className={`rounded-full border px-2 py-0.5 font-mono text-[10px] font-semibold ${
                                    STATUS_BADGE[f.osdStatus] ||
                                    "bg-orange-950 text-orange-300"
                                  }`}
                                >
                                  {f.osdStatus} (
                                  {(f.actualSkidCount ?? 0) - (f.expectedSkidCount ?? 0) > 0
                                    ? `+${(f.actualSkidCount ?? 0) - (f.expectedSkidCount ?? 0)}`
                                    : (f.actualSkidCount ?? 0) - (f.expectedSkidCount ?? 0)}
                                  ) · Manifest {f.expectedSkidCount} / Found {f.actualSkidCount}
                                </span>
                                {f.osdNotes && (
                                  <span className="text-orange-200/80">{f.osdNotes}</span>
                                )}
                              </div>
                            )}
                            <div className="mt-0.5 flex flex-wrap items-center gap-2 text-[11px] text-slate-500">
                              <span>Dest: {f.destinationHub}</span>
                              {f.bayLocation && (
                                <span className="rounded bg-teal-500/15 px-1.5 py-0.5 font-mono text-[10px] text-teal-300">
                                  Bay: {f.bayLocation}
                                </span>
                              )}
                              {f.remediationAction && (
                                <span className="rounded bg-amber-500/15 px-1.5 py-0.5 font-mono text-[10px] text-amber-300">
                                  {f.remediationAction}
                                </span>
                              )}
                              <button
                                type="button"
                                onClick={() =>
                                  setExpandedFreightIds((prev) => ({
                                    ...prev,
                                    [f.id]: !prev[f.id],
                                  }))
                                }
                                className="inline-flex items-center gap-1 rounded bg-sky-500/10 px-1.5 py-0.5 font-mono text-[10px] text-sky-300 hover:bg-sky-500/20"
                              >
                                <Layers className="h-3 w-3" />
                                {f.processedSkidCount ?? 0}/{f.skidCount ?? skids.length} skids
                              </button>
                            </div>
                          </td>
                          <td className="px-3 py-2.5">
                            <span className="rounded bg-slate-800 px-2 py-0.5 font-mono text-[11px] text-slate-300">
                              {f.freightType}
                            </span>
                          </td>
                          <td className="px-3 py-2.5 font-mono tabular-nums text-slate-300">
                            {f.quantity} units · {f.weightKg} kg
                          </td>
                          <td className="px-3 py-2.5">
                            <span
                              className={`inline-flex rounded-full border px-2 py-0.5 text-[11px] font-medium ${
                                STATUS_BADGE[f.handlingStatus] ||
                                "bg-slate-800 text-slate-300"
                              }`}
                            >
                              {f.handlingStatus}
                            </span>
                          </td>
                          <td className="px-3 py-2.5 text-right">
                            <div className="inline-flex items-center gap-1.5">
                              <button
                                type="button"
                                onClick={() =>
                                  handleRecordOsd(
                                    f.id,
                                    f.expectedSkidCount ?? Math.max(1, skids.length)
                                  )
                                }
                                className="rounded border border-orange-500/40 bg-orange-950/30 px-2 py-1 text-[11px] text-orange-200 hover:bg-orange-950/60"
                                title="Record physical skid count (Overage / Shortage)"
                              >
                                OS&amp;D Count
                              </button>
                              <button
                                type="button"
                                onClick={() => handleAddSkid(f.id)}
                                className="rounded border border-slate-700 bg-slate-900 px-2 py-1 text-[11px] text-slate-300 hover:border-sky-500 hover:text-white"
                                title="Add another skid to this freight"
                              >
                                + Skid
                              </button>
                              {f.handlingStatus === "DAMAGED" ? (
                                <>
                                  <button
                                    type="button"
                                    onClick={() => handleRemediateFreight(f.id, "REWRAPPED")}
                                    className="rounded bg-amber-500/20 px-2 py-1 text-[11px] font-medium text-amber-200 hover:bg-amber-500/35"
                                  >
                                    Rewrap
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleRemediateFreight(f.id, "REPALLETIZED")}
                                    className="rounded bg-amber-500/20 px-2 py-1 text-[11px] font-medium text-amber-200 hover:bg-amber-500/35"
                                  >
                                    Repalletize
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => handleReturnFreight(f.id)}
                                    className="rounded bg-orange-600/25 px-2 py-1 text-[11px] font-medium text-orange-200 hover:bg-orange-600/40"
                                  >
                                    Return
                                  </button>
                                </>
                              ) : (
                                <>
                                  <button
                                    type="button"
                                    onClick={() => handleReportFreightDamaged(f.id)}
                                    className="inline-flex items-center gap-1 rounded bg-rose-600/20 px-2 py-1 text-[11px] text-rose-300 hover:bg-rose-600/35"
                                    title="Report freight as damaged"
                                  >
                                    <AlertTriangle className="h-3 w-3" />
                                    Damaged
                                  </button>
                                  {f.handlingStatus !== "LOADED" && (
                                    <button
                                      type="button"
                                      onClick={() => handleBayFreight(f.id)}
                                      className="rounded bg-teal-600/20 px-2 py-1 text-[11px] text-teal-200 hover:bg-teal-600/35"
                                      title="Bay freight in warehouse for later loading"
                                    >
                                      Bay
                                    </button>
                                  )}
                                </>
                              )}
                              {isInbound ? (
                                f.handlingStatus === "UNLOADED" ? (
                                  <span className="text-[11px] text-emerald-400">
                                    Unloaded by {f.scannedBy || "OP"}
                                  </span>
                                ) : (
                                  <button
                                    type="button"
                                    disabled={!canUnload}
                                    onClick={() => handleUnloadFreight(f.id)}
                                    className="inline-flex items-center gap-1 rounded bg-indigo-600/25 px-2.5 py-1 text-xs font-medium text-indigo-200 hover:bg-indigo-600/40 disabled:cursor-not-allowed disabled:opacity-40"
                                  >
                                    <ArrowDownToLine className="h-3.5 w-3.5" />
                                    Unload All
                                  </button>
                                )
                              ) : f.handlingStatus === "LOADED" ? (
                                <span className="text-[11px] text-emerald-400">
                                  Loaded by {f.scannedBy || "OP"}
                                </span>
                              ) : (
                                <button
                                  type="button"
                                  disabled={!canLoad}
                                  onClick={() => handleLoadFreight(f.id)}
                                  className="inline-flex items-center gap-1 rounded bg-emerald-600/25 px-2.5 py-1 text-xs font-medium text-emerald-200 hover:bg-emerald-600/40 disabled:cursor-not-allowed disabled:opacity-40"
                                >
                                  <ArrowUpFromLine className="h-3.5 w-3.5" />
                                  Load All
                                </button>
                              )}
                            </div>
                          </td>
                        </tr>
                        {isExpanded && (
                          <tr className="bg-slate-950/70">
                            <td colSpan={6} className="px-6 py-2.5">
                              <div className="space-y-1.5">
                                <div className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
                                  Skids ({skids.length})
                                </div>
                                {skids.length === 0 ? (
                                  <div className="text-[11px] text-slate-500">
                                    No skids recorded for this freight yet. Click &ldquo;+ Skid&rdquo; to add one.
                                  </div>
                                ) : (
                                  <div className="grid gap-1.5">
                                    {skids.map((skid) => {
                                      const skidCanUnload =
                                        isInbound &&
                                        isManifestTrailerDocked &&
                                        skid.handlingStatus !== "UNLOADED" &&
                                        skid.handlingStatus !== "MISSING";
                                      const skidCanLoad =
                                        !isInbound &&
                                        isManifestTrailerDocked &&
                                        skid.handlingStatus !== "LOADED" &&
                                        skid.handlingStatus !== "DAMAGED";
                                      return (
                                        <div
                                          key={skid.id}
                                          className="flex flex-wrap items-center justify-between gap-2 rounded border border-slate-800 bg-slate-900/70 px-3 py-1.5 text-[11px]"
                                        >
                                          <div className="flex flex-wrap items-center gap-3 font-mono">
                                            <span className="font-semibold text-sky-300">
                                              {skid.skidNumber}
                                            </span>
                                            <span className="text-slate-400">
                                              {skid.barcode}
                                            </span>
                                            <span className="text-slate-300">
                                              {skid.weightKg} kg · {skid.dimensionsCm} cm
                                            </span>
                                            <span className="text-slate-500">
                                              {skid.stackable ? "Stackable" : "Non-stackable"}
                                            </span>
                                          </div>
                                          <div className="flex flex-wrap items-center gap-2">
                                            {skid.bayLocation && (
                                              <span className="rounded bg-teal-500/15 px-1.5 py-0.5 font-mono text-[10px] text-teal-300">
                                                {skid.bayLocation}
                                              </span>
                                            )}
                                            {skid.remediationAction && (
                                              <span className="rounded bg-amber-500/15 px-1.5 py-0.5 font-mono text-[10px] text-amber-300">
                                                {skid.remediationAction}
                                              </span>
                                            )}
                                            {skid.damageNotes && (
                                              <span className="text-[10px] text-rose-300">
                                                {skid.damageNotes}
                                              </span>
                                            )}
                                            <span
                                              className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${
                                                STATUS_BADGE[skid.handlingStatus] ||
                                                "bg-slate-800 text-slate-300"
                                              }`}
                                            >
                                              {skid.handlingStatus}
                                            </span>
                                            {skid.handlingStatus === "DAMAGED" ? (
                                              <>
                                                <button
                                                  type="button"
                                                  onClick={() =>
                                                    handleRemediateSkid(f.id, skid.id, "REWRAPPED")
                                                  }
                                                  className="rounded bg-amber-500/20 px-2 py-0.5 text-[11px] text-amber-200 hover:bg-amber-500/35"
                                                >
                                                  Rewrap
                                                </button>
                                                <button
                                                  type="button"
                                                  onClick={() =>
                                                    handleRemediateSkid(f.id, skid.id, "REPALLETIZED")
                                                  }
                                                  className="rounded bg-amber-500/20 px-2 py-0.5 text-[11px] text-amber-200 hover:bg-amber-500/35"
                                                >
                                                  Repalletize
                                                </button>
                                              </>
                                            ) : (
                                              <>
                                                <button
                                                  type="button"
                                                  onClick={() =>
                                                    handleReportSkidDamaged(f.id, skid.id)
                                                  }
                                                  className="rounded bg-rose-600/20 px-2 py-0.5 text-[11px] text-rose-300 hover:bg-rose-600/35"
                                                >
                                                  Damaged
                                                </button>
                                                {skid.handlingStatus !== "LOADED" && (
                                                  <button
                                                    type="button"
                                                    onClick={() => handleBaySkid(f.id, skid.id)}
                                                    className="rounded bg-teal-600/20 px-2 py-0.5 text-[11px] text-teal-200 hover:bg-teal-600/35"
                                                  >
                                                    Bay
                                                  </button>
                                                )}
                                              </>
                                            )}
                                            {isInbound ? (
                                              skid.handlingStatus !== "UNLOADED" && (
                                                <button
                                                  type="button"
                                                  disabled={!skidCanUnload}
                                                  onClick={() =>
                                                    handleUnloadSkid(f.id, skid.id)
                                                  }
                                                  className="rounded bg-indigo-600/25 px-2 py-0.5 text-[11px] text-indigo-200 hover:bg-indigo-600/40 disabled:opacity-40"
                                                >
                                                  Unload Skid
                                                </button>
                                              )
                                            ) : (
                                              skid.handlingStatus !== "LOADED" && (
                                                <button
                                                  type="button"
                                                  disabled={!skidCanLoad}
                                                  onClick={() =>
                                                    handleLoadSkid(f.id, skid.id)
                                                  }
                                                  className="rounded bg-emerald-600/25 px-2 py-0.5 text-[11px] text-emerald-200 hover:bg-emerald-600/40 disabled:opacity-40"
                                                >
                                                  Load Skid
                                                </button>
                                              )
                                            )}
                                          </div>
                                        </div>
                                      );
                                    })}
                                  </div>
                                )}
                              </div>
                            </td>
                          </tr>
                        )}
                      </React.Fragment>
                    );
                  })}
                  {activeManifest.freights.length === 0 && (
                    <tr>
                      <td colSpan={6} className="px-3 py-6 text-center text-slate-500">
                        No freight items on this manifest yet. Add freight below.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>

            {/* Add Freight to Manifest Form */}
            <form
              onSubmit={handleAddFreight}
              className="rounded-lg border border-slate-800 bg-slate-950/60 p-3"
            >
              <div className="mb-2 text-xs font-semibold text-slate-300">
                Add Freight to Manifest
              </div>
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-6">
                <input
                  type="text"
                  required
                  placeholder="SKU (e.g. IND-402)"
                  value={freightForm.sku}
                  onChange={(e) =>
                    setFreightForm({ ...freightForm, sku: e.target.value })
                  }
                  className="rounded border border-slate-700 bg-slate-900 px-2.5 py-1.5 font-mono text-xs text-white"
                />
                <input
                  type="text"
                  required
                  placeholder="Freight description"
                  value={freightForm.description}
                  onChange={(e) =>
                    setFreightForm({ ...freightForm, description: e.target.value })
                  }
                  className="col-span-2 rounded border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs text-white"
                />
                <select
                  value={freightForm.freightType}
                  onChange={(e) =>
                    setFreightForm({ ...freightForm, freightType: e.target.value })
                  }
                  className="rounded border border-slate-700 bg-slate-900 px-2 py-1.5 text-xs text-white"
                >
                  <option value="PALLET">PALLET</option>
                  <option value="CRATE">CRATE</option>
                  <option value="CARTON">CARTON</option>
                  <option value="COLD_CHAIN">COLD_CHAIN</option>
                  <option value="HAZMAT">HAZMAT</option>
                </select>
                <div className="flex gap-1">
                  <input
                    type="number"
                    min="1"
                    max="20"
                    required
                    placeholder="Skids"
                    title="Number of skids"
                    value={freightForm.skidCount}
                    onChange={(e) =>
                      setFreightForm({ ...freightForm, skidCount: e.target.value })
                    }
                    className="w-1/2 rounded border border-slate-700 bg-slate-900 px-2 py-1.5 font-mono text-xs text-white"
                  />
                  <input
                    type="number"
                    min="1"
                    step="0.5"
                    required
                    placeholder="kg"
                    title="Total freight weight (kg)"
                    value={freightForm.weightKg}
                    onChange={(e) =>
                      setFreightForm({ ...freightForm, weightKg: e.target.value })
                    }
                    className="w-1/2 rounded border border-slate-700 bg-slate-900 px-2 py-1.5 font-mono text-xs text-white"
                  />
                </div>
                <button
                  type="submit"
                  className="inline-flex items-center justify-center gap-1 rounded bg-sky-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-sky-500"
                >
                  <Plus className="h-3.5 w-3.5" />
                  Add
                </button>
              </div>
            </form>
          </div>
        )}
      </dialog>

      {/* Native <dialog>: Check-In Trailer */}
      <dialog
        ref={trailerDialogRef}
        className="w-full max-w-md rounded-xl border border-slate-700 bg-slate-900 p-6 text-slate-100 shadow-2xl"
      >
        <div className="mb-4 flex items-center justify-between">
          <h3 className="text-base font-semibold text-white">Check-In Trailer</h3>
          <button
            type="button"
            onClick={() => trailerDialogRef.current?.close()}
            className="text-slate-400 hover:text-white"
            aria-label="Close modal"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <form onSubmit={handleCheckInTrailer} className="space-y-3 text-sm">
          <div>
            <label className="mb-1 block text-xs text-slate-400">
              Warehouse (Distribution Center)
            </label>
            <select
              value={trailerForm.warehouseId}
              onChange={(e) =>
                setTrailerForm({ ...trailerForm, warehouseId: e.target.value })
              }
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-white"
            >
              {warehouses.map((wh) => (
                <option key={wh.id} value={wh.id}>
                  {wh.warehouseCode} — {wh.name} ({wh.centerCode})
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Trailer Code</label>
            <input
              type="text"
              placeholder="HBX-TRL-8820 (auto if blank)"
              value={trailerForm.trailerCode}
              onChange={(e) =>
                setTrailerForm({ ...trailerForm, trailerCode: e.target.value })
              }
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Carrier</label>
            <input
              type="text"
              required
              value={trailerForm.carrier}
              onChange={(e) =>
                setTrailerForm({ ...trailerForm, carrier: e.target.value })
              }
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-white"
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs text-slate-400">Direction</label>
              <select
                value={trailerForm.direction}
                onChange={(e) =>
                  setTrailerForm({
                    ...trailerForm,
                    direction: e.target.value as TrailerDirection,
                  })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-white"
              >
                <option value="INBOUND">INBOUND (Unload)</option>
                <option value="OUTBOUND">OUTBOUND (Load)</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">
                Dock Door (Optional)
              </label>
              <input
                type="text"
                placeholder="Auto-assign"
                value={trailerForm.dockDoor}
                onChange={(e) =>
                  setTrailerForm({ ...trailerForm, dockDoor: e.target.value })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs text-slate-400">Origin Hub</label>
              <input
                type="text"
                required
                value={trailerForm.originHub}
                onChange={(e) =>
                  setTrailerForm({ ...trailerForm, originHub: e.target.value })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">
                Destination Hub
              </label>
              <input
                type="text"
                required
                value={trailerForm.destinationHub}
                onChange={(e) =>
                  setTrailerForm({
                    ...trailerForm,
                    destinationHub: e.target.value,
                  })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
              />
            </div>
          </div>
          <div className="mt-4 flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => trailerDialogRef.current?.close()}
              className="rounded-lg border border-slate-700 px-3.5 py-2 text-xs text-slate-300 hover:bg-slate-800"
            >
              Cancel
            </button>
            <button
              type="submit"
              className="rounded-lg bg-sky-600 px-4 py-2 text-xs font-medium text-white hover:bg-sky-500"
            >
              Check-In Trailer
            </button>
          </div>
        </form>
      </dialog>

      {/* Native <dialog>: Intake Cross-Dock Parcel */}
      <dialog
        ref={parcelDialogRef}
        className="w-full max-w-md rounded-xl border border-slate-700 bg-slate-900 p-6 text-slate-100 shadow-2xl"
      >
        <div className="mb-4 flex items-center justify-between">
          <h3 className="text-base font-semibold text-white">
            Intake Cross-Dock Parcel
          </h3>
          <button
            type="button"
            onClick={() => parcelDialogRef.current?.close()}
            className="text-slate-400 hover:text-white"
            aria-label="Close modal"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <form onSubmit={handleIntakeParcel} className="space-y-3 text-sm">
          <div>
            <label className="mb-1 block text-xs text-slate-400">
              Tracking Number (Optional)
            </label>
            <input
              type="text"
              placeholder="Auto-generated HBX-2026-..."
              value={parcelForm.trackingNumber}
              onChange={(e) =>
                setParcelForm({ ...parcelForm, trackingNumber: e.target.value })
              }
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs text-slate-400">Customer Name</label>
            <input
              type="text"
              required
              value={parcelForm.customerName}
              onChange={(e) =>
                setParcelForm({ ...parcelForm, customerName: e.target.value })
              }
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-white"
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs text-slate-400">
                Destination Hub
              </label>
              <select
                value={parcelForm.destinationHub}
                onChange={(e) =>
                  setParcelForm({ ...parcelForm, destinationHub: e.target.value })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
              >
                <option value="HUB-EWR-01">HUB-EWR-01 (Newark)</option>
                <option value="HUB-DFW-01">HUB-DFW-01 (Dallas)</option>
                <option value="HUB-LAX-01">HUB-LAX-01 (Los Angeles)</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">Weight (kg)</label>
              <input
                type="number"
                step="0.1"
                min="0.1"
                required
                value={parcelForm.weightKg}
                onChange={(e) =>
                  setParcelForm({ ...parcelForm, weightKg: e.target.value })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
              />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-xs text-slate-400">
                Inbound Dock Door
              </label>
              <select
                value={parcelForm.inboundDockDoor}
                onChange={(e) =>
                  setParcelForm({ ...parcelForm, inboundDockDoor: e.target.value })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-white"
              >
                <option value="IN-01">IN-01</option>
                <option value="IN-02">IN-02</option>
                <option value="IN-03">IN-03</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs text-slate-400">Priority</label>
              <select
                value={parcelForm.priority}
                onChange={(e) =>
                  setParcelForm({ ...parcelForm, priority: e.target.value })
                }
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-white"
              >
                <option value="EXPRESS">EXPRESS</option>
                <option value="PRIORITY">PRIORITY</option>
                <option value="STANDARD">STANDARD</option>
              </select>
            </div>
          </div>
          <div className="mt-4 flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => parcelDialogRef.current?.close()}
              className="rounded-lg border border-slate-700 px-3.5 py-2 text-xs text-slate-300 hover:bg-slate-800"
            >
              Cancel
            </button>
            <button
              type="submit"
              className="rounded-lg bg-sky-600 px-4 py-2 text-xs font-medium text-white hover:bg-sky-500"
            >
              Start Cross-Dock Workflow
            </button>
          </div>
        </form>
      </dialog>
    </div>
  );
}
