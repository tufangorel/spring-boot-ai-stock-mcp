#!/usr/bin/env bash
# Opens an MCP session on a server that is already listening and calls findSymbol and getQuote.
# Usage: ./probe.sh [base-url]
set -euo pipefail

BASE_URL="${1:-http://127.0.0.1:8081}"
MCP="$BASE_URL/mcp"
ACCEPT='application/json, text/event-stream'
BODY_FILE=$(mktemp)
trap 'rm -f "$BODY_FILE"' EXIT

mcp_post() {
	local body="$1"
	local session="${2:-}"
	local headers=(-H "Content-Type: application/json" -H "Accept: $ACCEPT" -H "X-User-Id: probe")
	if [[ -n "$session" ]]; then
		headers+=(-H "Mcp-Session-Id: $session")
	fi
	curl -sS -D - -o "$BODY_FILE" "${headers[@]}" -d "$body" "$MCP"
}

header_value() {
	local headers="$1"
	local name="$2"
	echo "$headers" | awk -v name="$name" 'BEGIN{IGNORECASE=1} $1 ~ name":" {sub(/\r$/, "", $2); print $2; exit}'
}

status_code() {
	echo "$1" | awk 'NR==1 {print $2}'
}

assert_tool_ok() {
	local name="$1"
	local status="$2"
	local body="$3"
	if [[ "$status" != 200 ]]; then
		echo "$name returned HTTP $status." >&2
		exit 1
	fi
	if [[ "$body" != *'"isError":false'* && "$body" != *'"isError": false'* ]]; then
		echo "$name did not return \"isError\":false. Body: $body" >&2
		exit 1
	fi
	if [[ "$body" != *ASELS* ]]; then
		echo "$name did not contain ASELS. Body: $body" >&2
		exit 1
	fi
	echo "$name: HTTP 200, \"isError\":false, ASELS"
}

init_headers=$(mcp_post '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"probe","version":"1"}}}')
init_status=$(status_code "$init_headers")
if [[ "$init_status" != 200 ]]; then
	echo "initialize returned HTTP $init_status." >&2
	exit 1
fi
SESSION=$(header_value "$init_headers" 'Mcp-Session-Id')
if [[ -z "$SESSION" ]]; then
	echo 'initialize did not return Mcp-Session-Id.' >&2
	exit 1
fi

initialized_headers=$(mcp_post '{"jsonrpc":"2.0","method":"notifications/initialized"}' "$SESSION")
initialized_status=$(status_code "$initialized_headers")
if [[ "$initialized_status" != 202 ]]; then
	echo "notifications/initialized returned HTTP $initialized_status." >&2
	exit 1
fi

find_headers=$(mcp_post '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"findSymbol","arguments":{"query":"aselsan"}}}' "$SESSION")
find_status=$(status_code "$find_headers")
find_body=$(cat "$BODY_FILE")
assert_tool_ok findSymbol "$find_status" "$find_body"

quote_headers=$(mcp_post '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"getQuote","arguments":{"symbols":["ASELS"]}}}' "$SESSION")
quote_status=$(status_code "$quote_headers")
quote_body=$(cat "$BODY_FILE")
assert_tool_ok getQuote "$quote_status" "$quote_body"
