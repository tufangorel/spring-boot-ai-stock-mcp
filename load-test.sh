#!/usr/bin/env bash
# Starts one MCP server, runs one Gatling simulation, then stops the server.
# Usage: ./load-test.sh [-Target stub|live] [-Simulation SameKeyBurst|MixedSteady|DistinctKeys|Soak] [-Users N] [-Duration N]
set -euo pipefail
cd "$(dirname "$0")"

TARGET=stub
SIMULATION=SameKeyBurst
USERS=
DURATION=

while [[ $# -gt 0 ]]; do
	case "$1" in
		-Target|--target) TARGET="$2"; shift 2 ;;
		-Simulation|--simulation) SIMULATION="$2"; shift 2 ;;
		-Users|--users) USERS="$2"; shift 2 ;;
		-Duration|--duration) DURATION="$2"; shift 2 ;;
		*) echo "Unknown argument: $1" >&2; exit 1 ;;
	esac
done

case "$SIMULATION" in
	SameKeyBurst) CLASS=org.example.stock.loadtest.SameKeyBurstSimulation ;;
	MixedSteady) CLASS=org.example.stock.loadtest.MixedSteadySimulation ;;
	DistinctKeys) CLASS=org.example.stock.loadtest.DistinctKeysSimulation ;;
	Soak) CLASS=org.example.stock.loadtest.SoakSimulation ;;
	*) echo "Simulation must be SameKeyBurst, MixedSteady, DistinctKeys, or Soak." >&2; exit 1 ;;
esac

JAR=spring-boot-ai-stock-mcp-server/target/spring-boot-ai-stock-mcp-server-0.0.1-SNAPSHOT.jar
if [[ ! -f "$JAR" ]]; then
	./mvnw -pl spring-boot-ai-stock-mcp-server -am package -DskipTests
fi

LOG=spring-boot-ai-stock-mcp-server/target/load-test-server.log
ARGS=(-jar "$JAR")
if [[ "$TARGET" == stub ]]; then
	ARGS+=(--stocks.trading-view-url=http://127.0.0.1:9090 --stocks.yahoo-url=http://127.0.0.1:9090)
fi
java "${ARGS[@]}" >"$LOG" 2>&1 &
SERVER_PID=$!
cleanup() {
	kill "$SERVER_PID" 2>/dev/null || true
	wait "$SERVER_PID" 2>/dev/null || true
}
trap cleanup EXIT

deadline=$((SECONDS + 90))
until curl -sf http://127.0.0.1:8081/actuator/health | grep -q '"status":"UP"'; do
	if (( SECONDS > deadline )); then
		echo "The MCP server did not report UP. See $LOG" >&2
		exit 1
	fi
	sleep 2
done

MVN=(./mvnw -pl spring-boot-ai-stock-mcp-server-load-test gatling:test
	"-Dgatling.simulationClass=$CLASS" "-Dtarget=$TARGET")
if [[ -n "$USERS" ]]; then MVN+=("-Dusers=$USERS"); fi
if [[ -n "$DURATION" ]]; then MVN+=("-Dduration=$DURATION"); fi
set +e
"${MVN[@]}"
CODE=$?
set -e

REPORT=$(ls -td spring-boot-ai-stock-mcp-server-load-test/target/gatling/*/index.html 2>/dev/null | head -1 || true)
if [[ -n "$REPORT" ]]; then
	echo "Report: $REPORT"
fi
exit "$CODE"
