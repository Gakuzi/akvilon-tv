# Native test map (must remain separate from model)

Run these fixture families against current Java production classes, not copied policy:
- DirectCameraClientSyntheticTest: exact signed control and loopback RTP, no real provider. New fresh CLOSE case needs own same-identity incident fixture.
- ProfileGrid/Recovery fixture: 4 independent fake identities; exact + bad tag + unknown close isolation; 1024+ residual packets, hard 5s/read/byte cap.
- AutomaticSlotRecovery policy fixture: clean ACK→pause→cancel→restart durable continuation; no double CLOSE/reservation; exact no-open evidence; failed/unknown guard remains.
- Identity/maintenance/reset fixtures: journal archive and newer alias unchanged; freeze before replacement, join real worker, no false idle; reset confirm plus all5 guards.
- UI/Android integration: DPAD blocked tile vs healthy fullscreen, settings menu does not global stop, actual MediaCodec rendered frames distinct from encoded AUs. Fake UI/DOM only until an authorized device test; do not claim physical playback based on model.

To fail on app source regressions, add production-native fixture adapter for each required behavior. The Python suite is an executable independent reference specification; it is deliberately not a superficial source-text grep and must not be reported as a native implementation test.

