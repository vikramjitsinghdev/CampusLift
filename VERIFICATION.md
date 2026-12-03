# Campus Lift verification

## Every Android version (API 26–37) and battery checks (CS2063 Lecture 12), December 1, 2026

Twelve emulators, one per supported API level, each booted fresh (`-wipe-data`, headless, `-gpu auto`). Scripts and every result file (summary.json, test XML, screenshots, batterystats, gfxinfo, monkey log, crash log) are in `.verification/api-matrix/`.

**Bug found and fixed: native crash on phones without OpenGL ES 3.0.** On API 26 the app crashed (SIGSEGV in MapLibre's `TextureViewRend` thread) whenever a map was shown: in `RideDetailsRouteTest` and in the monkey test. The API 26–30 emulators only offer OpenGL ES 2.0 (logcat showed `eglCreateContext ... maj 2 min 0`), and MapLibre 11 needs ES 3.0.
- Fix: `CampusMap.isSupported()` checks `reqGlEsVersion >= 3.0`. Without it the map is never started and stays hidden. *Your Ride* keeps the live distance/time text and shows the route picture, and Home hides *Choose pickup on map* (the dropdown and *Nearest pickup* still work). All map show/hide calls go through `CampusMap.setVisible()`.
- New test `withoutMapSupportLiveRouteShowsTextAndPreviewWithoutCrashing` forces this path on every API level.
- After the fix, API 26 passed all 28 tests and a 1,500-event monkey run with an empty crash log.

**Test fix (no app change):** `RideFlowTest.findText` only searched `rootInActiveWindow`. On API 32 the check-in dialog was on screen (screenshot taken) but Android reported the activity as the active window, so the QR check-in test failed twice. It now searches every window and lists them if the text is missing. After the fix it passed on API 32.

| Android | OpenGL ES | 28 emulator tests (final run) | Call 911 / Text 911 | Doze, rare App Standby bucket, 4% battery + Battery Saver | App in background | Monkey (1,500 events) | CampusLift crashes |
|---|---|---|---|---|---|---|---|
| 8.0 (API 26) | 2.0 (not reported) | 28/28 | Dial pad with 911 / Messages to 911 | Opens normally | No wake locks, jobs, alarms that ran, or location requests | Finished | None |
| 8.1 (API 27) | 2.0 | 28/28 | Same | Same | Same | Finished | None |
| 9 (API 28) | 2.0 | 28/28 | Same | Same | Same | Finished | None |
| 10 (API 29) | 2.0 | 28/28 | Same | Same | Same | Finished | None |
| 11 (API 30) | 2.0 | 28/28 | Same | Same | Same | Finished | None |
| 12 (API 31) | 3.0 | 28/28 | Same | Same | Same | Finished | None |
| 12L (API 32) | 3.0 | 27/28 (see below) | Same | Same | 2 WorkManager reminder jobs pending, 0 ran | Finished | None |
| 13 (API 33) | 3.0 | 28/28 | Same | Same | None | Finished | None (System UI crashed once on the simulated low battery, see below) |
| 14 (API 34) | 3.0 | 28/28 | Same | Same | None | Finished | None |
| 15 (API 35) | 3.0 | 28/28 | Same | Same | None | Finished | None |
| 16 (API 36) | 3.0 | 28/28 | Same | Same | None | Finished | None |
| 17 (API 37) | 3.0 | 28/28 | Same | Same | None | Finished | None |

- **Battery (batterystats, per app UID, ~2 min run: ~1 min on Home, then background, Doze, standby, low battery):** on every API level CampusLift held no wake locks of its own (only the system `*launch*` lock while opening), ran no jobs, used no GPS, and had no active location request after going to the background. App CPU was about 3–13 s (user + system) over the run, rising on newer versions where the map is drawn; API 29 recorded almost none (6 ms), which looks like an accounting gap on that image. Emulators have no real battery hardware, so mAh estimates are not meaningful; per-app network use was not attributed on the emulators.
- On API 26 an `RTC_WAKEUP` alarm far in the future belongs to WorkManager's force-stop check; it does not fire in practice.
- The 2 pending jobs on API 32 were reminders for a booking left behind when the check-in test failed in that run. The reminder worker re-reads the booking and does nothing if it is gone.
- **Known flaky test:** `homeAndAvailableTimesWorkInLandscape` timed out ("ride cards in landscape", 20 s) once on a freshly booted API 26 and once on API 32. On a warmed-up API 32 emulator it passed 3 out of 3 runs. `bookCheckInFromScreenshotsAndFinishDemo` also timed out once on a fresh API 26 and passed in the later run.
- **Frame timing (`dumpsys gfxinfo` while scrolling Home):** janky frames ranged from 24% (API 36) to 100% (API 28). These emulators draw in software, so this does not say much about real phones; measure on a physical phone before drawing conclusions.
- **API 33:** `com.android.systemui` crashed once (`Unknown authority com.google.android.flipendo.api` in its battery-warning code) when the test set the battery to 4% with Battery Saver. This is the emulator image's own UI, not CampusLift.
- **Large text and dark mode:** with font scale 1.3 the screens still fit; only the destination hint is cut off ("Search any place in Frederict…"). The app has no dark theme: it stays light when the phone is in dark mode.
- Also: `assembleDebug` passed, 29 unit tests passed, `lintDebug` 0 errors / 36 warnings (unchanged).
- **Not verified:** a physical phone (so no real battery drain, GPU frame times or Battery Historian timeline; Docker Desktop failed to start on this PC, so Historian was not run), whether live ORS routes and map tiles loaded on each version (the route tests use stubbed routes), and the release build.

## Call 911 / Text 911 open the phone's dialer and Messages, December 1, 2026

- `SafetyActivity`: **Call 911** sends `ACTION_DIAL` with `tel:911` (dial pad opens with 911 typed in; the call is never placed automatically). **Text 911** sends `ACTION_SENDTO` with `smsto:911` and no message body (Messages opens to a 911 conversation; nothing is sent). No new permissions. If a device has no dialer or messaging app, a short message is shown instead of crashing.
- `assembleDebug` passed. 29 unit tests passed. `lintDebug`: 0 errors, 36 warnings (unchanged). All 27 emulator tests passed on API 37, including the updated `homeButtonsOpenMyRidesAndSafetyAndEmergencyButtonsOpenDialerAndMessages`, which checks both intents and that `ACTION_CALL` is never used.
- Checked by hand on the API 37 emulator: Call 911 opened the Google Phone keypad showing 911 with Call not pressed; Text 911 opened Google Messages "Texting with 911" with an empty box. Back returned to Safety & Help. Screenshots: `.verification/call911-dialpad.png`, `.verification/text911-messages.png`, `.verification/safety-911-buttons.png`.
- Not verified: a physical phone with a SIM.

## Destination search, new Home, Available times and Safety & Help, November 27, 2026

- `assembleDebug` passed. 29 unit tests passed (3 new in `PlaceSearchTest`). All 27 emulator tests passed on API 37. `lintDebug` reported 0 errors and 36 warnings, after 10 unused strings were removed.
- In one earlier full run, `RideFlowTest.bookCheckInFromScreenshotsAndFinishDemo` timed out once. It passed on its own and again in the next full run, so it is probably timing-sensitive (flaky).
- Checked by hand on the emulator at 02:15:
  - Home is in the requested order.
  - Typing `Tim Hortons` suggested "Tim Hortons, Fredericton, NB, Canada".
  - SUB, 18:00–18:30, **Plan my ride** opened **Available times** with the 18:00 ride selected, ride info, and a driving route of 2.6 km / 6 min.
  - **Confirm ride** opened **Your Ride** with Tim Hortons as the destination.
  - **Safety & Help** opened. Tapping **Text 911** did nothing, and the app stayed on that screen.
- Not yet verified: a physical phone, Android 8 (API 26), and destination search with no network.

## Ride reminders and student location, November 27, 2026

- `assembleDebug` passed. 26 unit tests passed, 10 of them new (`ReminderTimingTest` 6, `GeoMathTest` 4). All 24 emulator tests passed on API 37. `lintDebug` reported 0 errors and 32 warnings.
- `RideFlowTest` used to tap the 18:00 time row by screen position. The new Home button moved the popup, so the test now selects the row with `ListPopupWindow.performItemClick`.
- Checked by hand on the API 37 emulator using simulated GPS (`adb emu geo fix`), with screenshots in `.verification/`:
  - **Nearest pickup to me:** the location prompt appeared only after the tap. Choosing "While using the app" selected the SUB (470 m, about 6 min walk).
  - **Reminders:**
    - Turn on reminders → Allow → the status changed to "Reminders: 30 and 10 minutes before departure".
    - Send a test reminder → the notification arrived with ride details.
    - Tapping it opened Your Ride.
    - WorkManager jobs were scheduled for the booking.
  - **Track me to pickup:**
    - Showed the green dot, a dashed walking route along campus paths, and "You're 470 m from SUB · about 6 min walk".
    - Moving closer updated it (170 m, 3 min).
    - At the SUB it showed "You're at Student Union Building (SUB)" and the pickup alert notification arrived.
  - **Lifecycle check (`dumpsys location`):** CampusLift held 1 location request while tracking with the screen visible, 0 while another app was on top, 1 again after returning, and 0 after Stop tracking.
- Not yet verified: a physical phone, Android 8–12 (no notification permission there), reminders firing at their real 30- and 10-minute times (only the test reminder was observed), and reminders after a phone restart.

## MapLibre + OpenStreetMap maps, November 24, 2026

- osmdroid replaced by MapLibre Native 11.13.5 (`ui/CampusMap.kt`) with OpenFreeMap's OpenStreetMap style (optional MapTiler key, debug only). MapLibre 13.7.1 was tried first and failed: its Kotlin 2.2 metadata cannot be read by this project's Kotlin 2.0.21.
- OpenRouteService moved from the shut-down `api.openrouteservice.org` (it answered 410 Gone) to `api.heigit.org/openrouteservice`. The existing key returned 200 there.
- `assembleDebug`, 16 unit tests, 24 emulator tests (API 37) and `lintDebug` (0 errors, 31 warnings) all passed.
- Checked by hand on the API 37 emulator with screenshots in `.verification/`:
  - The pickup map shows the three pins with labels. Tapping J. Currie highlighted it, showed its name and enabled **Use this pickup**, and choosing a pin filled in the Pickup dropdown.
  - Home showed live routes on the map: SUB → Regent Mall (2.9 km, 7 min) and SUB → Downtown (2.8 km, 6 min).
- Dragging that starts on a map moves the map instead of scrolling the page. This is intentional, so the map stays interactive.
- Not yet verified: a physical phone, Android 8 (API 26), the MapTiler style, and the Your Ride map during a live QR demo ride (emulator tests cover its route, pins and fallback).

## Phase One time picker and ride flow

- Debug APK built. All 16 unit tests passed, and Android lint reported zero errors.
- On the API 37 emulator, 23 tests passed in the full run, including tapping the time dropdown, checking a disabled row, confirming a booking, and verifying that an overnight ride books on its actual departure date. The remaining QR test passed separately on a dedicated read-only emulator after correcting the photo-picker test setup.
- The QR test captured both displayed codes, supplied those screenshots to the app as picker results, and verified that the simulator reached the destination and the ended booking appeared under Completed.
- Physical camera scanning, TalkBack, and a physical phone run are still unverified.

## Earlier reliability fixes, November 16, 2026

Everything under "Verified" was actually run on this date after implementing F01–F07.

## Verified

Environment: Windows, Gradle 8.14.3 wrapper, normal `app/build` output folder, emulator `Medium_Phone_API_37.0(AVD) - 17` (`emulator-5554`).

| Command | Result |
| --- | --- |
| `.\gradlew.bat --no-daemon assembleDebug` | BUILD SUCCESSFUL |
| `.\gradlew.bat --no-daemon testDebugUnitTest` | 15 tests, 0 failures (`ScheduleTimeTest` 7, `RouteModelsTest` 4, `RoutePreviewsTest` 2, `DemoRideTest` 2) |
| `.\gradlew.bat --no-daemon lintDebug` | BUILD SUCCESSFUL (0 errors, 29 warnings; API-27 `windowLightNavigationBar` error resolved) |
| `.\gradlew.bat --no-daemon connectedDebugAndroidTest` | 22 tests, 0 failures, 0 skipped (`DatabaseTest` 12, `MigrationTest` 2, `MainViewModelTest` 4, `RideDetailsRouteTest` 2, `RideFlowTest` 2) |

What the tests cover:

- **F01 & F07 (`MainViewModelTest`)**: delayed/out-of-order date responses are dropped, old cards clear immediately on `setDate()`, stale cards are rejected in `book()`, saved bookings still open Ride Details with `book_success` even if post-book refresh throws, and search/booking failures use distinct student-friendly messages.
- **F02 (`DatabaseTest`, `MigrationTest`)**: schema upgraded from v3 to v4 (`app/schemas/com.campuslift.app.data.AppDatabase/4.json`), v1→v4 and v3→v4 + `syncSeed()` preserve and backfill booking snapshots (`pickupId`, `destinationId`, `pickup`, `destination`, `driverName`, `carModel`, `phone`, `plate`, `departureTime`), edited/removed seed rides retire without deleting bookings, and seat reductions below existing bookings stop new sales without touching existing bookings.
- **F03 (`lintDebug`)**: `windowLightNavigationBar` moved to `values-v27/themes.xml`; 0 lint errors.
- **F04 (`DatabaseTest`)**: `cancelBooking` enforces the 30-minute post-departure active window inside the Room transaction (including across midnight) and preserves student ownership checks.
- **F05 (`ScheduleTimeTest`)**: `ScheduleTime` evaluates consistently in `America/Halifax` across device timezones (`UTC`, `Asia/Tokyo`, `America/Halifax`), across midnight and DST transitions, and at the 30-minute active/completed boundary.
- **F06 (`RideDetailsRouteTest`)**: offline route fallback shows `retryRoute`, repeated taps while loading do not start duplicate requests, retry success hides fallback preview and draws one live route (clearing old overlays), and missing key shows fallback without retry or developer text.
- **Core UI & DB (`DatabaseTest`, `RideFlowTest`)**: available times per date, booking rules, concurrency, history tabs (`Active`, `Completed`, `Cancelled`), Ride Details navigation, cancellation, and landscape home screen.

## Not verified

- Physical devices, API 26 emulator/device system-bar appearance, large fonts, and full accessibility audit (F08).
- App launcher icon, `drawable-nodpi` move for route previews, and remaining lint warnings disposition (F09).
- Release build (`assembleRelease`) and live manual UI walkthrough after the F01–F07 edits.

## Notes

- Edits were made directly in the current working tree; nothing was committed or pushed.
