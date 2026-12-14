-- NSW declared Mine Subsidence Districts from NSW Spatial Services' "Mines Subsidence District" layer (ADR 0084). 30 districts for the whole state.
-- Shapes are served in GDA2020 (EPSG:7844), the system the lots use. The layer's end date is a far-future placeholder and is not used.
-- (c) State of New South Wales (Spatial Services, a business unit of the Department of Customer Service NSW), Creative Commons (version unconfirmed).
CREATE TABLE mine_subsidence_district (
    district_id SERIAL PRIMARY KEY,
    -- The district's name, for example "Newcastle".
    name        TEXT NOT NULL,
    -- The layer's own identifier for the district (msoid); may be null if the layer gives none.
    msoid       TEXT,
    -- Urban or rural, as the layer says (urbanity); may be null.
    urbanity    TEXT,
    loaded_on   DATE NOT NULL DEFAULT CURRENT_DATE,
    geom        geometry(MultiPolygon, 7844) NOT NULL
);

CREATE INDEX mine_subsidence_district_geom_idx ON mine_subsidence_district USING GIST (geom);
