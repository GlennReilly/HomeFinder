#!/usr/bin/env bash
# Test of download-msd.sh against a local file:// "server": a small GeoJSON is downloaded and its layout printed, a non-GeoJSON answer is refused and an
# existing download is kept. No database or pipeline/.env needed. Usage: tests/test_download_msd.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
fail() { echo "FAIL: $1" >&2; exit 1; }
export RAW_DIR="$WORK/raw"
echo '<html>not geojson</html>' > "$WORK/page.html"
echo '{"error":{"code":400,"message":"Invalid query"}}' > "$WORK/error.json"

out="$(MSD_URL="file://$HERE/fixtures/msd/mine_subsidence_districts.geojson" "$HERE/../scripts/download-msd.sh" "$WORK/dest")"
echo "$out"
grep -q "3 features; crs EPSG:7844" <<< "$out" || fail "should print the feature count and crs: $out"
grep -q "geometry types: MultiPolygon, Polygon" <<< "$out" || fail "should print the geometry types: $out"
grep -q "districtname" <<< "$out" || fail "should print the property names: $out"
grep -q "Fixture North" <<< "$out" || fail "should print the first records: $out"
[[ -f "$WORK/dest/mine_subsidence_districts.geojson.sha256" ]] || fail "the checksum should be recorded"

out="$(MSD_URL="file://$WORK/page.html" "$HERE/../scripts/download-msd.sh" "$WORK/dest")"
grep -q "already downloaded" <<< "$out" || fail "an existing download should be kept: $out"

for bad in page.html error.json; do
  if MSD_URL="file://$WORK/$bad" "$HERE/../scripts/download-msd.sh" "$WORK/bad-$bad" >/dev/null 2>"$WORK/err"; then fail "$bad should be refused"; fi
  grep -q "Not a GeoJSON feature collection" "$WORK/err" || fail "the failure should say it is not GeoJSON: $(cat "$WORK/err")"
  [[ ! -e "$WORK/bad-$bad/mine_subsidence_districts.geojson" ]] || fail "a refused download must not leave a file behind"
done
echo "PASS: mine subsidence districts download"
