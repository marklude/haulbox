"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Play,
  Plus,
  RefreshCw,
  RotateCcw,
  Send,
  ShieldCheck,
  Zap,
} from "lucide-react";
import { fleetApi } from "@/lib/api";
import {
  BenchmarkSuiteReport,
  ConcurrencyMode,
  KafkaChaosReport,
  OsdClaim,
  OsdClaimStage,
  OsdOverview,
  OutboxStatusResponse,
} from "@/lib/types";

const STAGE_STYLE: Record<string, string> = {
  INTAKE: "bg-slate-800 text-slate-200 border-slate-600",
  HUB_ATTRIBUTION: "bg-sky-950/70 text-sky-300 border-sky-600/50",
  LIABILITY_RESOLVED: "bg-indigo-950/70 text-indigo-300 border-indigo-600/50",
  REFUND_DISPATCHED: "bg-emerald-950/70 text-emerald-300 border-emerald-600/50",
  REPLACEMENT_DISPATCHED: "bg-emerald-950/70 text-emerald-300 border-emerald-600/50",
  COMPENSATED: "bg-rose-950/70 text-rose-300 border-rose-600/50",
  PENDING: "bg-amber-950/70 text-amber-300 border-amber-600/50",
  PUBLISHED: "bg-emerald-950/70 text-emerald-300 border-emerald-600/50",
  FAILED: "bg-rose-950/70 text-rose-300 border-rose-600/50",
};

const STAGE_LABEL: Record<string, string> = {
  INTAKE: "Intake",
  HUB_ATTRIBUTION: "Hub Attributed",
  LIABILITY_RESOLVED: "Liability Resolved",
  REFUND_DISPATCHED: "Refund Issued",
  REPLACEMENT_DISPATCHED: "Replacement Sent",
  COMPENSATED: "Reversed",
};

const MODE_LABEL: Record<string, string> = {
  UNSAFE_NO_LOCK: "Phase 1 · Unprotected Baseline",
  PESSIMISTIC_LOCK: "Phase 2 · Candidate A (Row Locking)",
  OPTIMISTIC_OUTBOX: "Phase 3 · Candidate B (Optimistic + Outbox)",
  KAFKA_PARTITIONED_SAGA: "Phase 4 · Partition-Keyed Saga",
};

const PHASE_BUTTONS: { mode: ConcurrencyMode; label: string }[] = [
  { mode: "UNSAFE_NO_LOCK", label: "Phase 1" },
  { mode: "PESSIMISTIC_LOCK", label: "Phase 2" },
  { mode: "OPTIMISTIC_OUTBOX", label: "Phase 3" },
  { mode: "KAFKA_PARTITIONED_SAGA", label: "Phase 4" },
];

function nextStageOf(stage: OsdClaimStage): OsdClaimStage | null {
  switch (stage) {
    case "INTAKE":
      return "HUB_ATTRIBUTION";
    case "HUB_ATTRIBUTION":
      return "LIABILITY_RESOLVED";
    case "LIABILITY_RESOLVED":
      return "REFUND_DISPATCHED";
    default:
      return null;
  }
}

export default function OsdSagaLab() {
  const [overview, setOverview] = useState<OsdOverview | null>(null);
  const [outbox, setOutbox] = useState<OutboxStatusResponse | null>(null);
  const [benchmark, setBenchmark] = useState<BenchmarkSuiteReport | null>(null);
  const [chaosReport, setChaosReport] = useState<KafkaChaosReport | null>(null);
  const [showDiagnostics, setShowDiagnostics] = useState(false);
  const [runningBenchmark, setRunningBenchmark] = useState(false);
  const [runningPhase, setRunningPhase] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [newClaim, setNewClaim] = useState({
    freightId: "",
    claimType: "DAMAGE",
    refundAmountUsd: "650",
    notes: "Forklift puncture at dock IN-01",
  });

  const refresh = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [ov, ob, latestBench] = await Promise.all([
        fleetApi.getOsdOverview(),
        fleetApi.getOutboxStatus(),
        fleetApi.getLatestBenchmark().catch(() => null),
      ]);
      setOverview(ov);
      setOutbox(ob);
      if (latestBench && latestBench.results && latestBench.results.length > 0) {
        setBenchmark(latestBench);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load OS&D claims");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    refresh();
  }, [refresh]);

  const handleCreateClaim = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      await fleetApi.createOsdClaim({
        freightId:
          newClaim.freightId.trim() ||
          `FRT-OSD-${Math.floor(1000 + Math.random() * 9000)}`,
        claimType: newClaim.claimType,
        refundAmountUsd: Number(newClaim.refundAmountUsd) || 500,
        notes: newClaim.notes,
      });
      setNewClaim((prev) => ({ ...prev, freightId: "" }));
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to create claim");
    }
  };

  const handleAdvanceClaim = async (claim: OsdClaim) => {
    const next = nextStageOf(claim.sagaStage);
    if (!next) return;
    setError(null);
    try {
      await fleetApi.transitionOsdClaim(claim.id, {
        targetStage: next,
        hubCode: claim.attributedHub || "HUB-ORD-01",
        trailerCode: claim.attributedTrailerCode || "HBX-TRL-4821",
        liableParty: claim.liableParty || "CARRIER",
        refundAmountUsd: claim.refundAmountUsd,
        idempotencyKey: `ui-${claim.id}-${next}-${Date.now()}`,
        mode: "OPTIMISTIC_OUTBOX",
        incrementScan: next === "HUB_ATTRIBUTION",
      });
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Claim update failed");
    }
  };

  const handleReverseClaim = async (claimId: string) => {
    setError(null);
    try {
      await fleetApi.compensateOsdClaim(
        claimId,
        "Disputed claim — payout reversed"
      );
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Reversal failed");
    }
  };

  const handleDuplicateCheck = async (claimId: string) => {
    setError(null);
    setChaosReport(null);
    try {
      const report = await fleetApi.simulateKafkaChaos(claimId);
      setChaosReport(report);
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Verification failed");
    }
  };

  const handleRunBenchmark = async () => {
    setRunningBenchmark(true);
    setError(null);
    try {
      const report = await fleetApi.runConcurrencyBenchmark(48, 16);
      setBenchmark(report);
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Stress test failed");
    } finally {
      setRunningBenchmark(false);
    }
  };

  const handleRunSinglePhase = async (mode: ConcurrencyMode) => {
    setRunningPhase(mode);
    setError(null);
    try {
      await fleetApi.runSinglePhaseBenchmark(mode, 48, 16);
      const latest = await fleetApi.getLatestBenchmark();
      setBenchmark(latest);
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : `Phase ${mode} failed`);
    } finally {
      setRunningPhase(null);
    }
  };

  const handleFlushOutbox = async () => {
    setError(null);
    try {
      await fleetApi.flushOutbox();
      await refresh();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Event sync failed");
    }
  };

  return (
    <div className="space-y-6">
      {error && (
        <div className="rounded-lg border border-rose-500/40 bg-rose-950/40 px-4 py-3 text-xs text-rose-200">
          {error}
        </div>
      )}

      {/* Primary Workspace: OS&D Claims & Refund Payouts */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/60 p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-sm font-semibold text-white">
              OS&amp;D Claims &amp; Refund Workflow
            </h2>
            <p className="text-xs text-slate-400">
              Track freight overage, shortage, and damage claims from intake through hub attribution, liability resolution, and customer refund.
            </p>
          </div>
          <button
            type="button"
            onClick={refresh}
            className="inline-flex items-center gap-1 rounded-md border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs text-slate-300 hover:text-white"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            Refresh
          </button>
        </div>

        {/* New Claim Form */}
        <form
          onSubmit={handleCreateClaim}
          className="grid grid-cols-2 gap-2 rounded-lg border border-slate-800 bg-slate-950/60 p-3 sm:grid-cols-6"
        >
          <input
            type="text"
            placeholder="Freight ID (auto)"
            value={newClaim.freightId}
            onChange={(e) => setNewClaim({ ...newClaim, freightId: e.target.value })}
            className="rounded border border-slate-700 bg-slate-900 px-2.5 py-1.5 font-mono text-xs text-white"
          />
          <select
            value={newClaim.claimType}
            onChange={(e) => setNewClaim({ ...newClaim, claimType: e.target.value })}
            className="rounded border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs text-white"
          >
            <option value="DAMAGE">Damage</option>
            <option value="SHORTAGE">Shortage</option>
            <option value="OVERAGE">Overage</option>
          </select>
          <input
            type="number"
            min="1"
            step="1"
            placeholder="Amount ($)"
            value={newClaim.refundAmountUsd}
            onChange={(e) => setNewClaim({ ...newClaim, refundAmountUsd: e.target.value })}
            className="rounded border border-slate-700 bg-slate-900 px-2.5 py-1.5 font-mono text-xs text-white"
          />
          <input
            type="text"
            placeholder="Claim notes"
            value={newClaim.notes}
            onChange={(e) => setNewClaim({ ...newClaim, notes: e.target.value })}
            className="col-span-2 rounded border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs text-white"
          />
          <button
            type="submit"
            className="inline-flex items-center justify-center gap-1 rounded bg-sky-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-sky-500"
          >
            <Plus className="h-3.5 w-3.5" /> New Claim
          </button>
        </form>

        {chaosReport && (
          <div role="status" className="flex flex-wrap items-start justify-between gap-2 rounded-lg border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-xs">
            <div className="space-y-1">
              <p className={`flex items-center gap-1.5 font-medium ${chaosReport.invariantsHeld ? "text-emerald-300" : "text-rose-300"}`}>
                {chaosReport.invariantsHeld ? <ShieldCheck className="h-4 w-4" /> : <AlertTriangle className="h-4 w-4" />}
                {chaosReport.invariantsHeld ? "Replay simulation passed" : "Replay simulation failed"} · {chaosReport.freightId}
              </p>
              <p className="text-slate-300">
                Refund ledger {chaosReport.refundLedgerBefore} → {chaosReport.refundLedgerAfter} · {STAGE_LABEL[chaosReport.stageBefore]} → {STAGE_LABEL[chaosReport.stageAfter]}
              </p>
              <p className="text-slate-400">
                Duplicate delivery {chaosReport.duplicateBlocked ? "deduplicated" : "failed the check"} · Stale attribution {chaosReport.regressionBlocked ? "blocked" : "failed the check"}
              </p>
            </div>
            <button
              type="button"
              onClick={() => setChaosReport(null)}
              className="text-slate-400 hover:text-white"
            >
              Dismiss
            </button>
          </div>
        )}

        <div className="overflow-x-auto rounded-lg border border-slate-800">
          <table className="w-full text-left text-xs">
            <thead className="border-b border-slate-800 bg-slate-950 text-[11px] uppercase text-slate-400">
              <tr>
                <th className="px-3 py-2.5">Freight / Claim</th>
                <th className="px-3 py-2.5">Issue &amp; Liability</th>
                <th className="px-3 py-2.5">Status</th>
                <th className="px-3 py-2.5">Refund / Scans</th>
                <th className="px-3 py-2.5 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70">
              {(overview?.claims || []).map((c) => {
                const next = nextStageOf(c.sagaStage);
                return (
                  <tr key={c.id} className="hover:bg-slate-800/30">
                    <td className="px-3 py-2.5">
                      <div className="font-mono font-semibold text-white">
                        {c.freightId}
                      </div>
                      <div className="text-[11px] text-slate-400">{c.notes || "—"}</div>
                    </td>
                    <td className="px-3 py-2.5 text-slate-300">
                      <div className="font-medium">{c.claimType}</div>
                      <div className="text-[11px] text-slate-500">
                        {c.liableParty || "Pending review"} · {c.attributedHub || "—"}
                      </div>
                    </td>
                    <td className="px-3 py-2.5">
                      <span
                        className={`inline-flex rounded-full border px-2.5 py-0.5 text-[11px] font-medium ${
                          STAGE_STYLE[c.sagaStage] || "bg-slate-800 text-slate-300"
                        }`}
                      >
                        {STAGE_LABEL[c.sagaStage] || c.sagaStage}
                      </span>
                    </td>
                    <td className="px-3 py-2.5 font-mono text-slate-300">
                      <div>
                        ${c.refundAmountUsd.toFixed(2)}{" "}
                        {c.refundIssued && (
                          <span className="text-emerald-400">· Paid</span>
                        )}
                      </div>
                      <div className="text-[11px] text-slate-500">
                        {c.scanCount} hub scans
                      </div>
                    </td>
                    <td className="px-3 py-2.5 text-right">
                      <div className="inline-flex flex-wrap justify-end gap-1.5">
                        {next && (
                          <button
                            type="button"
                            onClick={() => handleAdvanceClaim(c)}
                            className="rounded bg-sky-600/25 px-2.5 py-1 text-[11px] font-medium text-sky-200 hover:bg-sky-600/40"
                          >
                            {STAGE_LABEL[next]}
                          </button>
                        )}
                        {(c.sagaStage === "LIABILITY_RESOLVED" || c.sagaStage === "REFUND_DISPATCHED") && (
                          <button
                            type="button"
                            onClick={() => handleDuplicateCheck(c.id)}
                            className="inline-flex items-center gap-1 rounded bg-slate-800 px-2 py-1 text-[11px] text-slate-300 hover:bg-slate-700 hover:text-white"
                            title="Simulate a refund, its redelivery, and a late hub attribution"
                          >
                            <Zap className="h-3 w-3" /> Simulate Replay
                          </button>
                        )}
                        {c.sagaStage !== "COMPENSATED" && (
                          <button
                            type="button"
                            onClick={() => handleReverseClaim(c.id)}
                            className="inline-flex items-center gap-1 rounded bg-rose-600/20 px-2 py-1 text-[11px] text-rose-200 hover:bg-rose-600/35"
                          >
                            <RotateCcw className="h-3 w-3" /> Reverse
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

        {/* Refund Ledger */}
        {overview && overview.ledger.length > 0 && (
          <div>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wider text-slate-400">
              Refund Ledger ({overview.ledger.length})
            </h3>
            <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
              {overview.ledger.slice(0, 6).map((entry) => (
                <div
                  key={entry.id}
                  className="flex items-center justify-between rounded-lg border border-slate-800 bg-slate-950/70 px-3 py-2 font-mono text-xs"
                >
                  <span className="text-white">{entry.freightId}</span>
                  <span
                    className={
                      entry.payoutType === "REVERSAL"
                        ? "text-rose-300"
                        : "text-emerald-300"
                    }
                  >
                    {entry.payoutType} ${entry.amountUsd.toFixed(2)}
                  </span>
                </div>
              ))}
            </div>
          </div>
        )}
      </section>

      {/* Collapsible Engineering Diagnostics (Benchmark + Event Outbox) */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/40">
        <button
          type="button"
          onClick={() => setShowDiagnostics((prev) => !prev)}
          className="flex w-full items-center justify-between px-5 py-3.5 text-left text-xs font-semibold text-slate-300 hover:text-white"
        >
          <span className="inline-flex items-center gap-2">
            {showDiagnostics ? (
              <ChevronDown className="h-4 w-4 text-sky-400" />
            ) : (
              <ChevronRight className="h-4 w-4 text-slate-400" />
            )}
            System Diagnostics — Concurrency Benchmark &amp; Event Delivery Queue
          </span>
          <span className="font-mono text-[11px] text-slate-500">
            Queue: {outbox?.pendingCount ?? 0} pending · {outbox?.publishedCount ?? 0} delivered
          </span>
        </button>

        {showDiagnostics && (
          <div className="space-y-5 border-t border-slate-800 p-5">
            {/* Concurrency Stress Test */}
            <div className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h3 className="text-xs font-semibold text-white">
                    Concurrency Stress Test
                  </h3>
                  <p className="text-[11px] text-slate-400">
                    Compares unprotected updates, row locking, and versioned retries under concurrent scan &amp; refund bursts.
                  </p>
                </div>
                <div className="flex flex-wrap items-center gap-1.5">
                  {PHASE_BUTTONS.map((p) => (
                    <button
                      key={p.mode}
                      type="button"
                      disabled={runningBenchmark || runningPhase !== null}
                      onClick={() => handleRunSinglePhase(p.mode)}
                      className="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-[11px] font-medium text-slate-200 hover:bg-slate-800 disabled:opacity-50"
                    >
                      {runningPhase === p.mode ? "..." : p.label}
                    </button>
                  ))}
                  <button
                    type="button"
                    disabled={runningBenchmark || runningPhase !== null}
                    onClick={handleRunBenchmark}
                    className="inline-flex items-center gap-1.5 rounded-lg bg-sky-600 px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-sky-500 disabled:opacity-50"
                  >
                    <Play className="h-3.5 w-3.5" />
                    {runningBenchmark ? "Running..." : "Run Stress Test"}
                  </button>
                </div>
              </div>

              {benchmark && benchmark.results.length > 0 && (
                <>
                  <p className="text-[11px] text-slate-300">
                    {benchmark.scanBurstSize} concurrent scans + {benchmark.refundBurstSize} duplicate refunds per phase on one freight ID · SLA targets: p99 &lt; {benchmark.p99SlaMs}ms, DB lock hold &lt; {benchmark.lockHoldSlaMs}ms. Synced with IntelliJ JUnit runs.
                  </p>
                  <div className="overflow-x-auto rounded-lg border border-slate-800">
                    <table className="w-full text-left text-xs">
                      <thead className="border-b border-slate-800 bg-slate-950 text-[11px] uppercase text-slate-400">
                        <tr>
                          <th className="px-3 py-2">Phase / Strategy</th>
                          <th className="px-3 py-2">Scans Saved</th>
                          <th className="px-3 py-2">Lost Updates</th>
                          <th className="px-3 py-2">Dup Refunds</th>
                          <th className="px-3 py-2">Retries</th>
                          <th className="px-3 py-2">p99 (&lt;150ms)</th>
                          <th className="px-3 py-2">DB Lock Avg / Max (&lt;20ms)</th>
                          <th className="px-3 py-2">Throughput</th>
                          <th className="px-3 py-2">Score</th>
                          <th className="px-3 py-2 text-right">SLA Verdict</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800/70 font-mono">
                        {benchmark.results.map((r) => {
                          const p99Ok = r.p99WithinSla ?? r.p99LatencyMs < benchmark.p99SlaMs;
                          const lockOk = r.lockHoldWithinSla ?? r.maxLockHoldMs < benchmark.lockHoldSlaMs;
                          return (
                            <tr key={r.mode}>
                              <td className="px-3 py-2 font-sans font-medium text-white">
                                {MODE_LABEL[r.mode] || r.mode}
                              </td>
                              <td className="px-3 py-2 text-slate-200">{r.actualScans}/{r.expectedScans}</td>
                              <td
                                className={`px-3 py-2 ${
                                  r.lostUpdates > 0 ? "text-rose-400" : "text-emerald-400"
                                }`}
                              >
                                {r.lostUpdates}
                              </td>
                              <td
                                className={`px-3 py-2 ${
                                  r.duplicateRefunds > 0 ? "text-rose-400" : "text-emerald-400"
                                }`}
                              >
                                {r.duplicateRefunds}
                              </td>
                              <td className="px-3 py-2 text-slate-200">{r.optimisticRetries}</td>
                              <td className={`px-3 py-2 ${p99Ok ? "text-emerald-400" : "text-rose-400"}`}>
                                {r.p99LatencyMs}ms
                              </td>
                              <td className={`px-3 py-2 ${lockOk ? "text-emerald-400" : "text-rose-400"}`}>
                                {r.avgLockHoldMs} / {r.maxLockHoldMs}ms
                              </td>
                              <td className="px-3 py-2 text-slate-200">{r.throughputRps} req/s</td>
                              <td
                                className={`px-3 py-2 font-semibold ${
                                  (r.benchmarkScore ?? 0) >= 90
                                    ? "text-emerald-400"
                                    : (r.benchmarkScore ?? 0) >= 65
                                    ? "text-amber-300"
                                    : "text-rose-400"
                                }`}
                              >
                                {r.benchmarkScore != null
                                  ? `${r.benchmarkScore.toFixed(1)}/100 (${r.benchmarkGrade ?? "—"})`
                                  : "—"}
                              </td>
                              <td className="px-3 py-2 text-right">
                                {r.passedSla ? (
                                  <span className="inline-flex items-center gap-1 rounded-full border border-emerald-500/40 bg-emerald-950/60 px-2 py-0.5 text-[10px] text-emerald-300">
                                    <CheckCircle2 className="h-3 w-3" /> SLA Passed
                                  </span>
                                ) : r.dataSafe ? (
                                  <span className="inline-flex items-center gap-1 rounded-full border border-amber-500/40 bg-amber-950/60 px-2 py-0.5 text-[10px] text-amber-300">
                                    <AlertTriangle className="h-3 w-3" /> Safe · SLA Breach
                                  </span>
                                ) : (
                                  <span className="inline-flex items-center gap-1 rounded-full border border-rose-500/40 bg-rose-950/60 px-2 py-0.5 text-[10px] text-rose-300">
                                    <AlertTriangle className="h-3 w-3" /> Data Unsafe{r.errors > 0 ? ` (${r.errors} err)` : ""}
                                  </span>
                                )}
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                </>
              )}
            </div>

            {/* Event Delivery Queue (Outbox) */}
            <div className="space-y-3 border-t border-slate-800 pt-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-xs font-semibold text-white">
                  Event Delivery Queue
                </h3>
                <button
                  type="button"
                  onClick={handleFlushOutbox}
                  className="inline-flex items-center gap-1 rounded-md bg-slate-800 px-3 py-1 text-xs font-medium text-white hover:bg-slate-700"
                >
                  <Send className="h-3 w-3" /> Deliver Pending
                </button>
              </div>
              <div className="max-h-48 overflow-y-auto rounded-lg border border-slate-800">
                <table className="w-full text-left text-xs">
                  <thead className="sticky top-0 border-b border-slate-800 bg-slate-950 text-[11px] uppercase text-slate-400">
                    <tr>
                      <th className="px-3 py-2">Event</th>
                      <th className="px-3 py-2">Freight Key</th>
                      <th className="px-3 py-2 text-right">Delivery Status</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800/70 font-mono text-[11px]">
                    {(outbox?.recentEvents || []).slice(0, 10).map((evt) => (
                      <tr key={evt.id}>
                        <td className="px-3 py-2 text-slate-200">{evt.eventType}</td>
                        <td className="px-3 py-2 text-sky-300">{evt.partitionKey}</td>
                        <td className="px-3 py-2 text-right">
                          <span
                            className={`rounded-full border px-2 py-0.5 text-[10px] ${
                              STAGE_STYLE[evt.status] || "bg-slate-800 text-slate-300"
                            }`}
                          >
                            {evt.status}
                          </span>
                        </td>
                      </tr>
                    ))}
                    {(!outbox || outbox.recentEvents.length === 0) && (
                      <tr>
                        <td colSpan={3} className="px-3 py-4 text-center text-slate-500">
                          No queued events yet.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
