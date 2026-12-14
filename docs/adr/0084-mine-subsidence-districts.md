# 0084. Mine subsidence districts: a map layer and a Lot Card row

Status: Accepted

## Context

Much of Newcastle and Lake Macquarie lies over old coal workings, and building there needs approval from Subsidence Advisory NSW. Whether a block is inside a
declared Mine Subsidence District is worth knowing early, and NSW Spatial Services publishes the boundaries as an open layer (30 districts for the whole state)
in GDA2020 (EPSG:7844), the same system as the lots. The layer has the fields `districtname`, `msoid`, `urbanity`, `startdate` and `enddate`; the end date is a
far-future placeholder. The user chose a checkbox that is off by default, and the layer and the Lot Card row in one change.

## Decision

- **Data.** NSW Spatial Services' "Mines Subsidence District" layer
  (https://portal.spatial.nsw.gov.au/server/rest/services/NSW_Administrative_Boundaries_Theme_multiCRS/FeatureServer/7; dataset page
  https://data.nsw.gov.au/data/dataset/c34f8bad-2e9f-47d1-a780-8266ec303590). One plain published REST query returns every district as GeoJSON
  (`pipeline/scripts/download-msd.sh`, which only does that one request and prints the layout; nothing is scraped). `pipeline/scripts/load-msd.sh` loads it into
  `mine_subsidence_district` (migration V28: name, msoid, urbanity, MultiPolygon 7844, GiST index). Features without a name are dropped and counted. The end date is
  not used, because it is a placeholder.
- **Licence.** The portal says only "Creative Commons"; the version is unconfirmed (normally CC BY 4.0). Recorded here as "CC, version unconfirmed", for personal use.
  Credit: (c) State of New South Wales (Spatial Services, a business unit of the Department of Customer Service NSW). The Lot Card row's source line carries it.
- **Map layer.** Tiles at `/tiles/mine-subsidence/{z}/{x}/{y}.pbf` (layer `district`, property `district_name`), zoom 5 to 14 from one source, served straight from
  PostGIS (30 features, no precomputing). MapLibre draws a translucent amber fill and an outline under the lot layers, hidden at first. A checkbox, "Mine subsidence
  districts", at the bottom left of the map, off by default, sets the layers' visibility. Ids and classes are named constants (`MapLayerIds`).
- **Lot Card.** A row "Mine subsidence district" in the block group, after Height above drainage. The server uses `ST_Intersects` of the district with the lot's
  boundary: any overlap counts, so a lot on the edge is in the district, and a lot touching two names both. The value is the district name(s) or "Not in a declared
  district". With no districts loaded the row is unknown (and so left off the card, as every row with no data is, ADR 0058), not "Not in a declared district".
- **Wording.** The note says it is not a subsidence risk assessment, and that not being in a district does not mean there is no mining under or near the lot.

## Consequences

- The user runs `pipeline/scripts/download-msd.sh` then `pipeline/scripts/load-msd.sh` once; the lots must already be loaded for the load script to report how many lots touch a district.
- A district boundary can change; re-run both scripts (delete `data/raw/msd/mine_subsidence_districts.geojson` first to fetch it again).
- Confidence is HIGH for the overlay itself, not for what it means for a building; a district says nothing about the depth, age or stability of workings.
- The PDF export lists suburbs, not lots, so it is unchanged. The suburb card has no row for this.
- The licence version should be confirmed on the Data NSW page before the data is shown to anyone else.
