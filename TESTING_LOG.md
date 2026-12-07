# CampusLift – Testing Log

CS2063 Fall 2026 · Team 2 · Build tested: current `main` + uncommitted fixes of 2026-12-04 · Testing done 2026-12-03 to 2026-12-05 (Lecture 12 methods added 2026-12-05)

Sources for the requirements: *Project Overview*, *Final App Submission*, *Solution Showcase Presentation*, and *Lecture 12 – Battery Considerations and Testing*.

---

## 1. Requirements status

### Project Overview – functional requirements

| Requirement | Status | Evidence from testing |
|---|---|---|
| Native Android app built with the Android SDK | Met | Kotlin + XML views, builds with Gradle/AGP; debug and release builds succeed |
| At least one substantial functionality (location / sensors, adaptive layouts, touch & gestures) | Met | GPS location: nearest pickup, Track me to pickup, Live ride tracking. Landscape layouts (Home, Available times, Live ride, My Rides). Map pan/zoom gestures |
| Local storage for app data | Met | Room database (rides, drivers, locations, bookings), seeded from JSON assets; migration tests pass |
| Non-trivial, useful functionality | Met | Book a SafeRide, check in, track the ride live, history, reminders, safety/911 |

### Project Overview – non-functional requirements

| Requirement | Status | Evidence from testing |
|---|---|---|
| Professional, polished interface | Met | Manual walkthrough on Android 17 and 8.0; light and dark mode; large-font check on every version |
| Supports a wide range of devices | Met | API 26–37 (Android 8.0–17), all 12 versions tested |
| Best practices – program design | Met | ViewModel, Room DAO, coroutines, WorkManager; 0 lint errors |
| Best practices – resource consumption | Mostly met | No background wake locks, jobs or location on any version; see Lecture 12 items below |
| Best practices – UI design | Mostly met | 40 lint warnings remain (overdraw, newer library versions, icon in densityless folder); 0 accessibility or security lint issues |
| Best practices – locale support | Met | English and French; lint reports no missing translations; French walkthrough on Android 17 |
| Single audience | Met | Student side only; no driver app |
| Works with no extra configuration (Final App Submission) | Met | Fresh install with no permissions granted works on Android 17 and 8.0; demo data loads on first launch; routing key built into the debug APK |

### Final App Submission – deliverables

| Item | Status |
|---|---|
| Debug APK that installs on a test device | **Not done yet** |
| Source code ZIP | **Not done yet** |
| PDF document (overview, release notes, supported API levels, test plan, sample data, device limitations) | **Not done yet** (team) |
| App does not crash | Met – 0 app crashes on all 12 versions, including the stress test |
| Testing on the instructor's devices (Pixel 6 API 37, Pixel 4a API 34, Moto G7 API 30, Samsung S21 API 26) | Same API levels tested on emulators; **not tested on physical devices** |

### Solution Showcase

| Item | Status |
|---|---|
| Demonstration must run on a real device (not an emulator) | **Not tested on a real device yet** |

### Lecture 12 – Battery considerations

| Guideline | Status | Notes |
|---|---|---|
| Inexact / batched scheduling instead of exact alarms | Met | Ride reminders use WorkManager, not exact alarms |
| Location update frequency matched to need | Met | 2-second updates only while Nearest pickup, Track me or Live ride is on screen |
| Location: foreground vs background | Met | Location stops when the screen closes; no background location found on any version |
| Location: use the Fused Location Provider | **Not met** | Uses the platform `LocationManager` (no Google Play services dependency) |
| Avoid continuous background work / widgets | Met | 0 wake locks held in the background on every version |
| Excessive notifications | Met | Only booked, cancelled, completed and two reminders per ride |
| Reduce network activity (batch, avoid polling) | Mostly met | No polling; place search waits for the student to stop typing and needs 2+ characters. The road route is requested again on each screen that shows it (not cached) |
| Pre-fetch / cache data | Met | Rides, drivers and pickups are pre-loaded into the local database |
| Reduce animations | Met | Standard transitions only |
| Avoid overdraw | **Not met** | Lint flags possible overdraw on 6 screens |
| Dark mode | Met | In-app dark/light toggle |
| In-app screen brightness option | **Not met** | Not provided. Live ride keeps the screen on while tracking |
| Doze, App Standby, low battery | Met | App opens and works in Doze, in the "rare" standby bucket and at 4% battery with Battery Saver on every version |

### Lecture 12 – Testing

| Testing type | Status | Notes |
|---|---|---|
| Local unit tests (JVM, `src/test`) | Met | 30 tests |
| Instrumented tests (`src/androidTest`) | Met | 31 tests |
| Integration tests | Met | Database, migration, ViewModel and route-loading tests |
| End-to-end tests | Met | 6 full user-flow tests |
| Test pyramid (≈70% unit / 20% integration / 10% E2E) | **Not met** | 30 unit / 25 integration / 6 E2E (≈49% / 41% / 10%) |
| Given–When–Then structure | Partly | Tests are named by behaviour; not written in Given–When–Then form |
| Mocks / dependency injection for tests | Met | Route fetcher, clock and map support are swappable in tests |
| Usability testing with real users on real devices | **Not done** | Usability criteria from the lecture checked without real users: interface, ease of use, response times (sections 5 and 6) |
| Compatibility testing | Met | 12 Android versions |
| Performance testing | Met (emulator) | Start-up time, screen-open time, memory and frame timing measured (section 6); no real-device profiling |
| Accessibility testing | Mostly met | Every screen scanned for touch targets < 48 dp, unlabelled buttons and fields (section 7); 1.3× font; no TalkBack pass |
| Localization testing | Met | French |
| Interruption testing | Met | Incoming call, SMS, Home and reopen, screen off/on, network loss, 4% battery, rotation – all during a live ride (section 8) |
| Security testing | Met (static review) | Manifest, exported screens, network, storage, keys, backups reviewed (section 9); no penetration testing |

---

## 2. Test environment

- Emulators: one per Android version, API 26–37, 1080×2340/2400 phone, wiped before each run.
- Graphics: API 26–30 emulators only offer OpenGL ES 2.0, so **the map cannot be shown on them** (the app hides map features and shows text instead). API 31–37 emulators have OpenGL ES 3.0 and show the map.
- Build: debug APK, JDK 21 (Gradle also runs when Android Studio's Java 25 is selected).
- Network: live OpenRouteService routing and place search (key verified working on 2026-12-04).

---

## 3. Results on every Android version (final run, 2026-12-07, with four pickups)

| API | Android | OpenGL ES | Map shown | Emulator tests | App crashes | Call/Text 911 | Doze | Standby (rare) | 4% battery | Background wake locks | Stress test (1,500 events) |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 26 | 8.0 | 2.0 | No | 31/31 (1 skipped*) | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 27 | 8.1 | 2.0 | No | 31/31 (1 skipped*) | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 28 | 9 | 2.0 | No | 31/31 (1 skipped*) | 0 | Pass** | Pass | Pass | Pass | 0 | Pass |
| 29 | 10 | 2.0 | No | 31/31 (1 skipped*) | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 30 | 11 | 2.0 | No | 31/31 (1 skipped*) | 0 | Pass | Pass | Pass | Pass | 0 | Pass*** |
| 31 | 12 | 3.0 | Yes | 31/31**** | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 32 | 12L | 3.0 | Yes | 31/31 | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 33 | 13 | 3.0 | Yes | 31/31 | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 34 | 14 | 3.0 | Yes | 31/31 | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 35 | 15 | 3.0 | Yes | 31/31 | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 36 | 16 | 3.0 | Yes | 31/31 | 0 | Pass | Pass | Pass | Pass | 0 | Pass |
| 37 | 17 | 3.0 | Yes | 31/31 | 0 | Pass | Pass | Pass | Pass | 0 | Pass |

\* The live-location arrival test needs Android 12+ test location providers, so it is skipped on API 26–30. On Android 8.0, live tracking and Complete ride were checked by hand instead (section 5, TC-11, TC-13, TC-16).
\** The scripted tap missed the Call 911 button on API 28; the instrumented 911 test passed there.
\*** Run 1 stopped at event 170 when the emulator's own notification shade froze (Android System UI ANR, not CampusLift). Re-run with a second seed: 1,500/1,500 events, 0 app crashes. The same System UI freeze happened in the 2026-12-04 run.
\**** In the full run, the landscape Available times test timed out once waiting for the ride list to draw (passes on every other version). Re-running the test class on Android 12: 6/6 pass.

Other results:
- Unit tests: 30/30 pass (0.24 s of test time – fast, in-memory, no device). Lint: 0 errors, 40 warnings.
- Frame timing: high "janky frame" percentages on all emulators (44–99%) because they render in software; not measured on a real phone.

---

## 4. Automated test suites

### Local unit tests (30)

| Class | What it checks |
|---|---|
| `ScheduleTimeTest` | Ride states (active/completed/cancelled), overnight departures, dates |
| `ServiceShiftTest` | Half-hour departure windows in the SafeRide shift |
| `ReminderTimingTest` | Reminder times (30 and 10 min before), overnight rides, phone time zone |
| `GeoMathTest` | Distances, nearest pickup, walking minutes, searched destination at the pickup (150 m rule) |
| `PlaceSearchTest` | Place-search results, bad entries, duplicates |
| `RouteModelsTest` | Route parsing |
| `RoutePreviewsTest` | Offline route pictures for the 9 pickup/destination pairs |
| `DemoRideTest` | QR check-in codes: student code, driver code expiry |

### Instrumented tests (31)

| Class | Tests | What it checks |
|---|---|---|
| `DatabaseTest` | 15 | Booking, seat limits, driver limit, double booking, cancellation 30-min cutoff, midnight rides, searched destinations, seed updates, history split, concurrency |
| `MigrationTest` | 3 | Database upgrades from versions 1, 3 and 4 keep all bookings |
| `MainViewModelTest` | 4 | Out-of-order date results, stale cards, error messages, booking refresh |
| `RideDetailsRouteTest` | 3 | Offline route fallback and retry, missing key, phones without map support |
| `RideFlowTest` | 6 | End-to-end flows (below) |

End-to-end flows (`RideFlowTest`):
1. Plan my ride → Confirm → Your Ride → Cancel → found under Cancelled.
2. Home buttons open My Rides and Safety; Call 911 / Text 911 open the dial pad / Messages with 911.
3. Home and Available times work in landscape.
4. QR check-in: student QR and driver QR scanned from screenshots → In progress → Complete ride → Completed.
5. Start ride → Live ride (pickup, destination, no simulated vehicle) → rotate to landscape → Complete ride → popup → Back to Home → ride under Completed.
6. Live location reaches the destination → ride completes automatically → arrival popup → Back to Home (Android 12+).

---

## 5. Manual test cases (fresh install, no permissions pre-granted)

Run on Android 17 (API 37) and Android 8.0 (API 26), 2026-12-04; TC-21 to TC-24 on 2026-12-07 after Head Hall became a pickup. Sample data: pickup **Student Union Building (SUB)**, destination **Head Hall**, emulator location set with `adb emu geo fix`.

| ID | Test case | Steps | Expected | API 37 | API 26 |
|---|---|---|---|---|---|
| TC-01 | First launch | Install APK, open app | Home loads with demo data, no setup | Pass | Pass |
| TC-02 | Location permission | Tap Nearest pickup to me | Location prompt appears once; after Allow, SUB is chosen with distance and walk time | Pass | Pass |
| TC-03 | Map features on phones without map support | Open Home | Choose pickup on map is hidden; rest of Home works | n/a | Pass |
| TC-04 | Destination search | Type "Head Hall" | Suggestions appear; "Head Hall, UNB Fredericton" selectable | Pass | Pass |
| TC-05 | Search with no results | Type a misspelled name | "No places found nearby…" message | Pass | – |
| TC-06 | Time windows | Open the time list late in the evening | Past windows and windows with no ride show Unavailable; after-midnight windows show "Next day" | Pass | Pass |
| TC-07 | Available times | Tap Plan my ride | Ride card with driver, vehicle, seats; real road route (0.8 km, 2 min) | Pass | Pass |
| TC-08 | Notification permission | Tap Confirm ride (Android 13+) | Notification prompt; after Allow, "Ride confirmed" notification with app icon | Pass | n/a |
| TC-09 | Your Ride | After confirming | Driver, vehicle, plate, phone, status steps, Start ride, QR buttons, reminders, Track me | Pass | Pass |
| TC-10 | Start ride | Tap Start ride | Live ride opens with trip, live status and Complete ride | Pass | Pass |
| TC-11 | Live tracking | Move location toward Head Hall | Status updates from live location (380 m → 180 m); progress bar moves; nothing simulated | Pass | Pass |
| TC-12 | Arrival | Set location at Head Hall | Ride completes; "You've arrived" popup; "Ride completed" notification | Pass | – |
| TC-13 | Complete ride button | Tap Complete ride | "Your ride … is complete" popup | Pass (test) | Pass |
| TC-14 | Back to Home | Tap Back to Home | Live ride and Your Ride close; Home shows | Pass | Pass |
| TC-15 | History | My Rides → Completed | The ride is listed | Pass | Pass |
| TC-16 | Live ride without map | Start ride on Android 8 | "The map isn't supported on this phone" text; live status still updates | n/a | Pass |
| TC-17 | Landscape | Rotate Home, My Rides, Live ride | Layouts adapt; tabs fill the width | Pass | Pass |
| TC-18 | French | Set app language to French | All Home text in French | Pass | – |
| TC-19 | Dark mode | Tap Dark mode | Whole screen switches to dark; toggle reads Light mode | Pass | – |
| TC-20 | Safety & Help | Open Safety & Help | Safety tips, Call 911, Text 911 with explanation | Pass | – |
| TC-21 | Four pickups (added 2026-12-07) | Open the Pickup list | College Hill Road, Head Hall, J. Currie Center, SUB | Pass | Pass (test) |
| TC-22 | Nearest pickup at Head Hall | Set location at Head Hall, tap Nearest pickup to me | Head Hall chosen, 0 m | Pass | – |
| TC-23 | Destination same as pickup | Pickup Head Hall, search "Head Hall" | "That's your pickup…" message; Plan my ride stays off | Pass | – |
| TC-24 | Head Hall → Regent Mall | Pick 5:30 PM window, Plan my ride, Confirm | Sara Lee, Black Ford Windstar, 5:45 PM; road route 3.1 km, 7 min; Your Ride opens with Start ride | Pass | – |

– = not run on that version (covered by the automated tests on every version).

---

## 6. Performance testing (Android 17 emulator, 2026-12-05)

| Measure | Result | Reference |
|---|---|---|
| Cold start (5 runs) | 1.9–2.5 s, median 2.37 s | Android flags ≥ 5 s as excessive |
| Warm start (5 runs) | 0.17–0.37 s, median 0.24 s | Android flags ≥ 2 s as excessive |
| Open Available times | 0.23 s | |
| Open Your Ride | 0.38 s | |
| Open Live ride | 0.20 s | |
| Memory on Home | 68 MB total (Java heap 11.6 MB, native heap 12.5 MB) | |
| APK size (debug) | 56.9 MB – map library ships code for 4 processor types (arm64, arm, x86, x86_64) | |
| Frame timing | See section 3 (emulators render in software) | |

## 7. Accessibility testing (Android 17 emulator, 2026-12-05)

Each screen was scanned for clickable controls smaller than 48 × 48 dp, clickable images with no label, and text fields with no hint or label.

| Screen | Controls checked | Issues |
|---|---|---|
| Home (top and scrolled) | 15 | 0 (Safety & Help measured 30 dp only while half off screen; full size when scrolled into view) |
| Safety & Help | 3 | 0 |
| My Rides | 3 | 0 |
| Available times | 5 | 0 |
| Your Ride | 12 | 0 |
| Student QR popup | 1 | 0 |
| Live ride | 5 | 1 – the map library's own "i" attribution icon is 21 dp; the same attribution is shown as text under the map |

Also checked: 1.3× font size and dark mode on every version (section 3); lint reports 0 accessibility issues.

## 8. Interruption testing (Android 17 emulator, during a live ride, 2026-12-05)

After each interruption the emulator location was moved and the Live ride status was read back.

| Interruption | Screen afterwards | Live status updates | Result |
|---|---|---|---|
| Incoming phone call, then hang up | Live ride | Yes (340 m) | Pass |
| SMS arrives | Live ride | Yes (270 m) | Pass |
| Home button (app in background) | – | Location request removed while in background | Pass |
| Reopen from the app icon | Live ride | Yes (200 m) | Pass |
| Screen off, then on | Live ride | Yes (150 m) | Pass |
| Wi-Fi and mobile data off | Live ride | Yes (90 m) – GPS works offline | Pass |
| Network back on | Live ride | Yes | Pass |
| 4% battery + Battery Saver | Live ride | Yes | Pass |
| Rotate to landscape and back | Live ride | Yes | Pass |

App crashes during interruption testing: 0.

## 9. Security review (2026-12-05)

| Check | Result |
|---|---|
| Screens other apps can open | Only the launcher screen (`MainActivity`); all others `exported="false"` |
| Unencrypted network traffic | Blocked (`usesCleartextTraffic="false"`); no `http://` addresses in the code |
| Database queries | All through Room with parameters; no raw SQL |
| Logging of personal data | No log statements in the app code |
| Permissions | Internet, network state, location (asked only when used), notifications (Android 13+) |
| App data backup / transfer | Off on every version: `allowBackup="false"`, plus backup and device-transfer rules for Android 12+ (added 2026-12-05) |
| API key | Not in release builds; the debug APK contains the routing key so it works out of the box (submit the APK privately only) |
| Lint security issues | 0 |

---

## 10. Problems found during testing and fixed

| Problem | Where | Fix | Retested |
|---|---|---|---|
| Live ride used a simulated vehicle instead of real location | Live ride | Tracks only real GPS fixes; arrival from live location | All versions |
| A cached location up to 2 min old could complete a ride | Live ride | Only fixes from the last 15 s are used | API 37 test |
| Live ride map squeezed in landscape | Live ride | Landscape layout (status left, map right) | All versions |
| Re-center button shown with no map | Live ride, API 26–30 | Hidden when the map is not supported | API 26 manual |
| My Rides tabs squeezed in landscape | My Rides | Tabs fill the full width | API 37, API 26 manual |
| QR from a screenshot sometimes not read | Your Ride, Android 8 | Decoder tries harder with a second method | API 26 ×5, all versions |
| Gradle failed on Android Studio's Java 25 | Build | Gradle daemon pinned to Java 21 | Built with Java 25 selected |
| Test-only flakiness (screen rotation between tests, QR screenshot timing, permission API on Android 8) | Test code | Tests fixed | All versions, API 26 ×5 |
| Ride history could be copied by Android 12+ device-to-device transfer | Security | Backup and transfer rules exclude all app data | Lint 0 security issues; API 37 and API 26 suites |

---

## 11. Known limitations found in testing

- Maps are not shown on API 26–30 emulators (OpenGL ES 2.0). The instructor's Samsung S21 (API 26) and Moto G7 (API 30) have newer graphics and should show the map, but this was **not verified on those devices**.
- Live ride tracks location only while its screen is open (no background tracking).
- The arrival test with a simulated location provider runs only on Android 12+; arrival on older versions was not checked by hand. Complete ride was checked on Android 8.
- The project document lists the Moto G7 as "API level 30 (Android 10)"; API 30 is Android 11. Both Android 10 (API 29) and 11 (API 30) were tested.
