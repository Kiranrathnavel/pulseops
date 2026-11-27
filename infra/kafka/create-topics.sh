#!/usr/bin/env bash
set -euo pipefail

BOOTSTRAP="${KAFKA_BOOTSTRAP_SERVER:-kafka:29092}"
TOPICS_BIN="/opt/kafka/bin/kafka-topics.sh"

create_topic() {
  local name="$1"
  local partitions="$2"
  echo "Ensuring Kafka topic '${name}' (${partitions} partitions)..."
  "${TOPICS_BIN}" --bootstrap-server "${BOOTSTRAP}" \
    --create --if-not-exists \
    --topic "${name}" \
    --partitions "${partitions}" \
    --replication-factor 1
}

create_topic "alert.raw" 6
create_topic "alert.evaluated" 6
create_topic "incident.created" 6
create_topic "incident.state.changed" 6
create_topic "escalation.triggered" 3
create_topic "escalation.cancelled" 3
create_topic "notification.dispatched" 3
create_topic "notification.failed.dlq" 1

echo "All Phase 1 Kafka topics are ready."
