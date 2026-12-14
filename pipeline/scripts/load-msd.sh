#!/usr/bin/env bash
# Loads the NSW declared Mine Subsidence Districts (GDA2020 GeoJSON from NSW Spatial Services) into `mine_subsidence_district` (ADR 0084). Idempotent.
# Usage: load-msd.sh [geojson]   (default: data/raw/msd/mine_subsidence_districts.geojson, made by download-msd.sh)
source "$(dirname "$0")/common.sh"
ensure_migrated

FILE="${1:-$RAW_DIR/msd/mine_subsidence_districts.geojson}"
[[ -f "$FILE" ]] || { echo "Missing $FILE; run download-msd.sh" >&2; exit 1; }

psql_db -q -c "DROP TABLE IF EXISTS stg.msd_json" -c "CREATE TABLE stg.msd_json (doc text)"
# GeoJSON is one line; quote and delimiter bytes that cannot occur in it keep it as a single field.
tr -d '\n\r' < "$FILE" | psql_db -q -c "\copy stg.msd_json from stdin with (format csv, delimiter E'\\x02', quote E'\\x01')"
psql_db -q < "$PIPELINE_DIR/sql/msd.sql"
TOTAL="$(psql_db -t -A -c "SELECT jsonb_array_length(doc::jsonb -> 'features') FROM stg.msd_json")"
psql_db -q -c "DROP TABLE IF EXISTS stg.msd_json"

echo "Mine subsidence districts loaded:"
psql_db -t -A -c "SELECT count(*) || ' districts: ' || coalesce(string_agg(name, ', ' ORDER BY name), '') FROM mine_subsidence_district"
LOADED="$(psql_db -t -A -c "SELECT count(*) FROM mine_subsidence_district")"
[[ "$LOADED" == "$TOTAL" ]] || echo "$((TOTAL - LOADED)) of $TOTAL features had no name or no usable shape and were dropped"
if [[ "$(psql_db -t -A -c "SELECT count(*) FROM lot")" -gt 0 ]]; then
  psql_db -t -A -c "SELECT count(*) || ' of ' || (SELECT count(*) FROM lot) || ' lots touch a district' FROM lot l WHERE EXISTS (SELECT 1 FROM mine_subsidence_district d WHERE ST_Intersects(d.geom, l.geom))"
else
  echo "No lots loaded yet (load-lots.sh); the Lot Card row works once they are"
fi
