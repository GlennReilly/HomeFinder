-- Builds mine_subsidence_district from stg.msd_json (the one-line GeoJSON of NSW Spatial Services' "Mines Subsidence District" layer, ADR 0084).
-- Property names are matched without regard to case. Shapes are already GDA2020 (EPSG:7844); ST_MakeValid repairs self-touching rings, keeping only
-- the polygon parts. A district with nothing left after repair, or without a name, is dropped. The layer's end date is a placeholder and is not read.
BEGIN;
TRUNCATE mine_subsidence_district RESTART IDENTITY;

INSERT INTO mine_subsidence_district (name, msoid, urbanity, geom)
SELECT p ->> 'districtname', p ->> 'msoid', p ->> 'urbanity', g.geom
FROM stg.msd_json,
     jsonb_array_elements(doc::jsonb -> 'features') AS f,
     LATERAL (SELECT coalesce(jsonb_object_agg(lower(k), v), '{}'::jsonb) AS p FROM jsonb_each_text(f -> 'properties') AS e(k, v)) lowered,
     LATERAL (SELECT ST_Multi(ST_CollectionExtract(ST_MakeValid(ST_SetSRID(ST_GeomFromGeoJSON((f -> 'geometry')::text), 7844)), 3)) AS geom) g
WHERE coalesce(p ->> 'districtname', '') <> '' AND NOT ST_IsEmpty(g.geom);

INSERT INTO pipeline_run (stage, input_versions, finished_at)
VALUES ('mine_subsidence_district', jsonb_build_object('features', (SELECT jsonb_array_length(doc::jsonb -> 'features') FROM stg.msd_json), 'loaded', (SELECT count(*) FROM mine_subsidence_district)), now());

COMMIT;
