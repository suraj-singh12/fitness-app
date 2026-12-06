# ADR 0004: osmdroid renderer with privacy-preserving tile default

## Status

Accepted provisionally

## Decision

Use osmdroid/OpenStreetMap rendering now, disable online tile network use by default, and require explicit user opt-in for online tiles.

## Consequences

Track geometry can render offline, but production basemap quality, offline packaging, tile-provider policy, attribution presentation and MapLibre feasibility require dedicated evaluation.
