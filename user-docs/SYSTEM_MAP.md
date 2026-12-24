# Recovered Fitness · system map

[Owner guide](README.md) · [Tracker](../RECOVERY_STATE.md)

```mermaid
flowchart TD
  Sensors[GPS and optional heart rate] --> Service[Recording service]
  Service --> DB[Private phone database]
  Service --> UI[Android interface]
  DB --> History[History and progress]
  History -->|User action| Export[File or Health Connect]
  History -->|Opt in| Tiles[Online map tiles]
```

Recording works locally. Online tiles, sharing and Health Connect are separate choices. [Privacy](../docs/security/privacy-and-release.md)
