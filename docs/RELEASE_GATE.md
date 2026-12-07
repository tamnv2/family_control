# Release gate — Family Control 1.0.0

Status: BLOCKED (not a release candidate). Development builds exist; no production binaries or device evidence yet.

- G0: owner scope Revision 2 approved; remaining proposed numeric defaults require confirmation before release.
- G1: Rust/Kotlin UI, trusted LAN pairing, transport, overlay, scheduler, local statistics, consent, retention and limits integration — NOT VERIFIED.
- G2: local recovery, monotonic deadlines, owner stop/uninstall, no replay/relock — NOT VERIFIED on Android.
- G3: authenticated encrypted LAN, no WAN/mobile fallback, permissions/consent/retention — NOT VERIFIED.
- G4: UI screenshot parity and real device battery/CPU/RAM/latency/soak — NOT VERIFIED.
- G5: reproducible Windows EXE and stable privately signed APK; install/update tests and checksums — NOT VERIFIED.
- G6: publication only after preceding gates; no debug APK or unverified binary labeled v1.0.0.

Core CI is not a substitute for end-to-end or physical hardware tests. APK release key must remain outside source control. Windows unsigned status must be disclosed if accepted by owner. No private device information or secret in CI.

A foreground-only one-use LAN reminder integration exists; no physical end-to-end evidence. This does not implement persistent pairing, remote data collection, or overlay enforcement.

Open implementation work: native UI, lifecycle and permission consent, authenticated pairing, LAN transport, scheduling and overrides, local database, statistics quality and alert handling, device profiling and release pipeline.
