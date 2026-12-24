# Recovered Fitness · development cycle

[Owner guide](README.md) · [Tracker](../RECOVERY_STATE.md)

```mermaid
flowchart TD
  Issue[Issue and scope] --> Work[Focused branch]
  Work --> Test[Synthetic tests]
  Test --> Review[Review PR to main]
  Review --> Owner[Explicit owner approval]
  Owner --> Verify[Check exact landed revision]
```

Open stacked work has its own base branches. Check each diff before integration. [Active tracker](../RECOVERY_STATE.md)
