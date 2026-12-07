# Native development milestone (not release)

Windows: Rust + eframe native window, local preference persistence and automatic system theme. Android: Kotlin + native Views, local UUID/alias and on-demand hardware/battery metrics, automatic system theme. No sample device data or false online status.

Development APK has a separate application ID ending .dev, no Internet permission, no service, no overlay, no usage access. No monitoring or remote control. The development EXE does not initiate network connections. Build artifacts are CI test artifacts only, not install/update-compatible official releases.

Remaining: full approved UI parity, secure and consented pairing/transport, transparent time management, local statistics and retention, scheduler, real device testing, profiling, production signing and release gates. Native toolkit chosen for this milestone: eframe and Android Views. This differs from the earlier Slint proposal; evaluate performance and Vietnamese font rendering before production. SDK 35 is a development baseline, not a claim of validated support for newer Android versions. No lockfile or Gradle wrapper yet; production reproducibility gate remains open.
