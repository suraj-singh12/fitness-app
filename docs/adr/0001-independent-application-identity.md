# ADR 0001: Independent application identity

## Status

Accepted

## Decision

Use `com.recoveredfitness.app` and independent signing/configuration. Do not impersonate or reuse a proprietary package identity.

## Consequences

The application cannot replace or interoperate with proprietary accounts, deep links or installed application data. This is intentional and protects ownership, security and distribution boundaries.
