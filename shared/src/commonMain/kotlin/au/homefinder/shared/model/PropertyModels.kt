package au.homefinder.shared.model

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/**
 * Aspect of the backyard. [bearingDegrees] runs from the dwelling centroid to the rear boundary midpoint, clockwise
 * from true north (0 up to but excluding 360). North-facing means the garden lies within 45 degrees of north.
 */
@Serializable
data class AspectResult(
    val bearingDegrees: Double,
    val isNorthFacing: Boolean,
    val lotShape: LotShape,
) {
    init {
        require(bearingDegrees >= 0.0 && bearingDegrees < FULL_TURN_DEGREES) { "Bearing must be in [0, 360)" }
    }

    val isAmbiguous: Boolean get() = lotShape != LotShape.REGULAR

    companion object {
        const val NORTH_FACING_TOLERANCE_DEGREES: Double = 45.0
        private const val FULL_TURN_DEGREES = 360.0

        fun isNorthFacing(bearingDegrees: Double): Boolean {
            val fromNorth = minOf(bearingDegrees, FULL_TURN_DEGREES - bearingDegrees)
            return fromNorth <= NORTH_FACING_TOLERANCE_DEGREES
        }

        fun of(bearingDegrees: Double, lotShape: LotShape): AspectResult =
            AspectResult(bearingDegrees, isNorthFacing(bearingDegrees), lotShape)
    }
}

/** A flood result: the class and, where a study gives it, the annual exceedance probability of the event in percent. */
@Serializable
data class FloodRisk(val floodClass: FloodClass, val aepPercent: Double? = null)

@Serializable
data class SlopeSummary(
    val meanPercent: Double,
    val maxPercent: Double,
    val slopeClass: SlopeClass,
    /** Which way the lot falls; null until that is worked out (it needs the street side of the lot). */
    val fall: FallDirection? = null,
) {
    init {
        require(meanPercent >= 0.0 && maxPercent >= meanPercent) { "Slope must satisfy 0 <= mean <= max" }
    }
}

/**
 * Where a lot's water goes (ADR 0040): the lot's ground height above the first stream it drains to, and the size of that stream's catchment
 * in hectares (a gully draining 5 ha or a creek draining hundreds). Derived from the 5 m DEM; an indication, not a flood result.
 */
@Serializable
data class DrainageHint(
    val heightAboveDrainageM: Double,
    val streamCatchmentHa: Double,
    val proximity: DrainageProximity,
) {
    init {
        require(heightAboveDrainageM >= 0.0 && streamCatchmentHa > 0.0) { "Height above drainage must be at least 0 and the catchment positive" }
    }
}

/**
 * The declared mine subsidence districts a lot touches (ADR 0084). An empty list means the lot is in no declared district; it does not mean there is
 * no mining under it, and a district is not an assessment of subsidence risk.
 */
@Serializable
data class MineSubsidenceStatus(val districts: List<String>) {
    val inDistrict: Boolean get() = districts.isNotEmpty()
}

@Serializable
data class ComparableSale(
    val address: String,
    val soldOn: LocalDate,
    val priceAud: Long,
    val landAreaM2: Double? = null,
    val distanceM: Int? = null,
)

/** An estimated price range in whole AUD dollars with the comparable sales it was built from. */
@Serializable
data class PriceRange(
    val lowAud: Long,
    val midAud: Long,
    val highAud: Long,
    val comparables: List<ComparableSale> = emptyList(),
) {
    init {
        require(lowAud in 0..midAud && midAud <= highAud) { "A price range must satisfy 0 <= low <= mid <= high" }
    }

    val sampleSize: Int get() = comparables.size
}

/** Distance to something, straight line and (where a route exists) on foot. */
@Serializable
data class Proximity(
    val name: String?,
    val category: String? = null,
    val straightLineM: Int,
    val walkingM: Int? = null,
    val walkingMinutes: Int? = null,
    val drivingMinutes: Int? = null,
)

@Serializable
data class ProximityList(val items: List<Proximity>)

@Serializable
data class ParkAccess(val nearest: List<Proximity>, val areaWithin800mM2: Double? = null)

@Serializable
data class School(
    val id: String,
    val name: String,
    val sector: SchoolSector,
    val level: SchoolLevel,
    /** The school's ICSEA (national mean 1000, standard deviation 100); null where ACARA does not publish one. */
    val icsea: Int? = null,
    val enrolments: Int? = null,
    /** The school's own website, only ever an http or https address. */
    val website: String? = null,
    /** The kind of school in the data's own words, for example "Primary School". */
    val levelLabel: String? = null,
    /** The NAPLAN difference from the national average you typed in (ADR 0068, 0069), or null when you have not. */
    val naplan: NaplanScore? = null,
    /** The locality in the school's address (the Department's "Town_suburb", for example "Wallsend"), or null where the data has none. */
    val locality: String? = null,
)

@Serializable
data class NearbySchool(
    val school: School,
    val distanceM: Int,
    val walkingMinutes: Int? = null,
    val drivingMinutes: Int? = null,
)

@Serializable
data class SchoolInfo(
    val primaryCatchment: School? = null,
    val highCatchment: School? = null,
    val nearest: List<NearbySchool> = emptyList(),
    /**
     * The public school catchments (intake zones) the lot lies in, primary then high; each school's [School.levelLabel] says the kind of zone and
     * the years it serves, for example "primary, K-6" (ADR 0056). Empty when the catchments are not loaded or the lot is in none.
     */
    val zoned: List<School> = emptyList(),
    /** True when the catchments were checked for this lot, so [nearest] holds only the levels with no zone and is labelled as not zoned. */
    val zonesChecked: Boolean = false,
)

@Serializable
data class TransportStop(
    val mode: TransportMode,
    val name: String,
    val distanceM: Int,
    val walkingMinutes: Int? = null,
    val peakDeparturesPerHour: Double? = null,
)

@Serializable
data class TransportInfo(val nearest: List<TransportStop>, val travelToWorkMinutes: Int? = null)

@Serializable
data class PropertyReport(
    val addressId: String,          // G-NAF PID
    val lotId: String,
    val suburbId: String,
    val wallMaterial: Attribute<WallMaterial>,
    val backyardAspect: Attribute<AspectResult>,
    val flood: Attribute<FloodRisk>,
    val blockAreaM2: Attribute<Double>,
    val slope: Attribute<SlopeSummary>,
    val estimatedPriceAud: Attribute<PriceRange>,
    val beach: Attribute<Proximity>,
    val schools: Attribute<SchoolInfo>,
    val parks: Attribute<ParkAccess>,
    val shopping: Attribute<ProximityList>,
    val transport: Attribute<TransportInfo>,
)
