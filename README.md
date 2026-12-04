<p align="center">
  <img src="assets/slicker-logo-animated.svg" alt="Slicker logo" width="120"/>
</p>
<h1 align="center">Slicker</h1>
<p align="center">
  Network, analytics, feature flags, databases, leaks and more for Android apps, in one desktop window.
</p>
<p align="center">
  <a href="https://github.com/yehiahd/slicker/releases/latest"><img src="https://img.shields.io/github/v/release/yehiahd/slicker?label=Mac%20app" alt="Latest Mac app"/></a>
  <a href="https://jitpack.io/#yehiahd/slicker"><img src="https://jitpack.io/v/yehiahd/slicker.svg" alt="JitPack"/></a>
</p>

---

Slicker is a lightweight debugging tool for Android. Your debug build connects to the Slicker
desktop app on your Mac, which shows these plugins, grouped the same way as in its sidebar:

| Plugin | What you see |
|---|---|
| **Overview** | One page per app: build and process, every simulation that is on (with a link to turn it off), the last start and how the previous run ended |
| | **Network** |
| **Network** | Every OkHttp request and response: URL, method, status, headers, bodies, timing. Mock any response, or simulate slow, failing or offline networks |
| **WebSockets** | Every WebSocket connection (OkHttp or Socket.IO) and every message sent and received |
| | **Data & Storage** |
| **Databases** | All SQLite/Room databases: browse tables, structure, run and save SQL, export as CSV |
| **Shared Preferences** | All SharedPreferences files: view, edit, add, delete, live change log |
| **App Storage** | Browse the app's files, cache, databases, shared_prefs and external folders; preview and edit text, JSON, images and DataStore; download, upload (drag and drop) and delete; clear app data |
| | **App State** |
| **Feature Flags** | Every flag the app reads with `Slicker.flag`, with its value; override any of them from the desktop and save sets of overrides as profiles |
| **Environments** | Switch the API base URL and other settings the app declares with `Slicker.environment`, save them as profiles, then restart the app from the desktop |
| **Actions** | Buttons the app registers with `Slicker.addAction` (log out, clear cache, switch environment…); press one to run it on the device |
| **Deep Links** | Open links and intents in the app, see the links it declares, and repeat them from a history |
| **Analytics** | Live list of analytics events the app sends with `Slicker.logEvent`, with their properties |
| | **Device** |
| **Device Settings** | Dark mode, font size, the app's language, screen density, animation scale, layout bounds and "Don't keep activities" |
| **Permissions** | The app's runtime permissions: grant, revoke, or reset them to a fresh install |
| **Location** | Fake the device location for the app: a point, a city, a point on the map, or a route (GPX or drawn on the map) played back at a chosen speed |
| **Battery & Background** | See and change Doze, the standby bucket, power save, battery level and background restriction, with presets; run scheduled jobs now |
| **Notifications** | Every notification the app shows or removes, push messages (FCM or others) with their data, the app's channels; send test pushes from saved templates and test notifications |
| | **Diagnostics** |
| **Performance** | Live FPS, janky frames, memory and CPU, plus slow frames, main-thread blocks and StrictMode violations with stack traces; record and export a session |
| **Main Thread** | How busy the main thread is each second, which handlers and callbacks occupy it, messages that ran too long with their stack samples, and the methods the samples land in |
| **Startup & ANRs** | Cold, warm and hot start times with a breakdown and a trend across launches, a one-click cold start, and why the app's previous runs ended (ANR with trace, crash, low memory, killed) |
| **Crash Reporter** | Crashes of your app first, then the rest of the device, grouped, with the stack trace (read from logcat over adb) |
| **LeakCanary** | Memory leaks found by [LeakCanary](https://square.github.io/leakcanary/), with the reference chain. Bundled, no setup |
| **Logs** | The device's logcat, searchable and filterable, or only your app's lines |
| **Layout Inspector** | The current screen's View and Compose tree on a live snapshot: sizes, padding, margins, properties, composable source lines; edit some values live and outline elements on the device |
| **Dependencies** | Libraries and versions (with available updates), native libraries, manifest components and permissions inside the installed app |

Whenever something makes the app see a fake world (network conditions, mocks, a fake location, flag
or environment overrides, Doze and so on), the plugin shows a yellow **Simulation active** bar with a
button to turn it off, and **Overview** lists all of them in one place.

The Android library is pure Kotlin (no C++ or NDK) and needs no certificate setup. Release builds use
a no-op artifact, so nothing ships to users.

---

## Getting started, step by step

Follow these steps in order. They take about 10 minutes the first time.

### What you need

- A Mac with Apple Silicon (M1 or newer), macOS 12 or later.
- Android Studio, or at least the Android SDK platform-tools (`adb`). Slicker looks for `adb` in
  Android Studio's default location (`~/Library/Android/sdk`).
- An Android app that you build yourself and that uses OkHttp (directly or through Retrofit) for its
  network calls.
- An emulator, or a phone connected over USB with USB debugging turned on.

### Step 1: Install the desktop app

1. Open the [latest release](https://github.com/yehiahd/slicker/releases/latest) and download
   `Slicker-<version>-arm64.dmg` from **Assets**.
2. Open the DMG and drag **Slicker** into **Applications**.
3. The first time only: in Applications, right-click **Slicker**, choose **Open**, then **Open**
   again. The app is not notarized by Apple, so a plain double-click is blocked once. If macOS still
   refuses, go to System Settings → Privacy & Security and press **Open Anyway**.
4. Slicker opens on its welcome screen. If it can't find `adb` (Android SDK installed somewhere other
   than `~/Library/Android/sdk`), set the path in **More → Settings**; **Troubleshoot → Setup
   Doctor** checks everything it needs.

Slicker is a normal Mac app with its own window and Dock icon. Quitting it (Cmd+Q, or closing the
window) also stops its background server. Leave it open while you debug.

### Step 2: Add the JitPack repository

In your project's `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

If your project lists repositories in the root `build.gradle` instead, add `maven { url "https://jitpack.io" }` there.

### Step 3: Add the library

In your app module's `build.gradle.kts`:

```kotlin
dependencies {
    debugImplementation("com.github.yehiahd.slicker:slicker:v0.3.0")
    releaseImplementation("com.github.yehiahd.slicker:slicker-noop:v0.3.0")
}
```

`slicker` is the real library, and `slicker-noop` has the same API but does nothing, so release builds
contain no inspector. If you have other build types (for example `staging`), give each one of the two,
such as `"stagingImplementation"("com.github.yehiahd.slicker:slicker:v0.3.0")`.

Check the [releases](https://github.com/yehiahd/slicker/releases) for a newer version tag.

### Step 4: Start Slicker when the app starts

In your `Application` class (create one and register it in the manifest with
`android:name=".MyApp"` if you don't have one):

```kotlin
import dev.slicker.Slicker

class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Slicker.start(this)
    }
}
```

This turns on all the plugins. Some work with no other setup (Databases, Shared Preferences,
LeakCanary, Crash Reporter, Logs); others need a line or two in your code. Each plugin's section under
[Plugins](#plugins) says what to add.

### Step 5: Allow the connection to the desktop

The app talks to Slicker over a plain (unencrypted) local connection to `localhost`. Android 9 and
later block that by default. Add a **debug-only** exception so release builds stay unchanged.

`app/src/debug/res/xml/network_security_config.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">localhost</domain>
        <domain includeSubdomains="false">127.0.0.1</domain>
    </domain-config>
</network-security-config>
```

`app/src/debug/AndroidManifest.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:networkSecurityConfig="@xml/network_security_config" />
</manifest>
```

Skip this step if your app already sets `android:usesCleartextTraffic="true"`. If your main manifest
already has a `networkSecurityConfig`, add the `localhost` domain to a debug copy of that file instead.

### Step 6: Run and enable the plugins

1. Make sure Slicker is open on your Mac.
2. Run the **debug** build on the emulator or USB phone. Slicker sets up the adb connection itself.
3. In logcat, filter by the tag `Slicker`. You should see `Connected to flipper-server at localhost:8333`.
4. In Slicker, click the device and app picker at the top left and choose your app **under your
   device's name**.
5. Every plugin is on: the sidebar lists them in sections (Overview, Network, Data & Storage, App
   State, Device, Diagnostics). Start with **Overview**.

To switch a plugin off, hover it in the sidebar and press **−**; it moves to **Disabled**, where **+**
turns it back on. Slicker remembers that per app, and turns on new plugins the first time an app
supports them.

### Step 7: Use the plugins

See [Plugins](#plugins) for what each one is for and how to use it.

#### Note on sensitive data

Slicker shows everything in full, including `Authorization` headers and cookies. That only happens in
debug builds, but keep it in mind when sharing screenshots.

---

## Plugins

Each plugin below says **why** you'd use it, **how to add** it to your app, and **how to use** it in
the desktop. They're in the same order as the sidebar.

### Overview

![Overview plugin](assets/screenshots/overview.png)

**Why:** answer "is this a normal run?" at a glance. When something behaves oddly, the first question
is whether a mock, a fake location, an override or a battery setting is still on from earlier.

**How to add:** nothing to add; it's on with `Slicker.start`.

**How to use:** open **Overview** (the first item in the sidebar). It shows:

- **Active simulations:** everything that makes the app see a fake world: network conditions, mocked
  responses, a fake location, feature flag overrides, environments not on their default, Doze, power
  save, a restricted bucket or background restriction. Each has a button to the plugin that turns it off.
- **Last start:** the last launch measured in this process.
- **How the previous run ended:** crash, ANR, low memory, user… (Android 11+), with links to
  **Startup & ANRs** and **Crash Reporter**.
- **App and device:** package, version, build type, target SDK, device, process id and uptime.

### Network

![Network plugin](assets/screenshots/network.png)

**Why:** see exactly what your app sends and receives, without adding logs or a proxy. Use it to
check a request's URL, headers and body, see the server's real response when a screen shows the
wrong data, find slow or failing calls, and confirm which calls a screen makes.

**How to add:** add Slicker's interceptor to every `OkHttpClient` you want to see:

```kotlin
val client = OkHttpClient.Builder()
    .addInterceptor(Slicker.networkInterceptor())
    .build()
```

With Retrofit, pass that client to `Retrofit.Builder().client(client)`. With Hilt or Dagger, add the
interceptor where your network module builds the client, after your auth interceptor so you see the
final headers:

```kotlin
@Provides @Singleton
fun okHttp(): OkHttpClient = OkHttpClient.Builder()
    .addInterceptor(authInterceptor)
    .addInterceptor(Slicker.networkInterceptor())
    .build()
```

Requests sent through other HTTP stacks (HttpURLConnection, Ktor's non-OkHttp engines, image loaders
with their own client) do not show up. Most image loaders (Coil, Glide) can be given your OkHttp client.

**How to use:** use your app; every request appears as it happens. Click one to see headers and
bodies. **All / Errors / Slow (1 s+)** above the table narrows the list to failed requests (4xx, 5xx,
no response) or slow ones. Right-click a request to **Copy cURL command** or **Mock this response…**.
Requests made while Network was disabled are not shown.

#### Network mocking

![Setting up a mock](assets/screenshots/network-mock-setup.png)

![A mocked response](assets/screenshots/network-mocked.png)

**Why:** see how the app handles a response without changing the backend. The request never reaches
the server; the app gets the response you wrote. Use it to test error screens (500, 401, 404), edge
cases (empty lists, missing fields, long text), headers such as `Retry-After`, or to build a screen
before its endpoint exists.

**How to add:** nothing beyond the Network setup above.

**How to use:** right-click a request and choose **Mock this response…** to start from it, or press
**Mock** above the request list.
- **Copy Selected Calls** starts from a real request you selected: its URL, method, status, body and
  headers are filled in, and you edit what you want to change.
- **Add Route** starts empty, for an endpoint that doesn't exist yet or that you can't trigger.
- **Response** is the body the app receives; **Response Headers** are the headers it receives.
- A route matches on method and URL. A `*` in the URL matches anything, and a URL without a query
  matches the same URL with any query.
- Mocked rows are orange. Untick a route to turn it off. Mocks stop when the desktop disconnects.
- **Export** saves your routes to a `.json` file; **Import** loads them back. Use it to share mock
  setups with QA or teammates, or to keep one file per test scenario.

#### Network conditions

![Network conditions](assets/screenshots/network-conditions.png)

**Why:** test loading states, retries, timeouts and offline handling without a proxy, a slow Wi-Fi or
emulator network settings, and on a real device.

**How to add:** nothing beyond `Slicker.networkInterceptor()`.

**How to use:** in **Network**, press **Conditions** and turn on **Apply these conditions**. You can:

- add a delay before every request;
- limit the download speed (Fast 3G, Slow 3G, 2G or very slow);
- make a share of requests fail with a timeout, "no connection", HTTP 500 or HTTP 503;
- go **Offline**, so every request fails as if there were no network;
- limit all of this to hosts containing some text (for example `api.example.com`).

While conditions or mocks are on, a yellow bar says so, with **Turn off conditions** and **Disable
mocks** buttons, and the button shows the conditions in red (for example `Conditions: +2000 ms, 5 KB/s`).
Failed requests appear in the table like real ones. The settings are saved per app and sent again
when the app reconnects; the app drops them when the desktop disconnects.

### WebSockets

![WebSockets plugin](assets/screenshots/websockets.png)

**Why:** WebSocket traffic (chat, live tracking, real-time updates, anything on Socket.IO) doesn't
show in the Network tab, and it's hard to debug from logs. Here you see every connection and every
message in order, both ways, with timing. Use it to check what the server pushes, confirm the app
sends the right payload, see why a connection drops, and find messages the app tried to send after
the socket closed.

**How to add:** create your sockets through `Slicker.webSocketFactory`, passing your OkHttpClient:

```kotlin
// Plain OkHttp
val socket = Slicker.webSocketFactory(client).newWebSocket(request, listener)

// Socket.IO (io.socket:socket.io-client)
val options = IO.Options().apply {
    webSocketFactory = Slicker.webSocketFactory(client)
    callFactory = client // with Slicker's interceptor, its HTTP polling shows in Network
}
val socket = IO.socket(url, options)
```

Everything else stays the same: your listener gets the same callbacks. Events from before the desktop
connects are kept and shown when it does. In release builds `webSocketFactory` returns your client
unchanged. Messages longer than 256 KB are cut.

**How to use:**
- Each row is a connection event (`•`: connecting, open, closing, closed, failure), a message the app
  sent (`↑`, blue) or a message it received (`↓`).
- **Connection** numbers each socket (`#1`, `#2`…); type `#1` in the search box to see one connection.
- Click a row for details: the full message (JSON is shown as a tree), its size, the handshake
  response headers for `open`, and the error for `failure`.
- Red rows are failures, and messages the app tried to send after the socket was already closed.
- The opening handshake is a normal HTTP request, so it also appears in **Network** (status 101).
  Messages and the close only appear here.

### Databases

![Databases plugin](assets/screenshots/databases.png)

**Why:** look inside the app's SQLite and Room databases without pulling files off the device. Check
what was saved, debug a migration, or run a quick query to find bad data.

**How to add:** nothing. Every database in the app's `databases/` folder is found automatically.

**How to use:** pick a database and a table to browse rows, see the structure, or run SQL in the
query tab. The star next to **Execute** saves a query; the list next to it runs a saved one again.
The database opens on its first app table (Android's own bookkeeping tables such as
`android_metadata` come last). **Export table (CSV)** in the bottom bar exports every row of the open
table; in the query tab, **Export result (CSV)** exports the result of the last query.

### Shared Preferences

![Shared Preferences plugin](assets/screenshots/preferences.png)

**Why:** see and change what the app stored, live. Flip a setting, fake an onboarding state or reset
a "seen" flag without clearing all app data, and watch what the app writes as you use it.

**How to add:** nothing. Every file in `shared_prefs/` is found automatically.

**How to use:** open **Shared Preferences** and pick a file at the top (each shows how many keys it
has). The left side lists its **Values**: double-click one to edit it, and the app sees the change
right away. Under the values, **Add a key** creates one that doesn't exist yet: type a name, pick its
type (string, boolean, int, long, float or string set; a set is comma-separated) and a value. The
right side lists the **Changes** the app and you make while this page is open. **Export** saves the
file's values as JSON on your Mac, and **Import** writes such a file back.

### App Storage

![App Storage plugin](assets/screenshots/storage.png)

**Why:** see exactly what the app wrote to disk: a cached API response, a downloaded image, a log
file, a DataStore setting. `adb run-as` and `cat` are slow and can't show images or DataStore, and
Android Studio's Device Explorer doesn't decode DataStore either. Here you can also remove one bad
cache file or drop in a test file without clearing all app data.

**How to add:** nothing. Preferences DataStore files are decoded without needing the DataStore
library in Slicker.

**How to use:** open **App Storage** and pick a folder on the left: **files**, **cache**,
**no_backup**, **databases**, **shared_prefs**, **DataStore**, the external app folders, or the whole
**App data** folder. Click a folder to open it (use the breadcrumb or the up arrow to go back); click a
file to preview it in the sidebar:

- JSON is shown as a tree, other text as text, images as images, anything else as a hex dump.
- DataStore files (`*.preferences_pb`) are shown as a table of keys, types and values.

**Edit** (on text and JSON files) changes the file and **Save to device** writes it back; JSON is
checked before saving and **Format** indents it. The **Size** column sorts by size.

**Download** saves the file to your Mac, **Delete** removes it (after a confirmation), and **Upload
here**, or dropping files onto the list, copies files from your Mac into the open folder. **Clear app
data**, under the folder list, deletes all of the app's data (like Settings › Clear storage) after a
confirmation, then starts the app again. Only the app's own folders can be accessed.
Changes to DataStore or SharedPreferences files on disk are picked up the next time the app loads
them (usually after a restart).

### Feature Flags

![Feature Flags plugin](assets/screenshots/flags.png)

**Why:** try every side of a flag without touching Remote Config, waiting for it to refresh, or
rebuilding. Use it to test a new flow before it's switched on, check what users see when a feature is
off, try different limits or copy, or let QA test both variants in a minute.

**How to add:** read each flag through `Slicker.flag`, passing the value your app would use. You get
that value back, unless you've overridden the flag on the desktop:

```kotlin
// With Firebase Remote Config (or any flag source)
val newCheckout = Slicker.flag("new_checkout", remoteConfig.getBoolean("new_checkout"))

// With a plain default
val maxItems = Slicker.flag("max_cart_items", 10)
```

Booleans, strings, ints, longs and doubles are supported. To react to an override without restarting
the screen, listen for changes:

```kotlin
Slicker.onFlagChanged { key -> if (key == "new_checkout") refreshCheckout() }
```

In release builds `flag` just returns the value you passed in.

**How to use:** a flag appears the first time the app reads it. Click it to override it: a switch for
booleans, a text box for the rest. Overridden flags are orange, and overrides are saved on the device
so they survive app restarts. **Clear override** goes back to the app's value; **Reset all overrides**
in the yellow bar that lists the overridden flags resets everything. **Only overridden** hides the
rest.

The **Profiles** menu keeps named sets of overrides, on your Mac and per app: **Save current as…**
stores the overrides that are on now under a name (for example "new checkout on"), choosing a
profile in the menu applies exactly that set again, and **Delete** removes one.

### Environments

![Environments plugin](assets/screenshots/environments.png)

**Why:** point a debug build at staging, a local server or a feature backend without rebuilding it
or digging through a hidden settings screen. Testers can switch on their own, and the choice survives
app restarts.

**How to add:** read each setting through `Slicker.environment` (after `Slicker.start`), with the value
to use by default and, optionally, named choices:

```kotlin
val baseUrl = Slicker.environment(
    "API",
    default = "https://api.example.com",
    options = mapOf(
        "Production" to "https://api.example.com",
        "Staging" to "https://staging.example.com",
    ),
    description = "Base URL for every request",
)
```

Release builds (`slicker-noop`) always return `default`. To react without a restart, use
`Slicker.onEnvironmentChanged { name -> ... }`.

**How to use:** open **Environments**. Each setting the app has read shows its current value. Pick
one of its options or **Custom value…** to type any value, or **Reset to default**. The value is saved
on the device; press **Restart app** so every part of the app picks it up. A yellow bar lists what's
not on its default, with **Reset all to defaults**. The **Profiles** menu saves the current values
under a name (for example "staging + local auth") and applies them again later, the same way as in
Feature Flags.

### Actions

![Actions plugin](assets/screenshots/actions.png)

**Why:** many test setups take several taps or a reinstall: logging out, clearing a cache, switching
to staging, pointing the app at a custom server, seeding test data. With actions each is one click on
the desktop. Handy for QA, and for getting the app into a specific state before a test.

**How to add:** register buttons with the code to run. It runs on the main thread:

```kotlin
Slicker.addAction("Log out", group = "Account") { session.logout() }
Slicker.addAction("Clear cache", group = "Storage", description = "Deletes cached images") {
    imageLoader.clearCache()
}
```

Add `input` for a button with a text field; your code gets what was typed:

```kotlin
Slicker.addAction("Set base URL", group = "Environment", input = config.baseUrl) { url ->
    config.setBaseUrl(url)
}
```

Register them from your `Application` (or wherever the objects they use live). Adding an action with
the same name replaces it; `Slicker.removeAction(name)` removes it. In release builds they do nothing.

**How to use:** press a button to run it on the device; type in the text field first for actions that
have one (Enter also runs it). A message shows whether it worked, or the error if your code threw.
Actions whose name suggests they change or destroy something (log out, clear, delete, reset, crash,
block) get a red outline, so they're harder to press by accident.

### Deep Links

![Deep Links plugin](assets/screenshots/deeplinks.png)

**Why:** testing a deep link usually means typing a long `adb shell am start` command or sending
yourself a message to tap. Here you type the link, see which screen of the app would open it, and open
it.

**How to add:** nothing. The links come from the app's own manifest (`VIEW` intent filters).

**How to use:** open **Deep Links**.

- **Open a link:** type a link (`myapp://orders/42` or `https://…`). Under the box Slicker says which
  activity of the app opens it, or that none does. **Only in this app** opens it directly in your app;
  turn it off to let Android choose, as when the user taps the link elsewhere.
- **Links declared by the app:** every activity with a `VIEW` intent filter, what it matches, whether
  it's a verified App Link, and buttons to open an example link.
- **Send an intent:** any action, activity, data URI and string, int or boolean extras.
- **History:** what you opened, whether it worked, and **Again** to repeat it.

Android's answer (or error) is shown after each try. The sample app opens `slickersample://compose`.

### Analytics

![Analytics plugin](assets/screenshots/analytics.png)

**Why:** check that the right events fire, at the right moment, with the right properties, while you
use the app, instead of waiting for them to show up in Firebase, Amplitude or another dashboard. Useful
when adding tracking, reviewing a tracking change, or helping QA verify an analytics spec.

**How to add:** call `Slicker.logEvent` next to your real tracking call, for example in your
analytics wrapper:

```kotlin
fun track(name: String, params: Map<String, Any?>) {
    firebaseAnalytics.logEvent(name, params.toBundle())
    Slicker.logEvent(name, params, source = "Firebase")
}
```

Properties can be strings, numbers, booleans, lists and maps; there is also an overload that takes a
`Bundle`. `source` is an optional label shown in its own column. Events sent before the desktop
connects are kept and delivered when it does. In release builds `logEvent` does nothing.

**How to use:** events appear as the app sends them. Click one to see its properties. Use the search
box to filter by name or property, and the bin button to clear the list.

### Device Settings

![Device Settings plugin](assets/screenshots/device-settings.png)

**Why:** check the app in dark mode, with large fonts, in another language (including right-to-left),
at another screen density or with "Don't keep activities" without digging through the device's
Settings and Developer options.

**How to add:** nothing to add; it's on with `Slicker.start`.

**How to use:** open **Device Settings**. The app reports what it currently sees, and each control
changes it over adb:

- **Dark mode** switches the system night mode.
- **Font size** sets the accessibility font scale (×0.85 to ×2).
- **App language** sets the app's own language (Android 13+), without changing the device's; **Follow
  system** undoes it.
- **Screen density** changes the device's dpi, like Display size; **Reset** undoes it.
- **Animation scale** sets all three animation scales; **off** is what UI tests use, ×5 or ×10 slows
  animations down to look at them.
- **Show layout bounds** and **Don't keep activities** are the Developer options of the same name.

Changes affect the whole device (except the app language). A yellow bar lists what's not on its
default, and **Reset all** puts everything back.

### Permissions

![Permissions plugin](assets/screenshots/permissions.png)

**Why:** test the "permission denied" and "denied forever" paths, and the first-run permission
prompts, without reinstalling the app or going through Settings.

**How to add:** nothing to add; it's on with `Slicker.start`.

**How to use:** open **Permissions**. It lists the runtime permissions the app requests (or **All
requested**, including normal and signature ones) and whether each is granted. **Grant** and
**Revoke** change one; **Grant all** grants every runtime permission. **Reset all** revokes them and
clears "Don't ask again", so the app asks again as after a fresh install. Revoking a permission makes
Android stop the app, as it does when a user turns one off in Settings; Slicker reconnects when it
starts again.

### Location

![Location plugin](assets/screenshots/location.png)

**Why:** test maps, geofences, delivery tracking and region-specific behaviour without leaving your
desk. A GPX route plays back like a real trip, with speed and bearing.

**How to add:** nothing to add; it's on with `Slicker.start`. The library declares
`ACCESS_MOCK_LOCATION` in its debug-only manifest. Android also has to let the app fake locations,
which **Allow mock locations** does once per install (it runs
`adb shell appops set <package> android:mock_location allow`).

**How to use:** open **Location**, press **Allow mock locations** the first time, then type a latitude
and longitude and press **Set location**, or pick a city (cities across Algeria, Tunisia, Morocco and Canada plus a few world capitals; type to search). For a trip, **Import GPX…**, choose a speed
and press **Play**. You can also click the map to move there, or press **Draw route on map** and click
the points of a route, then **Play**; **+**/**−** zoom the map. **Recent** lists the last places you
used. While the app isn't faking, the device's real location shows as a green dot.

The app receives the location from the GPS, network and fused providers, so it works with
`LocationManager` and Play services alike. While faking, a yellow bar shows the fake position;
**Use real location**, in the yellow bar, (or closing the desktop) gives the app its real location back.

### Battery & Background

![Battery & Background plugin](assets/screenshots/battery.png)

**Why:** most background bugs (syncs that never run, notifications that arrive late, alarms that
don't fire) only happen once Android starts saving battery. Getting a device into Doze or the *rare*
standby bucket by hand takes hours; here it takes one click.

**How to add:** nothing to add; it's on with `Slicker.start`.

**How to use:** open **Battery & Background**. The app reports, every two seconds, its battery state,
power save mode, Doze, whether it ignores battery optimization, its standby bucket, whether background
work is restricted, and its scheduled `JobScheduler` jobs. Each row has buttons that change that state
over adb: **Unplug**/**Set level**, **Force Doze**/**Exit Doze**, **Move to bucket**, **Restrict
background**, and **Run now** for a job. Each row explains what that state does to an app. The
commands that ran are listed at the bottom.

**Presets** set up common situations in one click: **Overnight Doze** (unplugged, deep Doze),
**Low battery (15%)** (with battery saver) and **Restricted app** (restricted bucket, no background
work). While anything is changed a yellow bar lists it; **Restore everything** puts it all back.

### Notifications

![Notifications plugin](assets/screenshots/notifications.png)

**Why:** push bugs are slow to reproduce: you need the backend to send the right payload at the right
time. Here you see every push the app received with its full data payload, every notification it then
showed (or replaced, or removed), and the app's channels; and you can send a test push straight into
the app's own push handling, or replay one you received, without any backend.

**How to add:**

1. Notifications the app posts and its channels: nothing to add.
2. Push messages: log them first thing in your push handler. For Firebase Cloud Messaging, pass the
   `RemoteMessage` (Slicker reads it by reflection, so it adds no Firebase dependency):

   ```kotlin
   class PushService : FirebaseMessagingService() {
       override fun onMessageReceived(message: RemoteMessage) {
           Slicker.logPush(message)
           // ... your code
       }
   }
   ```

   For other push providers: `Slicker.logPush(data, title, body, source = "MyProvider")`.
3. Test pushes from the desktop: give Slicker the code that handles a push, usually the same function
   your push service calls:

   ```kotlin
   Slicker.onTestPush { data, title, body -> pushHandler.handle(data, title, body) }
   ```

**How to use:** open **Notifications**.

- **Log:** every push (with its data payload and, for FCM, priority, TTL, collapse key…) and every
  notification the app posts, updates or removes (title, text, channel, actions, extras). Click a row
  for details; click a push and **Send again as a test push** to replay it.
- **Channels:** the app's notification channels with importance, sound, vibration and badge, and a
  warning if notifications are turned off for the app.
- **Send test push** sends a title, body and JSON data payload to the `Slicker.onTestPush` handler.
  The data is checked as you type (it must be a JSON object; **Format** indents it). Save a payload
  as a **template** to send it again later, per app. **Resend last** sends the last test push again.
- **Post test notification** shows a notification on one of the app's channels, to check how it looks.

### Performance

![Performance plugin](assets/screenshots/performance.png)

**Why:** see stutters and slowdowns as they happen, on any debug build, without starting a profiler.
"The list janks on this phone", "the app gets slower every time I open this screen", "something does
disk I/O on the main thread": the live charts and the event list show what happened, on which screen,
and which line of your code caused it.

**How to add:** nothing for frames, memory, CPU and main-thread blocks. StrictMode is off by default
because it changes how the app behaves; turn it on with:

```kotlin
Slicker.start(this, SlickerConfig(strictMode = true))
```

**How to use:** open **Performance**. The top row updates every second:

- **Frames per second**, with how many frames missed their deadline (janky) and the slowest frame.
  0 means nothing redrew (the screen was idle).
- **Java heap** and **Native heap** in use, and **CPU** used by the app (share of all cores), with
  the thread count and current screen.

The table lists problems as they happen; click one for details and its stack trace:

- **Slow frame:** a frame that took over 100 ms, with its breakdown (input, animation, layout, draw…).
- **Main thread blocked:** the main thread was busy for 300 ms or more; the stack shows what it was
  doing and the Details column names your method.
- **StrictMode:** disk or network access on the main thread, leaked closeables and so on, with the
  line of your code that caused it (needs `strictMode = true`, Android 9+).

Thin lines on the FPS chart mark slow frames and StrictMode violations (orange) and main-thread
blocks (red), so you can see when they happened.

**Start recording** keeps every sample and event until **Stop**; then **Export JSON** saves all of it
and **Export CSV** saves the samples (one row per second), for a spreadsheet or to compare builds.

Data is only collected while the plugin is open. To see a main-thread block in the sample app, send it
an intent from **Deep Links** (activity `.MainActivity`, int extra `block_ms` = `1000`), or run
`adb shell am start -n dev.slicker.sample/.MainActivity --ei block_ms 1000`.

### Main Thread

**Why:** know how busy the app's main thread is, what keeps it busy, and which line of your code to
open. "The app feels sluggish but never quite freezes", "scrolling drops frames on this screen",
"what is all this work after startup?": the plugin names the handlers and the code lines behind it.

**How to add:** nothing. It only runs while the plugin is open.

**How to use:** open **Main Thread** (Diagnostics). At the top, a chart shows how busy the main
thread was each second, split by kind of work (frame, input, lifecycle, coroutine, app, other),
with the current utilization and a warning when the thread is stuck in one message.

Three lists, each kept short; click any row for its details:

- **What occupies it:** every handler and callback that ran, by share of busy time.
- **Hot methods:** the code lines the stack samples landed on most.
- **Long messages:** each message that ran longer than the threshold (32 ms by default).

The side panel starts with **Look here**: the file and line to open, with a copy button. Under it,
**What it means** reads the numbers for you (how many frames it dropped, whether it was computing or
waiting on disk, network, a lock or a binder call, and what kind of fix fits), then the numbers, the
other lines in the samples and the **call path** from your code down to where the thread was.

Turn on **Only my code** to hide work that never reaches your app's own code (Android and
libraries). Change the long-message threshold and how often the stack is sampled from the toolbar;
**Reset** clears the totals and **Export JSON** saves everything shown.

To try it in the sample app, block the main thread with
`adb shell am start -n dev.slicker.sample/.MainActivity --ei block_ms 1000`: the plugin points at
`MainActivity.kt` and the line that sleeps.

### Startup & ANRs

![Startup & ANRs plugin](assets/screenshots/startup.png)

**Why:** startup regressions creep in unnoticed (a new SDK initialised in `Application.onCreate`, a
heavy first screen), and ANRs are hard to reproduce. This plugin times every launch the same way on
every build, and tells you why the app died last time, even when no crash was reported.

**How to add:** nothing. Slicker starts timing when `Slicker.start` runs, so call it first thing in
`Application.onCreate`.

**How to use:** open **Startup & ANRs**.

- **Cold starts:** a bar per cold start (kept on your Mac across app restarts, the last 30), with the
  median as a dashed line; bars over 20% slower than the median are red. **Launch cold now**
  force-stops the app and starts it from the launcher, and shows the start time Android measured.
- **Launches:** every cold start (process created), warm start (Activity recreated after the app was
  in the background), hot start (app brought back to the front) and screen opened, with the time to
  its first frame. Click a cold start to see where the time went: process start → `Application.onCreate`
  → first Activity created → first frame.
- **Previous exits (ANRs, crashes, kills):** why earlier runs of the app ended, from Android's own
  records (Android 11+): ANR, crash, native crash, low memory, killed by the system, force-stopped,
  app updated… with how visible the app was and how much memory it used. ANRs and native crashes
  include the trace Android saved. An ANR is only listed if the app was closed because of it
  (for example "Close app" on the ANR dialog); if the app recovered, it shows up in **Performance** as
  a main-thread block instead.

### Crash Reporter

![Crash Reporter plugin](assets/screenshots/crash-reporter.png)

**Why:** see every crash with its full stack trace as it happens, even when the app restarts straight
away and logcat has scrolled past it.

**How to add:** nothing. Slicker reads crashes from the device's logcat over adb.

**How to use:** **Your apps** lists crashes of the apps that connected to Slicker; **Whole device**
adds every other app. The same crash (same exception at the same line) is one row with a count
(×3), showing the latest occurrence. Each crash shows its exception and stack trace; **Copy stack
trace** copies it and **Open in Logs** jumps to it in logcat. To try it, press **Crash the app** in the
sample app's **Actions**.

### LeakCanary

![LeakCanary plugin](assets/screenshots/leakcanary.png)

**Why:** find memory leaks (screens, views or objects kept alive after they should be gone), which
cause slowdowns and out-of-memory crashes. Slicker shows LeakCanary's results on the desktop, with the
chain of references that keeps each object alive, so you can see which field to fix.

**How to add:** nothing. The debug artifact includes [LeakCanary](https://square.github.io/leakcanary/).
LeakCanary adds its own "Leaks" launcher icon and notifications on the device. If your app already
uses LeakCanary, keep it; Slicker picks it up. To turn leak detection off, exclude it:

```kotlin
debugImplementation("com.github.yehiahd.slicker:slicker:v0.3.0") {
    exclude(group = "com.squareup.leakcanary")
}
```

**How to use:** leaks appear after LeakCanary analyses the heap. While the app is on screen it waits
for 5 retained objects (LeakCanary's default), because the analysis freezes the app for a few
seconds; in the background it analyses after 1. Change the number with **Analyse after** at the
bottom of the tab; the app remembers it.

Slicker stores LeakCanary's heap dumps in the app's private cache instead of the public `Download`
folder LeakCanary picks by default. Shared storage is slow on many devices (on a Pixel 4 a 30 MB dump
never finished); private storage writes it in about a second.

### Logs

![Logs plugin](assets/screenshots/logs.png)

**Why:** read the device's logcat next to your other tools, with search and filters, without Android
Studio open.

**How to add:** nothing. It reads logcat over adb.

**How to use:** filter by level, tag or text. **Your apps only** keeps the lines written by the
processes of apps that connected to Slicker (it follows the app across restarts).

### Layout Inspector

![Layout Inspector with Android Views](assets/screenshots/layout-inspector-views.png)

![Layout Inspector with Jetpack Compose](assets/screenshots/layout-inspector-compose.png)

**Why:** answer "why is this view 8dp off, clipped, invisible or not getting taps?" without Android
Studio. You see the screen as a tree on top of a live snapshot, with each element's size, position,
padding and margins, so you can check spacing against a design, find which view covers another, or see
which composable (and which source line) drew a piece of the screen. It works on any debug build, so
testers and designers can use it too.

**How to add:** nothing for Android Views. For Jetpack Compose, Slicker turns on Compose's inspector
data when it starts, so call `Slicker.start` in `Application.onCreate` (before any `setContent`). To see
composable names, source lines and parameters, the app also needs Compose's tooling data in debug
builds. Most Compose apps already have it through `ui-tooling`; if not, add:

```kotlin
debugImplementation("androidx.compose.ui:ui-tooling-data")
```

Without it, Slicker shows the Compose semantics tree instead (texts, roles, test tags, click actions).

**How to use:** open **Layout Inspector**. Hover or click anything in the snapshot to select it in the tree,
or click a row in the tree. The sidebar shows the selected element's attributes:

- **Views:** class, id, size, position, padding, margins, layout params, visibility, alpha, elevation,
  background, plus text, text size and colour for `TextView`s and scale type for `ImageView`s. Edit
  text, text size, padding, visibility, alpha and enabled from the sidebar; the device updates at once.
- **Compose:** composable name and source file:line, size and position, the parameters your code
  passed, and the modifiers on its layout node. Under **Actions**, type into a text field (**Text
  field**), switch a checkbox or switch (**Checked**), or tap anything clickable (set **Tap** to
  true).

Search the tree by name, id, text or source file. The target button next to the search box outlines
the selected element on the device screen too (in pink), which helps when the snapshot is small.

The tree updates whenever the screen redraws (at most twice a second), and dialogs and popups appear as
extra windows under the app. Sizes are in pixels.

### Dependencies

![Dependencies plugin](assets/screenshots/dependencies.png)

**Why:** answer "which version of X did this build actually ship?" from the build on the device, not
from Gradle files. It also shows exported components and dangerous permissions, which are easy to pull
in by accident through a library's manifest.

**How to add:** nothing to add; it's on with `Slicker.start`.

**How to use:** open **Dependencies**. It shows the package, version and SDK levels, and tabs for
**Libraries** (from the `META-INF/*.version` and `*.properties` files that AndroidX, Kotlin, Play
services, Firebase and others ship; libraries without such a file don't show up), **Native libraries**
per ABI, **Components** (exported ones are marked) and **Permissions** (runtime ones and whether they're
granted). Filter across all tabs, or **Copy library list** as `group:artifact:version` lines.

**Check for updates** looks up each library on Google's Maven repository and Maven Central (with
`curl` on your Mac) and adds a **Latest** column: "x.y.z available" or "up to date". Stable versions
are only compared with stable releases. **Export CSV** and **Export JSON** save the list, with the
latest versions if you checked.

---

## Troubleshooting

| Symptom | Fix |
|---|---|
| App not in the picker | Check logcat (tag `Slicker`). Make sure Slicker is open, then relaunch the app. `adb reverse --list` should show `tcp:8333`. |
| `CLEARTEXT communication to localhost not permitted` in logcat | Do step 5. |
| App is listed but Network is empty | Network is disabled for that app on that device (step 6), or the app made no requests yet. Many apps load from cache on launch; do something that fetches new data. |
| Some requests are missing | That client doesn't have `Slicker.networkInterceptor()` (see [Network](#network)), or the call doesn't use OkHttp. |
| Two entries for the same phone | One is the adb device, the other is the app connection. Choose the one that lists your app. |
| Can't install the debug build over a Play Store build | Signatures differ. Uninstall the Play Store build first (this deletes the app's data on that device). |
| Nothing in a release build | By design: release uses `slicker-noop`. |
| Logs and Crash Reporter stay empty, or devices stop showing | The adb server is stuck (`adb devices` doesn't answer). Use **Troubleshoot → Restart ADB**, or run `adb kill-server` and reopen the app. This disconnects every emulator and phone for a moment. |
| Slicker window stays on "Starting Slicker…" | Check `~/Library/Logs/Slicker/server.log`. Another Slicker or Flipper may be using port 52342; quit it and reopen Slicker. |

More detail, configuration options and a local build of the library:
[slicker-android/README.md](slicker-android/README.md).

---

## Building from source

The desktop app is distributed only as a DMG on the
[Releases](https://github.com/yehiahd/slicker/releases) page.

**Try it with the sample app:** `slicker-android/sample` uses every plugin. Open `slicker-android` in
Android Studio and run **sample**, or from the command line:

```bash
cd slicker-android && ./gradlew :sample:installDebug
```

Its screen has a button for each demo, and the same buttons are in Slicker's **Actions** page
(requests, analytics events, WebSocket messages, notifications, a leak, a crash, a main-thread block),
so you can try every plugin from the desktop.

**Releasing:** push a `v*` tag, which JitPack uses for the library, then create a GitHub release for
that tag and attach the DMG.

## Ideas and future plugins

See [TODO.md](TODO.md).

## Repository layout

```
slicker-android/          Android library (slicker, slicker-noop) and a sample app
SLICKER_NOTES.md          Protocol notes
CHANGELOG.md              What changed in each version
```

## Credits and license

Slicker is a fork of [Flipper](https://github.com/facebook/flipper) by Meta, which was archived. The
desktop is Flipper's, rebranded for Slicker; the Android client is a new
implementation of Flipper's protocol.

Released under the MIT license, the same as Flipper. See [LICENSE](LICENSE).
