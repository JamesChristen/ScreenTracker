# Screen Tracker

A personal, sideloaded Android screen time app: daily time per app, app exclusions, a time-of-day chart,
app groups, unlock counts, daily limits that pause apps, and a home screen widget.

Design spec: see the "Screen time app design spec" doc in the Claude project.

## Modules

| Module | What it holds |
| --- | --- |
| `core-data` | Room database (sessions, unlocks, apps, groups, policies, widget config) and settings |
| `core-usage` | Usage access check, event importer, session building, read-side repository, 15-min import worker |
| `core-policy` | Daily limits: which apps are over their limit, and writing limits |
| `enforcement` | `Enforcer` interface, the Accessibility Service that pauses apps, the block screen |
| `widget` | Glance home screen widget |
| `app` | Compose screens: Usage, Apps (exclusions, groups, limits), Settings |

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
   Screen Tracker limits > On. The app's Settings tab links to both.
4. **Notifications**: allow them for the 5-minute warning.

## How time is counted

- Sessions come from Android's usage events (`ACTIVITY_RESUMED` / `ACTIVITY_PAUSED`), cut at screen off and lock.
- A pause and resume of the same app within 2 s is one session; sessions under 1 s are dropped.
- Sessions are stored split at each clock hour, so the day start hour (default 04:00) can change at any time.
- Excluded apps (and apps in excluded groups) are filtered out at query time, so exclusions apply to past days too.
- This app, launchers and System UI are excluded by default.

## Roadmap

1. ~~Skeleton, permission, event import, Room~~
2. ~~Today screen with totals, unlocks, hourly and weekly charts~~ (check numbers against Digital Wellbeing)
3. ~~Exclusions, groups, limits, day start setting~~
4. Timeline chart (when each app was open) and per-app detail screen
5. Widget configuration screen (layout, top N, hourly chart, pinned app)
6. Later: Device Owner enforcer, settings PIN, parental sync
