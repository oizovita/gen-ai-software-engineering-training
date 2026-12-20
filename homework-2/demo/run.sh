#!/usr/bin/env bash
# Starts the API + web UI. Usage: ./demo/run.sh  (PORT=8080 ./demo/run.sh, SEED=1 to import sample data)
set -euo pipefail
cd "$(dirname "$0")/.."
PORT="${PORT:-3000}"

if ! command -v clojure >/dev/null; then
  echo "Clojure CLI not found. Install it: brew install clojure/tools/clojure" >&2
  exit 1
fi

PORT="$PORT" clojure -M:run &
SERVER_PID=$!
trap 'kill $SERVER_PID 2>/dev/null' EXIT INT TERM

until curl -sf "http://localhost:$PORT/tickets" >/dev/null; do sleep 1; done
echo "API and UI running on http://localhost:$PORT"

if [[ "${SEED:-0}" == "1" ]]; then
  for f in tests/fixtures/sample_tickets.{csv,json,xml}; do
    curl -s -F "file=@$f" -F auto_classify=true "http://localhost:$PORT/tickets/import" \
      | python3 -c 'import json,sys; d=json.load(sys.stdin); print("seeded %s: %s/%s" % (d["format"], d["successful"], d["total"]))'
  done
fi

wait $SERVER_PID
