#!/bin/sh
set -eu

if [ "$#" -ne 1 ]; then
    printf 'Usage: sh scripts/osd-kafka-replay.sh FREIGHT_ID\n' >&2
    exit 2
fi

freight_id=$1
claims_url=http://localhost:8081/api/v1/osd/claims
overview=$(curl -fsS --max-time 5 "$claims_url")
claim=$(printf '%s\n' "$overview" | jq -ce --arg freight "$freight_id" '
    .claims[] | select(.freightId == $freight and .sagaStage == "LIABILITY_RESOLVED")
') || {
    printf 'Advance %s to Liability Resolved in Chrome before replaying.\n' "$freight_id" >&2
    exit 1
}
claim_id=$(printf '%s\n' "$claim" | jq -r '.id')
scans_before=$(printf '%s\n' "$claim" | jq -r '.scanCount')
scan_key="demo-scan-$claim_id"
refund_key="demo-refund-$claim_id"
stale_key="demo-stale-$claim_id"
event_header='__TypeId__:com.haulbox.common.event.OsdClaimEvent'

build_event() {
    printf '%s\n' "$claim" | jq -c --arg key "$1" --arg stage "$2" --arg type "$3" --arg notes "$4" '
        {
            eventId: $key, idempotencyKey: $key, claimId: .id, freightId,
            eventType: $type, targetStage: $stage,
            hubCode: .attributedHub, trailerCode: .attributedTrailerCode, liableParty,
            refundAmountUsd, notes: $notes, occurredAt: (now | todateiso8601)
        }
    '
}

scan=$(build_event "$scan_key" LIABILITY_RESOLVED OSD_HUB_SCAN_RECORDED 'Broker replay demo scan')
refund=$(build_event "$refund_key" REFUND_DISPATCHED OSD_STAGE_REFUND_DISPATCHED 'Broker replay demo refund')
stale=$(build_event "$stale_key" HUB_ATTRIBUTION OSD_STAGE_HUB_ATTRIBUTION 'Late broker replay demo attribution')
printf '%s\t%s\t%s\n' \
    "$event_header" "$freight_id" "$scan" \
    "$event_header" "$freight_id" "$scan" \
    "$event_header" "$freight_id" "$refund" \
    "$event_header" "$freight_id" "$refund" \
    "$event_header" "$freight_id" "$stale" |
    docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
        --bootstrap-server kafka:29092 --topic haulbox.osd.events \
        --property parse.headers=true --property parse.key=true --producer-property acks=all

attempt=0
while [ "$attempt" -lt 30 ]; do
    overview=$(curl -fsS --max-time 5 "$claims_url")
    result=$(printf '%s\n' "$overview" | jq -ce --arg id "$claim_id" --arg stale "$stale_key" --argjson before "$scans_before" '
        ([.claims[] | select(.id == $id)] | first) as $claim |
        {
            stage: $claim.sagaStage,
            scansBefore: $before, scansAfter: $claim.scanCount,
            refundRows: ([.ledger[] | select(.claimId == $id and .payoutType == "REFUND")] | length),
            staleOutcome: ([.idempotencyKeys[] | select(.idempotencyKey == $stale) | .outcomeStatus] | first)
        } | select(.stage == "REFUND_DISPATCHED" and .scansAfter == ($before + 1) and .refundRows == 1 and .staleOutcome == "BLOCKED")
    ') && {
        printf '%s\n' "$result" | jq .
        exit 0
    }
    attempt=$((attempt + 1))
    sleep 1
done

printf 'Replay did not show one scan, one refund, and stale attribution blocked. Check fleet-service logs for %s.\n' "$freight_id" >&2
exit 1
