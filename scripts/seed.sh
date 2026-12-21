#!/bin/sh
# Loads a small demo data set through the public API, so it also shows the API working.
# Run it with:  docker compose --profile seed run --rm seed
# or, against any running instance:  API=http://localhost:8080 sh scripts/seed.sh
#
# The story it sets up (amounts in INR paise; 100 paise = 1 rupee):
#   - "Acme Corp" pays: first 1,000 API calls free, then 10 paise per call; storage 2 paise per MB.
#   - Two finished months, A (two months ago) and B (last month), each with usage.
#   - A's invoice is generated, THEN more usage for A arrives late (and one event is re-sent as a duplicate).
#   - B's invoice is generated: it carries an ADJUSTMENT line that bills the late A usage exactly once.
set -eu

API="${API:-http://localhost:8080}"
# Where YOU reach the API from (differs from $API when this runs inside Docker); only used in the hints below.
PUBLIC="${PUBLIC_URL:-$API}"

post() { curl -fsS -X POST "$API$1" -H 'Content-Type: application/json' -d "$2"; }
id_of() { sed -n 's/^{"id":"\([^"]*\)".*/\1/p'; }

if curl -fsS "$API/meters" | grep -q '"code":"seed_api_calls"'; then
  echo "Already seeded (meter seed_api_calls exists). To start fresh: docker compose down -v"
  exit 0
fi

# Two finished UTC months: A = two months ago, B = last month.
year=$(date -u +%Y); month=$(date -u +%m | sed 's/^0//')
prev() { # prints "YYYY MM" of the month before $1 $2
  if [ "$2" -eq 1 ]; then echo "$(($1 - 1)) 12"; else echo "$1 $(($2 - 1))"; fi
}
set -- $(prev "$year" "$month");  by=$1; bm=$2
set -- $(prev "$by" "$bm");       ay=$1; am=$2
A=$(printf '%04d-%02d' "$ay" "$am"); B=$(printf '%04d-%02d' "$by" "$bm")
echo "Billing months: A=$A, B=$B"

echo "Creating meters, plan, customers, subscriptions..."
calls=$(post /meters '{"code":"seed_api_calls","unit":"call","description":"Billable API calls"}' | id_of)
storage=$(post /meters '{"code":"seed_storage_mb","unit":"MB","description":"Stored megabytes"}' | id_of)

plan=$(post /plans "{\"name\":\"Seed Growth (INR)\",\"currency\":\"INR\",\"tiers\":[
  {\"meterId\":\"$calls\",\"fromQty\":0,\"toQty\":1000,\"unitPriceMinor\":0},
  {\"meterId\":\"$calls\",\"fromQty\":1000,\"unitPriceMinor\":10},
  {\"meterId\":\"$storage\",\"fromQty\":0,\"unitPriceMinor\":2}]}" | id_of)

acme=$(post /customers '{"name":"Acme Corp","email":"billing@acme.example"}' | id_of)
globex=$(post /customers '{"name":"Globex","email":"accounts@globex.example"}' | id_of)
initech=$(post /customers '{"name":"Initech","email":"ap@initech.example"}' | id_of)
for c in "$acme" "$globex" "$initech"; do
  post /subscriptions "{\"customerId\":\"$c\",\"planId\":\"$plan\",\"startDate\":\"${A}-01\"}" > /dev/null
done

event() { # eventId customer meter quantity timestamp
  printf '{"eventId":"%s","customerId":"%s","meterId":"%s","quantity":%s,"occurredAt":"%s"}' "$1" "$2" "$3" "$4" "$5"
}

echo "Sending usage for $A and $B..."
post /events/batch "{\"events\":[
  $(event "seed-acme-a-1" "$acme" "$calls" 700 "${A}-03T10:00:00Z"),
  $(event "seed-acme-a-2" "$acme" "$calls" 500 "${A}-17T10:00:00Z"),
  $(event "seed-acme-a-3" "$acme" "$storage" 250 "${A}-20T10:00:00Z"),
  $(event "seed-globex-a-1" "$globex" "$calls" 900 "${A}-08T10:00:00Z"),
  $(event "seed-initech-a-1" "$initech" "$calls" 4200 "${A}-11T10:00:00Z"),
  $(event "seed-acme-b-1" "$acme" "$calls" 1800 "${B}-05T10:00:00Z"),
  $(event "seed-acme-b-2" "$acme" "$storage" 300 "${B}-12T10:00:00Z"),
  $(event "seed-globex-b-1" "$globex" "$calls" 1200 "${B}-09T10:00:00Z"),
  $(event "seed-initech-b-1" "$initech" "$calls" 3900 "${B}-14T10:00:00Z")]}" > /dev/null

echo "Invoicing $A (before any late usage arrives)..."
post /invoice-runs "{\"period\":\"$A\"}" > /dev/null

echo "Late usage for $A arrives, plus a duplicate resend of an event we already have..."
post /events "$(event "seed-acme-a-late" "$acme" "$calls" 300 "${A}-28T23:00:00Z")" > /dev/null
post /events "$(event "seed-acme-a-1" "$acme" "$calls" 700 "${A}-03T10:00:00Z")" > /dev/null

echo "Invoicing $B (it picks up the late $A usage as an adjustment)..."
post /invoice-runs "{\"period\":\"$B\"}" > /dev/null

echo
echo "Done. Try these:"
echo "  curl $PUBLIC/customers/$acme/invoices"
echo "  curl \"$PUBLIC/customers/$acme/usage?from=${A}-01T00:00:00Z&to=${B}-01T00:00:00Z\""
echo
echo "What to expect for Acme (amounts in paise):"
echo "  $A: 1,200 calls = 1,000 free + 200 x 10 = 2000, plus 250 MB x 2 = 500   -> total 2500"
echo "  $B: 1,800 calls = 800 x 10 = 8000, plus 300 MB x 2 = 600, plus an ADJUSTMENT of 3000"
echo "      (the 300 late calls make $A 1,500 calls = 5000, of which 2000 was already billed) -> total 11600"
