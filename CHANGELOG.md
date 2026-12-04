# Changelog

## 0.3.0

### New plugin
- **Main Thread:** how busy the main thread is each second, what occupies it (per handler and
  callback), long messages, and the code lines the stack samples land on. Click any row for a side
  panel that names the file and line to open, says how many frames it dropped and whether the
  thread was computing or waiting, and shows the call path from your code. **Only my code** hides
  Android and library work.

### Android library
- The main Looper's message logging is shared between plugins, so Performance and Main Thread can
  run together.

## 0.2.0

### New plugins
- **Overview:** one page per app with its build, process, every simulation that's on (with a link to
  turn it off), the last start and how the previous run ended.
- **Device Settings:** dark mode, font size, per-app language, screen density, animation scale,
  layout bounds and "Don't keep activities", over adb.
- **Deep Links:** open links and intents in the app, see the links its manifest declares, and repeat
  them from a history.
- **Permissions:** grant, revoke and reset the app's runtime permissions.

### Desktop app
- Plugins are grouped in the sidebar (Overview, Network, Data & Storage, App State, Device,
  Diagnostics) and every plugin is on the first time an app supports it.
- A yellow **Simulation active** bar, with a button to turn it off, wherever the app sees a fake
  world: network conditions and mocks, fake location, flag and environment overrides, battery and
  Doze, device settings.
- Removed Flipper's leftovers: unused plugins, menu entries, the setup wizard that opened on every
  fresh start, the plugin marketplace section, the rating prompt, the update check against Flipper's
  server, Flipper links and the version number.
- Cleaner sidebar: one **Plugins** title, and Overview as a plain entry at the top.

### Sample app
- Every demo button on the sample's screen is also an Action, so all plugins can be tried from the
  desktop.

### Plugin improvements
- **Network:** "Mock this response…" from a request, All / Errors / Slow filter.
- **Location:** click the map to move or to draw a route, zoom, recent places, the device's real
  location.
- **Battery & Background:** presets (overnight Doze, low battery, restricted app), "Restore
  everything", an explanation under each control.
- **Feature Flags and Environments:** reset all, "Only overridden", saved profiles in a compact
  **Profiles** menu.
- **Notifications:** push templates, JSON checked as you type, "Resend last".
- **App Storage:** edit text and JSON files, drag-and-drop upload, sortable size, "Clear app data"
  (moved under the folder list, away from Upload), shorter dates.
- **Performance:** record a session and export it as JSON or CSV; problems marked on the FPS chart.
- **Startup & ANRs:** cold-start trend across launches and "Launch cold now"; dates that fit.
- **Layout Inspector:** search by id, text or source file; outline the selected element on the
  device; type into Compose text fields, toggle checkboxes and tap Compose elements.
- **Databases:** export a table or a query result as CSV; opens on the app's own tables instead of
  `android_metadata`; tidier bottom bar.
- **Shared Preferences:** new layout (file picker, values and change list side by side, Export and
  Import), and add a new key.
- **Actions:** neutral buttons, with destructive ones (log out, clear, crash…) outlined in red; a
  button no longer stays spinning when the app restarts mid-action.
- **LeakCanary:** explains what to do while no leak has been found yet.
- **Crash Reporter:** your apps first, repeated crashes grouped, "Copy stack trace".
- **Logs:** "Your apps only"; the Time column shows the time of day instead of a cut-off date.
- **Dependencies:** latest versions from Google's Maven and Maven Central, CSV and JSON export.
