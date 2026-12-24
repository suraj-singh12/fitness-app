# Fitness operating procedure

1. Follow [agent instructions](../AGENTS.md) and [project state](../RECOVERY_STATE.md). Compare the [issue register](../OUTSTANDING_ISSUES.md), [matrix](../FEATURE_MATRIX.md), [handoff](../MASTER_PROJECT_HANDOFF.md) and actual PR bases. Keep personal traces and private evidence outside Git.
2. Use the [development guide](development/build-and-development.md) and one focused issue branch. Run targeted synthetic tests, then the required suite for changes to multiple modules or persistence. Keep [device evidence](testing/testing-guide.md) tied to APK hash, revision, dates, device and OS. Update the affected records before review.
3. Review a PR to main. Preserve separate stacked branches and require explicit owner approval. Compare the landed files. A manually dispatched pre-acceptance run belongs to its specified candidate only.
4. Before distribution, verify [privacy and signing](security/privacy-and-release.md), field acceptance and explicit release authorization. On failure, preserve the local database and reproduce on synthetic data. Assess migrations and signer compatibility before considering any previous package.

## Live Project Tracker Standard

**Before work**, read the mandatory records and [live tracker](../RECOVERY_STATE.md), then [handoff](../MASTER_PROJECT_HANDOFF.md), this procedure, [system map](../user-docs/SYSTEM_MAP.md) and the [owner guides](../user-docs/README.md). Reconcile them with live refs, PRs, issues, the implementation and relevant evidence. Identify design intent, constraints, owners and approvals. Reopen a settled decision only with a recorded reason.

**At each meaningful milestone**, update the owning record. Date the outcome, link evidence and record the decision, rationale, remaining risk and next action. Preserve prior entries. Keep credentials and private data out of Git. Separate proposals from owner approvals, and planned, in progress, blocked and completed work. Track implementation, merge, release, deployment or installation and independent verification separately. Distinguish production from development and software checks from hardware or field acceptance.

**Before handoff**, record results, skipped checks, limitations, dependencies, responsible person and the exact next action with its acceptance criterion. The next agent must be able to resume from this repository alone. **A task is not complete until its relevant project records are current.**

After every merge to `main`, compare the landed revision to its previous tip. Review affected engineering docs, owner guides, diagrams, commands and tracker entries. Correct discrepancies through the usual review path. Confirm a clean review without creating a bookkeeping commit.
