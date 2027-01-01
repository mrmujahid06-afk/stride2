# Stride

Notes, exercise planning, activity tracking, movement reminders and home screen widgets for people who sit all day. Offline, no account.

## Status

| Part | State |
|---|---|
| `core` (exercise parsing, sync, reminder timing, document model, undo, CSV safety) | Compiled, 16 unit tests pass |
| `app` (Android UI, database, alarms, widgets, backup) | **Written but never compiled or run.** Syntax-checked only |

Expect that the first build may report compile errors. Nothing in `app` should be treated as working until you have tried it on a phone.

## Get an APK

**Without installing anything:** create a GitHub repository, upload the contents of this folder (including the hidden `.github` folder), open the **Actions** tab, wait for "Build APK", and download `stride-debug-apk`. If it fails, copy the error lines from the log.

**With Android Studio:** open the folder, let it sync, press Run. Needs JDK 17+ and Android SDK 35. The wrapper scripts are not included; Android Studio uses the version in `gradle/wrapper/gradle-wrapper.properties`.

Minimum Android 8.0. This is a debug build, not one for the Play Store.

## Architecture

- `core/` pure Kotlin business logic, no Android
- `app/data/` Room, DataStore, repository, image storage, backup
- `app/system/` alarms, notifications, timer, widgets, receivers
- `app/ui/` Jetpack Compose and Material 3

**Data:** `notes`, `exercises` (linked to a note line by block id), `records` (one per exercise per day, with the target copied so history never changes), `reminders`, `templates`, `daily_notes`.

**Screens:** Today, Notes, Planner, Activity, Reminders in the bottom bar; note editor, timer and settings on top.

## How notes become exercises

A title or heading with a time or a word such as "exercise", "workout" or "routine" starts a section. List lines under it become exercises:

    Morning Exercise – 9:00 AM      (title or heading)
    • Push-ups – 10 repetitions
    • Plank – 30 seconds
    • Squats – 3x15

Editing the note updates the same exercises. Your planner edits are kept unless that same detail changes in the note. Removed lines leave the planner but keep their history. A switch under the note's folder button turns this off.

## Permissions

| Permission | Used for |
|---|---|
| Notifications | Asked when you save a reminder |
| Exact alarms | Optional; without it reminders are labelled approximate |
| Boot completed | Restore reminders after restart |
| Vibrate | Reminders and timer |

No camera, storage or internet permission.

## Limits

- Pictures are separate blocks, so they cannot cover text. Left and right pictures have the following paragraphs beside them; a single long paragraph does not curl underneath. "Inline" means its own line at a chosen width, not inside a sentence.
- Text selection and formatting work within one paragraph at a time.
- Rotation is in 90° steps. Drag and drop moves pictures, not paragraphs.
- History totals cover the last 7, 30 or 365 days, not calendar weeks and months.
- The rest timer starts when you tick a box, not when typed numbers reach the target.
- Force-stopping the app cancels alarms until it is opened again. Some manufacturers restrict background apps.
- Reminders shorter than 10 minutes use Android's alarm-clock alarms, which show an alarm icon.
- Widgets can take up to 30 minutes to roll over to a new day.

## Test on your phone

1. Create the Morning Exercise note; check the Planner and Activity show four exercises, once each.
2. Rename one line; check it is renamed, not duplicated.
3. Add two pictures; drag, resize, crop, rotate; close and reopen.
4. Type, press Enter and backspace at the start of a line, with your usual keyboard.
5. Record reps and time; try the stopwatch and countdown.
6. Set a 5 minute and a 15 minute reminder; lock the phone for an hour and note any late ones.
7. Restart the phone and wait for the next reminder.
8. Add both widgets and tick an exercise from the list widget.
9. Switch light and dark themes.
10. Back up, change something, restore.
