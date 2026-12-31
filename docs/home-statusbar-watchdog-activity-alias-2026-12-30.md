# One UI Home status bar return — 2026-12-30

The status bar was being hidden again by a late Home state callback after the
launcher had returned to its normal screen. `HomeOnlyStatusBar` now leaves the
Home exception in place for transient/stale callbacks; the existing activity
pause and external-app gesture hooks still remove it when Home actually exits.

The immersive watchdog also recognizes both Samsung activity names seen on the
A54 (`.Launcher` and `.activities.LauncherActivity`) so it does not mistake
Home for another foreground app.

Rebuilt from the unchanged stock One UI Home APK
`b97823026a11786674f49ab0b763b055a539426e6f1221d5d54a8e93a18d9da1`. The
candidate SHA-256 is
`6dfa729aa46105b7aabddab3c40d25e7d2d2265a2937ba4a308434b894816fb6`. It is
installed through the existing KernelSU persistence module; `/system` remains
stock. Zygote and the relaunched launcher both reported the new candidate hash.
After returning from Settings to Home, the policy changed to
`immersive.status=apps,-com.sec.android.app.launcher` and stayed there for at
least four seconds instead of reverting after the transition.

The persistence module and session-patches boot, hot-install, update, and
candidate-validation paths all use the same candidate hash.
