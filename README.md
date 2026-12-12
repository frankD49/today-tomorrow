# TODAY

An Android daily and monthly planner using Kotlin, Jetpack Compose, Room, and Preferences DataStore.

The revised product scope and release checks are in [docs/ANDROID_MMP.md](docs/ANDROID_MMP.md).

## Run

Open this directory in Android Studio, sync Gradle, and run `app` on Android 7.1 or newer (API 25+).

```sh
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Daily flow

1. Tap **Plan today**. Type or dictate activities, or add them with explicit times. Text entries receive 30-minute flexible slots for review before starting.
2. Tap **Start today**. Follow Now/Next, mark activities completed or unfinished, and find free slots for flexible activities within today.
3. Open **Today's overview** to see the automatic completion score (completed activities divided by all activities, rounded to a whole percentage), then save and close today.
4. A closed day stays closed through restarts. On the next local date, the itinerary is empty and only yesterday's non-null completion score can appear.

Preferences control the morning prompt and notifications. Android notification permission is requested when starting a plan or enabling notifications. The app uses inexact alarms; delivery can be delayed by device power policies. Dictation requires an installed speech input activity.

## Time Manager

Switch from **Today** to **Time Manager** to browse months split into Monday–Sunday weeks, clipped at month boundaries. Add or edit a weekly goal with a target, unit, and achieved amount. **Assess this week** saves the average of each goal's attainment, capped at 100% per goal. Empty weeks have no score. Editing or deleting a goal clears that week's saved assessment until it is reassessed.

Weekly goals and assessments persist independently of daily closure, midnight, and app restarts. Today uses an olive theme; Time Manager uses a grape-purple theme, both supporting light and dark appearance. Today’s blue microphone dictates activities and its olive list-plus icon adds them to the itinerary. Weekly goal forms include a microphone to dictate the goal text. Long-press the Today icons for action labels; Preferences can hide ticking seconds. The Room v1→v2 migration preserves daily plans and closure dates, and clears legacy subjective ratings so they are not mislabeled as automatic completion scores.

## Verification

`DayRulesTest` covers score age, zero, same-day slot boundaries, and notification identity checks. `DailyLifecycleTest` uses a real in-memory Room database under Robolectric to check closure, restart, rollover, skipped days, stale actions, no-slot behavior, and transaction rollback. `AlertLifecycleTest` checks alarm/notification cleanup and stale action identities. `PlannerRulesTest` checks calendar boundaries and scoring; `TimeManagerTest` checks saved goals, assessment invalidation, restart, daily rollover isolation, invalid inputs, and migration from the old database. Device testing is still needed for speech input, notification permission UX, and background delivery under manufacturer power policies.
