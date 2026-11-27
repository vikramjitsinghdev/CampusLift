# Campus Lift - CS2063 Android prototype

Campus Lift is a native Kotlin/XML app for planning a UNB SafeRide trip. Choose a pickup, destination and date, find available departures, book a seat and view your ride history. Your Ride includes student and driver check-in for a one-phone demo. Open this repository root in Android Studio. There is one Android app module (`com.campuslift.app`).

## Build and run

1. Install Android SDK Platform 35 and use a complete JDK 17 or 21 (one that includes `jlink`).
2. Let Android Studio write `sdk.dir` into `local.properties`.
3. Copy the key lines from `local.properties.example` into `local.properties`. Add `ORS_API_KEY=your_key` to get live routes. `MAPTILER_API_KEY` is optional: without it the map uses OpenFreeMap, which needs no key. Rebuild after any change.
4. Run on API 26+.

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest   # needs a running emulator or device
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

**API key safety.** `local.properties` is listed in `.gitignore` and is not tracked, so keys are never committed. `local.properties.example` is the committed template and must stay empty. Each teammate adds their own keys. Keys are compiled into debug builds only: release builds have an empty ORS key and use OpenFreeMap. A debug APK built with keys still contains them, so do not share that APK publicly. Restrict a MapTiler key to the User-Agent `CampusLift-Android`, which the app sends with every map request.

**Maps.** The maps use MapLibre Native (`org.maplibre.gl:android-sdk` 11.13.5) with OpenStreetMap vector tiles, through `ui/CampusMap.kt`. They support drag, pinch-zoom and double-tap. Pickup pins on **Choose pickup on map** can be tapped. MapLibre 12+ needs Kotlin 2.2, so upgrade Kotlin, KSP and Room before moving to a newer MapLibre version.

## Screens

| Screen | File | What it does |
| --- | --- | --- |
| Home | `MainActivity` | **Plan your schedule**: pickup dropdown, **Choose pickup on map**, **Nearest pickup to me**, destination **search bar** (any place in Fredericton), date, departure window, **Plan my ride**. Below the card: **My Rides** and **Safety & Help** |
| Available times | `PlanRideActivity` | Opens from **Plan my ride**. Departures in the chosen window (tap one to select it), **Ride info**, an interactive route map, and **Confirm ride** |
| Safety & Help | `SafetyActivity` | Safety instructions plus **Call 911** and **Text 911** buttons. The buttons are for show only: they have no click handlers and never dial or text |
| Your Ride | `RideDetailsActivity` | Opens right after booking. Status, date and time, driver, vehicle, route map, ride reminders, **Track me to pickup**, **Cancel Ride** |
| My Rides | `MyRidesActivity` | Whole booking history in three tabs: **Active**, **Completed**, **Cancelled**. Tap a ride to open Your Ride |

## Demo

1. Choose **Student Union Building (SUB)**, then type a destination such as `Tim Hortons` and pick a suggestion.
2. Tap **Date** to select the day the shift starts. The shift runs from 15:00 to 02:00 the next morning in Halifax time.
3. Choose a half-hour **Departure window** and tap **Plan my ride**. Unavailable windows are greyed out.
4. **Available times** lists the departures in that window. Select one to see its driver, vehicle, seats and route, then tap **Confirm ride** to open **Your Ride**.
5. Tap **My Rides** to see it under Active. Cancel it from Your Ride and it moves to Cancelled. A ride moves to Completed 30 minutes after its departure.

To demo boarding on one phone, open an active booking and tap **Student: Show QR**. Take a screenshot, close the dialog, then tap **Driver: Scan student QR** and choose that screenshot with **Choose QR image**. Repeat with **Driver: Show QR** and **Student: Scan driver QR**. Both scan actions also offer a camera for a code displayed externally. After the second scan, simulated tracking runs for 30 seconds. Tap **End demo ride** when it arrives to move the booking to Completed. These demo codes expire in two minutes and the app does not authenticate either role.

With an ORS key and network the route is drawn on an interactive MapLibre map of OpenStreetMap, with distance and driving time. Without them the app shows the supplied route screenshot for the trip. Booking never depends on routing.

## Reminders and location

- **Ride reminders** (`notify/`). Every active booking gets notifications 30 and 10 minutes before departure. They are WorkManager jobs, so they still arrive if the app is closed or the phone restarts. Cancelling a ride, or a ride starting or completing, cancels them, and tapping one opens Your Ride. On Your Ride, **Turn on reminders** asks for notification permission (Android 13+). Once that's allowed, **Send a test reminder** sends a real reminder in about 5 seconds, so it can be demoed without waiting.
- **Student location** (`location/`). Uses the phone's own GPS and network location, so it needs no Google Play services. Permission is asked only when the student taps a location button.
  - **Nearest pickup to me** (Home) finds your position once, selects the closest pickup, and shows the distance and walking time.
  - **Choose pickup on map** shows your position as a green dot and each pin's distance from you.
  - **Track me to pickup** (Your Ride) shows your live position, distance and walking time, plus a dashed green walking route from OpenRouteService (`foot-walking`). Within 60 m of the pickup it shows "You're at …" and sends a **pickup alert** notification (the location-based alert). Updates run only while tracking is on and the screen is visible; they stop by themselves otherwise.
- **Emulator testing:** set a position with `adb emu geo fix -66.6460 45.9480`, which is about 470 m from the SUB, then move toward `-66.64150 45.94522` (the SUB) to trigger the pickup alert.

## Destination search

- Typing two or more letters shows matching campus places first, then results from OpenRouteService's Pelias **autocomplete** (`routing/PlaceSearch.kt`). Results are limited to 15 km around UNB Fredericton, and the search runs 350 ms after the student stops typing.
- Any departure from the chosen pickup can take the student to a searched place. The booking keeps the ride's own scheduled destination for seat and duplicate rules, and stores the searched drop-off separately (name, latitude, longitude). Your Ride routes to that drop-off.
- Without an ORS key or network, only the campus places are suggested.

## Locations and schedule

| ID | Location | Role | Latitude | Longitude | Source (OpenStreetMap) |
| --- | --- | --- | --- | --- | --- |
| 4 | Student Union Building (SUB) | Pickup | 45.94521 | -66.64149 | way 35143149 |
| 3 | J. Currie Center | Pickup | 45.94645 | -66.63803 | node 12716943425 |
| 1 | College Hill Road | Pickup | 45.93999 | -66.64728 | way 396583238 (a point on the road) |
| 2 | Head Hall | Destination | 45.94964 | -66.64195 | way 111404729 |
| 6 | Regent Mall | Destination | 45.93531 | -66.66455 | way 35061852 |
| 5 | Downtown (Kings Place) | Destination | 45.96138 | -66.64326 | way 34964188 |

The main building of each place is the accepted pickup or drop-off spot for this prototype (team decision, 2026-11-16).

`rides.json` has 32 departures covering all nine pickup/destination pairs, including two after midnight. `drivers.json` has 10 demo drivers with a vehicle color and model, demo plate, and phone number. Your Ride displays these details so students can identify the vehicle. The app loads its seed from `app/src/main/assets/`.

## How the data works

```text
assets/*.json -> JsonSeeder (validate + hash) -> Room
Room RideDao  -> dropdowns, available times for a date, book, cancel, booking history
MainViewModel -> Home state (survives rotation) -> XML + RecyclerView
Room coordinates -> OpenRouteService client (api.heigit.org) -> CampusMap / MapLibre (or screenshot fallback)
```

- **Daily schedule, dated bookings.** A ride repeats every day at its time in campus time (`America/Halifax`). A booking is for one date (`serviceDate`), so seats are counted per day. See `data/ScheduleTime.kt`.
- **Booking rules** run in one Room transaction: ride exists and is active, that departure has not left, no duplicate booking, seats left, and at most four passengers per driver per departure. Cancellation is also enforced inside a Room transaction within the 30-minute post-departure active window.
- **Ride states.** Cancelled bookings are kept. For a booking without a started demo, history classifies it as Completed about 30 minutes after departure. An in-progress demo stays Active until **End demo ride**.
- **Seed changes preserve history.** The app stores a hash of the three JSON files. When they change, the schedule tables update on the next start without deleting bookings: bookings store a snapshot of their trip details, removed rides with bookings are retired from new searches, and seat reductions below existing bookings stop new sales without touching existing passengers.
- **Database version 5** stores booking trip snapshots, ride retirement, vehicle plates, demo ride progress, and the searched drop-off coordinates (`dropoffLatitude`, `dropoffLongitude`). Room migrations (`1→2→3→4→5`) preserve existing bookings. Schemas are exported to `app/schemas/`.
- **One demo student.** There are no accounts. Every booking belongs to `DemoStudent.ID`, defined once in `data/Entities.kt`.

## Differences from the proposal and Status Update 1

| Planned | Built | Why |
| --- | --- | --- |
| Firebase | Room (local database) | Course local-storage requirement |
| Google Maps | MapLibre + OpenStreetMap (OpenFreeMap tiles, optional MapTiler) | No Google key or billing needed. Replaced osmdroid (archived upstream) on 2026-11-24 |
| Pickups: SUB, Sir James Dunn Hall, Head Hall/IUC | Pickups: SUB, J. Currie Center, College Hill Road | Matches the team's nine route screenshots |
| Typed destination | Destination search bar (Pelias autocomplete) | Added 2026-11-27; replaced the fixed destination dropdown |

## Next prototype

- UI/UX design pass (app icon, layout polish).
- Background geofencing (alerts while the app is closed). It would need background-location permission and a foreground service, so it is left out of this prototype. The pickup alert works while Your Ride is open.

There is no authentication, payment or dispatch. Vehicle tracking in the QR demo is simulated; student location is real.

## Tests

- JVM: `RouteModelsTest`, `RoutePreviewsTest`, `ScheduleTimeTest`, `ReminderTimingTest` (reminder times, overnight rides, phone timezone), `GeoMathTest` (distances, nearest pickup, walking minutes), `PlaceSearchTest` (Pelias results, bad features, duplicates).
- Emulator: `DatabaseTest` (seed, available times per date, booking rules, searched drop-off, cancellation cutoff, history states, concurrency, seed refresh preserving history, persistence), `MigrationTest` (version 1 to 5, version 3 + `syncSeed`, version 4 to 5), `MainViewModelTest` (stale date race, wrong-date rejection, booking/refresh isolation, error messages), `RideDetailsRouteTest` (route retry and missing-key fallback), `RideFlowTest` (Plan my ride → Available times → Confirm → Your Ride, cancel, My Rides tabs, landscape, My Rides and Safety & Help buttons, 911 buttons start nothing, QR demo).

See `VERIFICATION.md` for what was actually run and what was not.
