# Recovered Fitness · release cycle

[Owner guide](README.md) · [Tracker](../RECOVERY_STATE.md)

```mermaid
flowchart TD
  Build[Candidate build] --> Checks[Automated checks]
  Checks --> Device[Device and sensor tests]
  Device --> Field[Accuracy and endurance]
  Field --> Review[Privacy and signing review]
  Review --> Gate[Owner release decision]
```

The engineering tag and private QA build do not establish public availability. [Remaining checks](../OUTSTANDING_ISSUES.md)
