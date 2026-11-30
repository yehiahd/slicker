# TODO

Ideas to revisit later. Move an item out of here once it's built.

Every plugin we build needs: a README section (Why / How to add / How to use, screenshot if it has UI),
any new public API mirrored in `slicker-noop`, and nothing work-related in code or docs.

## Plugins, ranked by priority

Effort: **S** = a day or two, **M** = about a week, **L** = several weeks.
Every plugin gets its own desktop sidebar entry. "Flipper UI" says whether an existing Flipper desktop
plugin in `desktop/plugins/public/` can be reused for it; "No" means we write a new desktop plugin there
(like Analytics, Flags, Actions), usually built from Flipper's `DataTable` + detail sidebar components.
Rank weighs: how often Android devs hit the problem, how much it saves over existing tools
(Android Studio, adb), and effort.

### 1. Layout Inspector (Views + Compose) — built
Done: the **Layout Inspector** plugin (see README). Possible follow-ups: show sizes in dp as well as px,
3D/layered view, Compose recomposition counts, accessibility checks (#16) on top of it.

### 2. Navigation Tracker + Deep Link Launcher — deep link launcher built (Deep Links)
**What:** history of screens (Activities, Fragments, Compose Navigation routes) with arguments, current
back stack, and a launcher to fire any deep link or exported intent, with bookmarks.
**Why:** "how did the user get here?", "which args did this screen get?", "does this deep link open the
right screen with a cold start?". Typing `adb shell am start -d ...` with escaping is painful.
**How:** `ActivityLifecycleCallbacks` + `FragmentManager.FragmentLifecycleCallbacks` (auto),
`Slicker.navController(navController)` for Compose/Jetpack Navigation (`OnDestinationChangedListener`).
Launcher: read the manifest's intent filters via `PackageManager` (`queryIntentActivities`) and fire
`startActivity` from the app, so non-exported screens work too.
**Effort:** M. **Flipper UI:** yes, `navigation` (timeline + bookmarks + URL bar); extend it with a
back-stack view and an intent-filter list.
**Rank reason:** cheap thanks to Flipper's UI, used on almost every bug report.

### 3. Performance: FPS, jank, memory, CPU, main-thread blocks — built
**What:** live charts of frame time / dropped frames, heap and native memory, CPU %, plus a list of
slow frames and StrictMode violations with stack traces and the screen they happened on.
**Why:** "the list stutters on this device", "memory grows every time I open this screen", "something
does disk I/O on the main thread". Android Studio's profiler needs a profileable build and a cable
session; this works on any debug build, all the time.
**How:** `JankStats` (androidx.metrics) or `Window.addOnFrameMetricsAvailableListener` for frames;
`Debug.getMemoryInfo`/`Runtime` sampled each second; `/proc/self/stat` for CPU; `StrictMode`
`penaltyListener` (API 28+) for violations; a main-thread watchdog (Looper `Printer`) for blocks
> N ms, reported with the main thread's stack. Opt-in: `Slicker.start(this, strictMode = true)`.
**Effort:** M. **Flipper UI:** partly, `cpu` is a device plugin (adb frequencies), not this; charts
are new (Flipper's `DataTable` + a small chart component).
**Rank reason:** high value, every app eventually has perf bugs.

### 4. ANR and Startup Timing — built
**What:** app start time (cold/warm, to first frame and to "fully drawn"), plus ANR / long-block
reports with main-thread stack.
**Why:** startup regressions are invisible until users complain; ANRs are hard to reproduce. Use cases:
comparing startup before/after adding an SDK, catching a 6s block on login.
**How:** process start from `Process.getStartElapsedRealtime()`, first frame from
`Choreographer`/`reportFullyDrawn` hook; ANR via the watchdog from #3 and `ApplicationExitInfo`
(API 30+) on next start. Shares code with Performance; could be one plugin with tabs.
**Effort:** S (on top of #3). **Flipper UI:** no.
**Rank reason:** small add-on to #3 with big payoff.

### 5. Environment Switcher (base URLs / configs) — built
**What:** pick the backend environment (prod, staging, local, custom URL) and other config values
from the desktop; app restarts or reloads with the choice.
**Why:** QA and devs constantly rebuild or dig through hidden menus to switch servers. Use cases:
pointing a build at a local server, testing against staging without reinstalling.
**How:** `Slicker.environment("api", default = "...", options = mapOf(...))` returns the selected
value (persisted in prefs, like Flags). Optional OkHttp interceptor that rewrites hosts.
**Effort:** S. **Flipper UI:** yes, `sandbox` (list of sandboxes + custom URL); or reuse Flags UI.
**Rank reason:** tiny effort, used daily by QA.

### 6. App Storage Browser (files, cache, DataStore) — built
**What:** browse `filesDir`, `cacheDir`, `noBackupFilesDir`, external app dirs; preview text, JSON,
images; download/upload/delete files; view and edit Preferences DataStore and Proto DataStore.
**Why:** `adb run-as` + `cat` is slow and fails on binaries; DataStore is invisible to the existing
Shared Preferences plugin. Use cases: checking a cached JSON, clearing one cache file, editing a
DataStore flag, pulling a log file the app wrote.
**How:** `File` APIs inside the app process (no run-as needed). DataStore: auto-discover
`files/datastore/*.preferences_pb` and parse with `PreferencesSerializer`; Proto needs
`Slicker.dataStore(name, store)` registration (to decode with the app's serializer, shown as JSON).
**Effort:** M. **Flipper UI:** no; new tree + preview UI (can borrow Databases' table + editors).
**Rank reason:** common need, Android Studio's Device Explorer is clunky and doesn't do DataStore.

### 7. Device Controls (quick settings over adb) — built (Device Settings)
**What:** one panel to toggle dark mode, font scale, display size, locale/RTL, "don't keep
activities", animation scales, show layout bounds, airplane mode, take screenshot / record screen,
grant/revoke permissions, clear data, kill and restart the app.
**Why:** these are needed for almost every UI/QA pass and are buried in Settings or long adb
commands. Use cases: checking a screen in Arabic RTL with 1.3 font scale in dark mode in 10 seconds;
reproducing process death.
**How:** desktop-only device plugin running `adb shell cmd uimode`, `settings put`, `cmd locale`,
`screenrecord`, `pm grant`, `am kill`. No app code needed (process death trick: background + `am kill`).
**Effort:** S–M. **Flipper UI:** no (Flipper had none); simple buttons/toggles in a new device plugin.
**Rank reason:** no app setup at all and saves time on every test pass.

### 8. WorkManager / Background Jobs
**What:** list of WorkManager workers (enqueued, running, succeeded, failed, cancelled), tags,
constraints, input/output data, run attempts, next run; buttons to run now, cancel, prune.
**Why:** "did my sync job run? why not? which constraint blocks it?" is hard to answer;
`adb shell dumpsys jobscheduler` is unreadable. Use cases: testing periodic sync without waiting
15 minutes, checking retries after failure.
**How:** `WorkManager.getWorkInfosLiveData(WorkQuery)` (observe all); run now = re-enqueue a
`OneTimeWorkRequest` of the same class with the same input and no constraints (expedited);
cancel via `cancelWorkById`. Auto-detected if WorkManager is on the classpath (compileOnly).
**Effort:** M. **Flipper UI:** no; a `DataTable` + detail sidebar like Network.
**Rank reason:** common in real apps, no good existing tool.

### 9. Image Loading (Coil / Glide)
**What:** every image request with URL, source (memory/disk/network), load time, decoded size vs
view size, failures; memory cache contents; clear caches button.
**Why:** oversized bitmaps waste memory and cause OOMs/jank; "why is this image not loading / stale?".
Use cases: spotting a 4000px image in a 48dp avatar, checking cache hit rate.
**How:** Coil: `EventListener` + `ImageLoader.Builder().eventListenerFactory(Slicker.coilListener())`;
Glide: `RequestListener` / `AppGlideModule` hook. Report target size from the `ImageRequest`/view.
**Effort:** M. **Flipper UI:** yes, `fresco` ("Images": cache grid, leak/oversize highlighting,
events table); map Coil/Glide data into its protocol.
**Rank reason:** valuable for image-heavy apps; Flipper UI cuts the effort.

### 10. Notifications Log (incl. FCM payloads) — built
**What:** every notification the app posts (channel, title, text, extras, actions, intent target) and
every FCM message received (data + notification payload, priority, collapse key); re-post or replay.
**Why:** push bugs are hard to reproduce ("the notification opened the wrong screen", "data payload
missing a field"). Use cases: replaying a push without the backend, checking channel importance.
**How:** `Slicker.onMessageReceived(remoteMessage)` one-liner in the app's
`FirebaseMessagingService`; posted notifications via `NotificationManager.getActiveNotifications()`
polling plus an optional `Slicker.notify(...)` wrapper. Desktop can send a fake push (calls the
app's own handler with a crafted `RemoteMessage` bundle).
**Effort:** M. **Flipper UI:** no.
**Rank reason:** FCM debugging is painful and common, but needs a small app hook.

### 11. Permissions and App Info — built (Permissions, Overview)
**What:** package, version name/code, build type, flavors, target/min SDK, signing cert hash,
install time, process info, all declared permissions with granted/denied state, plus grant/revoke
buttons; also app-provided build info (git SHA, build time) via `Slicker.appInfo(map)`.
**Why:** "which build is the tester on?" and "is permission X granted?" come up in every bug report.
**How:** `PackageManager.getPackageInfo(GET_PERMISSIONS | GET_SIGNING_CERTIFICATES)`,
`checkSelfPermission`; grant/revoke via `adb shell pm grant` from desktop.
**Effort:** S. **Flipper UI:** no; simple key/value page.
**Rank reason:** trivial to build, useful as a "home" page; overlaps with #7 for permission toggles.

### 12. Network conditions (throttling, failures) — built
**What:** global rules in the existing Network plugin: add latency, limit bandwidth, fail X% of
requests, force timeouts, go "offline" for selected hosts.
**Why:** testing loading states, retries and offline mode without a proxy or emulator settings.
**How:** extend `Slicker.networkInterceptor()`: delay, throttle the response body source, throw
`SocketTimeoutException` / `UnknownHostException` by rule. Desktop: a settings panel next to mocks.
**Effort:** S. **Flipper UI:** extends our Network plugin.
**Rank reason:** small extension of an existing plugin with high QA value.

### 13. Cookies and WebView
**What:** OkHttp `CookieJar` and `android.webkit.CookieManager` cookies (view, edit, delete); WebView
list with URL and a link to open `chrome://inspect`; JS console messages.
**Why:** session/auth bugs often live in cookies; hybrid apps need WebView visibility.
**How:** `Slicker.cookieJar(jar)` wrapper; `CookieManager.getCookie(url)` for known hosts;
`WebView.setWebContentsDebuggingEnabled(true)` + `WebChromeClient.onConsoleMessage` via
`Slicker.webView(webView)`.
**Effort:** S–M. **Flipper UI:** yes, `cookies` (built for iOS, same table shape).
**Rank reason:** matters for apps with web logins or WebViews; narrower audience.

### 14. Coroutines / Flow / State inspector
**What:** current values of registered `StateFlow`s / `LiveData` / ViewModel state over time, with
a timeline of emissions; optional list of active coroutines (from `kotlinx-coroutines-debug`).
**Why:** "what was the UI state when it broke?" — like Redux DevTools for Android MVVM/MVI.
**How:** `Slicker.watch("cart", stateFlow)` serialising values (toString or kotlinx-serialization);
`DebugProbes.dumpCoroutinesInfo()` for coroutines when the debug artifact is present.
**Effort:** M. **Flipper UI:** no (closest is Analytics' event table, reusable).
**Rank reason:** powerful for MVI apps, but requires opt-in per state.

### 15. Location mocking — built
**What:** set a fake GPS location or play a route (GPX) from a map on the desktop.
**Why:** testing location-based features without walking around or using the emulator only.
**How:** `adb emu geo fix` for emulators; for real devices a mock-location provider in the debug
library (`LocationManager.addTestProvider`, needs "select mock location app" set via
`appops set <pkg> android:mock_location allow`), or `Slicker.locationProvider()` wrapper around
`FusedLocationProviderClient` for app-level overrides.
**Effort:** M. **Flipper UI:** no; needs a map component.
**Rank reason:** essential for map/delivery apps, irrelevant for others.

### 16. Accessibility checker
**What:** scan the current screen for missing content descriptions, small touch targets (<48dp),
low contrast, unlabeled inputs; overlay issues on the Layout inspector.
**Why:** accessibility bugs are rarely caught before release. Use cases: pre-release check per screen.
**How:** Google's Accessibility Test Framework (`AccessibilityCheckResult`) run on the root views
and Compose semantics tree.
**Effort:** M (S on top of #1). **Flipper UI:** can render in `ui-debugger` as a tab/overlay.
**Rank reason:** valuable, but best built after #1.

### 17. gRPC support
**What:** show gRPC calls like REST calls in Network: service and method, status, metadata (headers),
timing, and request/response messages converted to JSON. Streaming calls show each message
separately, like the WebSockets tab.

**Why it isn't covered today:** gRPC-Java on Android runs on its own transport, below Slicker's
OkHttp interceptor, so its calls don't appear in Network. Even if they did, bodies are binary
protobuf.

**How it could work:** a gRPC `ClientInterceptor` (`Slicker.grpcInterceptor()`) added to the
channel, using protobuf's `JsonFormat` to turn messages into JSON.

**When:** only worth it for apps that use gRPC (`io.grpc` dependencies, `.proto` files).
**Effort:** M. **Flipper UI:** reuse our Network + WebSockets tables.
**Rank reason:** high value but only for gRPC apps.

### 18. Bug Report bundle
**What:** one button that collects a screenshot, screen recording, last N logs, network calls,
navigation history, analytics events, app info and device settings into a zip/markdown report.
**Why:** bug reports usually lack context; this captures everything Slicker already sees at once.
**How:** desktop-side: call each plugin's export (Network already has export) and `adb` screen
capture, zip it. Optional in-app trigger (shake) via `Slicker.addAction`.
**Effort:** M. **Flipper UI:** no (Flipper had "Export Flipper trace", which can be a base).
**Rank reason:** multiplies the value of other plugins; build once several exist.

### 19. Intents and Broadcasts log
**What:** broadcasts the app sends/receives, `startActivity`/`startService` intents with extras,
pending intents, registered receivers.
**Why:** "is my receiver called?", "what extras did this intent carry?".
**How:** wrap via `Slicker.intentLogger` hooks in base Activity; registered receivers via
`ActivityLifecycleCallbacks` can't see them, so partially `dumpsys activity broadcasts` from desktop.
**Effort:** M. **Flipper UI:** no.
**Rank reason:** useful for some apps; hard to capture fully without hooks.

### 20. Battery and background usage (wakelocks, alarms, jobs, services) — built
**What:** active wakelocks, scheduled `AlarmManager` alarms, running services, standby bucket,
Doze state; buttons to force Doze / idle / standby bucket.
**Why:** testing behaviour in Doze or restricted buckets is otherwise many adb commands.
**How:** desktop device plugin parsing `dumpsys alarm`, `dumpsys power`, `am get-standby-bucket`,
`dumpsys deviceidle force-idle`.
**Effort:** M. **Flipper UI:** no.
**Rank reason:** niche but no good tool exists.

### 21. Dependency / SDK inventory — built
**What:** list of libraries in the APK (versions), initialised SDKs, ContentProviders auto-started
at launch (startup cost), and their manifest-merged components.
**Why:** "which version of X shipped?", "which SDK starts at launch?".
**How:** Gradle plugin writing a dependency list into assets at build time; providers from
`PackageManager.getPackageInfo(GET_PROVIDERS)`.
**Effort:** S–M (needs a small Gradle plugin). **Flipper UI:** no.
**Rank reason:** nice to have, mostly static info.

## Already covered elsewhere / not planned
- **Logs, Crash Reporter, LeakCanary, Databases, Shared Preferences, Network, WebSockets,
  Analytics, Feature Flags, Actions, Layout Inspector**: built.
- **Hermes / React Native / Fresco-specific / KaiOS plugins** in `desktop/plugins/public`: not
  relevant to native Android; leave hidden.
- **Remote config viewer**: covered by Feature Flags (apps can register remote config values as flags).
