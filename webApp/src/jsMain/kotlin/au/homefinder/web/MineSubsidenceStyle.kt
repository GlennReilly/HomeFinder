package au.homefinder.web

import au.homefinder.shared.api.TileContract

/**
 * How the declared mine subsidence districts are drawn (ADR 0084): a translucent amber fill and an outline, under the lot layers, hidden until the
 * "Mine subsidence districts" checkbox is ticked. One source serves all 30 districts from zoom 5; MapLibre over-zooms it beyond zoom 14.
 */
object MineSubsidenceStyle {
    const val SOURCE_ID: String = "mine-subsidence"
    const val FILL_LAYER: String = "mine-subsidence-fill"
    const val OUTLINE_LAYER: String = "mine-subsidence-outline"

    const val VISIBLE: String = "visible"
    const val HIDDEN: String = "none"
    private const val VISIBILITY = "visibility"

    private const val FILL = "rgba(217,119,6,0.22)"
    private const val OUTLINE = "rgba(180,83,9,0.9)"
    private const val OUTLINE_WIDTH = 1.5

    fun source(tilesUrl: String): dynamic = jsObject(
        "type" to "vector",
        "tiles" to arrayOf(tilesUrl),
        "minzoom" to TileContract.MINE_SUBSIDENCE_MIN_ZOOM,
        "maxzoom" to TileContract.MINE_SUBSIDENCE_MAX_ZOOM,
    )

    fun visibility(shown: Boolean): String = if (shown) VISIBLE else HIDDEN

    private fun layer(id: String, type: String, paint: dynamic, shown: Boolean): dynamic = jsObject(
        "id" to id, "type" to type, "source" to SOURCE_ID, "source-layer" to TileContract.MINE_SUBSIDENCE_POLYGON_LAYER,
        "layout" to jsObject(VISIBILITY to visibility(shown)), "paint" to paint,
    )

    /** Bottom to top: the fill, then the outline. */
    fun layers(shown: Boolean): List<dynamic> = listOf(
        layer(FILL_LAYER, "fill", jsObject("fill-color" to FILL), shown),
        layer(OUTLINE_LAYER, "line", jsObject("line-color" to OUTLINE, "line-width" to OUTLINE_WIDTH), shown),
    )

    /** The layout property the checkbox sets on both layers. */
    const val VISIBILITY_PROPERTY: String = VISIBILITY
}
