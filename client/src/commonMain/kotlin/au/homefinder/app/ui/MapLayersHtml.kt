package au.homefinder.app.ui

import kotlinx.html.FlowContent
import kotlinx.html.InputType
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.title

/**
 * The switches for the map's extra layers (ADR 0084). Every layer starts off, so the checkbox is drawn unchecked; the page shows or hides the layer when it
 * changes. The label's `title` says what the layer is not.
 */
fun FlowContent.mapLayerSwitches() {
    label(MapLayerIds.SWITCH_CLASS) {
        title = MapLayerIds.MINE_SUBSIDENCE_HINT
        input(InputType.checkBox) {
            id = MapLayerIds.MINE_SUBSIDENCE
            checked = false
        }
        +" ${MapLayerIds.MINE_SUBSIDENCE_LABEL}"
    }
}
