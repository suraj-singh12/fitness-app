# ADR 0011: FIT support through an independent minimal implementation

## Status

Accepted. Supersedes ADR 0005. Owner legal review of the points marked "owner decision" is still recommended before a public release.

## Evidence

The licence text was fetched on the day of the decision from the official Garmin repository ([fit-java-sdk LICENSE.txt](https://raw.githubusercontent.com/garmin/fit-java-sdk/main/LICENSE.txt), "Last updated: October 12, 2022"). It is the "Flexible and Interoperable Data Transfer (FIT) Protocol License Agreement". The same licence applies to the other Garmin FIT SDKs. This is a reading of the text by engineers, not legal advice.

## What the licence says that matters here

- Section 1 grants a non-exclusive, non-transferable, **non-sublicensable** licence "for Licensee's internal business purposes, including to use the FIT protocol in any software created by Licensee".
- Section 2(c) forbids to "distribute, publish, transfer or otherwise make available the Licensed Technology, or any features or functionality of the Licensed Technology, to any third party". An app published to users would distribute SDK code, and the grant is not sublicensable to those users.
- Section 4 declares the Licensed Technology (SDK including its documentation and source) Confidential Information of Garmin.
- Section 5 gives Garmin a perpetual licence to every Modification and to Feedback.
- Section 7 makes the licensee indemnify Garmin, section 9 allows termination on 30 days notice after which the licensee must delete all copies and stop "product development", and section 11(g) lets Garmin amend the terms at will.
- Section 2(h) and section 3 require compliance with the FIT protocol and interoperability.

## Options considered

1. Embed the official SDK (Maven `com.garmin:fit`). Rejected: distribution to users conflicts with 2(c) and the non-sublicensable grant, the project has no licence selected and the owner has not accepted the agreement, and the termination, indemnity and unilateral amendment terms are open ended.
2. A third-party open-source FIT library. Rejected: none of the evaluated candidates is clearly independent of the Garmin SDK code or profile tables, so the provenance and licence chain cannot be verified here.
3. Implement the public binary format independently from the public protocol description. **Chosen.**
4. Omit FIT. Rejected: FIT is the main device interchange format.

## Decision

`core-export/FitExchange.kt` is an independent reader and writer of a documented subset. It was written from the public description of the format (file header, definition and data messages, base types and invalid values, CRC-16, compressed timestamp headers) and uses no SDK source, no SDK binaries, no copied profile spreadsheet and no SDK text. Only the small set of message and field numbers it needs is hard coded and commented. The reference investigation of the owner supplied application was not used for FIT.

Supported subset:

- Read and write: `file_id`, `record` (timestamp, position, altitude, heart rate, cadence, distance, power), `lap`, `session`, `activity`.
- Read only: big endian definitions, compressed timestamp headers, developer data fields (skipped by size), unknown messages and fields (skipped by size), arrays and strings (skipped).
- Not supported: chained files, units conversion beyond what is listed, `event`, `device_info`, `hrv`, `sport`, workout and course files, multi session files (first session sport is used), FIT output claims of certification.
- Timestamps have one second resolution because the format stores seconds. Altitude resolution is 0.2 m and position resolution about 1e-7 degrees.
- Written files declare manufacturer 255 (development) and are not presented as made by any vendor.

## Consequences

- No Garmin code or Confidential Information is in the tree, so the licence agreement is not accepted by building or distributing the app.
- Compatibility was first shown only by our own round trip tests. It has since been checked against 38 third-party FIT files and two independent decoders (`docs/interoperability/independent-validation.md`). Acceptance of exported files by Garmin Connect or a device is **not claimed**. This is recorded in OUTSTANDING_ISSUES.md.
- The writer also writes `session.sub_sport`, and the reader reads `sport` and `sub_sport` of the first session.
- Owner decision: if the owner wants certified compatibility, the route is to accept the Garmin agreement and use the SDK in a server-side or tooling context under its terms, which this ADR does not do.
