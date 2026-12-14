package au.homefinder.server

import kotlinx.datetime.LocalDate

/**
 * The declared mine subsidence districts a lot touches (ADR 0084): any intersection counts, so a lot on a district's edge is in it. [districts] is
 * empty when the lot touches none; [loadedOn] is the day the districts were loaded.
 */
data class LotMineSubsidenceData(val districts: List<String>, val loadedOn: LocalDate)
