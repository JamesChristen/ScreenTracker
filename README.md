# Screen Tracker

A personal, sideloaded Android screen time app: daily time per app, app exclusions, a time-of-day chart,
app groups, unlock counts, daily limits that pause apps (per app, per group and in total), a configurable home screen widget, and a
wind-down screen filter that dims and warms the screen at night.

Design spec: see the "Screen time app design spec" doc in the Claude project.

## Modules

| Module | What it holds |
| --- | --- |
| `core-data` | Room database (sessions, unlocks, apps, groups, policies, widget config) and settings |
| `core-usage` | Usage access check, event importer, session building, read-side repository, background import worker |
| `core-policy` | Daily limits: which apps are over their limit, and writing limits |
| `enforcement` | `Enforcer` interface, the Accessibility Service that pauses apps, the block screen, and wind-down (screen filter overlay, notification, Quick Settings tile) |
| `widget` | Glance home screen widget and its per-widget options screen |
| `app` | Compose screens: Usage, Timeline, app detail, Apps (exclusions, groups, limits), Settings |

Parental controls are not built yet. The design leaves room for them: policies have a `source`
(local or remote), every session carries a `deviceId`, and enforcement sits behind `Enforcer`
so a Device Owner version can be added for a child's phone.

## Build and install

Requirements: Android Studio (latest stable), JDK 17+, an Android phone on Android 10 or newer.

1. Open this folder in Android Studio and let Gradle sync. If Studio suggests dependency updates, accept them.
2. Connect the phone with USB debugging on, then Run, or build an APK with
   `gradlew assembleDebug` and install `app/build/outputs/apk/debug/app-debug.apk`.

## First-run setup on the phone

1. **Usage access**: the app opens the setting; switch Screen Tracker on.
2. **Battery** (important on OnePlus/OxygenOS): App info > Battery > Unrestricted, and lock the app in recents.
3. **Limits / blocking**: App info > ⋮ > Allow restricted settings, then Settings > Accessibility >
   Screen Tracker limits and wind-down > On. The app's Settings tab links to both. The same service
   draws the wind-down filter, so wind-down needs it too.
4. **Notifications**: allow them for the 5-minute warning and the wind-down controls.
5. **Quick Settings** (optional): edit the Quick Settings panel and add the Wind-down tile.

## How time is counted

- Sessions come from Android's usage events (`ACTIVITY_RESUMED` / `ACTIVITY_PAUSED`), cut at screen off and lock.
- A pause and resume of the same app within 2 s is one session; sessions under 1 s are dropped.
- Sessions are stored split at each clock hour, so the day start hour (default 04:00) can change at any time.
- Excluded apps (and apps in excluded groups) are filtered out at query time, so exclusions apply to past days too.
  The Excluded apps tab on the Usage screen shows their time separately.
- This app, launchers and System UI are excluded by default.

## Total screen time limit

Settings > Total screen time limit sets one daily limit for all counted (non-excluded) apps together.
A notification warns 5 minutes before, and once the limit is reached those apps are paused until the
day start hour. The notification, the "paused" page and Settings all offer Pause 15 min, Pause 1 hour
and Off today. Like the other limits, a lower limit applies at once and a higher one from tomorrow.

It never pauses the phone app, the clock, Settings, the home screen or anything without an app icon,
though time in counted ones still adds up. An app's own limit still applies while the total is paused.

## Battery use

Usage is copied from Android's own log, which goes back days, so copying less often changes nothing in the
totals. With the accessibility service on, the app copies and refreshes the widget when you return to the home
screen or unlock, plus once an hour as a fallback; without it, every 15 minutes. Limits are checked when their
time is due, and only for apps a limit covers.

## Wind-down screen

Settings > Wind-down screen sets a time window (it may cross midnight), how much to dim (0-80%) and how
warm to tint (0-100%). While it is on, an ongoing notification offers Pause 15 min, Pause 1 hour and
Off tonight, and the Quick Settings tile pauses or resumes it.

It is a see-through layer drawn over everything, so it cannot take the backlight below the phone's own
minimum and screenshots include it. OxygenOS also has its own Eye Comfort mode; the two can be used together.

## Widget

Add "Screen time today" from the home screen widget list. The options screen opens straight away
(total only; total and top apps; total, hourly chart and top apps; or one app), and on Android 12+
long-pressing the widget opens it again. It lists as many of the chosen top apps as fit (three at 2x2),
and the hourly chart only when there is room for it above them.

## Roadmap

1. ~~Skeleton, permission, event import, Room~~
2. ~~Today screen with totals, unlocks, hourly and weekly charts~~ (check numbers against Digital Wellbeing)
3. ~~Exclusions, groups, limits, day start setting~~
4. ~~Timeline chart (when each app was open) and per-app detail screen~~
5. ~~Widget configuration screen (layout, top N, hourly chart, pinned app)~~
   - Also done: theme setting (system / light / dark), wind-down screen filter
6. Later: Device Owner enforcer, settings PIN, parental sync
