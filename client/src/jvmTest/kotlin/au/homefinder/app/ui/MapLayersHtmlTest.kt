package au.homefinder.app.ui

import kotlinx.html.div
import kotlinx.html.stream.createHTML
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MapLayersHtmlTest {
    private val html = createHTML().div { mapLayerSwitches() }

    @Test
    fun `the mine subsidence districts are one labelled checkbox, off by default`() {
        assertTrue("<input type=\"checkbox\" id=\"layer-mine-subsidence\">" in html || "id=\"layer-mine-subsidence\"" in html, html)
        assertEquals(1, Regex("type=\"checkbox\"").findAll(html).count())
        assertFalse("checked" in html, "layers start off")
        assertTrue("Mine subsidence districts" in html)
        // The checkbox is inside its label, so the whole label is the click target and the name is spoken.
        assertTrue(html.indexOf("<label") < html.indexOf("<input") && html.indexOf("<input") < html.indexOf("</label>"))
    }

    @Test
    fun `the switch sits in an open Map layers group that is not a filter`() {
        assertTrue("<details class=\"$FILTER_GROUP_CLASS ${MapLayerIds.GROUP_CLASS}\" id=\"${MapLayerIds.GROUP_ID}\" open=\"open\">" in html, html)
        assertTrue("<summary>Map layers</summary>" in html, html)
        // No filter id is used, so Reset all and the filter counts never see it.
        assertEquals(null, FilterIds.criterionOf(MapLayerIds.MINE_SUBSIDENCE))
        assertEquals("filter-body", FilterIds.BODY)
    }

    @Test
    fun `the hint says the layer is not a risk assessment`() {
        assertTrue("not a subsidence risk assessment" in html)
    }

    @Test
    fun `the ids come from the named constants`() {
        assertEquals("layer-mine-subsidence", MapLayerIds.MINE_SUBSIDENCE)
        assertTrue("class=\"${MapLayerIds.SWITCH_CLASS}\"" in html)
    }
}
