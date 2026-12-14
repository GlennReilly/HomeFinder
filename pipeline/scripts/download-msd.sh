#!/usr/bin/env bash
# Downloads NSW Spatial Services' "Mines Subsidence District" layer (30 districts, one GeoJSON query) into data/raw/msd and prints its layout (feature count,
# property names and the first records) so it can be checked before load-msd.sh. Run by you. An existing download is kept; delete the file to fetch it again.
# Usage: download-msd.sh [dest_dir]   (default: data/raw/msd)
# A download needs no database, so this does not source common.sh (and its pipeline/.env).
set -euo pipefail
PIPELINE_DIR="$(cd "$(dirname "$0")/.." && pwd)"
RAW_DIR="${RAW_DIR:-$PIPELINE_DIR/../data/raw}"
# shellcheck disable=SC1091
set -a; . "$PIPELINE_DIR/config/msd.env"; set +a

DEST="${1:-$RAW_DIR/msd}"
FILE="$DEST/mine_subsidence_districts.geojson"
USER_AGENT="HomeFinder-personal-research/0.1"
mkdir -p "$DEST"

if [[ -f "$FILE" ]]; then
  echo "msd: already downloaded ($FILE)"
else
  curl --fail --location --silent --show-error --retry 3 --user-agent "$USER_AGENT" --output "$FILE.part" "$MSD_URL"
  # A good answer is GeoJSON with features; an error page or an ArcGIS error object is not.
  python3 -I - "$FILE.part" <<'PY' || { echo "Not a GeoJSON feature collection; check MSD_URL in config/msd.env (see the Data NSW page)" >&2; rm -f "$FILE.part"; exit 1; }
import json, sys
with open(sys.argv[1], encoding="utf-8") as f:
    doc = json.load(f)
if doc.get("type") != "FeatureCollection" or not doc.get("features"):
    sys.exit(1)
PY
  mv "$FILE.part" "$FILE"
  sha256sum "$FILE" | cut -d' ' -f1 > "$FILE.sha256"
  echo "msd: downloaded $(du -h "$FILE" | cut -f1)"
fi

echo "msd: layout (paste this back):"
python3 -I - "$FILE" <<'PY'
import json, sys
with open(sys.argv[1], encoding="utf-8") as f:
    doc = json.load(f)
features = doc["features"]
print(f"  {len(features)} features; crs {doc.get('crs', {}).get('properties', {}).get('name', 'not stated')}")
print("  geometry types: " + ", ".join(sorted({f["geometry"]["type"] for f in features if f.get("geometry")})))
print("  property names: " + ", ".join(sorted({k for f in features for k in f["properties"]})))
for f in features[:3]:
    print("  first records: " + json.dumps(f["properties"])[:300])
PY
