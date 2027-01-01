# Adaptive device work packages — V3
Base contract: core/model/src/main/kotlin/io/nuvia/tv/model/DeviceCapabilities.kt, tests commit 7a6ccbf178424f4d6142175836ef89b3e7324408.
Read AGENTS.md, MASTER.md and docs/adr/adaptive-devices.md. No merge, main change, expenditure, release or old Nuvia.
- NUV-PIS-004 Pistache: generic video surface slot, focus, unavailable state and source badge in nuvia-design. No Android TV input or OEM business logic. Preserve PIS-003.
- NUV-NOI-005 Noisette: platform/tvinput public TIF discovery, callbacks, passthrough TvView session lifecycle; distinguish candidate from confirmed video. No privileged grants. NUV-NOI-006: platform/oem public resolved settings intents, verified vendor adapters, preserve OEM launcher. Record physical evidence; MiBox negative case. Continue NOI-004 when APK available.
- NUV-AMA-003 Amande: feature/live and adaptive home/settings, consume DeviceCapabilities.showLive; omit all Live navigation when false, no direct platform calls. Generic video slot supplied by host. Test focus when capability disappears. Coordinate with Pistache.
- NUV-LUM-003 Lumo: feature/diagnostics structured local events, redaction, preview, explicit export via SAF or FileProvider. No automatic uploads. NUV-LUM-004: design external optional ADB provisioner, actual grant checks, consent and revocation, no persistent shell or root. Continue update/CI work.
- Architect: owns shared contracts, root Gradle, bridge, host composition, integration and first APK. New modules require root wiring by architect. Each Muse uses own branch from agreed SHA; no edits to shared integration branch. Handoff exact SHA, PR, tests and limitations.
First APK remains P0. Adaptive work must not block it. No hardware claims without actual device tests.
