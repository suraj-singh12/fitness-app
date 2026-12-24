# Recovered Fitness · architecture

[Owner guide](README.md) · [Tracker](../RECOVERY_STATE.md)

```mermaid
flowchart TD
  Start[Start and grant permissions] --> Service[Foreground tracking]
  Service --> Rows[Append samples]
  Rows --> Save[Save activity once]
  Rows -->|Interrupted| Check[Review recoverable session]
  Save --> Stats[History and statistics]
```

The service controls the session. Screens observe it. Edits preserve original measurements. [Data design](../docs/architecture/data-architecture.md)
