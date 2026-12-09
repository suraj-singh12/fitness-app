# Reference tool availability

Record of the tools and archives the reference study asked for, what was tried and the outcome. All downloaded tools and all extracted or decompiled material live outside the repository under `/projects/sandbox/.tc/tools` and `/projects/sandbox/.tc/ref`. Nothing from the reference package is tracked by git.

| Item | Commands and checks | Outcome |
|---|---|---|
| Reference XAPK | `sha256sum /projects/sandbox/.tc/ref/original.xapk` | Present. SHA-256 `ed9211266b9969bd407ab3ed6345057c4ea2213633515ef68b425cb9978226c3` matches the owner value. The file came from the owner's Drive link (the link first returned a "too large to scan" confirmation page, saved as `ref/dl.bin`, then the confirmed download). |
| apktool | Public release 3.0.3 jar from the official GitHub releases, run as `apktool d` on the base APK from the XAPK | Available. Resources and manifest decoded to `ref/work/apktool-base`. |
| jadx | Public release 1.5.7 from the official GitHub releases, run as `jadx -d jadx-out --no-res` on the base APK | Available. Needs a writable `XDG_CONFIG_HOME`, `XDG_CACHE_HOME` and `XDG_DATA_HOME` because `$HOME/.config` is read-only in this sandbox. 40019 classes processed, 592 per-method decompilation errors (normal for obfuscated code). Output in `ref/work/jadx-out`. |
| REA | npm package `rea-agents`, installed under `/projects/sandbox/.tc/tools/rea`, wrapper `tools/bin/rea` | Installed from the public registry. Used only for static triage (it identified the base APK as an Android package). Its disclaimer limits use to lawful analysis, which matches the owner's confirmation that studying the XAPK is intended. |
| ArtCraft-REA | `find / -iname '*artcraft*'` (excluding `/proc`, `/sys`, `node_modules`) | No separate ArtCraft-REA package or documentation exists on the filesystem. The `craft-anything` 0.6.1 Linux release binary was downloaded to `tools/craft` and used for the triage note in `ref/work/craft`. It is not confirmed to be what the owner calls ArtCraft-REA. |
| `fitness-product-investigation.zip` (expected SHA-256 `aecf6a14dd5f7e112acb62cfdc0c15b276cd5f24e6f46dfbb857da0ec7754674`) | `find / -iname '*fitness-product-investigation*'`; checked that `/Users/devin` does not exist; the only owner Drive link available in the session is the XAPK link | Not found. Blocked: the archive was never supplied to this environment, so its checksum could not be verified and its contents were not used. The study in `reference-reconciliation.md` rests only on the XAPK. |
| REA and ArtCraft-REA documentation (owner-written) | `find / -iname '*REA*.md'` outside package directories | Not found. Only the generic README and disclaimer shipped inside the `rea-agents` package exist. |
| Container runtime | See `docs/verification/container-probe.md` | Works with a user-level configuration. |

## Not done

- No execution of the reference app, no network contact with any reference service, no bypass of any protection.
- No code, strings, colours, assets, endpoints with credentials or keys were copied into the repository.

## Codex Cloud product continuation

The isolated investigation directory contains all 17 published documents at research revision `4f62dbb79c41ee628e07db5c445d5e520e1524ff`. The earlier Cloud proxy denied Drive with HTTP 403. In this continuation the primary endpoint returned a large-file confirmation form and the supplied download succeeded from drive.usercontent.google.com. The 153,068,849-byte XAPK matched the owner’s SHA-256. It and the selected base APK are in the isolated private workspace.

| Engineering question | Tool and evidence | Conclusion and decision |
|---|---|---|
| Do the compiled recording component and its visible lifecycle hooks match the ownership described in the recording ADR? | REA 7.0.0 `inspect_android_class` on the independent integration APK. APK SHA-256 `eef750e8c6a94b9ef834e5b83f864cd7e9d40f25bcfe79060fd6342f3420811a`. Evidence ID `ev_1e3340c4fbcb499590bbd237e2cb80d8553d1c8db5c759e5a3f1a58993e9825a`. Craft Anything 0.6.1 inspected the same APK with `android_components_list`. | Static evidence confirms the recording service class and its non-exported component. The source and existing worker/recovery tests support retaining the recording architecture. Kill, reboot and foreground deadlines remain device gates. |
| Do saved workout documents and their synchronization have distinct roles? | REA 7.0.0 `search_android_classes`, query `Workout`, on base APK SHA-256 `0ba43cba5467909744bcbb7509117d380d7df9f2d0971bc657e72bf521a6ca01`. Evidence `ev_d5b0b6b6d2913b238a3f7f4b955247b73bc138a95ff521280d254f3777551709`. | Static class inventory showed separate saved-workout repository, local storage and synchronization-state classes. This supports an independent split between scoped document persistence and a durable retry ledger. It cannot establish actual retry, ownership or UI behavior. |
| Do workout cues have a dedicated settings surface? | REA 7.0.0 `search_android_classes`, query `AudioCue`, on the same verified base APK. Evidence `ev_1c679d6003061598dbf16ac38e4aafdf864e4fa9e3857cdbf2a4c21ce8b2f987`. | Static class inventory showed separate workout-audio state and settings. The independent implementation puts opt-in speech in recording settings and playback in its existing foreground service. Class names do not establish audio timing or process behavior. |
| Can a runner compare load and hills without guessing a proprietary formula? | Published investigation `DATA_AVAILABILITY_MATRIX.md` and `REFERENCE_CAPABILITY_CATALOGUE.md`, plus public training-load and running-cost methods. | Reference evidence supports the need for visible analysis with clear data limits. Independent implementation provides separate load models and optional grade-adjusted pace. Numerical behavior follows the documented algorithms and synthetic tests. |

Both tools initialized and ran via local stdio MCP. Native managed registration still requires a client configuration change.
