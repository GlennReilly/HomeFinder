# 0085. The mine subsidence switch moves into the Filters tab

Status: Accepted (supersedes only the checkbox-position detail of ADR 0084)

## Context

ADR 0084 put the "Mine subsidence districts" checkbox at the bottom left of the map. The user wants it in the standard right-hand panel instead. On the user's
first look at the merged build the checkbox was not on the page at all. The cause was not the code: the server on port 8082 runs from `.worktrees/main-run`, and
its `webApp/build/dist` bundle was still the one built on 10 Nov, before PR 111 (it contains no "subsidence" text). The fresh bundle in the main checkout has the
checkbox. The old checkbox was also drawn late, by script, into an empty `#map-layers` div over the map.

## Decision

- The switch lives in the Filters tab, in a foldable "Map layers" group (open at first) above "Filter suburbs", so it is in sight without selecting a suburb.
- The page holds `#map-layers` inside `#filters`, next to `#filter-body`; the filters are drawn into `#filter-body` and redrawn on every reload, while the layers
  group is drawn once at start-up and never touched by a reload, a failed load or "Reset all filters". It shows even while the filters are loading or unavailable.
- It is not a filter: it starts off, is not reset by "Reset all filters", and does not count in the filter counts or the summary.
- The old bottom-left container, its CSS and the bottom-sheet rule are removed. Ids and classes stay named constants (`MapLayerIds`, `FilterIds.BODY`).
- Everything else in ADR 0084 stands (data, tiles, MapLibre layers, visibility toggle, Lot Card row).

## Consequences

- The switch is visible only while the Filters tab is open; the layer stays on when the user switches to the Suburb tab.
- Further layers can be added to the same group.
- After a rebuild, the server must serve the new bundle (restart the server from a checkout at this commit, or rebuild `:webApp:jsBrowserDistribution` in the one it runs from).
