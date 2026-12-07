# Release gate — Family Control 1.0.0

Status: **BLOCKED for stable release; signed candidate build permitted.** The owner approved transparent management with ordinary Android permissions. See TRANSPARENT_SCOPE.md. No hidden monitoring, anti-uninstall, persistent enforcement or remote collection of application activity. This approval does not certify a build or waive testing.

| Gate | Evidence required | Status |
|---|---|---|
| G0 | Scope confirmed; disclose one-time consented pairing with visible LAN foreground service, notification-only reminders, local statistics, missing original UI parity and any other limitations | revised scope accepted; exact candidate limits documented; unsigned EXE decision remains unconfirmed |
| G1 | Native UI, consented LAN reminder and daily schedule, local data, retention, limit warnings, PIN behavior | source integrated; full end-to-end verification pending |
| G2 | Cancel reminders, revoke permissions, stop/uninstall, expired sessions and wrong credentials | device tests pending |
| G3 | TLS pin/comparison code/persistent credential/revocation, Wi-Fi-only server, no data upload or mobile fallback | unit tests exist; device/network validation pending |
| G4 | Windows/Android install and UI in light/dark, battery, memory, network and reliability | physical device tests pending; automated screenshots in separate UI smoke workflow do not substitute |
| G5 | Non-debug APK signed by owner key; EXE signature status disclosed, checksums, update continuity | RC3 signed candidate EXE/APK and checksum verified; RC5 pending; update tests pending |
| G6 | Stable release only when applicable gates above pass with evidence | BLOCKED |

Do not publish v1.0.0 or replace missing evidence with guesses. No production key or secret may be committed, exported or logged. GitHub Actions artifacts explicitly labeled as candidates are for testing, not stable releases. The approved key is used only to sign the non-debug candidate; debug has a separate app ID. The older Revision 2 draft retains historical requested features; TRANSPARENT_SCOPE.md documents the agreed transparent direction and current limits without declaring them production-ready.

## Physical validation
See DEVICE_ACCEPTANCE.md. Do not demand the owner repeat signing configuration already verified. No release tag or GitHub Release may be created merely because CI passes.
