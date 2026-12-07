<h1 align="center">🚐 CampusLift</h1>

<p align="center">
  <b>A safer, simpler way to book a SafeRide around UNB Fredericton.</b><br>
  Native Android prototype for <b>CS 2063 (Mobile Development), University of New Brunswick</b>
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Min SDK" src="https://img.shields.io/badge/minSdk-26-blue">
  <img alt="Room" src="https://img.shields.io/badge/database-Room%20v5-orange">
  <img alt="Maps" src="https://img.shields.io/badge/maps-MapLibre%20%2B%20OpenStreetMap-2E7D32">
  <img alt="Tests" src="https://img.shields.io/badge/tests-30%20unit%20%7C%2031%20emulator-success">
</p>

---

## 📖 Contents

- [About](#-about)
- [Screenshots](#-screenshots)
- [Features](#-features)
- [How a ride works](#-how-a-ride-works)
- [Tech stack](#-tech-stack)
- [Getting started](#-getting-started)
- [API keys and security](#-api-keys-and-security)
- [Demo walkthrough](#-demo-walkthrough)
- [Project structure](#-project-structure)
- [Architecture and data](#-architecture-and-data)
- [Locations and schedule](#-locations-and-schedule)
- [Testing](#-testing)
- [Troubleshooting](#-troubleshooting)
- [Changes from the proposal](#-changes-from-the-proposal)
- [Limitations and roadmap](#-limitations-and-roadmap)
- [Credits](#-credits)

---

## 🎯 About

UNB's SafeRide service gets students home safely at night, but booking it today depends on phone calls and guesswork. **CampusLift** is a student-side Android app that lets a student:

1. pick where to be picked up (from a list, from a map, or the pickup nearest to them),
2. search for **any** destination in Fredericton,
3. choose a date and a half-hour departure window,
4. see the available rides with driver, vehicle, seats and route, and
5. confirm, get reminders, walk to the pickup with live GPS, and check in with the driver using QR codes.

It is a **prototype**. Rides, drivers and vehicles are demo data stored on the phone, and there is one demo student (no accounts). Maps, routes, place search and the student's location are real.

---

## 📸 Screenshots

| Home | Choose pickup on map | Destination search | Available times |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="200" alt="Home screen with pickup, destination, date and time"> | <img src="docs/screenshots/pickup-map.png" width="200" alt="Map with tappable pickup pins and your location"> | <img src="docs/screenshots/destination-search.png" width="200" alt="Destination search suggestions"> | <img src="docs/screenshots/available-times.png" width="200" alt="Ride card, ride info and road route"> |
| **Your Ride** | **Track me to pickup** | **QR check-in** | **Live ride** |
| <img src="docs/screenshots/your-ride.png" width="200" alt="Ride confirmed with driver, vehicle and Start ride"> | <img src="docs/screenshots/track-me-to-pickup.png" width="200" alt="Live walking route to the pickup"> | <img src="docs/screenshots/qr-check-in.png" width="200" alt="Student check-in QR code"> | <img src="docs/screenshots/live-ride.png" width="200" alt="Live ride map with live location and Complete ride"> |
| **Ride completed** | **My Rides** | **Safety & Help** |   |
| <img src="docs/screenshots/ride-completed.png" width="200" alt="Ride completed popup and notification"> | <img src="docs/screenshots/my-rides.png" width="200" alt="My Rides history tabs"> | <img src="docs/screenshots/safety-help.png" width="200" alt="Safety tips and 911 buttons"> |   |

<sub>Screenshots taken on the Android 17 (API 37) emulator, December 2026.</sub>

---

## ✨ Features

### 🗓️ Plan your ride
- **Pickup** dropdown with four campus pickups: Student Union Building (SUB), Head Hall, J. Currie Center and College Hill Road.
- Head Hall is both a pickup and a destination. If the destination is the pickup itself (also a searched place within 150 m of it), the app says *"That's your pickup"* and won't plan the ride.
- **Choose pickup on map:** an interactive map with tappable pickup pins. Your own position appears as a green dot, with each pin's distance from you.
- **Nearest pickup to me:** finds your location once, selects the closest pickup, and shows the distance and walking time.
- **Destination search bar:** type any place in Fredericton, such as a restaurant, a library or an address. Campus places are suggested first, then live results from OpenRouteService's Pelias autocomplete (within 15 km of UNB).
- **Date picker** (today up to 30 days ahead) and **departure windows** in 30-minute slots. Full or past windows are greyed out as *Unavailable*.

### 🚗 Available times (`PlanRideActivity`)
- A separate screen, so Home never has to scroll down to show results.
- Selectable ride cards with departure time, driver, vehicle and seats left. The selected card is outlined in red.
- **Ride info** card: driver, vehicle, licence plate, seats, distance and estimated driving time.
- A fully **interactive route map** (drag, pinch-zoom, double-tap) from the pickup to the searched destination.
- **Confirm ride** books the seat and opens *Your Ride*.

### ✅ Your Ride (`RideDetailsActivity`)
- *Ride confirmed* with date, time, driver, vehicle, plate, phone and status.
- Progress line: **Booked → Checked in → In progress → Completed**.
- Route map to the exact drop-off you searched.
- **Ride reminders:** notifications 30 and 10 minutes before departure, plus *Send a test reminder* for demos.
- **Track me to pickup:** live position, distance, walking time and a dashed green walking route. Within 60 m of the pickup it shows *"You're at …"* and sends a pickup alert.
- **QR check-in demo:** the student and the driver scan each other's codes, all on one phone. *Student: Show QR* shows the team's QR picture (`res/drawable-nodpi/student_qr.png`); the driver's code is generated and expires after two minutes. The ride is then in progress and can be tracked live on *Live ride*.
- **Start ride:** skips the QR steps and opens *Live ride* (below). Once started, the button reads *Open live ride*.
- **Cancel ride:** asks first (*Keep ride* / *Yes, cancel ride*), then a popup confirms the cancellation and that the seat was released.
- **Ride update notifications:** *Ride confirmed* right after booking and *Ride cancelled* after cancelling (tap to open Your Ride). On Android 13+ the app asks for notification permission once, at the first *Confirm ride*.

### 🚦 Live ride (`LiveRideActivity`)
- Opened by **Start ride** on *Your Ride* once the student has boarded. Like the ride screen in Uber or URide, it shows the trip on an interactive map (pickup, destination, road route) and **your live location** as a green dot.
- **Live only, nothing simulated:** the position, distance left, progress and arrival estimate all come from the phone's real GPS/network location, updated every few seconds. **Re-center** brings you and the destination back into view.
- The ride **completes on its own** when your live location reaches the destination (within 60 m), or when you tap **Complete ride**.
- Either way a *Ride completed* popup appears and a **Ride completed** notification is sent. The popup's **Back to Home** closes the screen and returns to Home; the ride moves to *Completed* in My Rides.
- Location is used only while the screen is open, and the screen stays on during the ride. If location is off or not allowed, the screen says so and offers a button to turn it on.

### 📋 My Rides (`MyRidesActivity`)
- Full booking history in three tabs: **Active**, **Completed** and **Cancelled**. Nothing is ever deleted.
- Tap any ride to reopen *Your Ride*.

### 🛟 Safety & Help (`SafetyActivity`)
- Clear safety tips: wait in a well-lit spot, match the driver and plate before getting in, use the QR check-in, tell a friend.
- **Call 911** and **Text 911** buttons. ⚠️ **Call 911** opens the phone's dial pad with 911 already typed in, and **Text 911** opens Messages in a conversation with 911 and an empty message box. Nothing is called or sent automatically: the student makes the final tap, so no call or SMS permission is needed. A UI test checks both intents and that the app never places a call itself.

### 🌐 Language and display
- **English and French (Canada).** The app follows the phone's language.
- **Times follow the phone's 12/24-hour setting** ("18:00" or "6:00 PM"); dates use the phone's language.
- **Dark theme** with a **Dark mode / Light mode** toggle at the top of Home. Until it is used, the app follows the phone's dark mode; the choice is then remembered.

---

## 🔄 How a ride works

```mermaid
flowchart LR
    A[Home<br/>pickup, destination,<br/>date, time] -->|Plan my ride| B[Available times<br/>ride cards, info, map]
    B -->|Confirm ride| C[Your Ride<br/>reminders, tracking,<br/>QR check-in]
    C -->|QR scans| D[Ride in progress]
    D -->|Open live ride| L
    C -->|Start ride| L[Live ride<br/>map, live location]
    L -->|Arrived or Complete ride| E
    D -->|Complete ride| E[Completed]
    C -->|Cancel ride| F[Cancelled]
    A -->|My Rides| G[History tabs]
    A -->|Safety & Help| H[Tips + 911 dial pad / Messages buttons]
```

---

## 🧰 Tech stack

| Area | What we use |
| --- | --- |
| Language and UI | Kotlin 2.0.21, XML layouts, Material Components 1.12 |
| Build | Android Gradle Plugin 8.7.3, KSP, Java 17. `minSdk 26`, `targetSdk 34`, `compileSdk 35` |
| Architecture | Activities + `ViewModel` + `StateFlow`, `RecyclerView` with DiffUtil |
| Local database | Room 2.6.1 (version 5, schemas exported to `app/schemas/`), seeded from JSON with Gson |
| Maps | MapLibre Native 11.13.5 with OpenStreetMap vector tiles (OpenFreeMap; MapTiler optional) |
| Routing and search | OpenRouteService on `api.heigit.org`: driving and walking directions, Pelias autocomplete |
| Networking | OkHttp 4.12 |
| Background work | WorkManager 2.9.1 for ride reminders |
| Location | Platform `LocationManager` through `LocationManagerCompat` (no Google Play services needed) |
| QR codes | ZXing Android Embedded 4.3.0 |
| Testing | JUnit 4, AndroidX Test, Room testing |

---

## 🚀 Getting started

### Requirements
- **Android Studio** (recent stable) with **SDK Platform 35** installed.
- A complete **JDK 17 or 21** that includes `jlink`. Android Studio's bundled JDK works.
- An emulator or phone running **Android 8.0 (API 26)** or newer.
- *(Optional, but needed for live routes and place search)* a free **OpenRouteService** API key.

### Setup

1. **Clone** the repository and open its root folder in Android Studio:
   ```powershell
   git clone https://github.com/vikramjitsinghdev/CampusLift.git
   ```
2. Let Android Studio sync. It writes `sdk.dir` into `local.properties` for you.
3. **Add your keys.** Copy the key lines from `local.properties.example` into `local.properties` and fill them in:
   ```properties
   ORS_API_KEY=your_openrouteservice_key
   MAPTILER_API_KEY=            # optional, leave empty to use OpenFreeMap
   ```
4. **Rebuild** (*Build → Rebuild Project*) after adding or changing a key.
5. **Run** the `app` configuration on an emulator or phone.

### Command line

```powershell
.\gradlew.bat assembleDebug               # build the debug APK
.\gradlew.bat testDebugUnitTest           # JVM unit tests
.\gradlew.bat connectedDebugAndroidTest   # emulator/device tests (needs a running emulator)
.\gradlew.bat lintDebug                   # Android lint
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Getting the keys
- **OpenRouteService** (required for live routes, walking routes and destination search): sign up at <https://openrouteservice.org/dev/#/signup>, then copy the key from the dashboard.
- **MapTiler** (optional, for a different map style): <https://cloud.maptiler.com/account/keys/>. Restrict the key to the User-Agent `CampusLift-Android`.

---

## 🔐 API keys and security

- `local.properties` is in `.gitignore`, so **keys are never committed**. Each teammate uses their own.
- `local.properties.example` is the committed template and **must stay empty**.
- Keys are compiled into **debug builds only**. Release builds have an empty ORS key and fall back to OpenFreeMap and the route screenshots.
- A debug APK built with your key still *contains* it, so **don't share that APK publicly**.
- The app sends the User-Agent `CampusLift-Android` with every map request, so a MapTiler key can be locked to it.
- When zipping the source for submission, **leave out `local.properties`**.

---

## 🎬 Demo walkthrough

### Book a ride
1. On **Home**, choose **Student Union Building (SUB)** as the pickup, or tap **Nearest pickup to me**.
2. In **Destination**, type `Tim Hortons` and choose *Tim Hortons, Fredericton, NB, Canada*.
3. Tap **Date** to pick the day the shift starts. The shift runs **15:00 to 02:00** the next morning, Halifax time.
4. Choose a **Departure window**, for example *18:00–18:30*, and tap **Plan my ride**.
5. On **Available times**, select a ride, check the ride info and route, then tap **Confirm ride**.
6. **Your Ride** opens with *Ride confirmed*. Tap **My Rides** on Home to see it under *Active*.
7. Cancel it from Your Ride and it moves to *Cancelled*. Otherwise a ride moves to *Completed* 30 minutes after departure.

### Reminders
On Your Ride, tap **Turn on reminders** and allow notifications (Android 13+). Then tap **Send a test reminder**: a real notification arrives in about 5 seconds, and tapping it reopens Your Ride.

### Live location
Tap **Track me to pickup** and allow location *while using the app*. On an emulator you can fake a position:
```powershell
adb emu geo fix -66.6460 45.9480     # about 470 m from the SUB
adb emu geo fix -66.64150 45.94522   # at the SUB, which triggers the pickup alert
```

### Live ride
1. Open an active booking (Home → My Rides → Active → tap the ride) and tap **Start ride**. Allow location when asked.
2. *Live ride* opens and follows your real location on the map as you travel. Tap **Complete ride** at any time.
3. When you reach the destination, or after Complete ride, the *Ride completed* popup and notification appear; tap **Back to Home**. The ride is now under *Completed*.

On an emulator there is no real movement, so send positions yourself, for example on the way to and then at Head Hall:
```powershell
adb emu geo fix -66.6430 45.9470     # on the way
adb emu geo fix -66.64195 45.94964   # at Head Hall: the ride completes
```

### QR check-in on one phone
1. Open an active booking and tap **Student: Show QR**, take a screenshot, and close the dialog.
2. Tap **Driver: Scan student QR**, then **Choose QR image**, and pick that screenshot.
3. Repeat with **Driver: Show QR** and **Student: Scan driver QR**.
4. The ride is now in progress. Tap **Open live ride** to track it live, or **Complete ride** to finish it.

The student code is the team's QR picture and doesn't expire; the driver's generated code expires after two minutes. Both scan buttons can also use the camera for a code shown on another screen.

---

## 🗂️ Project structure

```text
app/src/main/
├── assets/                  # Seed data: locations.json, drivers.json, rides.json
├── java/com/campuslift/app/
│   ├── MainActivity.kt          # Home: plan your schedule, destination search
│   ├── PlanRideActivity.kt      # Available times: ride cards, info, map, confirm
│   ├── RideDetailsActivity.kt   # Your Ride: status, route, reminders, tracking, QR demo, Start ride
│   ├── LiveRideActivity.kt      # Live ride: map, live GPS location, status, Complete ride
│   ├── MyRidesActivity.kt       # History tabs: Active / Completed / Cancelled
│   ├── SafetyActivity.kt        # Safety tips + 911 buttons (open dial pad / Messages)
│   ├── data/                    # Room: entities, DAO, database + migrations, JSON seeder, schedule time
│   ├── location/                # StudentLocation (GPS), GeoMath (distance, nearest pickup)
│   ├── notify/                  # Ride reminders (WorkManager), timing, notification worker
│   ├── routing/                 # OpenRouteService directions, PlaceSearch (Pelias), route models
│   └── ui/                      # MainViewModel, CampusMap (MapLibre), adapters, text helpers
└── res/                     # Layouts, strings, colors, route screenshots (offline fallback)
app/schemas/                 # Exported Room schemas (one JSON per DB version)
app/src/test/                # JVM unit tests
app/src/androidTest/         # Emulator tests (database, migrations, view model, full UI flows)
docs/screenshots/            # Images used in this README
```

---

## 🏗️ Architecture and data

```text
assets/*.json ──► JsonSeeder (validate + hash) ──► Room database (v5)
Room RideDao ──► rides from a pickup for a date, book, cancel, history
MainViewModel ──► screen state (survives rotation) ──► XML views + RecyclerView
PlaceSearch (Pelias) ──► destination suggestions
OpenRouteService ──► CampusMap / MapLibre (or a route screenshot when offline)
```

**Daily schedule, dated bookings.** Each ride repeats every day at its time in campus time (`America/Halifax`). A booking is for one date (`serviceDate`), so seats are counted per day. See `data/ScheduleTime.kt`.

**Booking rules** all run in a single Room transaction:
- the ride exists and is active,
- that departure hasn't left yet,
- the student hasn't already booked it,
- the student has no other ride leaving at the same time on that date (from any pickup),
- there are seats left, and there are at most four passengers per driver per departure.

Cancelling is also a transaction, allowed until 30 minutes after departure.

**Searched destinations.** Any departure from the chosen pickup can take the student to a searched place. The booking keeps the ride's own scheduled destination for the seat and duplicate rules, and stores the searched drop-off separately (name, latitude, longitude). *Your Ride* routes to that drop-off.

**Ride states.** Cancelled bookings are kept. A booking becomes *Completed* about 30 minutes after departure. A ride that is in progress (after the QR check-in or **Start ride**) stays *Active* until it is completed: on arrival, or with **Complete ride** on *Live ride* or *Your Ride*.

**Seed updates keep history.** The app stores a hash of the three JSON files. When they change, the schedule updates on the next launch without deleting any bookings:
- bookings keep a snapshot of their trip details,
- removed rides that have bookings are retired from new searches,
- lowering a ride's seats below its bookings stops new sales but keeps the existing passengers.

**Database version 5** adds the searched drop-off (`dropoffLatitude`, `dropoffLongitude`) on top of the trip snapshots, ride retirement, vehicle plates and demo progress. Migrations `1→2→3→4→5` keep existing bookings.

**One demo student.** There are no accounts: every booking belongs to `DemoStudent.ID` in `data/Entities.kt`.

**Offline behaviour.** Without a key or network, booking still works. Maps fall back to the bundled route screenshots for the nine original pairs; the two Head Hall pairs have no bundled screenshot, so they show a short message with **Retry route** until the network is back. Destination search suggests campus places only.

---

## 📍 Locations and schedule

| ID | Location | Role | Latitude | Longitude | OpenStreetMap source |
| --- | --- | --- | --- | --- | --- |
| 4 | Student Union Building (SUB) | Pickup | 45.94521 | -66.64149 | way 35143149 |
| 3 | J. Currie Center | Pickup | 45.94645 | -66.63803 | node 12716943425 |
| 1 | College Hill Road | Pickup | 45.93999 | -66.64728 | way 396583238 (a point on the road) |
| 2 | Head Hall | Pickup and destination | 45.94964 | -66.64195 | way 111404729 |
| 6 | Regent Mall | Destination | 45.93531 | -66.66455 | way 35061852 |
| 5 | Downtown (Kings Place) | Destination | 45.96138 | -66.64326 | way 34964188 |

- The main building of each place is the accepted pickup or drop-off spot (team decision, 2026-11-16).
- `rides.json` has **40 departures** across all eleven pickup/destination pairs (the nine original pairs plus Head Hall → Downtown and Head Hall → Regent Mall), including two after midnight.
- Each driver has at most one departure at any time, so the driver rule never blocks a ride on its own.
- `drivers.json` has **10 demo drivers**, each with a vehicle colour and model, a demo plate and a phone number.
- The six scheduled places are still offered as campus suggestions in the search bar.

---

## 🧪 Testing

| Suite | Count | What it covers |
| --- | :---: | --- |
| **JVM unit tests** (`testDebugUnitTest`) | 30 | `ScheduleTimeTest`, `ServiceShiftTest`, `RouteModelsTest`, `RoutePreviewsTest`, `DemoRideTest`, `ReminderTimingTest` (reminder times, overnight rides, phone timezone), `GeoMathTest` (distances, nearest pickup, walking minutes, destination at the pickup), `PlaceSearchTest` (Pelias results, bad entries, duplicates) |
| **Emulator tests** (`connectedDebugAndroidTest`) | 31 | `DatabaseTest` (seed, times per date, booking rules, same-time conflicts, searched drop-off, cancellation cutoff, history, concurrency, seed refresh), `MigrationTest` (v1→v5, v3 + seed sync, v4→v5), `MainViewModelTest` (date races, error messages), `RideDetailsRouteTest` (route retry, missing-key fallback, no-map phones), `RideFlowTest` (full flows below, including Live ride in landscape) |
| **Lint** (`lintDebug`) | — | 0 errors |
| **Every Android version** (API 26–37) | 12 emulators | All 31 emulator tests (last full run on every version: 2026-12-07, with four pickups), a real tap-through of Call 911 / Text 911, battery checks (Doze, App Standby, 4% battery with Battery Saver, wake locks, jobs, background location), frame timing, and a 1,500-event monkey stress test. Scripts and results: `.verification/api-matrix/` |

Full results, the manual test cases and the course requirement checklist are in [`TESTING_LOG.md`](TESTING_LOG.md).

`RideFlowTest` drives the real UI:
- Plan my ride → Available times → Confirm → Your Ride → cancel (Keep ride, then Yes, cancel ride and the confirmation popup) → found in My Rides,
- the Home and Available times screens in landscape,
- the My Rides and Safety & Help buttons, and that the 911 buttons open the dial pad and Messages with 911 (never an automatic call),
- the full QR check-in demo,
- Start ride → Live ride → Complete ride → popup → back to Home, with the ride in *Completed*,
- arriving at the destination with live location (Android's test location provider) completes the ride automatically.

Results of the run on every Android version are kept locally in `.verification/api-matrix/` (git-ignored).

---

## 🛠️ Troubleshooting

| Problem | Fix |
| --- | --- |
| The map shows a screenshot instead of a live route | Add `ORS_API_KEY` to `local.properties`, rebuild, and check the device has internet. |
| The destination search only shows campus places | Same as above: place search needs the ORS key and network. |
| Build error about Kotlin metadata after upgrading MapLibre | MapLibre 12+ needs Kotlin 2.2. Stay on 11.13.5, or upgrade Kotlin, KSP and Room together. |
| `jlink` errors during the build | Use a full JDK 17/21, such as Android Studio's bundled JDK, not a JRE. |
| Build fails at once with an error like `25.0.4.1` | Gradle 8.14 can't run on Java 25 (newer Android Studio JDKs). `gradle/gradle-daemon-jvm.properties` asks for Java 21; or set *Settings → Build Tools → Gradle → Gradle JDK* to a JDK 21. |
| No reminder notification | Tap **Turn on reminders** and allow notifications (Android 13+). |
| *Nearest pickup* does nothing on the emulator | Set a location with `adb emu geo fix <lon> <lat>` first. |
| No map, only the route picture, and no *Choose pickup on map* button | The phone/emulator reports OpenGL ES 2.0 (e.g. the API 26–30 emulators). MapLibre needs ES 3.0, so the app skips the map instead of crashing. The API 31+ emulators and most current phones report 3.0 or higher. |

---

## 🔁 Changes from the proposal

| Planned | Built | Why |
| --- | --- | --- |
| Firebase | Room (local database) | Course local-storage requirement |
| Google Maps | MapLibre + OpenStreetMap | No Google key or billing. Replaced osmdroid (archived upstream) on 2026-11-24 |
| Pickups: SUB, Sir James Dunn Hall, Head Hall/IUC | SUB, Head Hall, J. Currie Center, College Hill Road | The team's nine route screenshots, plus Head Hall added as a fourth pickup on 2026-12-07 |
| Typed destination | Destination search bar (Pelias autocomplete) | Added 2026-11-27, replacing a fixed dropdown |
| Geofencing | Foreground tracking + in-app pickup alert | Background location needs extra permissions and a foreground service |

---

## 🧭 Limitations and roadmap

**Current limitations**
- No accounts, payment or real dispatch: one demo student, demo drivers and schedule.
- There is no driver app, so the map shows the student's own live location (which is the vehicle's while riding), not a separate driver position.
- The pickup alert only works while *Your Ride* is open (no background geofencing).
- Tested on emulators for every supported Android version (8.0–17, API 26–37) and on a physical phone. Ride reminders and the pickup alert have not been checked on a physical phone yet.
- The map itself keeps its light OpenStreetMap style in dark mode.

**Next up**
- [x] App icon
- [ ] Check notifications (reminders, pickup alert) on a physical phone
- [x] Test on a physical phone
- [x] Dark theme (follows the phone's dark mode)
- [x] French (Canada) translation, and times in the phone's 12/24-hour format
- [ ] Background geofencing (would need background-location permission and a foreground service)
- [x] Final submission package: APK, source ZIP without `local.properties`, report PDF

---

## 🙏 Credits

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors.
- Map tiles by [OpenFreeMap](https://openfreemap.org/) (optionally [MapTiler](https://www.maptiler.com/)), rendered with [MapLibre](https://maplibre.org/).
- Routing and place search by [OpenRouteService](https://openrouteservice.org/) (HeiGIT).
- QR scanning by [ZXing Android Embedded](https://github.com/journeyapps/zxing-android-embedded).

<p align="center"><sub>Built for CS 2063 at the University of New Brunswick, Fredericton. Prototype only: not an official UNB or SafeRide app.</sub></p>
