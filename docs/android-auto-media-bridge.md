# Nemotron Android Auto media bridge

Nemotron exposes one Android Auto media source through `CarMediaBrowserService`.
The source mirrors whichever supported app is currently playing: Salt Player or
YouTube Music. Its single media session forwards play, pause, stop, seek, next,
and previous to only that selected app's existing Android media session; neither
player APK is changed.

`CarMediaSessionListener` obtains active sessions through Android's notification
listener permission. It watches media-session state changes instead of polling,
and ignores position-only updates to avoid repeatedly rebuilding the car session.
The Android Auto tile enables this listener when turned on and disables it when
turned off. Its Android Auto service label is a single blank space and its service
icon is a fully transparent PNG. The bridge removes only the source display icon
from mirrored metadata, while preserving track data and album art.

## Validation

- Android Auto's media-browser service query finds
  `com.nemotron.core/com.nemotron.voiceime.car.CarMediaBrowserService`.
- The A54's notification-listener settings include the bridge listener.
- With Salt playing, Android reports the `CarMediaBridge` session with Salt's
  current title, artist, playback state, and transport actions.
- The Salt-only bridge build was installed and appeared in Android's active media
  sessions. The newer build that switches between Salt and YouTube Music and uses
  the transparent service icon compiled and installed successfully. Android package discovery
  finds the service and the listener is enabled on the A54.
- The final head-unit check is still pending: at install verification time the car
  projection was not active, so the new source could not be selected from the car.

Android Auto may cache its available media sources. After installation, refresh
the media source list from Android Auto while parked if Nemotron does not appear.

## Android Auto next/previous controls not reaching Salt Player (23 Nov 2026)

The A54 reproduced a failure where the car process received and logged repeated
`KEYCODE_MEDIA_NEXT` events, but Salt Player stayed on the same track. Android's
media-session stack selected Salt Player, and sending one system media-next event
from the phone advanced its queue, confirming Salt's session and callback worked.
The missing step was that Nemotron's `CarMediaBrowserService` was not started or
bound by Android Auto. Starting that existing service from the root shell made
Android Auto bind to it; the proxy session mirrored Salt and the steering-wheel
next command advanced the track.

Nemotron Core now starts `CarMediaBrowserService` after it confirms both media
notification listeners are enabled, in the same Android Auto tile/car-connection
preparation path. The service publishes the single proxy session before
Gearhead discovers media sources. When the Android Auto tile is turned off, Core
disables its media listener and requests that the browser service stop. If
Gearhead still holds a binding, Android keeps the service alive until that
binding is released. This avoids a persistent always-on media session when the
tile is off.

Validation on the A54: Android Auto bound the service, `CarMediaBridge` appeared
in `dumpsys media_session` mirroring Salt Player, and “next” advanced the song.
The app lifecycle change is built into Core 1.7.1 so it repeats on tile
activation and car connection; it does not require a phone reboot. The Android
Auto notification listener is checked and logged separately: its state must not
block starting the media browser when Nemotron's own session listener is ready.
The first 1.7 build incorrectly required Android Auto's optional notification
listener to be reported enabled before starting the browser. On this A54 that
listener reported disabled while Nemotron's media listener was enabled, so the
new automatic start did not run. 1.7.1 gates browser startup only on the media
listener and the successful root start command.

Core 1.7.1 is installed on the A54. Its live manual bridge test passed. A tile
off/on attempt briefly froze Android Auto during verification; Gearhead was
restored visible, enabled, and unstopped, both listeners were reallowed, and the
browser service was restarted. A fresh car reconnection is still needed to verify
the new automatic start/stop path end to end. The phone was not rebooted.

## A54 fixes (21 Nov 2026)

The tile setup now reports media readiness only when both
`cmd notification allow_listener` commands succeed and Android confirms both
listeners enabled. Previously a successful root shell alone was treated as
success, even when notification access was missing.

The mirrored session now advertises the play, pause, stop, play-from-media-ID,
and play-from-search actions implemented by the bridge callbacks, in addition
to the selected player's existing seek/next/previous actions. It preserves the
source playback state, position, speed, and buffered position. This lets Android
Auto render controls that match the commands the proxy can forward.

The corrected Nemotron APK compiled and installed on the A54. An isolated
service check confirmed `CarMediaBridge` starts without crashing and publishes
its stopped session with the expected action set. No media was started. The
head-unit transport controls still need an in-car check with the Android Auto
tile on and a supported player active.

Google Maps remains installed, enabled, and launchable on the phone. Only its
Android Auto projection service,
`com.google.android.apps.maps/com.google.android.apps.gmm.car.GmmCarProjectionService`,
is disabled through Package Manager. This removes its Android Auto navigation
entry without disabling or uninstalling the phone app. Waze was already checked
in Android Auto's Customize launcher list. The Android Auto package was restored
to its prior hidden/stopped state after inspecting that list. A car-display
check is still needed to confirm Waze becomes the selected navigation app there.
