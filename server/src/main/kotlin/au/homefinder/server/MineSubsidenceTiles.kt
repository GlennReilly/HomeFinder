package au.homefinder.server

import au.homefinder.shared.api.TileContract
import java.sql.SQLException
import javax.sql.DataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val UNDEFINED_TABLE = "42P01"

/** Where mine subsidence district tiles come from (ADR 0084). A fake stands in for it in route tests. */
interface MineSubsidenceTileSource {
    /** The Mapbox vector tile bytes for a tile, empty if no district touches it or none are loaded. */
    suspend fun tile(zoom: Int, x: Int, y: Int): ByteArray
}

/**
 * Serves the declared mine subsidence districts straight from `mine_subsidence_district`. There are only 30 for the whole state, so the GiST index
 * answers every tile and nothing is precomputed. Geometry is clipped to the tile and served in Web Mercator. Before the first load the table does not
 * exist; that is an empty tile, not an outage.
 */
class PostgisMineSubsidenceTiles(private val dataSource: DataSource) : MineSubsidenceTileSource {
    override suspend fun tile(zoom: Int, x: Int, y: Int): ByteArray = withContext(Dispatchers.IO) {
        try {
            dataSource.connection.use { connection ->
                connection.prepareStatement(TILE_SQL).use { statement ->
                    statement.setInt(1, zoom); statement.setInt(2, x); statement.setInt(3, y)
                    // The order follows the placeholders in the SQL: ST_AsMVT extent, then ST_AsMVTGeom extent and buffer.
                    statement.setInt(4, PostgisSuburbTiles.EXTENT); statement.setInt(5, PostgisSuburbTiles.EXTENT)
                    statement.setInt(6, PostgisSuburbTiles.BUFFER)
                    statement.executeQuery().use { rows -> if (rows.next()) rows.getBytes(1) ?: ByteArray(0) else ByteArray(0) }
                }
            }
        } catch (failure: SQLException) {
            if (failure.sqlState == UNDEFINED_TABLE) ByteArray(0) else throw failure
        }
    }

    private companion object {
        const val GDA2020_SRID = 7844
        const val LAYER = TileContract.MINE_SUBSIDENCE_POLYGON_LAYER

        val TILE_SQL = """
            WITH bounds AS (SELECT ST_TileEnvelope(?, ?, ?) AS geom)
            SELECT COALESCE(ST_AsMVT(t.*, '$LAYER', ?, 'geom'), ''::bytea) FROM (
                SELECT d.name AS district_name, ST_AsMVTGeom(ST_Transform(d.geom, 3857), b.geom, ?, ?, true) AS geom
                FROM mine_subsidence_district d, bounds b
                WHERE d.geom && ST_Transform(b.geom, $GDA2020_SRID)
            ) t WHERE t.geom IS NOT NULL
        """.trimIndent()
    }
}
