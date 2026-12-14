package au.homefinder.app.ui

import kotlinx.html.FlowContent
import kotlinx.html.InputType
import kotlinx.html.details
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.summary
import kotlinx.html.title

/**
 * The "Map layers" group of the Filters tab (ADR 0085, moving the switch of ADR 0084): a foldable group, open at first so the switch is in sight, holding one
 * checkbox per extra map layer. Every layer starts off, so the checkbox is drawn unchecked; the page shows or hides the layer when it changes. The
 * switches are not filters: they take no part in "Reset all filters" or in the match counts. The label's `title` says what the layer is not.
 */
fun FlowContent.mapLayerSwitches() {
    details("$FILTER_GROUP_CLASS ${MapLayerIds.GROUP_CLASS}") {
        id = MapLayerIds.GROUP_ID
        attributes["open"] = "open"
        summary { +MapLayerIds.GROUP_TITLE }
        label(MapLayerIds.SWITCH_CLASS) {
            title = MapLayerIds.MINE_SUBSIDENCE_HINT
            input(InputType.checkBox) {
                id = MapLayerIds.MINE_SUBSIDENCE
                checked = false
            }
            +" ${MapLayerIds.MINE_SUBSIDENCE_LABEL}"
        }
    }
}
