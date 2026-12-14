#!/usr/bin/env bash
# Integration test: NSW Mine Subsidence Districts (ADR 0084). Loads a hand-made GeoJSON (a multipolygon, a polygon with no urbanity, and a feature with
# no name that must be dropped) into a throwaway PostGIS with the real script, and checks the shapes, the CRS, the any-intersection rule, idempotence and
# the failure for a missing file. Requires Docker. Usage: tests/test_msd.sh
set -euo pipefail

TEST_PROJECT=hf-msd-test TEST_POSTGRES_PORT=55448
source "$(dirname "$0")/lib.sh"
q() { psql_db -t -A -c "$1" </dev/null; }

FILE="$HERE/fixtures/msd/mine_subsidence_districts.geojson"
report="$("$HERE/../scripts/load-msd.sh" "$FILE")"
echo "$report"
grep -q "2 districts: Fixture North, Fixture South" <<< "$report" || fail "two named districts should load: $report"
grep -q "1 of 3 features had no name" <<< "$report" || fail "the unnamed feature should be reported dropped: $report"

[[ "$(q "SELECT name || '|' || msoid || '|' || coalesce(urbanity, 'null') || '|' || GeometryType(geom) || '|' || ST_SRID(geom) || '|' || ST_NumGeometries(geom) FROM mine_subsidence_district WHERE name = 'Fixture North'")" == "Fixture North|101|Urban|MULTIPOLYGON|7844|2" ]] || fail "Fixture North was wrong"
[[ "$(q "SELECT msoid || '|' || coalesce(urbanity, 'null') || '|' || GeometryType(geom) FROM mine_subsidence_district WHERE name = 'Fixture South'")" == "102|null|MULTIPOLYGON" ]] || fail "a plain polygon should become a multipolygon"

# Any intersection counts: a box that only overlaps the district's corner touches it, a box beside it does not.
[[ "$(q "SELECT count(*) FROM mine_subsidence_district WHERE ST_Intersects(geom, ST_MakeEnvelope(151.69, -32.85, 151.72, -32.82, 7844))")" == "1" ]] || fail "a lot overlapping a corner should touch the district"
[[ "$(q "SELECT count(*) FROM mine_subsidence_district WHERE ST_Intersects(geom, ST_MakeEnvelope(151.71, -32.85, 151.72, -32.82, 7844))")" == "0" ]] || fail "a lot beside the district should not touch it"
[[ "$(q "SELECT count(*) FROM pg_indexes WHERE indexname = 'mine_subsidence_district_geom_idx'")" == "1" ]] || fail "the spatial index is missing"

before="$(q "SELECT md5(string_agg(name || ST_AsText(geom), '|' ORDER BY name)) FROM mine_subsidence_district")"
"$HERE/../scripts/load-msd.sh" "$FILE" >/dev/null
[[ "$before" == "$(q "SELECT md5(string_agg(name || ST_AsText(geom), '|' ORDER BY name)) FROM mine_subsidence_district")" ]] || fail "a rerun changed the districts"

if "$HERE/../scripts/load-msd.sh" "$WORK/nowhere.geojson" >/dev/null 2>"$WORK/err"; then fail "a missing file should fail"; fi
grep -q "Missing" "$WORK/err" || fail "the failure should say the file is missing: $(cat "$WORK/err")"
[[ "$(q "SELECT count(*) FROM mine_subsidence_district")" == "2" ]] || fail "a failed run must leave the districts as they were"
echo "PASS: mine subsidence districts"
