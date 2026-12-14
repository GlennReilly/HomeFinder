package au.homefinder.web

import au.homefinder.shared.api.ApiContract
import au.homefinder.shared.api.TileContract
import au.homefinder.app.map.Box
import au.homefinder.app.map.LabelPlacement
import au.homefinder.app.map.LonLat
import au.homefinder.app.map.NaplanLabel
import au.homefinder.app.map.OutlinePiece
import au.homefinder.shared.model.GeoBounds
import au.homefinder.shared.model.SuburbRatingPoint
import au.homefinder.app.ui.Aria
import kotlinx.browser.document
import kotlinx.browser.window

/** Where the map starts: suburb-level zoom over Newcastle and Lake Macquarie (spec: pilot region). */
object MapDefaults {
    const val STYLE_URL: String = "https://tiles.openfreemap.org/styles/liberty"
    const val CENTRE_LONGITUDE: Double = 151.65
    const val CENTRE_LATITUDE: Double = -33.0
    const val ZOOM: Double = 10.0
    const val CONTAINER_ID: String = "map"

    /** The window property that holds the map, for the browser tests to read its layers and filters. */
    const val TEST_HOOK: String = "homefinderMap"

    /** Served next to the page by the build (see webApp/build.gradle.kts). */
    const val WORKER_URL: String = "/maplibre-gl-worker.mjs"

    /** Zoom for an address: street level, where lot outlines show and a tap selects a lot (spec zoom table). */
    const val ADDRESS_ZOOM: Double = 18.0

    /** A suburb never fills a closer view than this, however small it is. */
    const val SUBURB_MAX_ZOOM: Double = 15.0

    /** Matches the card: a side panel (360 px) from 600 px wide, a bottom sheet below (CSS). */
    const val WIDE_MIN_WIDTH_PX: Int = 600
    const val PANEL_WIDTH_PX: Int = 360
    const val SHEET_HEIGHT_PX: Int = 300
    const val MARGIN_PX: Int = 24
    const val SEARCH_BAR_PX: Int = 72
    const val FLY_MILLIS: Int = 1_200

    /** The scale bar: metric, at most this wide. CSS places it at the bottom, just left of the right-hand panel and above the map credit (at the right above the folded tab strip on a narrow window). */
    const val SCALE_MAX_WIDTH_PX: Int = 120
    const val SCALE_UNIT: String = "metric"
    const val SCALE_POSITION: String = "top-left"

    /** The north arrow: MapLibre's own compass button, kept on, with a spoken name. CSS draws it big and clear (ADR 0082). */
    const val COMPASS_CLASS: String = "maplibregl-ctrl-compass"
    const val COMPASS_LABEL: String = "Compass: north is up the arrow. Press to turn the map back to north"
}

/**
 * The MapLibre map: OpenFreeMap base, our suburb tiles above it, taps reported to [onTap]. A click on a suburb's NAPLAN label goes to [onNaplanLabel]
 * instead, never to both (ADR 0076). Tile requests to our own API carry the key as a header (ADR 0019), so the key never appears in a URL.
 */
class SuburbMap(
    apiOrigin: String,
    apiKey: String,
    private val onTap: (latitude: Double, longitude: Double, zoom: Double) -> Unit,
    private val onNaplanLabel: (suburbId: String) -> Unit = {},
) {
    private val map = createMap(apiOrigin, apiKey).also {
        // A hook for the browser tests, which read the map's layers and filters; nothing in the app uses it.
        window.asDynamic()[MapDefaults.TEST_HOOK] = it
    }

    private fun createMap(apiOrigin: String, apiKey: String): MapLibre.Map {
        MapLibre.setWorkerUrl(MapDefaults.WORKER_URL)
        return MapLibre.Map(
            jsObject(
                "container" to MapDefaults.CONTAINER_ID,
                "style" to MapDefaults.STYLE_URL,
                "center" to arrayOf(MapDefaults.CENTRE_LONGITUDE, MapDefaults.CENTRE_LATITUDE),
                "zoom" to MapDefaults.ZOOM,
                "transformRequest" to { url: String, _: String ->
                    if (url.startsWith(apiOrigin + TileContract.TILES_PREFIX)) {
                        jsObject("url" to url, "headers" to jsObject(ApiContract.API_KEY_HEADER to apiKey))
                    } else {
                        undefined
                    }
                },
            ),
        )
    }

    private var loaded = false
    private var pendingSuburb: String? = null
    private var pendingLot: String? = null
    private var pendingRatings: List<SuburbRatingPoint> = emptyList()
    private var pendingPassing: Set<String>? = null
    private var pendingNaplan: List<NaplanLabel> = emptyList()
    private var pendingMineSubsidence = false

    init {
        // maplibreCss is read so webpack keeps the stylesheet import.
        check(jsTypeOf(maplibreCss).isNotEmpty())
        map.addControl(MapLibre.NavigationControl(jsObject("showCompass" to true, "showZoom" to true, "visualizePitch" to false)), "top-left")
        // The compass button is named here so the spoken name does not depend on MapLibre's language strings.
        (document.querySelector("." + MapDefaults.COMPASS_CLASS) as? org.w3c.dom.HTMLElement)?.let {
            it.setAttribute(Aria.LABEL, MapDefaults.COMPASS_LABEL)
            it.title = MapDefaults.COMPASS_LABEL
        }
        map.addControl(MapLibre.ScaleControl(jsObject("maxWidth" to MapDefaults.SCALE_MAX_WIDTH_PX, "unit" to MapDefaults.SCALE_UNIT)), MapDefaults.SCALE_POSITION)
        // Sources and layers are added on "load": MapLibre 6 has no tile manager for a source added on "style.load".
        map.on("load") {
            map.addSource(SuburbStyle.SOURCE_ID, SuburbStyle.source(apiOrigin + TileContract.suburbsPath() + "/{z}/{x}/{y}" + TileContract.TILE_SUFFIX))
            SuburbStyle.layers().forEach { map.addLayer(it) }
            map.addSource(LotStyle.SOURCE_ID, LotStyle.source(apiOrigin + TileContract.lotsPath() + "/{z}/{x}/{y}" + TileContract.TILE_SUFFIX))
            LotStyle.layers().forEach { map.addLayer(it) }
            // The districts sit under the lot layers, so selected lots and their outlines stay on top (ADR 0084).
            map.addSource(MineSubsidenceStyle.SOURCE_ID, MineSubsidenceStyle.source(apiOrigin + TileContract.mineSubsidencePath() + "/{z}/{x}/{y}" + TileContract.TILE_SUFFIX))
            MineSubsidenceStyle.layers(pendingMineSubsidence).forEach { map.addLayer(it, LotStyle.DIM_LAYER) }
            map.addLayer(RatingStyle.farNameLayer())
            map.addSource(RatingStyle.SOURCE_ID, RatingStyle.emptySource())
            map.addLayer(RatingStyle.layer())
            map.addImage(NaplanStyle.ICON_ID, NaplanStyle.icon(), NaplanStyle.iconOptions())
            map.addSource(NaplanStyle.SOURCE_ID, NaplanStyle.emptySource())
            map.addLayer(NaplanStyle.layer())
            loaded = true
            showSelection(pendingSuburb, pendingLot)
            showRatings(pendingRatings)
            showFilter(pendingPassing)
        }
        // Settled (after a move, or once tiles have loaded): put each score label where it can be seen.
        map.on("moveend") { placeLabels() }
        map.on("idle") { placeLabels() }
        map.on("click") { event ->
            val label = naplanLabelAt(event.point)
            if (label != null) onNaplanLabel(label) else onTap(event.lngLat.lat as Double, event.lngLat.lng as Double, map.getZoom())
        }
        // A NAPLAN label can be clicked, so the pointer says so.
        map.on("mouseenter", NaplanStyle.LAYER_ID) { map.getCanvas().style.cursor = NaplanStyle.POINTER_CURSOR }
        map.on("mouseleave", NaplanStyle.LAYER_ID) { map.getCanvas().style.cursor = "" }
    }

    /** The suburb whose NAPLAN label is under a click, or null. The layer stops at the lot zoom, so in lot mode there is none to hit. */
    private fun naplanLabelAt(point: dynamic): String? {
        if (!loaded || map.getLayer(NaplanStyle.LAYER_ID) == undefined) return null
        val features = map.queryRenderedFeatures(point, jsObject("layers" to arrayOf(NaplanStyle.LAYER_ID)))
        if ((features.length as Int) == 0) return null
        return features[0].properties[NaplanStyle.SUBURB_ID] as? String
    }

    /** Shows or hides the declared mine subsidence districts (ADR 0084); they start hidden. */
    fun showMineSubsidence(shown: Boolean) {
        pendingMineSubsidence = shown
        if (!loaded) return
        val visibility = MineSubsidenceStyle.visibility(shown)
        map.setLayoutProperty(MineSubsidenceStyle.FILL_LAYER, MineSubsidenceStyle.VISIBILITY_PROPERTY, visibility)
        map.setLayoutProperty(MineSubsidenceStyle.OUTLINE_LAYER, MineSubsidenceStyle.VISIBILITY_PROPERTY, visibility)
    }

    /** Shows each suburb's NAPLAN average (ADR 0076); an empty list removes them all. */
    fun showNaplan(labels: List<NaplanLabel>) {
        pendingNaplan = labels
        naplanKey = null
        placeLabels()
    }

    /** Highlights the selected suburb (tint and outline, nothing else changes) or lot (the other lots are dimmed); null clears each. */
    fun showSelection(suburbId: String?, lotId: String?) {
        pendingSuburb = suburbId
        pendingLot = lotId
        if (!loaded) return
        map.setFilter(LotStyle.DIM_LAYER, LotStyle.dimFilter(lotId))
        map.setFilter(LotStyle.SELECTED_FILL_LAYER, LotStyle.selectedFilter(lotId))
        map.setFilter(LotStyle.SELECTED_OUTLINE_LAYER, LotStyle.selectedFilter(lotId))
        map.setFilter(SuburbStyle.SELECTED_FILL_LAYER, SuburbStyle.selectedFilter(suburbId))
        map.setFilter(SuburbStyle.SELECTED_OUTLINE_LAYER, SuburbStyle.selectedFilter(suburbId))
    }

    /** Tints the suburbs that pass the filter panel and washes out the rest; null (no filter on) clears both. */
    fun showFilter(passing: Set<String>?) {
        pendingPassing = passing
        if (!loaded) return
        map.setFilter(SuburbStyle.FILTER_MATCH_LAYER, SuburbStyle.filterMatchFilter(passing))
        map.setFilter(SuburbStyle.FILTER_DIM_LAYER, SuburbStyle.filterDimFilter(passing))
    }

    /** Shows each rated suburb's name with its star score under it, always; an empty list puts the ordinary names back. */
    fun showRatings(points: List<SuburbRatingPoint>) {
        pendingRatings = points
        if (!loaded) return
        map.setFilter(SuburbStyle.NAME_LAYER, RatingStyle.unratedFilter(points))
        map.setFilter(RatingStyle.FAR_NAME_LAYER, RatingStyle.ratedFilter(points))
        naplanKey = null
        placeLabels()
    }

    private var placedKey: String? = null
    private var naplanKey: String? = null

    /**
     * One label per rated suburb, and one per suburb with a NAPLAN average, inside the suburb and in view: its usual label point while that is on screen, otherwise
     * the visible part of the suburb nearest the middle of the view (au.homefinder.app.map.LabelPlacement). Does nothing
     * when nothing changed since the last time, so the repeated "idle" events cost almost nothing.
     */
    private fun placeLabels() {
        if (!loaded) return
        val bounds = map.getBounds()
        val view = Box(bounds.getWest() as Double, bounds.getSouth() as Double, bounds.getEast() as Double, bounds.getNorth() as Double)
        // A suburb with both labels is placed once, so its NAPLAN label sits exactly under its Homely label.
        val placed = HashMap<String, LonLat?>()
        fun place(suburbId: String, preferred: LonLat): LonLat? = placed.getOrPut(suburbId) {
            val features = map.querySourceFeatures(
                SuburbStyle.SOURCE_ID,
                jsObject("sourceLayer" to TileContract.SUBURB_POLYGON_LAYER, "filter" to jsArray("==", jsArray("get", "suburb_id"), suburbId)),
            )
            LabelPlacement.place(outlinePieces(features), view, preferred)
        }
        val labels = pendingRatings.mapNotNull { point -> place(point.suburbId, LonLat(point.longitude, point.latitude))?.let { point to it } }
        val key = labels.joinToString("|") { (point, at) -> "${point.suburbId}:${point.rating.stars}:${at.longitude}:${at.latitude}" }
        if (key != placedKey) {
            placedKey = key
            map.getSource(RatingStyle.SOURCE_ID).setData(RatingStyle.featureCollection(labels))
        }
        val rated = pendingRatings.mapTo(HashSet()) { it.suburbId }
        val naplan = pendingNaplan.mapNotNull { label -> place(label.suburbId, label.at)?.let { Triple(label, it, label.suburbId in rated) } }
        val naplanText = naplan.joinToString("|") { (label, at, isRated) -> "${label.suburbId}:${label.text}:$isRated:${at.longitude}:${at.latitude}" }
        if (naplanText != naplanKey) {
            naplanKey = naplanText
            map.getSource(NaplanStyle.SOURCE_ID).setData(NaplanStyle.featureCollection(naplan))
        }
    }

    /** The outline pieces in the GeoJSON features MapLibre returns (a polygon, or each polygon of a multipolygon). */
    private fun outlinePieces(features: dynamic): List<OutlinePiece> {
        val pieces = mutableListOf<OutlinePiece>()
        for (i in 0 until (features.length as Int)) {
            val geometry = features[i].geometry
            when (geometry.type as String) {
                "Polygon" -> pieces += piece(geometry.coordinates)
                "MultiPolygon" -> for (k in 0 until (geometry.coordinates.length as Int)) pieces += piece(geometry.coordinates[k])
            }
        }
        return pieces
    }

    private fun piece(rings: dynamic): OutlinePiece = OutlinePiece(
        (0 until (rings.length as Int)).map { r ->
            val ring = rings[r]
            (0 until (ring.length as Int)).map { p -> LonLat(ring[p][0] as Double, ring[p][1] as Double) }
        },
    )

    /** Keeps the target clear of the search box and of the card that is about to open. */
    private fun padding(): dynamic {
        val wide = window.innerWidth >= MapDefaults.WIDE_MIN_WIDTH_PX
        return jsObject(
            "top" to MapDefaults.SEARCH_BAR_PX + MapDefaults.MARGIN_PX,
            "bottom" to if (wide) MapDefaults.MARGIN_PX else MapDefaults.SHEET_HEIGHT_PX,
            "left" to MapDefaults.MARGIN_PX,
            "right" to if (wide) MapDefaults.PANEL_WIDTH_PX + MapDefaults.MARGIN_PX else MapDefaults.MARGIN_PX,
        )
    }

    /** Fits a suburb's boundary in view. */
    fun fitTo(bounds: GeoBounds) {
        map.fitBounds(
            arrayOf(arrayOf(bounds.west, bounds.south), arrayOf(bounds.east, bounds.north)),
            jsObject("padding" to padding(), "maxZoom" to MapDefaults.SUBURB_MAX_ZOOM, "duration" to MapDefaults.FLY_MILLIS),
        )
    }

    /** Flies to a point at street level. */
    fun flyToAddress(latitude: Double, longitude: Double) {
        map.flyTo(
            jsObject(
                "center" to arrayOf(longitude, latitude), "zoom" to MapDefaults.ADDRESS_ZOOM, "padding" to padding(),
                "duration" to MapDefaults.FLY_MILLIS, "essential" to true,
            ),
        )
    }
}
