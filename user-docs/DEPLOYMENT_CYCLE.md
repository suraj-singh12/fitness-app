# Recovered Fitness · installation and recovery

[Owner guide](README.md) · [Tracker](../RECOVERY_STATE.md)

```mermaid
flowchart TD
  Select[Identify approved test APK] --> Check[Confirm revision and hash]
  Check --> Test[Use dedicated test device]
  Test --> Review[Check permissions and recovery]
  Review -->|Unexpected behavior| Hold[Stop and preserve local data]
```

Follow the [testing guide](../docs/testing/testing-guide.md) on authorized hardware. Keep existing activities intact. Confirm database and signing compatibility before reverting. Do not clear storage to resolve an upgrade problem.
