package au.homefinder.shared.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MineSubsidenceStatusTest {
    @Test
    fun `a status with districts is in a district, an empty one is not`() {
        assertTrue(MineSubsidenceStatus(listOf("Newcastle")).inDistrict)
        assertFalse(MineSubsidenceStatus(emptyList()).inDistrict)
    }

    @Test
    fun `an older lot report without the field decodes with an unknown row`() {
        val full = ApiJson.parseToJsonElement(ApiJson.encodeToString(LotReport.serializer(), sample())).jsonObject
        val older = JsonObject(full - "mineSubsidence")
        val report = ApiJson.decodeFromJsonElement(LotReport.serializer(), older)
        assertTrue(report.mineSubsidence.isUnknown)
    }

    @Test
    fun `a status survives the wire`() {
        val status = Attribute(MineSubsidenceStatus(listOf("Newcastle")), Confidence.HIGH, "Spatial Services")
        val text = ApiJson.encodeToString(Attribute.serializer(MineSubsidenceStatus.serializer()), status)
        assertEquals(status, ApiJson.decodeFromString(Attribute.serializer(MineSubsidenceStatus.serializer()), text))
    }

    private fun sample() = LotReport(
        "1", null, "9001", "HAMILTON", "2303", emptyList(), Attribute(500.0, Confidence.HIGH, "x"), Attribute.unknown("x"), Attribute.unknown("x"),
        Attribute.unknown("x"), Attribute.unknown("x"), Attribute.unknown("x"), Attribute.unknown("x"), Attribute.unknown("x"), Attribute.unknown("x"),
        Attribute.unknown("x"), Attribute.unknown("x"),
    )
}
