package au.homefinder.server

import au.homefinder.shared.api.TileContract
import java.sql.DriverManager
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the real lot tiles and lookups against PostGIS; see [PostgisSuburbTilesIntegrationTest] for how to supply a database. */
class PostgisLotIntegrationTest {
    private val url = System.getenv("HOMEFINDER_TEST_DB_URL")
    private val user = System.getenv("HOMEFINDER_TEST_DB_USER").orEmpty()
    private val password = System.getenv("HOMEFINDER_TEST_DB_PASSWORD").orEmpty()

    private fun box(x0: Double, y0: Double, x1: Double, y1: Double) =
        "ST_Multi(ST_GeomFromText('POLYGON(($x0 $y0, $x1 $y0, $x1 $y1, $x0 $y1, $x0 $y0))', 7844))"

    private fun lot(id: String, label: String, key: String, geom: String) =
        "INSERT INTO lot (lot_id, lot_id_string, parcel_key, plan_label, suburb_id, geom) VALUES ('$id', '$label', '$key', 'DP1', '9001', $geom)"

    private fun address(pid: String, flat: String?, number: String, lon: Double, lat: Double) =
        "INSERT INTO address (gnaf_pid, flat_number, number_first, street_name, street_type, locality_name, state, postcode, source_release, geom) " +
            "VALUES ('$pid', ${flat?.let { "'$it'" } ?: "NULL"}, '$number', 'MAIN', 'STREET', 'HAMILTON', 'NSW', '2303', 'test', ST_SetSRID(ST_MakePoint($lon, $lat), 7844))"

    @BeforeEach
    fun seed() {
        assumeTrue(!url.isNullOrBlank(), "no test database configured")
        DriverManager.getConnection(url, user, password).use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("TRUNCATE suburb, address CASCADE")
                statement.execute(
                    "INSERT INTO suburb (suburb_id, name, postcode, geom) VALUES ('9001', 'HAMILTON', '2303', ${box(151.74, -32.93, 151.76, -32.91)})",
                )
                // Lot 1001: about 18.6 m x 33 m; 1002 is its neighbour; 1003 is a strata parcel; 1004 is a huge lot around both.
                statement.execute(lot("1001", "1//DP100", "1/100", box(151.7500, -32.9203, 151.7502, -32.9200)))
                statement.execute(lot("1002", "2//DP100", "2/100", box(151.7502, -32.9203, 151.7504, -32.9200)))
                statement.execute(lot("1003", "1//SP555", "1/SP555", box(151.7510, -32.9203, 151.7513, -32.9200)))
                statement.execute(lot("1004", "9//DP9", "9/9", box(151.7490, -32.9210, 151.7520, -32.9190)))
                statement.execute(address("G1", null, "12", 151.7501, -32.92015))
                statement.execute(address("G2", "3", "12", 151.7501, -32.92016))
                statement.execute(address("G3", null, "9", 151.7501, -32.92017))
                statement.execute("INSERT INTO address_lot (gnaf_pid, lot_id, method) VALUES ('G1', '1001', 'legal_parcel_id'), ('G2', '1001', 'legal_parcel_id'), ('G3', '1001', 'point_in_polygon')")
            }
        }
    }

    private fun withLots(block: suspend (PostgisLotDirectory, PostgisLotTiles) -> Unit) {
        val dataSource = PostgisSuburbTiles.connect(DatabaseConfig(url, user, password))
        try { runBlocking { block(PostgisLotDirectory(dataSource), PostgisLotTiles(dataSource)) } } finally { dataSource.close() }
    }

    private fun tileOf(longitude: Double, latitude: Double, zoom: Int): Pair<Int, Int> {
        val n = 2.0.pow(zoom)
        val sinLat = sin(Math.toRadians(latitude))
        return floor((longitude + 180) / 360 * n).toInt() to floor((0.5 - ln((1 + sinLat) / (1 - sinLat)) / (4 * PI)) * n).toInt()
    }

    /** Counts features per layer by walking the protobuf: Tile.layers = 3, Layer.name = 1, Layer.features = 2. */
    private fun featureCounts(tile: ByteArray): Map<String, Int> {
        val counts = linkedMapOf<String, Int>()
        walk(tile, 0, tile.size) { field, start, end ->
            if (field == 3) {
                var name = ""
                var features = 0
                walk(tile, start, end) { inner, s, e ->
                    if (inner == 1) name = String(tile, s, e - s)
                    if (inner == 2) features++
                }
                counts[name] = features
            }
        }
        return counts
    }

    private fun walk(bytes: ByteArray, from: Int, to: Int, onMessage: (field: Int, start: Int, end: Int) -> Unit) {
        var i = from
        fun varint(): Long { var r = 0L; var shift = 0; while (true) { val b = bytes[i++].toInt(); r = r or ((b and 0x7F).toLong() shl shift); if (b and 0x80 == 0) return r; shift += 7 } }
        while (i < to) {
            val tag = varint().toInt()
            when (tag and 7) {
                0 -> varint()
                2 -> { val length = varint().toInt(); onMessage(tag ushr 3, i, i + length); i += length }
                1 -> i += 8
                5 -> i += 4
                else -> error("wire type ${tag and 7}")
            }
        }
    }

    @Test
    fun `a street-level tile holds the lots under it in the lot layer`() = withLots { _, tiles ->
        val (x, y) = tileOf(151.7501, -32.9201, TileContract.LOTS_MIN_ZOOM)
        val counts = featureCounts(tiles.tile(TileContract.LOTS_MIN_ZOOM, x, y))
        assertEquals(mapOf(TileContract.LOT_POLYGON_LAYER to 4), counts)
    }

    @Test
    fun `a tile over empty ground is empty`() = withLots { _, tiles ->
        assertEquals(0, tiles.tile(TileContract.LOTS_MIN_ZOOM, 0, 0).size)
    }

    @Test
    fun `a point finds the smallest lot that covers it`() = withLots { directory, _ ->
        // Lot 1004 surrounds everything; the small lot must win inside it.
        assertEquals("1001", directory.findAt(latitude = -32.92015, longitude = 151.7501)?.lotId)
        assertEquals("1002", directory.findAt(latitude = -32.92015, longitude = 151.7503)?.lotId)
        assertEquals("1004", directory.findAt(latitude = -32.9195, longitude = 151.7495)?.lotId)
        assertNull(directory.findAt(latitude = -33.87, longitude = 151.21))
        assertNull(directory.findAt(latitude = 151.7501, longitude = -32.92015)) // not swapped
    }

    @Test
    fun `a lot is found by id with its suburb, area and formatted addresses in street order`() = withLots { directory, _ ->
        val lot = assertNotNull(directory.find("1001"))
        assertEquals("1//DP100", lot.parcelLabel)
        assertEquals("HAMILTON", lot.suburbName)
        assertEquals("2303", lot.postcode)
        assertTrue(lot.areaM2 in 560.0..680.0, "0.0002 x 0.0003 degrees near -32.92 is about 620 square metres, got ${lot.areaM2}")
        assertEquals(
            listOf("9 MAIN STREET, HAMILTON NSW 2303", "12 MAIN STREET, HAMILTON NSW 2303", "3/12 MAIN STREET, HAMILTON NSW 2303"),
            lot.addresses,
        )
        assertEquals(emptyList(), assertNotNull(directory.find("1002")).addresses)
    }

    @Test
    fun `a strata lot is recognised from its parcel key`() = withLots { directory, _ ->
        assertTrue(LotReportFactory.isStrata(assertNotNull(directory.find("1003")).parcelKey))
        assertTrue(!LotReportFactory.isStrata(assertNotNull(directory.find("1001")).parcelKey))
    }

    @Test
    fun `an unknown or hostile id finds nothing`() = withLots { directory, _ ->
        assertNull(directory.find("424242"))
        assertNull(directory.find("1001' OR '1'='1"))
        assertNull(directory.find(""))
    }

    private fun execute(vararg statements: String) = DriverManager.getConnection(url, user, password).use { connection ->
        connection.createStatement().use { statement -> statements.forEach { statement.execute(it) } }
    }

    @Test
    fun `proximity is read nearest first with the park area and the data's date`() = withLots { directory, _ ->
        execute(
            "TRUNCATE osm_import, lot_nearest, lot_amenity",
            "INSERT INTO osm_import (imported_at, osm_base, features) VALUES ('2026-10-30 08:00+00', '2026-10-29 22:00+00', 7)",
            "INSERT INTO lot_nearest (lot_id, kind, rank, osm_type, osm_id, name, distance_m) VALUES " +
                "('1001', 'park', 2, 'way', 2, NULL, 374.2), ('1001', 'park', 1, 'way', 1, 'Big Park', 187.5), " +
                "('1001', 'beach', 1, 'way', 3, 'Ocean Beach', 1794.0), ('1002', 'mall', 1, 'way', 4, 'Mall', 50.0)",
            "INSERT INTO lot_amenity (lot_id, park_area_radius_m2) VALUES ('1001', 50170.5)",
        )
        val proximity = assertNotNull(directory.proximity("1001"))
        assertEquals(java.time.LocalDate.of(2026, 10, 29).let { kotlinx.datetime.LocalDate(it.year, it.monthValue, it.dayOfMonth) }, proximity.osmAsOf)
        assertEquals(50170.5, proximity.parkAreaM2)
        assertEquals(listOf("Big Park", null), proximity.of("park").map { it.name })
        assertEquals(187.5, proximity.of("park").first().distanceM)
        assertEquals("Ocean Beach", proximity.of("beach").single().name)
        assertEquals(emptyList(), proximity.of("supermarket"))
        // Another lot sees only its own rows; a lot with none still gets the import date and no park area.
        assertEquals(listOf("Mall"), assertNotNull(directory.proximity("1002")).of("mall").map { it.name })
        assertNull(assertNotNull(directory.proximity("1003")).parkAreaM2)
        assertEquals(emptyList(), assertNotNull(directory.proximity("1003")).nearest)
    }

    @Test
    fun `without an import there is no proximity data`() = withLots { directory, _ ->
        execute("TRUNCATE osm_import")
        assertNull(directory.proximity("1001"))
    }

    @Test
    fun `terrain is read per lot, a lot without a row has no coverage, and an empty table means nothing is loaded`() = withLots { directory, _ ->
        execute("TRUNCATE lot_terrain")
        assertNull(directory.terrain("1001"), "nothing loaded yet")
        execute("INSERT INTO lot_terrain (lot_id, elevation_m, mean_slope_pct, max_slope_pct, pixels, dem_loaded_on) VALUES ('1001', 35.5, 12.25, 21.5, 418, '2026-10-30'), ('1002', 8, NULL, NULL, 1, '2026-10-30')")
        val data = assertNotNull(directory.terrain("1001"))
        assertEquals(kotlinx.datetime.LocalDate(2026, 10, 30), data.loadedOn)
        assertEquals(LotTerrain(35.5, 12.25, 21.5, 418), data.terrain)
        assertEquals(LotTerrain(8.0, null, null, 1), assertNotNull(directory.terrain("1002")).terrain)
        assertNull(assertNotNull(directory.terrain("1003")).terrain, "loaded, but this lot has no coverage")
        assertNull(assertNotNull(directory.terrain("1001' OR '1'='1")).terrain)
    }

    @Test
    fun `drainage is read per lot, a lot without a row has no result, and an empty table means nothing is loaded`() = withLots { directory, _ ->
        execute("TRUNCATE lot_drainage")
        assertNull(directory.drainage("1001"), "nothing loaded yet")
        execute("INSERT INTO lot_drainage (lot_id, height_above_drainage_m, stream_catchment_ha, computed_on) VALUES ('1001', 0.45, 20.9, '2026-11-04')")
        val data = assertNotNull(directory.drainage("1001"))
        assertEquals(kotlinx.datetime.LocalDate(2026, 11, 4), data.computedOn)
        assertEquals(LotDrainage(0.45, 20.9), data.drainage)
        assertNull(assertNotNull(directory.drainage("1002")).drainage, "loaded, but this lot has no result")
        assertNull(assertNotNull(directory.drainage("1001' OR '1'='1")).drainage)
    }

    @Test
    fun `drainage also carries the share of the suburb's lots under 1 m and how many lots that rests on`() = withLots { directory, _ ->
        execute(
            "TRUNCATE lot_drainage",
            "INSERT INTO lot_drainage (lot_id, height_above_drainage_m, stream_catchment_ha, computed_on) VALUES " +
                "('1001', 0.4, 20.9, '2026-11-04'), ('1002', 3.0, 5.0, '2026-11-04'), ('1003', 0.6, 9.0, '2026-11-04')",
        )
        val data = assertNotNull(directory.drainage("1002"))
        assertEquals(3, data.suburbLotsWithResult)
        assertEquals(2.0 / 3.0, assertNotNull(data.suburbUnderOneMetreShare), 1e-9)
        execute("TRUNCATE lot_drainage")
    }

    @Test
    fun `a database without the drainage table has no drainage rather than an error`() = withLots { directory, _ ->
        execute("ALTER TABLE lot_drainage RENAME TO lot_drainage_hidden")
        try {
            assertNull(directory.drainage("1001"))
        } finally {
            execute("ALTER TABLE lot_drainage_hidden RENAME TO lot_drainage")
        }
    }

    @Test
    fun `the catchments covering a lot are read with their schools, a lot in no zone has none, and no catchments means nothing is loaded`() = withLots { directory, _ ->
        execute("TRUNCATE school_catchment", "TRUNCATE school")
        assertNull(directory.catchments("1001"), "nothing loaded yet")
        // Lot 1001 is at about 151.7501, -32.9202: inside the primary box and the high box, but the primary box has a hole elsewhere.
        execute(
            "INSERT INTO school (school_code, name, level_label, icsea, enrolment_fte, website, geom, extracted_on) VALUES " +
                "(10, 'Hamilton Public School', 'Primary School', 1051, 412.4, 'https://hamilton.schools.nsw.gov.au', ST_SetSRID(ST_MakePoint(151.7520, -32.9202), 7844), '2026-10-30')",
            "INSERT INTO school_catchment (school_code, level, catch_type, name, years, enrolment_year, geom) VALUES " +
                "(10, 'PRIMARY', 'PRIMARY', 'Hamilton PS', 'K-6', 2026, ST_Multi(ST_MakeEnvelope(151.74, -32.93, 151.76, -32.91, 7844))), " +
                "(20, 'HIGH', 'HIGH_COED', 'Newcastle HS', '7-12', 2026, ST_Multi(ST_MakeEnvelope(151.70, -32.95, 151.80, -32.90, 7844))), " +
                "(30, 'PRIMARY', 'PRIMARY', 'Far PS', 'K-6', 2026, ST_Multi(ST_MakeEnvelope(152.50, -33.50, 152.60, -33.40, 7844)))",
        )
        val data = assertNotNull(directory.catchments("1001"))
        assertEquals(listOf(20, 10), data.zones.map { it.schoolCode })
        assertEquals(listOf("HIGH", "PRIMARY"), data.zones.map { it.level }, "ordered by level")
        val primary = data.zones.first { it.level == "PRIMARY" }
        assertEquals(SchoolRecord(10, "Hamilton Public School", "Primary School", 1051, 412, "https://hamilton.schools.nsw.gov.au"), primary.school)
        assertEquals("K-6", primary.years)
        assertEquals(2026, primary.enrolmentYear)
        assertNull(data.zones.first { it.level == "HIGH" }.school, "no school row for code 20: the Department's name is used")
        assertEquals(2, data.zones.size, "the far zone does not cover the lot")
        assertEquals(emptyList(), assertNotNull(directory.catchments("no-such-lot")).zones, "catchments are loaded, but no lot, so no zone")
        assertEquals(emptyList(), assertNotNull(directory.catchments("1001' OR '1'='1")).zones)
        execute("TRUNCATE school_catchment", "TRUNCATE school")
    }

    @Test
    fun `a lot touching a declared mine subsidence district is in it, any overlap counts, and no districts means nothing is loaded`() = withLots { directory, _ ->
        execute("TRUNCATE mine_subsidence_district")
        assertNull(directory.mineSubsidence("1001"), "nothing loaded yet")
        // Lot 1001 spans 151.7500 to 151.7502. One district only overlaps its eastern edge, one covers lot 1003 entirely, one is far away.
        execute(
            "INSERT INTO mine_subsidence_district (name, geom) VALUES " +
                "('Edge', ST_Multi(ST_MakeEnvelope(151.7501, -32.9205, 151.7504, -32.9198, 7844))), " +
                "('Covers 1003', ST_Multi(ST_MakeEnvelope(151.7505, -32.9210, 151.7520, -32.9190, 7844))), " +
                "('Far', ST_Multi(ST_MakeEnvelope(152.5, -33.5, 152.6, -33.4, 7844)))",
        )
        assertEquals(listOf("Edge"), assertNotNull(directory.mineSubsidence("1001")).districts, "an overlap of the edge counts")
        assertEquals(listOf("Covers 1003"), assertNotNull(directory.mineSubsidence("1003")).districts)
        assertEquals(listOf("Covers 1003", "Edge"), assertNotNull(directory.mineSubsidence("1004")).districts, "a lot touching two districts names both, in name order")
        assertEquals(listOf("Edge"), assertNotNull(directory.mineSubsidence("1002")).districts, "a distant district is not touched")
        assertNull(directory.mineSubsidence("no-such-lot"), "no such lot: nothing to say")
        assertNull(directory.mineSubsidence("1001' OR '1'='1"))
        execute("TRUNCATE mine_subsidence_district")
    }

    @Test
    fun `a lot in no declared district reports an empty list once districts are loaded`() = withLots { directory, _ ->
        execute("TRUNCATE mine_subsidence_district", "INSERT INTO mine_subsidence_district (name, geom) VALUES ('Far', ST_Multi(ST_MakeEnvelope(152.5, -33.5, 152.6, -33.4, 7844)))")
        assertEquals(emptyList(), assertNotNull(directory.mineSubsidence("1001")).districts)
        execute("TRUNCATE mine_subsidence_district")
    }

    @Test
    fun `a database without the mine subsidence table has no districts rather than an error`() = withLots { directory, _ ->
        execute("ALTER TABLE mine_subsidence_district RENAME TO mine_subsidence_district_hidden")
        val dataSource = PostgisSuburbTiles.connect(DatabaseConfig(url, user, password))
        try {
            assertNull(directory.mineSubsidence("1001"))
            assertEquals(0, runBlocking { PostgisMineSubsidenceTiles(dataSource).tile(TileContract.MINE_SUBSIDENCE_MIN_ZOOM, 0, 0) }.size)
        } finally {
            dataSource.close()
            execute("ALTER TABLE mine_subsidence_district_hidden RENAME TO mine_subsidence_district")
        }
    }

    @Test
    fun `a mine subsidence tile holds the district polygons with their names and is empty elsewhere`() = withLots { _, _ ->
        execute("TRUNCATE mine_subsidence_district", "INSERT INTO mine_subsidence_district (name, geom) VALUES ('Edge', ST_Multi(ST_MakeEnvelope(151.7, -32.95, 151.8, -32.9, 7844)))")
        val dataSource = PostgisSuburbTiles.connect(DatabaseConfig(url, user, password))
        try {
            val tiles = PostgisMineSubsidenceTiles(dataSource)
            val (x, y) = tileOf(151.75, -32.92, TileContract.MINE_SUBSIDENCE_MAX_ZOOM)
            val tile = runBlocking { tiles.tile(TileContract.MINE_SUBSIDENCE_MAX_ZOOM, x, y) }
            assertEquals(mapOf(TileContract.MINE_SUBSIDENCE_POLYGON_LAYER to 1), featureCounts(tile))
            assertTrue(String(tile).contains("district_name") && String(tile).contains("Edge"))
            assertEquals(0, runBlocking { tiles.tile(TileContract.MINE_SUBSIDENCE_MAX_ZOOM, 0, 0) }.size)
        } finally {
            dataSource.close()
            execute("TRUNCATE mine_subsidence_district")
        }
    }

    @Test
    fun `a database without the catchments table has no catchments rather than an error`() = withLots { directory, _ ->
        execute("ALTER TABLE school_catchment RENAME TO school_catchment_hidden")
        try {
            assertNull(directory.catchments("1001"))
        } finally {
            execute("ALTER TABLE school_catchment_hidden RENAME TO school_catchment")
        }
    }

    @Test
    fun `the nearest schools are read in metre order from the lot, and no school data means nothing is loaded`() = withLots { directory, _ ->
        execute("TRUNCATE school")
        assertNull(directory.schools("1001"), "nothing loaded yet")
        // Lot 1001 is at about 151.7501, -32.9202. The primary school is about 200 m east, the high school about 1 km east, the far one about 11 km.
        execute(
            "INSERT INTO school (school_code, name, level_label, icsea, enrolment_fte, website, geom, extracted_on) VALUES " +
                "(1, 'High', 'Secondary School', 1020, 900.5, 'https://high.schools.nsw.gov.au', ST_SetSRID(ST_MakePoint(151.7610, -32.9202), 7844), '2026-10-30'), " +
                "(2, 'Primary', 'Primary School', NULL, NULL, NULL, ST_SetSRID(ST_MakePoint(151.7521, -32.9202), 7844), '2026-10-30'), " +
                "(3, 'Far', 'Primary School', 1100, 400, NULL, ST_SetSRID(ST_MakePoint(151.8500, -32.9202), 7844), '2026-10-30')",
        )
        val data = assertNotNull(directory.schools("1001"))
        assertEquals(kotlinx.datetime.LocalDate(2026, 10, 30), data.extractedOn)
        assertEquals(listOf("Primary", "High", "Far"), data.candidates.map { it.school.name }, "nearest first")
        assertTrue(data.candidates[0].distanceM in 150.0..250.0, "about 200 m, was ${data.candidates[0].distanceM}")
        assertTrue(data.candidates[1].distanceM in 900.0..1_100.0)
        assertEquals(SchoolRecord(1, "High", "Secondary School", 1020, 901, "https://high.schools.nsw.gov.au"), data.candidates[1].school)
        assertEquals(null, data.candidates[0].school.icsea, "an unpublished ICSEA stays null")
        assertNull(directory.schools("no-such-lot"))
        assertNull(directory.schools("1001' OR '1'='1"))
    }

    @Test
    fun `a database without the school table has no schools for a lot rather than an error`() = withLots { directory, _ ->
        execute("ALTER TABLE school RENAME TO school_hidden")
        try {
            assertNull(directory.schools("1001"))
        } finally {
            execute("ALTER TABLE school_hidden RENAME TO school")
        }
    }

    @Test
    fun `a database without the terrain table has no terrain rather than an error`() = withLots { directory, _ ->
        execute("ALTER TABLE lot_terrain RENAME TO lot_terrain_hidden")
        try {
            assertNull(directory.terrain("1001"))
        } finally {
            execute("ALTER TABLE lot_terrain_hidden RENAME TO lot_terrain")
        }
    }

    @Test
    fun `a database without the proximity tables has no proximity rather than an error`() = withLots { directory, _ ->
        execute("ALTER TABLE osm_import RENAME TO osm_import_hidden")
        try {
            assertNull(directory.proximity("1001"))
        } finally {
            execute("ALTER TABLE osm_import_hidden RENAME TO osm_import")
        }
    }

    @Test
    fun `a hostile lot id finds nothing`() = withLots { directory, _ ->
        execute("TRUNCATE osm_import", "INSERT INTO osm_import (imported_at, osm_base, features) VALUES (now(), NULL, 0)")
        assertEquals(emptyList(), assertNotNull(directory.proximity("1001' OR '1'='1")).nearest)
    }
}
