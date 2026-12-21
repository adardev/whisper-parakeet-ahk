# WhatsApp Zygote module

This standalone LSPosed module is scoped to the stock `com.whatsapp` process. The supported build is WhatsApp `2.26.49.97`. The original APK stays installed, and the source and build contain no account or conversation data. Internal classes and IDs are version-specific.

## Native pages

`NativePages.java` hooks `X.12r.A06()` to reorder the native tab IDs from `[200, 300, 600, 400, 900]` to `[200, 600, 300, 900]`. The original ViewPager, adapter and page-change callbacks remain responsible for horizontal gestures and animations. `X.1Lm.A0N()` creates a second `ConversationsFragment` for ID 600. Fragment and controller roles are tracked per instance, with a fragment tag fallback for restored pages. Chats applies `ONE_ON_ONE_FILTER`; Groups applies `GROUP_FILTER`. Each has a separate list and scroll state. The initial query is applied when the fragment's view is created, including on a cold start.

`GroupSearch.java` gives Groups one editable search bar. It filters the native group list by the display name obtained from WhatsApp's existing contact/name resolver, using case-insensitive and accent-insensitive matching. The extra toolbar search action is hidden. The filter calls remain local to the WhatsApp process. Only the number of matched rows is logged. Clearing the field restores the native group list.

## Floating navigation

`FloatingBar.java` preserves the native four navigation icons, selection indicator and accessibility labels. It hides the text labels and gives the capsule a fixed base height of 54dp. The New Chat FAB sits to its right on the same centerline at 44dp. The two share an approximately 6dp gap and are centered horizontally as a unit. In You, the capsule animates to the screen center because the FAB is absent. Navigation tap hit zones use the transformed item positions and invoke the native pager; horizontal gestures remain native. The FAB scale is kept constant during its native click transition. Actual RecyclerView vertical scroll events trigger a smooth scale animation to 86%, anchored at the bottom. Reverse scrolling or a short idle period restores the expanded size. This avoids resizing the layout and preserves the gap throughout the animation.

The native conversation filters, Meta AI/Muse buttons and bottom-nav divider are hidden. Dark page canvases use pure black. In conversation screens the decorative wallpaper is cleared, while images and message bubbles remain available. The Groups unread badge currently counts markers on bound group list rows when Groups is selected; this remains a partial unread count, not a full account-wide total.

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
