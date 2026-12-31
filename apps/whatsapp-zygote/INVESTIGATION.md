# WhatsApp Zygote module

This standalone LSPosed module is scoped to stock `com.whatsapp` and to SystemUI for one narrowly filtered launch-window hook. The current device build, WhatsApp `2.26.49.97`, was verified against the installed module. The original APK stays installed, and the source and build contain no account or conversation data. Hooks are attempted independently instead of being globally disabled by a version-name check; WhatsApp's obfuscated classes and IDs can still change between releases, so each hook group logs when its entry points are unavailable.

## Native pages

`NativePages.java` hooks `X.12r.A06()` to reorder the native tab IDs from `[200, 300, 600, 400, 900]` to `[200, 600, 300, 900]`. The original ViewPager, adapter and page-change callbacks remain responsible for horizontal gestures and animations. `X.1Lm.A0N()` creates a second `ConversationsFragment` for ID 600. Fragment and controller roles are tracked per instance, with a fragment tag fallback for restored pages. Chats queries `ALL_FILTER` and removes only group JIDs at the list boundary; Groups applies `GROUP_FILTER`. Each has a separate list and scroll state. The initial query is applied when the fragment's view is created, including on a cold start.

`GroupSearch.java` opens the original WhatsApp search screen with its built-in Groups filter. The native search controller receives a conversation-page identity for its search route, while the native pager keeps the independent Groups fragment. The native Groups token limits search to group conversations and enables the built-in results and message search. The duplicate toolbar search action is hidden.

## Floating navigation

`FloatingBar.java` preserves the native four navigation icons, selection indicator and accessibility labels. It hides the text labels and gives the capsule a fixed base height of 54dp. The New Chat FAB sits to its right on the same centerline at 44dp. The two share an approximately 6dp gap and are centered horizontally as a unit. In You, the capsule animates to the screen center because the FAB is absent. Navigation tap hit zones use the transformed item positions and invoke the native pager; horizontal gestures remain native. The FAB scale is kept constant during its native click transition. Actual RecyclerView vertical scroll events trigger a smooth scale animation to 86%, anchored at the bottom. Reverse scrolling or a short idle period restores the expanded size. This avoids resizing the layout and preserves the gap throughout the animation.

The native conversation filters, Meta AI/Muse buttons and bottom-nav divider are hidden. Home keeps only its primary FAB, and suppresses secondary FAB controls during attachment, visibility changes and drawing of disappearing children so their native animations cannot briefly expose them. Dark Home page canvases use pure black. Native conversation wallpaper and translucent profile preview windows retain their original rendering. Chats and Groups badges count unread markers on bound rows from their respective registered conversation fragments. The counts are partial because unbound rows are not counted.

The WhatsApp splash uses its existing Android 12 launch theme and artwork. Android renders its starting window in SystemUI before WhatsApp's process starts. Version 0.40 hooks the drawable attributes before SystemUI builds the splash surface, scoped to a WhatsApp `StartingWindowInfo`; the native background, assets, size and layout remain intact. Home's AMOLED pass no longer recursively walks the complete view hierarchy on every global-layout callback; dark canvas backgrounds are normalized as Home views attach, and the expensive repeated traversal has been removed.

`HomeChrome.java` draws separate title and action capsules on Chats, Groups and Updates, with You retaining its native toolbar. The overflow button keeps a fixed inset when the actions change. The toolbar is refreshed from the actual pager selection after swipes. The conversation list extends behind the search and title capsules using the measured height of the preceding siblings, with padding retained for the first row. The existing search control is an opaque floating pill. The lower navigation cluster waits for the native profile and main FAB to be measured before entering with a 320ms fade, translation and scale animation. The primary FAB's image matrix keeps its glyph proportion stable when the native page changes its icon.

On-device screen recordings were reviewed for cold launch and navigation through You, Updates and Groups. The final sampled transition showed the native You toolbar, restored title and action capsules on the other tabs, and no visible purple AI/Muse secondary FAB. Recordings containing private chat content are kept out of the repository.

### Version 0.2

`PageFilters.java` enforces each fragment's saved role on native query assignment, controller results, direct model refresh (`A1m`), asynchronous filter results and adapter publication. The final adapter checks native conversation JIDs, preserving structural rows and filtering the actual conversation model. Fragment arguments preserve the role after recreation. Normal private conversations use user JIDs and group conversations use group JIDs. This addresses actions that reset the query to All.

Groups uses the native two-person WDS outline and selected vector. Its glyph is scaled slightly smaller to match the other icons. On You, the native settings scroll view triggers a 220ms downward translation and fade instead of scaling. Reverse scrolling, 1.1 seconds of inactivity or changing pages restores the bar. The other pages retain their existing compact animation.

`ConversationChrome.java` draws two rounded areas behind the existing conversation contact and action menu, hides the native back-arrow view on the normal conversation toolbar, and clears the full-width composer backgrounds. It extends the wallpaper and message viewport behind the floating header while keeping the composer and footer in place. It also extends the native conversation list by the visible composer dimensions or the full read-only footer height where the expected layout is present, retaining bottom padding so the last message remains readable above the floating control. Native contact, call, overflow, message editor and send controls remain in their original view hierarchy. Conversation search and additional native footer controls retain their own layout. Validate private, group, community, search, keyboard and reply states on-device before considering the layout finished.

The conversation's banner container is transparent so wallpaper and messages extend behind the floating toolbar. The contact capsule is drawn directly at its measured bounds without a width animation, so late title/photo binding cannot animate the left capsule independently of the action capsule. The native pinned-message banner is brought above the overlapping toolbar as an inset rounded surface and moved below it if necessary. Only the floating `date_divider_header` is moved below the toolbar and any visible pinned banner. Inline `conversation_row_date_divider` views keep their native position within each message row to avoid covering the message. The read-only group footer (`read_only_chat_info`, including the “Only admins can send messages” notice) is styled as a rounded floating surface 5dp above the bottom edge of the actual footer. Native action icons keep WhatsApp's enabled/disabled tint.

The conversation `WDSToolbar` draws its own hairline in `onDraw`. Its native divider visibility is set to `GONE` while the floating contact and action capsules are active, and restored when the native toolbar is restored.

Conversation entry keeps both floating toolbar capsules hidden until the initial photo, title and native actions have stable measured positions, then reveals the entire toolbar with a 220ms eased fade. Their coordinates are calculated relative to the toolbar, avoiding dependence on the window's native slide animation. The contact capsule still animates its width when the title or status changes after the entrance.

On cold Home launch, each conversation fragment prepares its list while the native query, first-row anchor and scrolling viewport settle. The list then fades in over 260ms instead of showing provisional rows and repositioning them on screen. The existing lower navigation entrance is independent. Screen recordings of repeated chat entry and of cold Home launch were reviewed on-device to confirm the initial geometry settles before each reveal.

`ViewOnceCopies.java` hooks the supported native View Once viewer close path, resolves its message key and copies locally available received image, video or audio media into `Downloads/Nemotron View Once`. Already-opened items cannot be recovered if WhatsApp has already removed their local media file.

### Updates and retained items

The three local toggles are opened by long-pressing Home's native overflow button, keeping the visible overflow menu native. `UpdatesAds.java` uses the original Wamo eligibility and insertion paths to suppress status ads and promotional channels. `RetainedItems.java` recognizes incoming revoke events for existing messages and personal statuses across content formats. It uses the existing native storage, marks retained items with ⊘ next to the time, and stores hashed identifiers for labels in private app preferences. Own deletions and normal status expiry follow their original paths. View-once media, system/revoke entries and missing original content are excluded. The module does not transmit or export messages.

The supported build is exactly 2.26.49.97. Feature registration is independent and version-gated during application attachment. The anti-revoke approach was researched against [WaEnhancer](https://github.com/Waenhancer-Dev/WaEnhancer/tree/638085265e92a549660ba6ab28f166ee33749e9f), with implementation using the inspected original target APK interfaces.

Device checks on 2026-12-21 confirmed all feature hooks registered with LSPosed, both page roles initialized, known personal rows appeared without known groups on cold start, and You's downward fade began on a native settings scroll. The owner successfully demonstrated an incoming text deletion retained in a conversation. The follow-up build reduces the Groups glyph, removes the toolbar's own navigation icon, positions the scrolling date header below the floating conversation controls and replaces the Deleted text with the symbol. End-to-end ad and status revoke delivery, other message formats and all conversation variants remain to be verified.

### Version 0.3

The Groups fragment now also exposes its native tab ID through `BEJ()`, which is used when Home resolves the active fragment. The original search screen was tested with its Groups smart-filter token and a known group-name query. The search returned matching group results and zero known private rows. The navigation bar and its FAB disappear while the Home keyboard is open. Native FAB position and scale setters are constrained to the measured floating cluster, with updated glyph padding when the native view is remeasured. Re-check orientation and the keyboard transition on-device. The group glyph uses additional drawable inset and the Updates dot is positioned beside the native glyph.

The conversation contact capsule measures the photo and actual visible name/status text, expanding only as needed up to the width available beside the native actions. When both capsules are present, the profile and action groups move inward by half the free central gap, while the pair stays centered and the profile capsule remains fitted to its contents. The name padding beside the photo is trimmed slightly. The native back-arrow in the separate avatar container is also hidden. The AMOLED background change is scoped to the ordinary Home window so photo previews can retain their translucency.

## Build and install

From this directory, configure the installed Android SDK and JDK 17, then run:

```powershell
..\..\gradlew.bat assembleDebug --quiet
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am force-stop com.whatsapp
adb shell monkey -p com.whatsapp -c android.intent.category.LAUNCHER 1
```

Enable `Nemotron WhatsApp Hooks` in LSPosed and scope it only to WhatsApp. The module APK is a debug build signed with the local Android debug key. A build signed with a different key requires uninstalling only the module app before installation. WhatsApp itself remains installed.

## Device checks

On the target Samsung A54, the native pager reported the new order and created two independent conversation fragments. A cold-start UI dump showed direct conversations without the previously observed groups; after navigating to Groups, the group list showed no known private conversations. A test search for a known group name returned exactly one matching group and zero private conversations. The new chat button opened WhatsApp's native contact picker. Screenshots of the compact and expanded capsule showed the bar and FAB at the same vertical center with a small, consistent gap. Native pager traces confirmed selection changes through indices 0, 1, 2 and 3 in the reordered list and back. A profile screenshot confirmed the capsule centered when the FAB is absent. Re-check horizontal swipes, the four native selections, search clearing and app recreation after changing the module. Keep screenshots, test queries and logs containing user information out of Git.

## Version compatibility

The app uses obfuscated interfaces and resource IDs from the supported build. If WhatsApp updates, re-check the hooks against that version before enabling the module. Do not install a repackaged WhatsApp APK. No root or device-specific credentials are needed to build the module source.

### Version 0.4: conversation entrance and scroll recheck (2026-12-21)

`ConversationChrome` no longer sets the conversation toolbar alpha to zero or waits for a geometry-stability timer before revealing it. The first on-device frame after opening Mañi already showed the title/action pill geometry; the avatar image itself finished loading shortly afterward. A 12-second 540x1170 screen recording confirmed the capsules stay in place after the entry transition. The recording contains private conversation content and stays local under `artifacts/enter_mani.mp4`; do not add it to Git.

On-device finger-down scrolls were repeated in Chats and Groups after first scrolling down each list. Both returned to the list start without exposing the native filter chips in the captured frames. No filter-related source change was made because this reproduction did not show the reported artifact. If it appears again, capture the exact frame and determine whether it is a transient native toolbar/filter view or rows from the adjacent pager page before changing the list layout.

### Version 0.6: suppress native filters during scroll and stabilize contact capsule (2026-12-21)

The supplied Chats recording showed WhatsApp's native `All / Groups / Favorites / +` filter strip appearing temporarily during a vertical list scroll. `FloatingBar` now recursively recognizes the same-row `All`, `Groups` and `Favorites` labels (including Spanish equivalents) and collapses that strip during the RecyclerView scroll callback as well as Home layout refreshes. The prior resource-name guard remains in place. Matching requires all three labels to share a narrow vertical band, avoiding unrelated text elsewhere on screen.

The supplied conversation recording showed the contact/photo capsule resizing during entry while the action capsule remained steady. `ConversationChrome` no longer uses a separate 180ms width animation. Version 0.7 retained its drawable through short visibility changes; version 0.8 removed text-based width calculation. Fresh ADB recordings on the Samsung A54 showed the group header moving into place over multiple frames. Versions 0.9–0.10 anchored the left pill to toolbar/action bounds, pinned translation/alpha on the contact subtree, cached the filter-strip view rather than rescanning the full tree on every scroll, snapped the nav cluster when selecting You, and created the pill before WhatsApp revealed the contact subtree. Version 0.11 disables the conversation window animation, and version 0.12 retries chrome binding while WhatsApp creates the conversation root. Version 0.13 also overrides the launch transition in the calling Activity for explicit launches of `com.whatsapp.Conversation`. This build is awaiting a repeat device recording. The WhatsApp APK remains original; no conversation data is changed by this module.

Version 0.14 resolves the two native inbox filter layouts by resource ID (verified in the 2.26.49.97 APK resource table). The shared chip RecyclerView and its dedicated anonymous wrapper are suppressed during attachment, visibility changes and drawing. The native search filters and the other swipe-header rows remain accessible. This replaces the full-tree text scan formerly invoked on list scroll. Home layout work is coalesced to 48 ms, scroll idle uses one pending callback, native badge reflection is cached, and repeated black background writes are avoided. Conversation binding starts during Activity creation and settles geometry in a bounded pre-draw pass, with native window transitions restored. Contact position is recalculated after layout and repeated animation cancellation is avoided. Compilation succeeds locally; on-device first-frame and FPS validation requires reconnecting ADB.

Version 0.15 was installed and checked on the Galaxy A54 on 2026-12-22. The hidden swipe header still reserved 186 px through explicit native heights on its container and header combo. NativeFilterChrome now constrains those heights to the space occupied by visible non-filter rows, so both conversation pages reclaim the blank space even when scrolling down to reveal the header. The repeated RecyclerView setClipToPadding(false) call was also causing continuous layout requests at rest; the setter now runs only when its value changes. The private-chat and group entry recordings show both capsules present during the native window transition, and the left capsule uses the visible name/subtitle width again. The redundant Groups toolbar search icon is suppressed at visibility/draw time and pager selection. A six-gesture scroll test in Chats measured 241 frames and 6 janky frames (2.49%) on 0.14; the first 0.15 run measured 241 frames and 1 janky frame (0.41%), a subsequent run measured 215 frames and 5 janky frames (2.33%). After the scroll animation finished, 0.15 rendered zero frames over a three-second idle interval, versus approximately 44 frames on 0.14. Maximum power saving remained active. Cold launch and both pages were visually checked; these measurements describe the tested device and gesture sequence only.

Version 0.16 replaces the custom Chats and Groups TextView badges and reflective native-badge removal. On WhatsApp 2.26.49.97 the native unread refresh X.GMm.handleMessage reads the eligible unread-conversation set from X.0lt.A0d() and publishes its size through X.1Bt.A09. NativeBadges partitions that same set by GroupJid, publishes private and group counts through A09, and uses WhatsApp's X.12r.A0A renderer with the original numeric badge state for Groups. The native Chats renderer, Updates dot, accessibility, and badge lifecycle are preserved; Chats and Groups use 2 dp horizontal and 9 dp vertical native offsets. A six-swipe recording on the A54 showed one private unread-conversation badge throughout Chats, Groups, Updates and You, including sampled frames during the transition. The observed group count was zero, so a nonzero live group unread count was not exercised during this recording. No inbox state was deliberately changed for the test.

Version 0.17 keeps the Groups icon installed when WhatsApp rebinds the native navigation item during a swipe. The X.1Qm.setIcon hook applies only to the registered Groups view and avoids replacing the drawable on every layout. A 60 fps recording on the A54 showed the two-person icon remain in place through the tested transitions. The previous entry recording showed the conversation visible during the native transition, but no controlled timing comparison against stock WhatsApp was performed.

### Version 0.18: green Home title and edge-to-edge windows (2026-12-22)

`FloatingBar.setSectionTitle` tints WhatsApp's native Home logo/title with the brand green while Groups continues to use its white section title. `EdgeToEdge` is applied before and after each WhatsApp Activity's `onCreate` and again on `onResume`: transparent status/navigation bars, layout under system bars and short-edge cutout layout. It does not change the soft-input mode or consume WindowInsets, leaving keyboard and native inset handling to WhatsApp/Android. The module remains scoped to WhatsApp and does not replace its APK. Validate Home, Groups, Updates, a conversation and the keyboard on the target device; if a specific Activity overlaps a system inset, narrow the handling to that Activity rather than forcing root padding globally.

### Version 0.19: first-frame title and fullscreen inset layout (2026-12-22)

The title tint is also applied when WhatsApp assigns the toolbar drawable or ID, before its first frame. The decor keeps `LAYOUT_FULLSCREEN | LAYOUT_STABLE` if WhatsApp updates system-UI visibility after `onCreate`; edge-to-edge still does not consume the IME insets or change soft-input mode. On the first 0.18 screenshot, the title was green but a black top band remained. The 0.19 install is intended to remove that band; verify each Activity and keyboard before considering edge-to-edge complete.

### Version 0.20: preserve Home header while extending window (2026-12-22)

The 0.19 `LAYOUT_FULLSCREEN` system-UI override hid the Home title and search in a real screenshot, so it was removed. Version 0.20 also left an 80 px top inset in the live hierarchy and was replaced by 0.21.

### Version 0.21: remove only the top inset from WhatsApp content (2026-12-22)

The window remains edge-to-edge with transparent system bars and short-edge cutout layout. `Entry` changes the status-bar and cutout top insets to zero for WhatsApp Views while preserving the navigation-bar, gesture and IME inset types. The keyboard mode is unchanged. The toolbar logo is tinted as WhatsApp assigns its drawable or ID to prevent a white first-frame flash. On the A54, Home/title/search and Groups remained visible after install; opening the Home search showed Gboard and the list above it. The conversation composer was not directly exercised in this check, so its keyboard overlap remains to be confirmed during normal use.


### Version 0.22: runtime WhatsApp palette (2026-12-22)

WhatsAppPalette maps native color resources, TextView colors, foreground spans, drawable tints and Canvas Paint colors within the WhatsApp process. The reviewed defaults are blue #0091ff for ticks, mentions and quoted-reply accents; outgoing bubbles #17a64b; and unread-divider text/rules #25D366. Exact source colors are remapped while alpha/state lists are preserved. Install through LSPosed and restart WhatsApp for the hooks to take effect. The source and palette lab remain in this repository.


### Version 0.23: visible accents and outgoing bubble (2026-12-22)

The sent-message bubble now maps its stock dark green to #25D366. WhatsApp's quoted_color view is directly rendered with the configured blue accent, and known blue resource/text/span/drawing values map to #0091ff. The unread separator maps the native #00A884 value to #25D366. These hooks run within the WhatsApp process and reapply whenever WhatsApp recreates the native views.


### Version 0.24: outgoing bubble drawable (2026-12-22)

The live screenshot showed that the outgoing bubble drawable did not respond to resource color remapping. The adapter bind hook now identifies outgoing message keys and tints only the native conversation_text_row drawable to #25D366, retaining its original drawable shape and restoring a saved original if a row is reused for an incoming message. The quoted_color view uses #0091ff; incoming bubbles are left unchanged.


### Version 0.25: tint the actual sent-bubble container (2026-12-22)

The A54 hierarchy shows the outgoing drawable on WhatsApp's main_layout view. The adapter hook now checks the bound message's own-message flag and tints that container's drawable to #25D366, retaining its shape and restoring a saved original when a recycled row is incoming. A content-free Xposed log confirms when the first sent bubble is tinted.


### Version 0.27: refresh visible sent bubbles (2026-12-22)

The adapter callback did not run on every entry. Conversation Activities now refresh visible `main_layout` views after layout and on scrolling; rows centered on the outgoing side receive the `#25D366` tint, while left-side incoming rows recover their original drawable if reused.


### Version 0.31: native outgoing bubble draw state (2026-12-22)

On WhatsApp 2.26.49.97, main_layout has no bubble background. The conversation row X.MHg draws the bubble from its getOrCreateBubbleDrawState() result, field A05. The hook clones that native drawable and applies #25D366 only when the message key identifies an outgoing message; it restores the original drawable when a row is reused for an incoming message. A rebuilt module was installed on the Galaxy A54 and a conversation screenshot showed green outgoing bubbles with their native shape and dark incoming bubbles. WhatsApp theme selection was not changed or comprehensively tested; custom themes and future WhatsApp versions need verification. The earlier drawable-location claims in versions 0.24–0.27 above describe unsuccessful attempts, not the working drawing path.


### Version 0.32: match the microphone button (2026-12-22)

Outgoing bubbles use #21C063, sampled from the microphone button in the user's screenshot. The unread divider remains #25D366. The native bubble draw-state hook and all other palette roles are unchanged.


### Version 0.33: prevent broad blue recoloring (2026-12-22)

Removed the global hue-range replacement that turned unrelated blue or bluish colors into #0091FF, including default group avatars. The explicitly identified original blue still maps to #0091FF and the quoted reply accent remains directly targeted. On the Galaxy A54, the reported solid blue group avatar again showed its group glyph after installation. Other theme variants and every blue accent have not been individually checked.


### Version 0.34: softer outgoing green (2026-12-22)

Outgoing bubbles use #1DAB59, a slightly darker version of the prior #21C063. The installed module was rebuilt and WhatsApp restarted on the target device.


### Version 0.35: consistent Home section titles (2026-12-22)

Groups and Updates use a bold sans-serif heading to match the weight of the native WhatsApp logo in the floating Home header. Installed and visually checked both section headings on the target Galaxy A54.


### Version 0.36: administrator revocation field (2026-12-22)

In the inspected WhatsApp 2.26.49.97 classes, FEI shadows the revoke base class field A01 with a UserJid. The message retention hook now resolves the target ID explicitly from the base class X.1zt, so it can attempt the ordinary retention path for administrator revocations. The module compiled; the phone was disconnected and this build was not installed or tested against a real administrator deletion. It cannot reconstruct content already removed from local storage.


### Version 0.37: received view-once replay (2026-12-22)

For WhatsApp 2.26.49.97, the module hooks Cv8(int) on message implementations of the view-once state interface and retains state 0 when incoming state 1 is assigned; outgoing messages are excluded. A setting allows disabling the behavior. The existing local copy path remains. This approach was informed by WaEnhancer's public view-once implementation; no source was copied. Installed on the A54; logs report both deleted-message and view-once hooks ready. Actual repeat viewing and administrator deletion are still awaiting new test events. This cannot recover media already deleted locally.


### Version 0.40: tint WhatsApp's source splash drawables (2026-12-30)

The earlier SystemUI hook could tint the splash icon view, but `SplashScreenView.getBrandingView()` was an empty host view; that did not recolor the actual “from Meta” artwork. The hook now marks only a WhatsApp starting-window render and tints `SplashScreenWindowAttrs.mSplashScreenIcon` and `mBrandingImage` immediately after SystemUI loads them, before it builds the splash surface. The original WhatsApp splash composition and background remain. Home's coalesced navigation refresh was reduced to one frame (16 ms). Version 0.40 compiled and installed as the LSPosed module; first-frame color and launch behavior still need visual verification after the device is unlocked, so neither is claimed as visually verified.

### Version 0.43: splash, composer and sticker metadata (2026-12-30)

On the Galaxy A54, a cold-launch recording showed the WhatsApp logo and Meta mark in green, with the original gray “from”. Sticker timestamps use a separate `date_wrapper`; the patch tints that background for an outgoing sticker and restores its original tint for incoming rows. A sticker sent to Personal notes displayed the selected green. The composer keeps the native attach and emoji/sticker actions, placing attach on the left with a plus icon and the emoji/sticker control on the right, while hiding the direct camera button. Both controls were opened on the device. List and navigation entrance waits were shortened, and repeated full Home tree traversal was removed. The iOS bubble artwork has not been acquired or implemented; the published iOS comparison describes rounder bubbles and frameless media without providing the original assets.

### Version 0.49: OLED surfaces and initial rendering (2026-12-30)

Map the identified dark canvas colors `#0A1014` and `#0B141A`, and the native input surface `#20272B`, to `#000000`; custom Home/navigation/conversation pill backgrounds are black. The wallpaper is retained. The Home navigation is masked when attached, configured as soon as its controls are available and given a bounded entrance wait. A bounded first-draw preparation and splash exit callback let the original splash remain during initial list setup, with timeouts for empty lists or unavailable views. Conversation global-layout updates are coalesced per frame. On the A54, recordings showed the original splash transitioning to the populated Home list, and then to Personal notes with the wallpaper and keyboard. Pixel samples from Chats and Groups backgrounds were `#000000`. One sampled startup had navigation ready 1.96 s after module initialization, versus 2.59 s in an earlier diagnostic sample; startup times vary and the samples do not establish a general performance guarantee. The keyboard opened, and Groups was selected in a separate check. Profile previews, all message variants, restarts and other app versions were not exhaustively verified.

### Version 0.56: compact search and conversation colors (2026-12-30)

Chats and Groups hide the large search row and add a toolbar action to open WhatsApp's native search. On the A54, both actions opened native search, a Groups search displayed the Groups token and found a named group, and Updates retained one search action. The first conversation row receives enough top padding to clear the floating header; version 0.56 reduces that padding by 8 dp relative to the tested 0.55 layout and still needs visual verification. The microphone background was measured at `#1DAB59` on the device. The native text-bubble draw state tints incoming bubbles black and outgoing bubbles green; actual incoming messages and every media type have not been exhaustively verified. No border was retained on the black custom capsules. Theme-aware default colors are still under investigation: the current outgoing tint can override a chat's selected native theme.

### Version 0.57: immediate splash handoff and typing bubble (2026-12-30)

Removed the custom splash delay that waited up to 700 ms for the home list and a second pre-draw gate that could add up to 300 ms. The platform now hands off on WhatsApp's first drawn frame, with an 80 ms fade. The typing indicator bubble is targeted by WhatsApp's `typing_indicator_bubble` resource ID and drawn as a black pill; its animated dots and surrounding chat background are untouched.

### Version 0.67: bubble coverage and fast first frame (2026-12-30)

The list-readiness waits stay removed. Incoming/outgoing native text bubbles retain the selected palette, the typing indicator is black, and sticker timestamp chips follow outgoing/incoming status. A quoted-message surface was still gray in the on-device capture, so the attempted ID-specific background override is not counted as verified. The photo preview examined on the device has no separate bubble background on its media container, so it remains untouched rather than tinting the image itself.

### Version 0.69: immediate splash handoff (2026-12-30)

The splash exit animation duration is now zero after WhatsApp's first drawn frame; there is no module delay waiting for the conversation list or navigation. On the connected A54, `am start -W` measured a cold launch at 2.34 s, and module logs showed the conversation list ready at about 1.87 s. The remaining startup time is inside WhatsApp's cold launch/first-frame work; this change only removes the final 80 ms fade and does not claim to reduce WhatsApp's own initialization time.

### Version 0.70: subtle navbar edge (2026-12-30)

Added a 0.5 dp low-alpha outline to the floating bottom navigation capsule. It does not change capsule size, layout or fill. Built and installed on the A54.

### Version 0.72: emoji-only sent metadata and reply accents (2026-12-31)

Apply the selected outgoing green to the native `date_wrapper` when its status/ticks view is visible, covering emoji-only sends as well as stickers. The tint is restored when a recycled wrapper is used for an incoming message. Removed the forced AMOLED fill from quoted-message cards and made the quote accent view transparent, preserving WhatsApp's native quoted-card surface while removing its colored vertical stripe. The module compiles, but the A54 is disconnected, so visual verification and install are pending.

### Version 0.75: AMOLED trays and softer entrance (2026-12-31)

On the connected A54, opened and closed the native attachment and sticker trays in Personal notes without selecting or sending anything. The first pass colored only part of the attachment sheet and missed the sticker tray's inner surface. Version 0.75 targets the native panel roots and their inner media/sticker surfaces through the existing view background hook, avoiding a recursive traversal of the sticker grid and leaving artwork and chat wallpaper intact. For `ViewPropertyAnimator` transitions on those panel roots, the duration now has a 320 ms floor and uses a decelerating interpolator to soften the first reveal. A 15-second screenrecord was captured at 2 fps and a later high-bitrate recording captured the launcher rather than WhatsApp; neither can establish transition smoothness. A warm four-cycle `gfxinfo` sample reported 138 frames with 44 janky (31.88%), 35 slow UI-thread frames and 1 slow bitmap upload; it also includes normal conversation frames and is not an isolated baseline. Further on-device verification is required before claiming the motion or frame-time result is fixed.

### Version 0.76: attachment overlap and tray entrance (2026-12-31)

The attachment hierarchy showed `conversation_attachment_media_grid` and `media_picker_container` beginning 186 px above the gallery fragment and overlapping the lower part of the second action row. Those overlay containers now stay transparent; the gallery fragment and actual sheet surfaces remain AMOLED black, so the Document/Poll/Event row can render over the gallery without changing its native layout. Added a one-shot 280 ms alpha/lift entrance for the attachment and sticker tray roots, reset on detach or hidden visibility so reopening can animate again. This is a visual animation hook, not a performance optimization. Verify entrance and close behavior on-device before claiming smoothness.

### Version 0.78: keep Chats/Groups search stable during swipes (2026-12-31)

A 59.94 fps screen recording of repeated Chats/Groups taps and horizontal swipes showed the toolbar search action absent for a short transition frame (about 0.53 s in the recording), then present once the new page settled. The pager log confirmed repeated 0↔1 selection changes. Toolbar binding resolves the selected page from the pager position, delays hiding the shared search action by 140 ms when leaving Chats/Groups, and rebinds when WhatsApp re-adds its native search or overflow toolbar children. Returning to either page cancels a pending hide. The separate one-off visual event was not reproduced in this navigation-only recording.

### Version 0.79: extend toolbar settle window (2026-12-31)

The first post-fix capture still contained short missing-action intervals around rapid pager transitions. Increased the deferred hide window from 140 to 500 ms so a transient page/index change cannot remove the shared search action before the toolbar and pager settle. Chats and Groups still cancel the pending hide immediately. Validate with repeated navigation-only recordings before treating this as resolved.

### Version 0.80: keep one search action across Chats/Groups (2026-12-31)

The user reports the magnifier still blinks after version 0.79. Source review found that the native WhatsApp search view was suppressed only on Groups while the stable custom toolbar action was present on both Chats and Groups. Version 0.80 suppresses the native copy on both pager pages, leaving the same custom toolbar action in place through the swipe. This is a source-based diagnosis; the device is currently absent from ADB, so on-device capture and confirmation remain outstanding.

### Version 0.81: restore toolbar search after detach (2026-12-31)

After the device returned, a 59.94 fps recording on version 0.80 still showed transition frames where the whole toolbar and magnifier disappeared, then the magnifier returned before the title. Added a bounded rebind loop when the custom search, native search, or overflow action detaches, so the single search action is restored as soon as the replacement native toolbar attaches. Verify by another navigation recording; the screenshot sequence demonstrated the blink remains on 0.80.

### Version 0.82: rebind search from pager selection (2026-12-31)

The 0.81 recording still showed a brief toolbar gap during a tab transition. The pager callback was refreshing the toolbar background but not explicitly rebinding the search action. It now refreshes both on the next UI turn and again after 300 ms, in addition to the detach recovery. Device recording is required to confirm that the magnifier no longer blinks.

### Version 0.83: hold the Chats/Groups toolbar visible (2026-12-31)

The 0.82 recording still showed a transition frame with the toolbar search missing along with other toolbar children. The active Chats/Groups toolbar, overflow action, and custom search action now ignore transient visibility and alpha fades. Other tabs and the separate search screen are outside this guard. Record the same navigation sequence to verify the result and confirm search navigation remains functional.

### Version 0.84: retain WhatsApp's native search action (2026-12-31)

The 0.83 recording still showed the magnifier missing mid-transition. The custom toolbar `ImageButton` and native-search suppression are removed; Chats and Groups now retain WhatsApp's original `menuitem_search`, whose normal click path is already routed through the existing group-search filter hooks. Toolbar rebind now targets the native action. Verify repeated swipes and opening search from both tabs.

### Version 0.85: preserve native search view during page changes (2026-12-31)

The 0.84 recording shows the native search view missing while the toolbar menu itself remains in place. Chats/Groups now prevent the pager transition from removing the native search child from its parent (including indexed removal), while retaining the earlier visibility and alpha guard. Verify the icon remains present mid-swipe and that it still opens the correct Chats/Groups search.

### Version 0.86: remove blocking view-removal hook (2026-12-31)

The 0.85 removal guard caused WhatsApp's UI thread to stall during navigation. Removed the `ViewGroup.removeView`/`removeViewAt` interception and rebuilt immediately. This avoids the ANR regression; the search blink remains unresolved pending a safer toolbar lifecycle fix.

### Version 0.87: return toolbar ownership to WhatsApp (2026-12-31)

The 0.86 check still reproduced an ANR and showed the magnifier absent from the captured Home screen. Removed the remaining global visibility/alpha enforcement and toolbar detach/rebind loop for the search action. WhatsApp now owns the native search item and its pager lifecycle; the module keeps only the existing group-search routing/filter behavior and no longer manipulates the home toolbar during page changes. A direct page check then showed that the native item stays on Groups but is absent on Chats.

### Version 0.88: restore native search after page selection (2026-12-31)

Version 0.87 opens without an ANR. The native magnifier is present on Groups and missing on Chats. Version 0.88 tested setting visibility only when WhatsApp's existing `menuitem_search` view is available; on Chats that view is not in the hierarchy, so this is insufficient.

### Version 0.89: one persistent Chats/Groups search action (2026-12-31)

Version 0.89 attempted to insert one compact action beside the existing overflow item when Chats or Groups is selected, reusing it across both pages and routing taps to WhatsApp's existing `Czb` controller. Device capture showed the original Groups magnifier still present and no replacement in Chats, so the entry path did not run as intended.

### Version 0.90: diagnose and bind the shared search action (2026-12-31)

Removed the `homeSearchId` early-return condition so creating the shared action does not depend on resolving a resource ID for a view absent from Chats. Added a narrow diagnostic for page selection and overflow availability. Validate toolbar insertion, native search launch, and rapid Chats/Groups swipes before treating the regression as repaired.

### Version 0.92: retry cold-start search and retain verified chats (2026-12-31)

The user reports that the Amazon Verification conversation appears briefly and then disappears from the mobile Chats list. A device capture confirmed that the cold-start list omitted that conversation, while WhatsApp's native chat search still found it unread. Chats now excludes only group JIDs rather than relying on a fixed allowlist of private JID formats, so service and verified accounts remain eligible. The same capture showed the magnifier missing after cold start. Home search binding now receives the actual HomeActivity and retries through initial pager setup; a cold-start hierarchy showed one Search action and tapping it opened WhatsApp's native search. Do not open or mark the Amazon message read during this verification.

### Version 0.93: include verified/service rows in Chats query (2026-12-31)

The 0.92 cold-start capture still omitted Amazon from the normal Chats list despite the broadened JID check. The native query was still narrowed to `ONE_ON_ONE_FILTER` before that check ran. Chats now queries `ALL_FILTER` and then removes only group JIDs at the list boundary; Groups remains on `GROUP_FILTER`. Version 0.93 was cold-started and captured: the Amazon Verification row was present at both the 2-second and 6-second hierarchy checks and remained visible in the recording after the list refreshed. The magnifier was also present in both checks. The message itself was not opened.

### Version 0.95: outline floating pills and include verified badge (2026-12-31)

The verified business checkmark is a compound drawable on the conversation title. The custom capsule previously measured only the text line, so the badge could protrude beyond its painted surface. The capsule now includes the title's end drawable edge when calculating its right boundary. Home and conversation capsules now use the same subtle 1 px outline as the floating navigation bar; the home search pill and admin notice pill receive the same outline. Message bubbles and unrelated controls are unchanged.
