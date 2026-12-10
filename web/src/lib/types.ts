export type TrailerDirection = "INBOUND" | "OUTBOUND";

export type TrailerStatus =
  | "EN_ROUTE"
  | "ARRIVED"
  | "DOCKED"
  | "UNLOADING"
  | "LOADING"
  | "EMPTY"
  | "SEALED"
  | "DEPARTED";

export interface DistributionCenter {
  id: string;
  centerCode: string;
  name: string;
  region: string;
  city: string;
  state: string;
}

export interface Warehouse {
  id: string;
  warehouseCode: string;
  name: string;
  centerId: string;
  centerCode: string | null;
  centerName: string | null;
  city: string;
  maxDockDoors: number;
}

export interface TrailerManifest {
  id: string;
  manifestNumber: string;
  trailerId: string;
  warehouseId: string;
  operationType: "UNLOADING" | "LOADING";
  status: string;
  billOfLading: string;
  sealNumber: string | null;
  totalPieces: number;
  processedPieces: number;
  totalWeightKg: number;
  processedWeightKg: number;
}

export interface FreightSkid {
  id: string;
  freightId: string;
  skidNumber: string;
  barcode: string;
  weightKg: number;
  dimensionsCm: string;
  stackable: boolean;
  handlingStatus: string;
  damageNotes?: string | null;
  bayLocation?: string | null;
  remediationAction?: string | null;
  expectedSkidCount?: number;
  actualSkidCount?: number;
  osdStatus?: "MATCHED" | "SHORTAGE" | "OVERAGE" | string;
  osdNotes?: string | null;
  scannedBy: string | null;
  scannedAt: string | null;
}

export interface FreightItem {
  id: string;
  manifestId: string;
  trailerId: string;
  freightCode: string;
  sku: string;
  description: string;
  freightType: string;
  quantity: number;
  weightKg: number;
  destinationHub: string;
  handlingStatus: string;
  damageNotes?: string | null;
  bayLocation?: string | null;
  remediationAction?: string | null;
  expectedSkidCount?: number;
  actualSkidCount?: number;
  osdStatus?: "MATCHED" | "SHORTAGE" | "OVERAGE" | string;
  osdNotes?: string | null;
  scannedBy: string | null;
  scannedAt: string | null;
  skidCount?: number;
  processedSkidCount?: number;
  skids?: FreightSkid[];
}

export interface ManifestDetails {
  trailer: Trailer;
  warehouse: Warehouse | null;
  center: DistributionCenter | null;
  manifest: TrailerManifest;
  freights: FreightItem[];
}

export interface Trailer {
  id: string;
  trailerCode: string;
  carrier: string;
  direction: TrailerDirection;
  status: TrailerStatus;
  dockDoor: string | null;
  warehouseId: string | null;
  originHub: string;
  destinationHub: string;
  parcelCount: number;
  maxParcelCapacity: number;
  currentWeightKg: number;
  maxWeightKg: number;
  scheduledArrival: string | null;
  estimatedDeparture: string | null;
  updatedAt: string;
}

export interface DockDoor {
  id: string;
  doorCode: string;
  doorType: string;
  occupied: boolean;
  currentTrailerId: string | null;
  warehouseId: string | null;
  updatedAt: string;
}

export interface Parcel {
  id: string;
  trackingNumber: string;
  customerName: string;
  originHub: string;
  destinationHub: string;
  weightKg: number;
  priority: string;
  status: string;
  inboundDockDoor: string | null;
  outboundDockDoor: string | null;
  outboundTrailerId: string | null;
  outboundTrailerCode: string | null;
  workflowId: string | null;
  estimatedDeparture: string | null;
  updatedAt: string;
}

export interface ShipmentTimelineEvent {
  id?: string;
  eventId?: string;
  trackingNumber: string;
  status: string;
  facility: string;
  dockDoor: string | null;
  trailerCode: string | null;
  message: string;
  occurredAt: string;
}

export interface ShipmentVisibility {
  parcel: Parcel;
  timeline: ShipmentTimelineEvent[];
}

export interface HandlerProductivity {
  handlerId: string;
  billsLoaded: number;
  skidsHandled: number;
  totalUnitsLoaded: number;
  totalWeightKg: number;
  billsPerHour: number;
  handlesPerHour: number;
  avgSkidsPerBill: number;
}

export interface DamageReturnAnalytics {
  totalDamagesRecorded: number;
  activeDamagedCount: number;
  fixedCount: number;
  returnedCount: number;
  avgFixTimeMinutes: number;
  avgReturnTimeHours: number;
}

export interface HubCityDeliveryStats {
  city: string;
  hubCode: string;
  deliveredCount: number;
  averageDeliveryHours: number;
  minDeliveryHours: number;
  maxDeliveryHours: number;
}

export interface DeliveryAnalyticsSummary {
  deliveredCount: number;
  averageCustomerDeliveryHours: number;
  byHubCity: HubCityDeliveryStats[];
}

export interface FleetSearchResult {
  query: string;
  totalMatches: number;
  trailers: Trailer[];
  manifests: TrailerManifest[];
  freights: FreightItem[];
  skids: FreightSkid[];
  warehouses: Warehouse[];
}

export interface ParcelSearchResult {
  query: string;
  totalMatches: number;
  parcels: Parcel[];
}

export type OsdClaimStage =
  | "INTAKE"
  | "HUB_ATTRIBUTION"
  | "LIABILITY_RESOLVED"
  | "REFUND_DISPATCHED"
  | "REPLACEMENT_DISPATCHED"
  | "COMPENSATED";

export type ConcurrencyMode =
  | "UNSAFE_NO_LOCK"
  | "PESSIMISTIC_LOCK"
  | "OPTIMISTIC_OUTBOX"
  | "KAFKA_PARTITIONED_SAGA";

export interface OsdClaim {
  id: string;
  freightId: string;
  trailerId: string | null;
  claimType: string;
  sagaStage: OsdClaimStage;
  stageRank: number;
  attributedHub: string | null;
  attributedTrailerCode: string | null;
  liableParty: string | null;
  scanCount: number;
  refundAmountUsd: number;
  refundIssued: boolean;
  notes: string | null;
  version: number;
  updatedAt: string;
}

export interface RefundLedgerEntry {
  id: string;
  claimId: string;
  freightId: string;
  idempotencyKey: string | null;
  payoutType: string;
  amountUsd: number;
  status: string;
  createdAt: string;
}

export interface IdempotencyKeyRecord {
  idempotencyKey: string;
  freightId: string;
  eventType: string;
  outcomeStatus: string;
  createdAt: string;
}

export interface OsdOverview {
  claims: OsdClaim[];
  ledger: RefundLedgerEntry[];
  idempotencyKeys: IdempotencyKeyRecord[];
}

export interface OutboxEventRecord {
  id: string;
  aggregateType: string;
  aggregateId: string;
  topic: string;
  partitionKey: string;
  eventType: string;
  status: string;
  retryCount: number;
  lastError: string | null;
  createdAt: string;
  publishedAt: string | null;
}

export interface OutboxStatusResponse {
  pendingCount: number;
  publishedCount: number;
  failedCount: number;
  kafkaEnabled: boolean;
  recentEvents: OutboxEventRecord[];
  kafkaTopology: {
    topics: string[];
    partitionsPerTopic: number;
    partitionKey: string;
    producerIdempotence: boolean;
    producerAcks: string;
    consumerAckMode: string;
    consumerConcurrency: number;
    deadLetterTopic: string;
  };
}

export interface CandidateBenchmarkResult {
  mode: ConcurrencyMode | string;
  expectedScans: number;
  actualScans: number;
  lostUpdates: number;
  refundAttempts: number;
  refundLedgerEntries: number;
  duplicateRefunds: number;
  optimisticRetries: number;
  idempotencyHits: number;
  errors: number;
  p50LatencyMs: number;
  p95LatencyMs: number;
  p99LatencyMs: number;
  avgLockHoldMs: number;
  maxLockHoldMs: number;
  throughputRps: number;
  dataSafe: boolean;
  p99WithinSla?: boolean;
  lockHoldWithinSla?: boolean;
  passedSla: boolean;
  benchmarkScore?: number;
  benchmarkGrade?: string;
}

export interface BenchmarkSuiteReport {
  scanBurstSize: number;
  refundBurstSize: number;
  p99SlaMs: number;
  lockHoldSlaMs: number;
  recommendedWinner: string;
  executedAt?: string | null;
  results: CandidateBenchmarkResult[];
}

export interface KafkaChaosReport {
  claimId: string;
  freightId: string;
  stageBefore: string;
  stageAfter: string;
  firstDeliveryOutcome: string;
  duplicateDeliveryOutcome: string;
  staleOutOfOrderOutcome: string;
  refundLedgerBefore: number;
  refundLedgerAfter: number;
  duplicateBlocked: boolean;
  regressionBlocked: boolean;
  invariantsHeld: boolean;
}

export interface TrailerLiveEvent {
  eventId?: string;
  eventType?: string;
  trailerCode?: string;
  status?: string;
  dockDoor?: string;
  destinationHub?: string;
  occurredAt?: string;
}
