# Project notes

_Last updated: 2027-01-01 (0.84: the dyno's boost no longer stops at 18.43 psi. 0.83: Connect and a parked-only More menu on the deck app. 0.82: road dyno on the deck app, saved by itself. 0.81: runs armed on the deck save their time slip. 0.80: timer on the deck app, Disconnect on the Logs page. 0.79: gives its gauges to a separate deck app for Android Auto, which can record. 0.78: gauges update 20 times a second, Disconnect on the Dashboard. 0.77: Android can remember USB access for serial adapters. 0.76: VAG KKL K-line cable as a fourth connection. 0.75: Replay tab, recordings in SavvyCAN format. 0.74: Flip removed, interval under the bytes, Find sends whole frames. 0.73: Send tab reworked; 374 switches the rear demister. 0.72: Listen and Connect take the cable from each other. 0.71: doors, locks, seatbelt and climate codes confirmed on the car. 0.70: Hold to send fixed. 0.69: brake codes confirmed on the car. 0.68: CAN bus page. 0.67: pages reordered, Connect button on Performance, Back in MAF scaling, channel count.
0.66: MAF scaling tool on the Logs page. 0.65: Logs graph labels no longer overlap. 0.64: Logs page to look through a saved recording, Compare pulls on the Road dyno card. 0.63: saved files named zzubiromer, ROM reads in Rom Tunes, dyno seconds log names its A/F source. 0.62: long CAN replies fixed; reading the ROM works in the car. 0.61: swipe between pages, page name under the logo. 0.60: the menu is at the top right sideways too. 0.59: bigger gauges fill their space, half the width sideways. 0.58: pages moved into the menu, double-size gauges, full-width dashboard sideways. 0.57: the recorded trace shows on the graphs. 0.56: 12.2 V limit for runs that don't write, results under their step. 0.55: fixes from the first flash session in the car. 0.54: read a ROM that isn't in the definitions. 0.53: read the ROM from the ECU, simulator-tested only. 0.52: map units and 2D/3D map graphs. 0.51: the dyno's A/F can come from a wideband plugin. 0.50 in the car; manual screenshots retaken from the phone. Renamed from RR Logger to ZZubiRomer at 0.50: see "Rename to ZZubiRomer")_

## Status

**The logger works in the car.** It's tested on a 2014 EDM Impreza STI (ROM AZ1N100M, ECU id
8B32783107) with a Samsung S25+, a USB OTG adapter and a Tactrix OpenPort 2.0, over both K-line
and CAN. All 234 unit tests pass. The latest installable build is `dist/ZZubiRomerV0.84.apk` (versionCode 84): the logger,
the ROM editor and ECU flashing (read, compare and test write; real writes are for bench testing only,
see "Flashing"). Entries below dated before 2026-12-10 use the old name, RR Logger, and its V1.x/V2
version numbers.

| Feature | State |
|---|---|
| Connect over OpenPort 2.0, K-line (ISO9141) and CAN (ISO15765) | **Works in the car** |
| Live logging, units switching, CSV recording to Download/ZZubiRomer | **Works in the car** |
| Default logger definition: RomRaider `logger_STD_EN_v370.xml` (+ Logger file to load another) | **Works in the car** |
| Fast poll (SSM continuous read, K-line only, as in RomRaider) | **Works in the car** |
| Background logging (screen off / other app open) | **Works in the car** |
| Trouble codes: read (current/stored) and clear (ECU reset) | **Works in the car** |
| Learning values: IAM, A/F learning, fine knock-learning table | **Works in the car** (CAN switches to K-line for it) |
| Default ECU definition: ecu_defs.xml + AZ1N100M + 2011 WRX merged | **Works in the car** |
| Alarms, beep (also screen locked), alarm off, redline warning | **Work in the car** (confirmed by the user) |
| Saving trouble codes and learning values | **Works in the car** (DTC .csv, LTV .png and LTV .csv; the last two match the screen, 2026-11-30 18:52) |
| Log saved when the car is switched off, or continued (option) | **Works in the car** including the ECU silent for about 90 s; a failing cable: emulator only |
| Default definitions loaded on a clean install | **Confirmed by the user** |
| Chip-and-helmet app icon (0.50) | **On the phone** (user's screenshots, 2026-12-11) |
| Live graphs; night mode brightness; setting a redline by long-press | **Work in the car** (confirmed by the user) |
| Lowest/highest values; tiles; collapsible sections | **Work in the car** (confirmed by the user) |
| Look: ZZubiRomer banner logo (0.50; was the RomRaider LOGGER logo), 4 skins | **Confirmed by the user** |
| Dials, all with needles | **Work in the car** (video, all 171 parameters) |
| Performance tab (V1.3): 0-100 / 0-60 / quarter-mile timer with time slip, road dyno with dyno sheet, car profiles, save and share | **Works in the car** (0.50, 2026-12-11): a 3rd-gear dyno pull 3350-5650 rpm (268.9 whp, 262.6 lb-ft, uncorrected) and a timer run (0-100 km/h 6.81 s, ended before the 1/4 mile), both saved. The dyno's A/F line is the ECU's front sensor, which sits at its rich limit (11.14) under boost: see "Performance tab" |
| Knock warning flashing (off unless set, V1.2) | Checked on the emulator; **not yet seen in the car** |
| V1.2: arranging gauges (offline, kept on connecting), profiles save and load | **Work** (confirmed by the user, 2026-12-01) |
| V1.2: sharing, highlighted alarms, red Log lines, new dials | **Work in the car** (confirmed by the user, 2026-12-01) |
| V1.2.1: graphs while offline; V1.2.2: sideways layout; V1.2.3: skin logos, default gradient | **Work on the phone** (confirmed by the user, 2026-12-01) |
| Refused parameters on CAN: shown as N/A and dropped, instead of disconnecting | **Works in the car** (confirmed by the user) |

| Calculated parameters using `[id:units]` (Volumetric Efficiency etc.) | **Works in the car** (VE 2.0L) |
| ECU scan | **Works in the car** |
| CAN + K-line mode: live logging, recording, codes, learning values | **Works in the car**, including an 8-minute drive |
| Switch lights | **Work in the car** (confirmed by the user) |
| ECU-only list, offline too (74 + 36 + 61 = 171); knock table fits the screen | **Works in the car** (screenshots 2026-11-30 18:52-18:54) |

**Extended parameters: K-line only on this car (scanned 2026-11-29).**
- The user reports they work on K-line. (K-line was not scanned.)
- On CAN the scan read 110 of 171 parameters and 0 of 61 Extended. All 61 were refused and
  the last refusal code was 12, including for 1-byte reads, so request size isn't the cause.
- The request is the same as RomRaider's, which itself uses K-line for learning values on CAN
  cars. Not checked: whether desktop RomRaider can read them over CAN on this car.
- This also explains the 2026-11-28 23:00 CAN disconnects, if an Extended one was ticked.
- **With a CAN-logging patch in the ROM, Extended parameters do read over CAN (2027-01-01, the user's report on this car).** Plain CAN is then the
  mode to use: CAN + K-line still sends Extended ones over K-line. Speed and how many of the 61 read aren't known yet.
- **CAN + K-line mode** was built to get round this (below). First car trial 2026-11-29: the
  cable and ECU do allow both at once (171 of 171 parameters, Extended 61 of 61, K-line
  17-21/s), with two problems:
  1. **CAN only 2-6/s, 2 rows recorded in 9 s: fixed.** `fastPollActive` and `rejectedParams`
     took the K-line session's lock, which its loop holds almost all the time. They are now
     lock-free. `busyKLineDoesNotSlowCan` gave 9 samples in 2 s before and 333 after.
     **Confirmed in the car (2026-11-29 13:50):** 13 parameters (5 of them Extended), 3018 rows
     in 36.1 s = 83.6 rows/s, worst gap 16 ms, no N/A. Boost Error and Target Boost changed
     about 12 times/s, so K-line delivers at least that (the rate itself isn't in the CSV).
     Scan (171 of 171), trouble codes and learning values also worked in the same session.
  2. **USB writes failed (-1): cause unknown.** It happened on connecting after a dual session,
     including on plain CAN, and once mid-log. Added: clear a stalled endpoint and retry,
     repeat the `ati` handshake, stop at once with a replug message, and log how the write
     failed. If it only follows dual sessions, suspect the cable firmware. It didn't recur
     in the 13:50 trial, but that was one connection (88 s) with no reconnect, so it's
     **still open**.
  3. **Drive, 2026-11-29 14:44:** 13 parameters, 37,759 rows in 473.3 s = 79.8 rows/s, worst gap
     50 ms, no N/A. Every rpm alarm logged from 14:49:26 matches the CSV.
  4. **No reply to `ati` (14:40):** writes were accepted but five connects in a row (dual, CAN and
     K-line) got no answer, until the USB-C end was replugged. Cause unknown. `openDevice` now
     asks twice, then restarts the USB interface, then the USB configuration
     (`UsbBulkIo.recover`), and logs which helped. **Not proven to help: only a replug is known
     to.** Also removed the CLEAR_FEATURE on every open (added 12:01): it resets only the cable's
     data toggle, and the Linux J2534 driver doesn't do it. It isn't the proven cause, as the
     11:55 `ati` failure came before it.
  5. **Write failure at 14:53:05:** the user switched the car off without disconnecting. Likely
     the cause, not proven. The message now says so and whether the phone still sees the cable.
     The 11:54:52 one may be a different problem.
  6. **Reconnects and ignition, 2026-11-29 15:38-15:44:** 11 connects in the Log (dual, CAN and
     K-line three times each, then dual twice), all first time with no cable recovery needed.
     The 14:40 `ati` failure didn't recur, but it isn't explained and the recovery steps still
     haven't been exercised on the cable.
     These are from after the ignition test; the Log lines for that session (15:38:27-15:38:42)
     weren't in what was pasted.
  7. **Engine off and restarted while recording, 2026-11-29 15:38:27:** dual mode, 1190 rows in
     15.5 s, no N/A. Rows kept coming with rpm at 0 for over 2 s, then stopped for 1.32 s and
     resumed during cranking (178 rpm) on the same connection; one more 150 ms gap followed.
     1.32 s fits one unanswered CAN poll plus the 200 ms pause (so probably one `Poll error` in
     the Log), well under the 5 that disconnect. K-line values were frozen until 9670 ms, so
     the first 0.4 s after the gap carries old ones. Not tested: leaving the ignition off for
     longer (the 14:53 failure).
  8. **A/F Learning #1 A (E44) moves a lot:** 6.60 at 13:50, 6.60 to -2.40 on the drive, 0.00 in
     the learning view at 15:19:58, 12.90 (constant) at 15:38:27, 13.50 (constant) at 17:21. The gauge and the learning view
     read the same parameter. On the drive it moved 0.1 about every 0.55 s, so 12.9 would take
     about 70 s: possible, but **not confirmed**. Set aside for now
     (user's decision, 2026-11-29); to settle it, compare both at the same moment.

  **Lint in the phone's USB-C port** (2026-12-01): the user cleaned out a lot of it and USB works better since. A likely
  cause of the 14:40 and 14:53 cable errors, not proven; watch whether they come back.

**To check next in the car:**
- the first connect after plugging in: if it fails, the Log says what was tried
- for information only: which parameter the Log says the ECU refuses on CAN

## User manual

`MANUAL.md`, with screenshots in `docs/images`: since 2026-12-11 the user's own phone screenshots from the car (STI skin, 0.50), retaken on 2026-12-14 (0.61/0.62); `tiles`, `dyno`, `performance` and `road-dyno` on 2026-12-16 (`dyno.jpg` is the user's pull that day). `menu`, `can-*` and `switch-to-*` on 2026-12-20 (0.72). The trace picture is cropped to hide a volume pop-up. Update it whenever a
screen or its wording changes.

## Building

- Use Android Studio: open the `ZZubiRomer` folder, sync, and press ▶.
- Command-line builds need Android Studio's JDK 21 (`%USERPROFILE%\.jdks\jbr-21.0.11`). The
  bundled JBR is Java 25, which Gradle 8.11.1 can't run on. Gradle itself is in
  `%USERPROFILE%\.gradle\wrapper\dists\gradle-8.11.1-bin`, and the run command is
  `gradle testDebugUnitTest assembleDebug`.
- **APK for other phones:** copy `app/build/outputs/apk/debug/app-debug.apk` to
  `dist/ZZubiRomerV<version>.apk`. It needs Android 10 or newer and allowing "install unknown apps".
  It's signed with this PC's debug key, so updates install over the top only from this PC.
  For a permanent key, use Build → Generate Signed App Bundle or APK in Android Studio,
  where the user sets their own key password.
- **Android Auto deck, parked only (2026-12-31):** `gradle assembleDeck` makes `app-deck.apk` (version `…-deck`), copied to
  `dist/ZZubiRomerV<version>-deck.apk`. Its manifest (`app/src/deck/`) adds `CAR_LAUNCHER` and calls the app a game, the only
  parked apps Android Auto takes; so it's for personal testing, not for the GitHub releases. Same ID and key as the normal
  APK: they replace each other and keep the settings. It needs Android 15, Android Auto's Unknown sources, and wireless
  Android Auto, as the cable has the phone's USB port. Checked on the emulator with 800x480 and 1280x720 second screens.
  **Works on the user's deck (2026-12-31, parked, Pioneer + wireless adapter):** listed, opens, touch and scrolling work, live CAN +
  K-line dashboard at about 60 readings/s through the OpenPort. To improve: the status text wraps in the top bar, only one row of
  dials fits, and the version is cut off in the side strip. Seen once, cause unknown: the deck asking to "stop your car and check your
  Android phone". For driving, see "Gauges on the deck while driving" below.
- **Gauges on the deck while driving (0.79, `ui/DeckLinkService.kt`):** a separate app, ZZ Deck Test (its own folder, `../ZZDeckTest`), draws the
  page; it has to come from Google Play, and this way the ROM editor and flasher don't. ZZubiRomer does all the work with the car. The deck
  app binds to `DeckLinkService` and gets a page of readings (a `Messenger` with a Bundle) at most every 50 ms, only when something changed,
  and at least every second so it can tell the link is alive. All it can ask for is Record and Stop, and since 0.80 Arm and Cancel for the timer. Only the package
  `dev.zzubiromer.decktest` is answered; its signature isn't checked, as Google Play signs it with its own key. `logger/DeckPage.kt` picks
  the gauges: enlarged ones become the two dials, then the first others; the next four are tiles. A gauge is red by the same rule as on the
  Dashboard (`LoggerEngine.showsWarning`). The message numbers are also in the deck app's `ZZLink.kt`: change both, and `VERSION`, together.
  Checked on the emulator with a pretend car in a throwaway copy: about 19 pages a second, a red alarm, Record and Stop from the deck's
  button, and it recovers when ZZubiRomer is killed. **Works in the car, parked (2027-01-01, S25+, Pioneer, wireless adapter):** live
  gauges, enlarged gauges become the dials, Record from the deck. Its log: 3466 rows in 73 s, 47.5 a second with 23 parameters, longest gap
  41 ms. Not yet known: driving with 0.2, phone heat, Google Maps alongside. The Performance page (0.80, deck app 0.3) is `PerfController`'s own timer; the page
  carries its state and `DeckPage.results`. A dyno run armed on the phone is never replaced from the deck. Checked on the emulator with a pretend
  car launching at 14 km/h a second: 0-100 in 7.14 s, as it should be. **Works in the car
  (2027-01-01):** a run armed on the deck gave 10.17 s, 83 km/h, 154 m. It wasn't saved, as only the phone had Save; since 0.81 a run armed on the
  deck saves its slip when it ends, if it reached any mark (not when cancelled). Log from the same drive: 6620 rows in 148 s, 44.6 a second with
  23 parameters, longest gap 36 ms. About 10 % battery in about 15 minutes (the user's figure). The deck doesn't seem to report a
  bigger visible area when it hides the buttons, so "Tap for buttons" doesn't show.
  **Road dyno on the deck (0.82, deck app 0.4):** message DYNO 5, the page's `dyno*` keys and `DeckPage.dynoResults`; older versions of either app
  ignore them. `PerfController.dynoBlock` says why it can't be armed, as the deck has no other place for it. A pull armed on the deck saves its
  sheet, or its readings if it can't be worked out. Checked on the emulator with a pretend car (2500 to 6500 rpm in 8 s, and a pull lifted too
  early). **In the car (0.83, 2027-01-01):** gear 3, 205.9 kW at 5950 rpm and 348 Nm at the wheels, about 78 readings a second. Boost sat at
  exactly 18.43 psi from 5450 rpm: P25 is one byte, (255-128)*37/255. The user's tune targets 18 psi (low) and 21.54 psi (high). Since 0.84
  `BoostSource` reads E113, or E51/E20 less the air pressure, and P25 only until that one answers (an ECU may refuse it over CAN).
  **More menu and Connect (0.83, deck app 0.5):** messages MENU 6, CONNECT 7, MENU_PAGE 11, SAY 12 and the page's `hint`, `parked`, `connect` keys;
  older versions of either app ignore them. `ui/DeckMenu.kt` makes every page, so menu changes mostly don't need a Play update; the deck app
  only shows them (`MenuScreen.kt`). Presses are refused unless `LoggerEngine.parked()`: connected, nothing armed, and `ParkedWatch` has seen speed 0
  for 1.5 s with a reading under 3 s old (20 s around reading or clearing codes). While the deck listens, speed and rpm are always read.
  Clearing codes needs rpm read as exactly 0. The deck's gauges are `LoggerEngine.deckGauges` (pref `deckGauges`).
  Android Auto allows five pages in a row, the last not a list, so deeper pages go by way of the gauges, whose template restarts the count
  (`GaugeScreen.reopen`). Lists are split at the car's own limit (six if unknown). Checked on the emulator with a pretend car, all of the menu,
  including connecting while ZZubiRomer wasn't open. **In the car (the user, 2027-01-01):** Connect from the deck without opening ZZubiRomer, every More page and back, and closing when
  the car moves all work. Not yet known: running alongside Google Maps directions, and heat and battery on a long drive.
- **USB access asked at every connection (0.77):** Android offers "always open", which also remembers the access, only for devices in
  `res/xml/device_filter.xml`. It held just the OpenPort, so the user's Prolific wideband adapter asked every time. It now lists every
  FTDI, Prolific, CH340/341 and CP210x chip the serial library opens (`UsbFilterTest` compares them). The question only shows on the
  phone, so on a deck the app says to look there (`AnswerOnPhone`). **Not yet confirmed with the adapter or in the car.**
- **Slower screen, same logging (0.78):** the user's phone got hot with Android Auto and logging. Every poll (about 60 a second) redrew
  the dashboard; `LoggerEngine.startPolling` now gives the screen's flows (`readings`, `rate`, `kRate`, `recording`) new values at most every
  50 ms (`logger/Pace.kt`), and `GraphView` redraws every 50 ms too. `track`, the CSV, alarms, `perf` and the ignition watch still get
  every poll. On the emulator with 8 dials: 283 to 205 frames in 10 s, about 29 % less CPU (it can't draw 60 a second; the phone can, so
  it should save more). **2027-01-01: the user says the phone was warmer with the deck app (0.79, parked, short session) but not as hot as before; a long drive isn't checked.** `DashboardScreen` also got Disconnect; under 760 dp wide (sideways)
  it's a power icon, Share is left out and the rates go on two small lines.

## Layout

```
app/src/main/java/dev/zzubiromer/
  core/        Hex, Expr (expression evaluator), LoggerDefinition (+ Parser),
               EcuDefinitionParser (ecu_defs.xml: ROM by ECU id, base inheritance)
  core/ssm/    SSM K-line + CAN framing (read, continuous read, write, ECU reset), EcuInit
  transport/   EcuLink interface, OpenPort2 driver + stream parser, OpenPort2 K-line/CAN links, USB I/O,
               UsbSerial (USB-to-serial adapters for the Plugins)
  logger/      LoggerSession (init, supported params, polling, fast poll, trouble codes, reset),
               LearningReader, Redline, Telemetry (min/max, alarms, graph data), CsvLogWriter
  logger/external/ ExternalPlugins (RomRaider's Plugins: sensors and serial decoders)
  core/rom/    RomDefinition (+ parser: ROM tables from ecu_defs.xml), EcuFlashDefinition (EcuFlash
               metadata), RomImage (bin/hex, values, checksums)
  ui/          LoggerEngine (app-wide state), LoggerService (foreground service),
               MainActivity, Theme (skins), Screens (Connect, Parameters),
               DashboardScreen, GraphView, DiagnosticsScreen, ExternalSensors (runs the Plugins),
               RomController + RomScreens (ROM editor and map trace), MapGraph (2D and 3D graphs)
app/src/main/assets/            logger_STD_EN_v370.xml, ecu_defs_combined.xml
app/src/main/res/drawable-nodpi/logo_*.png
app/src/test/                   unit tests; the simulator (SimulatedEcuLink) and the small
                                sample definitions live only here
tools/make_logo.ps1             draws all the artwork: icon.svg, the launcher and themed icons,
                                and the banner logos (logo_<skin>.png)
dist/ZZubiRomerV0.84.apk        latest installable build (0.84, 2027-01-01)
dist/ZZubiRomerV0.84-deck.apk   0.84 for an Android Auto deck when parked, a test build (2027-01-01)
dist/ZZubiRomerV0.83.apk        0.83 (2027-01-01)
dist/ZZubiRomerV0.83-deck.apk   0.83 for an Android Auto deck when parked, a test build (2027-01-01)
dist/ZZubiRomerV0.82.apk        0.82 (2027-01-01)
dist/ZZubiRomerV0.82-deck.apk   0.82 for an Android Auto deck when parked, a test build (2027-01-01)
dist/ZZubiRomerV0.81.apk        0.81 (2027-01-01)
dist/ZZubiRomerV0.81-deck.apk   0.81 for an Android Auto deck when parked, a test build (2027-01-01)
dist/ZZubiRomerV0.80.apk        0.80 (2027-01-01)
dist/ZZubiRomerV0.80-deck.apk   0.80 for an Android Auto deck when parked, a test build (2027-01-01)
dist/ZZubiRomerV0.79.apk        0.79 (2027-01-01)
dist/ZZubiRomerV0.79-deck.apk   0.79 for an Android Auto deck when parked, a test build (2027-01-01)
dist/ZZubiRomerV0.78.apk        0.78 (2027-01-01)
dist/ZZubiRomerV0.78-deck.apk   0.78 for an Android Auto deck, a test build (2027-01-01)
dist/ZZubiRomerV0.77.apk        0.77 (2027-01-01)
dist/ZZubiRomerV0.77-deck.apk   0.77 for an Android Auto deck, a test build (2027-01-01)
dist/ZZubiRomerV0.76.apk        0.76 (2026-12-29)
dist/ZZubiRomerV0.76-deck.apk   0.76 for an Android Auto deck, a test build (2026-12-31)
dist/ZZubiRomerV0.75.apk        0.75 (2026-12-20)
dist/ZZubiRomerV0.74.apk        0.74 (2026-12-20)
dist/ZZubiRomerV0.73.apk        0.73 (2026-12-20)
dist/ZZubiRomerV0.72.apk        0.72 (2026-12-19)
dist/ZZubiRomerV0.71.apk        0.71 (2026-12-19)
dist/ZZubiRomerV0.70.apk        0.70 (2026-12-19)
dist/ZZubiRomerV0.69.apk        0.69 (2026-12-19)
dist/ZZubiRomerV0.68.apk        0.68 (2026-12-19)
dist/ZZubiRomerV0.67.apk        0.67 (2026-12-19)
dist/ZZubiRomerV0.66.apk        0.66 (2026-12-16)
dist/ZZubiRomerV0.65.apk        0.65 (2026-12-16)
dist/ZZubiRomerV0.64.apk        0.64 (2026-12-16)
dist/ZZubiRomerV0.63.apk        0.63 (2026-12-16)
dist/ZZubiRomerV0.62.apk        0.62 (2026-12-14)
dist/ZZubiRomerV0.61.apk        0.61 (2026-12-14)
dist/ZZubiRomerV0.60.apk        0.60 (2026-12-13)
dist/ZZubiRomerV0.59.apk        0.59 (2026-12-13)
dist/ZZubiRomerV0.58.apk        0.58 (2026-12-13)
dist/ZZubiRomerV0.57.apk        0.57 (2026-12-13)
dist/ZZubiRomerV0.56.apk        0.56 (2026-12-13)
dist/ZZubiRomerV0.55.apk        0.55 (2026-12-13)
dist/ZZubiRomerV0.54.apk        0.54 (2026-12-13)
dist/ZZubiRomerV0.53.apk        0.53 (2026-12-13)
dist/ZZubiRomerV0.52.apk        0.52 (2026-12-13)
dist/ZZubiRomerV0.51.apk        0.51 (2026-12-11)
dist/ZZubiRomerV0.50.apk        0.50; this copy was rebuilt with the wideband change before the
                                version went up: the APK on the GitHub 0.50 release is the real 0.50
```

## How the RomRaider code maps to this port

| RomRaider (Java/Swing) | Here |
|---|---|
| `io.protocol.ssm.iso9141.*` / `iso15765.*` | `core/ssm/Ssm.kt` `SsmKLine` / `SsmCan` |
| `logger.ecu.definition.xml.LoggerDefinitionHandler` | `core/LoggerDefinitionParser.kt` |
| `EcuParameterConvertorImpl` + JEP | `core/LoggerDefinition.kt` `Conversion` + `core/Expr.kt` |
| `SSMEcuInit`, `isSupportedParameter` | `core/ssm/Ssm.kt` `EcuInit` |
| `io.j2534.api.J2534ConnectionISO9141/ISO15765` (+ Windows DLL) | `transport/OpenPort2Link.kt` + `OpenPort2.kt` (raw USB) |
| `QueryManagerImpl` (incl. fast poll states) | `logger/LoggerSession.kt` |
| `ReadCodesManagerImpl`, `EcuDtcConvertorImpl`, `ResetManagerImpl` | `LoggerSession.readTroubleCodes` / `resetEcu` |
| `SSMLearningTableValues` (+ table axis / FLKC builders) | `logger/LearningReader.kt` |
| `EcuDefinitionHandler`, `EcuDefinitionInheritanceList`, `EcuTableDefinitionHandler` | `core/EcuDefinitionParser.kt` |
| Swing logger UI | `ui/*` (Compose) |

OpenPort channel setup, the same as RomRaider's:
- K-line: `ato3 512 4800 0` (ISO9141_NO_CHECKSUM), then P1_MAX=1, P3_MIN=1, P4_MIN=0,
  LOOPBACK=1, 8N1, and a pass-all filter.
- CAN: `ato6 0 500000 0`, then BS/STmin 0, BS_TX/STMIN_TX 0xFFFF, and a flow-control filter
  7E8→7E0 with frame padding.

## How things work (and lessons from the car)

### Connection and polling
- **Requests per K-line read are capped at 40 addresses.** The STI didn't answer 84-address
  requests; RomRaider's own trouble-code batches are 38-42. CAN reads use up to 60.
- The read timeout is 1 s plus 10 ms per address.
- **Fast poll** sends `A8 01 …` once, then reads the ECU's stream, skipping to the newest
  frame if behind. Before any other request it stops with RomRaider's clearLine: 20 zero
  bytes, then drain the line. It's only used when the module has `fastpoll="true"`, the link
  is K-line, and all addresses fit in one request.
- K-line frames are cut out of the received byte stream by header, length and checksum.
  Loopback echoes are ignored. CAN replies are reassembled from start, middle and end packets.
- Error messages show only the first bytes of a request.
- **Refused parameters** (car test 2026-11-28 23:00, CAN). The ECU answered every poll with
  7F (negative response), so the app disconnected after 5 errors on every connect. Most
  likely one newly selected parameter is listed as supported but refused on CAN, and one
  refused address sinks the whole request. Now, a negative response (`SsmRejectedException`)
  makes the session read each selected parameter on its own. Refused ones show as **N/A**,
  are left out of later polls on that connection, and are named once in the Log ("ECU
  refuses to read: …"). Everything else keeps logging. Covered by `RejectedParamTest`.
  **Confirmed in the car by the user;** which parameter it was hasn't been reported.

### CAN + K-line together (`logger/DualSession.kt`)
- Standard parameters are polled over CAN. A background thread polls Extended ones (and any a
  CAN scan found refused) over K-line, with fast poll. The Dashboard shows both rates.
- Each CSV row is a CAN sample plus the newest K-line values, so K-line columns can be older
  than the rest of the row and can repeat. Values over 2 s old become N/A.
- If K-line won't open, or reports a different ECU id, logging is CAN only. If it stops
  answering, CAN carries on and K-line is retried every 3 s.
- `OpenPort2` has one receive queue per channel and closes the cable with its last user.
- Learning values use the open K-line, so no switching. Trouble codes and reset use CAN.
- Checked with unit tests and, on the emulator, with a fake cable imitating the car.

### Calculated parameters
- `[P11:C]` means P11 converted to exactly those units, whatever units the Dashboard shows.
- If an input can't be read, the calculated parameter shows N/A.

### Which parameters are listed (Parameters tab)
- **Only this ECU's parameters** (on by default): standard ones by the ECU's init bits,
  Extended ones by ECU id, calculated ones if all their inputs are available. The last ECU's
  list is remembered for offline use: what any connection type could read, since a CAN connection
  used to hide the Extended ones (2026-11-30).
- **Scan ECU** then reads each one and hides those the ECU won't answer, saved per ECU id and
  per connection type (CAN and K-line differ). A lost connection aborts without changes. A
  reply proves the address is readable, not that the value is meaningful.
- Sections can be minimised (saved); searching always shows matches.

### Car switched off while recording (`logger/IgnitionWatch.kt`, `LoggerEngine.waitForCar`)
- **Off** means the engine ran and has been at 0 rpm for 1 s (a stall counts), or the Ignition
  Switch (S7) went from on to off for 1 s with the engine not running. Engine Speed and S7 are
  read while recording even if not selected, unless that needs an extra request (K-line near 40
  addresses); then only the ECU going silent is noticed.
- **Continue log after ignition off** (Connect tab, off by default):
  - Off: the log is saved and recording stops. The app stays connected until the ECU goes
    silent (5 failed polls) or the cable fails, which also save the log, then disconnects.
  - On: rows pause (the time column keeps counting) and go on in the same file. If the ECU is
    silent, the app pings it every second on the same connection. If the cable fails, it's
    reopened every 3 s. After an hour, or on Stop / Disconnect, the log is saved.
- The file is written to disk every second and is no longer hidden until closed, so it survives
  Android ending the app.
- Emulator, with a fake cable: engine stop, silent ECU, failing cable and saving while waiting
  in dual mode, silent ECU in K-line mode. K-line engine stop is covered by unit tests only.

- **In the car (2026-11-29, dual mode):**
  - Off, 17:21:07: 438 rows, 0 rpm at 4380 ms, saved at 5369 ms, still connected. Polling went
    on through the restart (two poll errors).
  - On, 17:21:40: 890 rows in one file, 0 rpm at 3185 ms, paused after 4177 ms, resumed at
    6982 ms (cranking, 367 rpm), then a 150 ms gap. One poll error; K-line values stayed frozen
    until 7382 ms, 0.4 s after resuming. No N/A in either file.
  - On, longer stop, 17:33:56: 1695 rows in one file, no N/A. 0 rpm at 5927 ms, paused after
    6917 ms, ECU silent from 17:34:10, `waitForCar` from 17:34:15, resumed at 106795 ms
    (17:35:43) on the same connection, K-line included, with live K-line values. About 80 rows/s before and
    after. The first row after it is 715 rpm, so the start was missed: a ping waits up to 2 s
    and then pauses 1 s, so resuming can lag by about 3 s. Left as it is (user's decision).
  - The cable kept working throughout, so ignition off doesn't by itself cause the 14:53 write
    failure. That and the 14:40 `ati` failure remain unexplained, and reopening the cable while
    waiting hasn't run in the car. S7: see 2026-11-30 below.

  - 2026-11-30: not recording, the ECU went silent at 18:52:49, the app disconnected after 5 polls and
    reconnected at 18:53:07 without cable recovery. Then recording with Continue on (18:53:36): paused,
    ECU silent, waitForCar, resumed at 18:53:59, saved as one file of 812 rows. CSV
    checked: 23 parameters, no N/A, 0 rpm at 5083 ms, paused after 6078 ms, resumed at 22362 ms already
    at 717 rpm, no other gap over 60 ms, 57 rows/s before and 55 after, K-line values live at once.

  - **All 171 parameters, 2026-11-30 20:22:** 613 rows, 5.5/s before and 5.9/s after the stop (the
    Dashboard showed CAN about 11/s without recording, K-line 0.6/s). The log paused at 69092 ms and
    resumed at 73006 ms **still at 0 rpm, about 1 s before cranking**, so it was the Ignition Switch:
    S7 does follow the key on this car. All 61 Extended were N/A for 8 rows (74648-75756 ms):
    each K-line read takes about 1.7 s, so one missed read passes the 2 s limit.
  - The automatic redline is skipped on scales ending at zero or below (Global Timing User Adjustment
    Value, -5 to 0, flashed at its normal 0).
- **V1.2 drive, 2026-12-01 21:50:** 27 parameters, 7697 rows in 140.9 s = 54.6/s, worst gap 27 ms, no N/A (V1.1:
  23 parameters, 55-57/s). Emulator, 23 parameters: V1.1 dials 70-75/s, V1.2 dials 80/s, tiles 79-80/s, graphs
  76.5/s, Connect tab 87/s, screen off 86/s. FLKC was -1.5 in the 2400-3399 rpm x 0.90-1.29 g/rev cell from
  70.2 s on and the learning view then showed -1.40 there. E93 "Throttle Plate Opening Angle (2-byte)**" (address
  0xFF6EDB, odd) gives only values like 30, 67, 104 and 142: likely a fault in the definition; E38 is the alternative.
- **Connect tab:** Connection first, with the Connect/Disconnect button beside its heading, then
  Logger definition, then Log (user's request, 2026-11-30). This and the orange dials are confirmed
  by the user.

### Which connection to use
- K-line: standard and Extended, slower. CAN: standard only on this car. CAN + K-line: both, and
  the fastest, falling back to CAN alone if K-line won't open. All three are kept (user's decision,
  2026-11-29): CAN only helps when tracing faults, and K-line is needed for cars without SSM over CAN.

### Background logging
- `LoggerEngine` (owned by `ZZubiRomerApp`) holds all state, not the screen.
- `LoggerService` runs while connected: foreground type connectedDevice, a partial wake lock,
  and a notification showing the rate and rows recorded, with a Disconnect button.

### Trouble codes and ECU reset (Diagnostics tab)
- The definition's `dtcodes` are read in batches: tmpaddr = current, memaddr = stored, and
  0xFF in both means unsupported. ECUs with init data under 104 bytes stop before D488, as in
  RomRaider.
- **Clear codes** sends RomRaider's ECU reset (write 0x40 to 0x000060). This also resets
  learned values, so the app asks for confirmation first. Polling then pauses for 4 s while
  the ECU restarts, and the codes are read again.

### Learning values (Diagnostics tab)
- What's read: IAM (E1/E31), A/F learning #1/#2 (E13-16 / E44-47 / E62-65), vehicle info
  (ECT, IAT, battery, ATM...), and the FLKC table. The FLKC table is at E1+2, E31+0x14 or
  E173; E41/E173 values are 4 bytes with an 8-byte stride.
- The A/F airflow ranges and the FLKC load/RPM axes come from ROM addresses in the ECU
  definition. They're always read big-endian, as RomRaider does, even though the defs say
  `endian="little"`. Without a matching ROM, the A/F values show with A-D headers and the
  knock table is skipped.
- **On CAN the ECU rejects these reads,** so (as in RomRaider) the app closes CAN, reads over
  K-line on the same cable, reopens CAN and resumes logging. It refuses while recording.
- Colours follow RomRaider: negative values red, positive A/F learning blue. Tables fit the
  screen width.

### Defaults on a new install
- Both definitions are inside the APK and load with no setup. Android backup is off, so a
  reinstall doesn't restore old settings. An imported definition that can't be read any more is
  replaced by the default.

### Default ECU definition (`assets/ecu_defs_combined.xml`)
- Merged from three files:
  - `ecu_defs.xml` (RomRaider 0.8.3.1b, 334 ROMs)
  - `RR_AZ1N100M.xml` (ECU id 8B32783107)
  - `adm-2011_WRX_ecu_defs-REV1.xml` (AZ1G900C, ECU id 7452584007)
- The two extra files each carried their own, different `32BITBASE` (1594 and 1524 tables
  against 1518). They were renamed `32BITBASE_AZ1N100M` / `32BITBASE_AZ1G900C`, so every ROM
  keeps the base it was written for. The result is 338 ROMs with no duplicate ids.
- Checked against RomRaider on the car: AZ1N100M gives 4 A/F columns, 5 load columns and
  7 RPM rows.

## Look

- **Logo (0.50):** the chip-and-helmet icon followed by "ZZubiRomer" in Segoe UI Black italic, in
  each skin's colours, see-through, 997x135: `logo_<skin>.png`, drawn by `tools/make_logo.ps1`
  (rerun it after changing the artwork; it needs the Segoe UI Black font, standard on Windows).
  The night logo is dimmed. RomRaider asked that their artwork not be used, so the RomRaider LOGGER
  logo, the ship icon and the scripts that made them were removed at the rename.
- The default skin's title bar is a pale sky gradient across the whole width and behind the status
  bar; the phone's clock and icons turn dark on it.
- **Skins** (⋮ menu, saved; `ui/Theme.kt`). Each has a fixed look and doesn't follow the
  phone's light/dark setting.

  | Skin | Look |
  |---|---|
  | **Default** (default) | Light-blue sky; the title bar blends into the logo |
  | **Subaru** | Navy night-sky gradient, silver/blue stripes |
  | **Subaru WRX** | WR Blue gradient, gold buttons, gauges and stripes |
  | **Subaru WRX STI** | Carbon-fibre weave, cherry red, red/white/red stripe |

  The dark skins set bright text colours explicitly, and the Scaffold passes the skin's text
  colour down. Before that fix, text outside the cards was black.
- **Buttons:**
  - Connect tab: **Default**, then **+ Logger file**.
  - Diagnostics tab: **Default**, then **Import ecu_defs.xml**.
- **App icon (0.50, design chosen by the user 2026-12-10 after several rounds of mockups):** an 8x8
  map fills the whole tile, coloured like the ROM editor's tables (the user's screenshot): yellow at
  the bottom left through orange, red and purple to blue at the top right, in slightly uneven steps.
  White axes. A large light grey microchip marked "ZZ" (Segoe UI Black italic, stored as outlines)
  sits upper left, and the Performance tab's helmet (red, black visor) lower right, both pulled
  towards the centre. A smooth white dyno-style curve with a black edge runs over the top of both
  (crossing the chip's corner and the helmet's shell) to an arrowhead.
  - Turned down along the way: a jagged line ("a jagged line would represent a bad tune"), a
    realistic helmet, a black border round the map, and an orange line.
  - In the launcher icon the map carries on past the design to fill the whole 108 grid, so no edge
    shows whatever shape the launcher cuts.
  - Everything comes from `tools/make_logo.ps1`; don't edit the generated files by hand. It writes
    `tools/icon.svg` (the design, 72x72 units) and `tools/icon.png`, the launcher icon
    `res/drawable/ic_launcher_foreground.xml` (the 72 design centred in the 108 grid; background
    `@color/ic_launcher_background` #111111, hidden by the map), `ic_launcher_monochrome.xml` for
    themed icons (axes, curve, the chip with ZZ cut out and the helmet, no map), and the banners. Edge (headless) renders the SVG for the
    banners. `-NoBanners` writes only the icon files.
  - On the Pixel launcher, a coloured ring around the icon in the bottom row is the launcher's
    "suggested app" highlight, not part of the icon.
- **Removed from the app** at the user's request: the sample definition and the Simulated
  ECU. Both are kept for the unit tests only.

## Dashboard (`ui/DashboardScreen.kt`)

- **Header:** the rate (both rates in CAN + K-line mode) and Record, then the **Dials** and
  **Night** switches on the row below. Long units go under the value in tiles. The
  switches are labelled, and tapping the label or the switch toggles them. Both settings are
  saved.
- **Dials** (on) sweep 270° with ticks, a needle, the value under the hub, and the name with
  min/max at the bottom. A thin red band marks the redline zone. One selected parameter shows
  as one big dial. With Dials **off**, the gauges show as tiles.
- **Dial scales** (`logger/GaugeRange.kt`, 2026-11-30): the definition gives none for many parameters, so
  10 of the user's 23 dials had no needle. Those now use a usual scale for their units, widened to fit
  the values seen; they set no automatic redline. The dial's text ignores the phone's font size.
  The STI skin's dials are orange (`Skin.dial`, at the user's request; yellow was tried first); red still means a warning.
- **Dial scale set by the user** (`scale_` settings, per parameter and units): in the long-press window,
  for dials and tile bars. Both ends needed, maximum above minimum, negatives allowed. It doesn't
  widen, and doesn't change the automatic redline. A gauge with no alarm can now be saved with the
  threshold empty. Works on the phone (confirmed by the user).
- **Redline and knock warnings: off unless set** (V1.2, user's decision 2026-12-01). There are no automatic
  redlines any more. The "Redline warning" switch is `warn_`; a redline set before it existed, on a gauge with
  no alarm, still counts as on. Alarms start switched off, except when opened by "Set alarm".
- **Dial look** (`ui/DialFace.kt`, `logger/DialTicks.kt`): metal rim, shaded face, numbered scale, glowing arc,
  tapered needle. The face is cached and only the arc and needle are redrawn.
- **Arranging** (`ui/GaugeGrid.kt`): hold and drag; holding without moving opens the settings on letting go.
  The order is saved as `order` (a list; the old `selected` set is read once). Moves use the Initial pass, so
  the grid doesn't scroll under the finger.
- **Offline** the selected gauges show with no values and can be arranged and set up. Units are now saved, by
  name (`unit_`). With Graph on (V1.2.1), graphs stay at the last sample of the last session.
- **Share** opens the system picker in Download/ZZubiRomer, then the share sheet with read access to those files.
- **0.58 (user's requests):** no bottom bar or side tabs any more. `AppMenu` (⋮, in MainActivity) has the five pages
  with their old icons, and Skins as a second level. *Increase gauge size* (hold a gauge; `bigGauges`, ids, also in
  profiles) gives a gauge a span of two in `GaugeGrid`, as tall as its neighbours, with the name and footer beside the
  dial; the order doesn't change, so an odd gap is the user's to drag away. Sideways, the dashboard takes `menu` in its
  top row and the whole width; `WideCells` shares the 88 dp the side tabs had between the same number of columns, so
  gauges are bigger. Other pages keep a 48 dp strip. Checked on the emulator only. Manual screenshots predate this.
- **0.59 (user's requests):** a bigger dial fills the card, with the name and one row (MIN, MAX, alarm) under it, not beside
  it; it's only smaller where the whole gauge wouldn't fit the screen's height. Sideways, a bigger gauge has exactly
  half the width: `HalvedCells` makes 2, 4 or 6 columns while any gauge is bigger (checked at 1080x2340, 450 dpi).
- **0.60 (user's request):** sideways, ⋮ and the connection dot are at the right: the end of the dashboard's top row, and
  a strip on the right edge of the other pages.
- **0.60 on the user's phone, not in the car (2026-12-13): all passed.** The menu both ways up, enlarged gauges (dragged, and
  kept after a restart), the row under the dials fitting, and a profile saved and loaded. Live values in the car: still to test.
- **0.61 (user's requests):** `Pages` (a HorizontalPager) to swipe between pages, off while a ROM map, Flash or Read is open
  on Diagnostics; the live graphs and held gauges take their own drags. `PageName` under the logo when upright.
  `KeepScreenOn` counts who wants the screen on, as two pages exist during a swipe.
  **Works on the user's phone (2026-12-14):** swiping both ways up, none on the Flash page, graphs and held gauges keep their drags.
- **Sideways before 0.58** (`isCompact`: height under 480 dp): `CompactFrame` puts the tabs in a narrow bar on the left with
  no title bar; the Dashboard header is one row; dials are sized so a whole gauge fits the height; graphs are
  two across. Tablets keep the normal layout.
- The screen is kept on (`keepScreenOn`) only while the Dashboard tab shows.
- **Switches** show as a green (ON) or red (OFF) circle, grey when unread, in dials and tiles.
- **Night mode:** black dashboard, amber gauges, bright red warnings, a dimmed logo and bottom
  bar with no stripes, and screen brightness at 8% while the Dashboard is showing.

### Lowest/highest values and alarms (`logger/Telemetry.kt`)
- Every sample is checked by the engine, so nothing is missed between screen refreshes or with
  the screen off. Everything is kept per parameter **and units** (a threshold in F doesn't apply
  in C; the lowest/highest values restart for units shown for the first time).
- MIN and MAX show under each gauge. **Reset** clears them and the graph history, as does
  connecting. Switch parameters have no MIN/MAX or alarm.
- **Alarm:** a switch under each gauge. Tap its text (or long-press the gauge) to set Above or
  Below, a positive or negative threshold, and Beep. Saved. It goes off strictly past the threshold.
- The gauge flashes for at least 1 s. The beep repeats about every 0.3 s while past the
  threshold. The Log gets a line, at most one per parameter every 10 s.
- **An alarm that has gone off stays highlighted until Reset** (`Telemetry.latched`), through disconnecting and
  reconnecting, but not the app being closed. Changing or switching off the alarm clears it. Alarm lines in the
  Log are red.
- **Beep delay (2026-11-29):** it was a few seconds late in the car, though the Log detected each
  crossing within the second. Likely the sound output waking up, Bluetooth especially (not
  proven). `AlarmSound` now plays silence all the time while connected with a beeping alarm, so
  the output is ready, and beeps from the **phone speaker**. On the emulator: detection to sound about 0.15-0.17 s.
  **In the car:** at 1500 rpm it sounded from the phone with Bluetooth connected (15:41).
- **Beep plays from the phone only (user's decision, 2026-11-30).** The Bluetooth option worked once it
  asked for the Bluetooth output by name, but no music would play while the app was on, so it was
  removed. The old `beepSpeaker` setting is ignored. Works with the screen locked; turning Beep off
  silences it (both confirmed by the user). The beep also plays while music plays over Bluetooth (user).
- An alarm that's on **replaces** the gauge's redline and negative-knock flashing.

### Live graphs (`ui/GraphView.kt`)
- The **Graph** switch on the Dashboard. One graph per parameter with automatic scale, over the
  last 10, 30, 60 or 120 s, drawn at up to 30 frames/s. Always dark, like RomRaider's.
- **Combine** overlays up to 8 lines, each on its own scale (tap a name to hide it). **Pause**
  freezes a copy while logging carries on. Tap or drag sideways to read values at a moment; tap
  again to clear. An alarm's threshold is a dashed red line when in view (separate graphs).
- History is the last 16,384 samples per parameter, recorded even when graphs aren't showing.
  Thinning keeps each step's lowest and highest, so spikes stay visible. Over 2 s without data
  is drawn as a gap.

## Profiles (`logger/Profile.kt`, `ui/Files.kt`)

Saved from the Connect tab to Download/ZZubiRomer/profiles as `<name>.zzprofile`: tab-separated text with the
connection options, look, selected parameters in order, units, alarms, redlines, warnings and scales. Loading
replaces all of those; it needs to be disconnected, skips bad lines and parameters the definition lacks, and
refuses other files. Android lists only files this installation made, so others are opened with Browse.

## Saving from the Diagnostics tab

**Save** appears once results have been read. Files go to Download/ZZubiRomer, named by the time
of reading (`logger/Reports.kt`, `ui/SaveReport.kt`):
- Trouble codes: `zzubiromerDTC_yyyyMMdd-HHmmss.csv` (`romraiderDTC_` before 0.63), also when no codes are set.
- Learning values: `zzubiromerLTV_yyyyMMdd-HHmmss.png` (`romraiderLTV_` before 0.63), named and laid out like desktop
  RomRaider's, and the same values as `.csv`. The car's 15:19:58 picture has the same vehicle,
  A/F and knock-table axes as desktop RomRaider's of 2026-11-04 (only readings and units differ).
  2026-11-30 17:11:40: the screen and the saved picture match in every value visible on both.
- The tables shrink their text (11 to 8 sp) to fit; only then do they scroll, with the first column fixed
  (2026-11-30: the RPM column was cut off on the S25+). CSVs are plain ASCII with no byte-order mark,
  which Google Sheets showed as text. Fix confirmed by the user.

## Performance tab (`logger/Performance.kt`, `ui/PerfController.kt`, `ui/PerfSheets.kt`, `ui/PerformanceScreen.kt`)

Added in V1.3 (user's request, 2026-12-02). Everything comes from the ECU's own readings: P9 vehicle
speed, P8 rpm, P13 throttle, P11 intake temperature, P24 air pressure, P58 A/F and P25 boost (all CAN).
While a run is armed and not recording, only those are polled, for the highest rate (86/s on the emulator).
- **A/F on the dyno sheet is P58, the ECU's front A/F sensor.** In the car (2026-12-11) it read
  exactly 11.14 from about 3900 rpm to the end of the pull: the sensor's rich limit, not the real
  mixture. The same drive had an Innovate wideband connected (External sensors).
- **A/F ratio from (0.51, 2026-12-11, user's request):** a choice on the Road dyno card, shown when a
  wideband plugin is turned on: **ECU front sensor** (P58) or any plugin sensor that reads gasoline AFR
  (`PerfController.widebands()`). Saved as `dynoAfr` (sensor id, empty for the ECU). While a pull is
  armed with a wideband, P58 isn't polled and the engine adds the plugin's latest reading, in gasoline
  AFR (`afrUnit`), to what `feed` gets; it needn't be ticked on Parameters. Arm refuses if its plugin
  is off. `DynoResult.afrSource` names the source: the sheet's panel reads "A/F ratio (<name>)" and
  the CSV header "AFR (<name>)". Checked on the emulator (choice shown and saved) and in unit tests;
  **not yet tried on a pull in the car**.
- The Innovate decoder caps AFR at 20.33 (`MAX_AFR`), so 20.33 in a log means "at least that lean".

- **Timer (`DragTimer`):** waits for 0 km/h, starts as the car moves, back-projecting the launch.
  Distance is the trapezoid sum of speed. Strip marks (60', 330', 1/8, 1000', 1/4) use a 1 ft rollout;
  0-60 and 0-100 don't. Trap speed is the average over the last 66 ft. Ends at the quarter, when
  speed falls 8 km/h below its peak, or after 60 s. The ECU gives whole km/h, so expect about ±0.1 s.
  Simulated check: 0-100 5.558 s against 5.556 true; 1/4 12.910 s @ 119.53 mph.
- **Road dyno (`DynoPull`, `DynoCalc`):** a pull starts at ≥90 % throttle and ≥1500 rpm; it ends when
  throttle drops 15 points, rpm falls 300 below its peak, or after 40 s. Road speed comes from rpm and
  gearing (tyre radius × 0.97 for squat), the gear from rpm/speed or the user's choice.
  F = m_eff·a + ½ρCdA·v² + Crr·m·g, with m_eff = m(1.04 + 0.0025(gear·final)²) for rotating mass, and
  ρ from intake temperature and air pressure. Optional SAE J1349 correction. Results in 100 rpm
  bins, smoothed over 3. The crank figure divides by (1 − loss). Simulated check: auto gear 3, curve
  shape right; the 6 % shortfall against the sim matches the sim using the tyre radius without 0.97.
- **V1.3.1, the car test of 2026-12-03:** pulls ended after 580 and 731 rpm. The 30 Nov log (20:22) shows
  why: on this STI, P13 Throttle Opening Angle reads 100 % with the pedal at only 35 %, because the ECU
  opens the plate fully and controls torque with boost, and moves the plate itself. So a pull started on
  part pedal and ended when the ECU closed the plate. Now full throttle is judged by **P30 Accelerator
  Pedal Angle** (P13 only if the ECU lacks P30). An end must be seen in two readings in a row. Time on the
  limiter is trimmed (the pull ends where rpm first reaches its top). The Log says why a pull ended, the
  card shows why it failed, and **Save readings** writes `zzubiromerPull_*.csv` with the pedal and plate.
- **Compare pulls (0.64, `logger/DynoCompare.kt`, `PerfSheets.compare`):** up to 4 saved pulls, read back
  from their `zzubiromerDyno_*.csv` (the per-rpm table up to the first blank line). The date comes from a
  `Started,` line, written since 0.64, or else from the file name. Oldest first and it's the base; the newest
  is solid, older ones dashed/dotted/dash-dot. **Average** averages at the rpm bins (to 10 rpm) every pull has,
  drawn as a wide translucent band. Saved as `performance/zzubiromerCompare_*.png`. Checked on the emulator
  with the user's pull of 2026-12-16 and a copy made 5 % weaker, then on the phone with three real pulls
  (11 Dec, uncorrected, and two on 16 Dec, SAE), which showed the mixed-correction warning. Manual pictures
  `compare-pulls.jpg`, `compare-sheet.jpg`.
- **Dyno readings' A/F column (0.63, user's report 2026-12-16):** the seconds table always held the chosen source's A/F
  (the user's pull shows the Innovate's ~12 Hz steps), but was headed only "AFR". It now says which, as the per-rpm
  table does, in both the dyno CSV and **Save readings**.
  Emulator check with the plate dropping to 62 % mid-pull: the pull carried on to 6900 rpm, 226.9 whp.
- **V1.3.2, from the second car test (2026-12-03 evening):** the pull worked (2459–5471 rpm in 3rd,
  267.6 whp; the driver lifted early) and the timer gave a slip (road too short for the 1/4 mile).
  Fixes: the dyno sheet's peak figures moved to a line above the chart, and the end names are pushed
  apart (in hp and lb-ft the curves always cross at 5252 rpm, and this pull ended at 5250, so the
  labels sat on each other); the A/F and boost names sit above their panels. **Save** turns into
  **Saved** once done, and Share after Save reuses the files (three taps had made three copies).
  The "Pull worked out" note is normal text, not the theme's red. K-line alongside CAN gets three
  tries, 1 s then 2 s apart, because after re-plugging it didn't answer the first time.
- **V1.3.3:** the Dashboard tab icon is a dial and the Performance icon a racing helmet, drawn as
  ImageVectors in `ui/AppIcons.kt` (the extended icon library isn't a dependency). The dashboard's
  Record button is **Connect** (or **Retry**, **Connecting…**) until connected, using the link chosen
  on the Connect tab. **Open** on the Performance screen (by Save and Share, and at the bottom) opens
  the picker in Download/ZZubiRomer/performance; the file picked opens in its own app (`viewFile`).
- **V1.3.4:** the helmet redrawn to the user's reference picture: a round shell cut straight across
  the bottom, a slanted visor, the visor's hinge ring and a stripe along the bottom edge.
- **V1.3.5:** the helmet traced more closely from the user's picture (they chose the filled one of a
  filled and an outline preview): tipped forward, flat face, visor outline with hinge ring and divider,
  and a band under the stripe. Drawn as four filled paths; the gaps are the white lines.
- **V1.3.6:** RomRaider's Plugins (external sensors). See [External sensors](#external-sensors-plugins).
- **V1.3.7:** the first car test had the LC-1 out of the exhaust and not calibrated, with its own gauge
  reading 22.1. The app showed no value and a min/max of -2. RomRaider's decoder ignores every status
  except a reading or an error, so the decoder now reports the MTS status through `says` and in the Log
  (with the first 4 bytes), and the plugin line reads "The device says: …". Missing values are now blank
  cells in the CSV; the screen's "—" came out as "â□□" in Google Sheets.
- **V1.4.0:** ROM editor on the Diagnostics tab (user's request 2026-12-06, reversing the 2026-11-29
  decision). See [ROM editor](#rom-editor-corerom-uiromcontrollerkt-uiromscreenskt).
- **V1.4.1:** the ROM editor can read EcuFlash's definitions too (the user picks the ROM's XML and the files
  it includes). The table search no longer autocorrects.
- **V1.4.2:** RomRaider's logger-control switch: with **Rear defogger starts the log** on (pref `defogLog`, also in
  profiles), the poll also reads S20 (Rear Defogger Switch, 0x64 bit 5) as an unseen extra, like the ignition
  watch. `DefoggerSwitch` reacts only to a change confirmed by 2 readings in a row (on = start, off = save), so a log
  started or stopped by hand is left alone; until the first reading it counts as off, so a defogger already on
  starts a log (RomRaider's behaviour). Checked in the emulator over CAN: on → recording, off → 392 rows saved.
  Also the README's features list was brought up to date (external sensors, ROM editor).
- **V1.4.2, map held sideways:** the user's S25+ showed only 2½ rows. In `isCompact()` the map now hides the tab
  rail (`CompactFrame` checks `rom.openTable`), puts the trace switch in the title row and the axis line in About,
  and the edit buttons in a 124 dp column beside the grid (`EditColumn`) only while a cell is selected. About 8
  rows show on the emulator.
- **V1.4.3:** from the first car test of the live trace (it worked): the live cell is now a thick cyan frame
  (`LIVE` 0xFF00E5FF, 5 dp inside 9 dp black, 3 dp past the cell) and a cyan dot, to see from a distance; cyan
  isn't in the heat scale and the selection stays white. **Save image** (`RomController.saveTraceImage` →
  `TraceImage.draw`, Android Canvas, not Compose) writes `Download/ZZubiRomer/trace_<table>_<yyyyMMdd_HHmmss>.png`:
  values in heat colours, unvisited cells dimmed 60 % toward dark grey, visited ones outlined by time spent with
  the % of samples under the value, and a heading with the ROM, axes, time and sample count. A Toast says where.
  Checked in the emulator (Primary Open Loop Fueling, 2240×1624 px).
- **V1.4.3 car test (2026-12-07/09):** trace, Save image, both definition sources and the rear-defogger log all
  worked on the S25+.
- **V1.4.4:** an open map keeps the screen on while connected/waiting or tracing (`view.keepScreenOn`, as the
  Dashboard). The table list's search and open categories live in `RomController` (`query`, `expanded`; categories
  also in pref `romExpanded`), and DiagnosticsScreen makes its scroll state before the map's early return, so Back
  lands where it was. The ROM is remembered (pref `romUri`, persistable read permission) and reopened by the
  controller's last `init` (it must come after every field `open()` touches); a missing file is forgotten with a
  console note. Profiles keep `rom` and `romDefs` (EcuFlash uris joined by |); loading one opens it unless the open
  ROM has unsaved changes. The banner shows `V<versionName>` (from PackageManager; no BuildConfig), under the
  connection dot when sideways.
- Paths are now written as `Download/ZZubiRomer` (the folder's real name), as the user pointed out.
- The tab labels shrink together to fit (the S25+ showed "Performanc").
- **Car profiles (`CarProfile`):** weight, tyre, gears, final drive, Cd, area, Crr, loss. Kept in
  prefs (`car_<name>`, `carSelected`) and in saved profiles as `car` lines. The default is the STI.
- **Sheets:** the time slip (900×1560 receipt) and dyno sheet (1800 wide, power red, torque blue, A/F
  and boost panels) are drawn on a bitmap with the skin's RomRaider logo as a faint watermark.
  Saved with their readings as CSV to Download/ZZubiRomer/performance; Share saves first.

## Logs page (`logger/LogFile.kt`, `ui/LogsScreen.kt`, 0.64)

Asked for on 2026-12-16 after comparing with similar apps (MegaLogViewer, Accessport): look through a saved
log on the phone. The last page in the menu (`Tab.LOGS`, icon `AppIcons.LogChart`). Since 0.67 the order is Connect, Parameters,
Dashboard, Performance, Diagnostics, Logs (the user's choice); the pager and the ⋮ menu both follow `Tab.entries`.
The phone's Back on MAF scaling returns to the log (`BackHandler` in `MafScreen`); the Channels dialog title
counts the picks ("2/6 picked").

- `LogFile.parse` reads any CSV whose first column is the time ("Time (msec)"; "(s)"/"(sec)" are taken as
  seconds), so RomRaider's logs and the old `romraiderlog_` files open too. Columns "Name (units)"; empty
  cells are NaN; On/Off read as 1/0. A whole file is read into DoubleArrays (a 1-hour log at 20 rows/s
  with 20 channels is about 11 MB).
- State is in `LogViewerController` (`LoggerEngine.logs`), not the composable, so the open log, channels and
  view survive swiping away (the pager disposes far pages).
- Graphs: one lane per channel (up to 6), each on `Scale.around` of the values in view; short lanes (sideways)
  show just the lowest and highest. With more rows than pixels each pixel column draws min to max, so knock
  spikes stay visible zoomed out.
- Gestures: one finger moves the cursor; two fingers pinch-zoom (at least 2 s shown) and pan. Every change is
  consumed, so the pager doesn't swipe on the graphs (as on the Dashboard graph).
- **Next knock:** a channel whose name has "knock": a new knock is the value going below zero and lower than
  the row before, or for "sum"/"count" channels going up.
- Checked on the emulator with a made-up 4-minute log (upright, sideways, cursor, Next knock), then on the
  user's phone on 2026-12-16 with a real `romraiderlog_` from the car (24 channels; MRP, wideband, feedback knock
  and total timing picked, zoomed in, upright and sideways). Manual pictures `logs.jpg`, `logs-sideways.jpg`.
- Fixed in 0.65 after the user's pictures: scale numbers are kept inside their own lane (clear of the line
  under it), and a time-axis label the cursor's time box would cover is left out.

## MAF scaling (`logger/MafScaling.kt`, `ui/MafScreen.kt`, 0.66)

Asked for on 2026-12-16. Opened from the Logs page (`MafController`, `LoggerEngine.maf`); the page shows it
in place of the log while `showing` is set.

- Correction per reading: closed loop (CL/OL 8) A/F Correction #1 + A/F Learning #1; open loop (CL/OL 10)
  (wideband / Final Fueling Base − 1) × 100 + A/F Learning #1. Positive = the MAF reads low there.
- Columns found by name, RomRaider's, ignoring "*"/"(4-byte)" suffixes. Pedal for the open-loop rule is the
  Accelerator Pedal Angle, else the throttle.
- Filters (defaults): coolant ≥ 75 °C; closed loop: airflow change ≤ 10 %/s over ±0.5 s, 2 s after the throttle
  moved more than 2 % in 0.25 s; open loop: pedal ≥ 80 % at the reading and when the wideband is read, 1 s in
  open loop, wideband read 0.3 s later, wideband 9–18.
- **The pedal rule came from the user's three pull logs (2026-12-16, about 58 rows/s):** without it, lift-offs
  after each pull (pedal 0, still CL/OL 10, the wideband 10–20 against a commanded 12–17) put ±6 % readings at
  1–2.5 V and +5 % at 2.11 V. With it, only 3.4–4.4 V readings from the pulls remain (138 of 1,407 rows).
  Those logs have almost no steady closed loop, so they test only the open-loop side.
- Readings go to the nearest voltage of the ROM's MAF Sensor Scaling axis (or 0.5–4.5 V in 0.1 V steps
  without a ROM); a 10 % trimmed mean each; fewer than `minRows` (10) leaves the value alone. Smooth: a
  (1, 2, 1) average over neighbours with data. Limit: ±5 %.
- Apply writes through `TableValues.set` and `RomController.edited()`, keeping the old values for Undo. After
  Apply the result isn't worked out again for that ROM image until the logs or settings change, so the same
  logs can't be applied twice by accident.
- **The user's first real run (2026-12-19, two logs, 20 min, 19,052 of 75,299 readings used, ROM
  AZ1N100M_68_tipin_load_maf):** closed loop −5 % at 1.2–1.7 V, +3 % around 2.1–2.2 V, open loop −5 to −7 % at
  3.5–4.1 V. Applied (37 values) and shown as changed in the ROM editor. Pictures in the manual (`maf-*.jpg`).
- Checked on the emulator with a made-up log with a known error (closed loop +3 % at 1.5 V falling to 0 at
  3.0 V, open loop −2 % at 3.5 V rising 2 %/V: found), Apply (cells marked edited in the ROM editor), Undo,
  and the user's three logs. The ROM on the emulator is a stock AZ1N100M, not the user's tune.

## CAN bus page (`can/`, `ui/CanController.kt`, `ui/CanScreen.kt`, 0.68)

Asked for on 2026-12-19: read the bus to find body functions (A/C, door locks), keep a database of them,
and send frames to test them. The last page (`Tab.CAN`, icon `AppIcons.CanBus`).

- **Cable:** its own `OpenPort2` session: `ato5 0x800 500000` (raw CAN, 11- and 29-bit IDs), a pass filter
  with a 4-byte zero mask, then `pollData(0x35)`. Packet body = 4-byte timestamp, 4-byte ID, data. The
  cable's TX-done/loopback packet types are skipped. Sending: `att5` with the 4-byte ID + data (flag 0x100
  for 29-bit). The phone's clock times frames, not the cable's timestamp.
- **Cable sharing (0.72):** Listen calls `LoggerEngine.releaseCable()` (lets a connect in progress finish, then
  disconnects and waits for the log to be saved and the cable closed); `connect()` calls `can.stopAndWait()`. Both show
  a short toast. A running flash still refuses both (`cableBusy`). Both ways confirmed in the
  car with the real OpenPort (user, 2026-12-20).
- **Listening works in the car** (user, 2026-12-19, 0.68): about 870 frames/s from 28 IDs, and Find picked out
  the brake pedal. Confirmed there (8 of 8 marks each, `checked = true`, shown as ✓): 0x0D3 bit 21 and 0x152 bit 52
  (brake light), 0x144 bit 51 (brake pedal on) and bit 8 (also follows the pedal, not in opendbc). 0x0D1 byte 2
  follows it too, as a pressure value: a single bit of it is not an on/off switch.
- **Also confirmed by watching them change** (user, 2026-12-19, from their exported codes CSV): 0x281 Auto, A/C and rear
  demister (bits 11-13), 0x282 driver's seatbelt (40), 0x374 doors (24-27, the **rear two swapped** from opendbc),
  0x375 door locks (0-1). The left indicator did not turn up in Find, so 0x282 bit 44 is doubtful on this car.
- **Sending 0x374 switches the rear demister, only while it's being sent** (user, 2026-12-20): `00 28 00 00 80 00 00 00`
  holds it on, `00 00 00 00 80 00 00 00` holds it off, and the car's own 0x374 takes over when sending stops. So the demister
  follows the state in the frame (byte 1 bit 5). An earlier guess here, that byte 4 bit 7 flips at each press, was wrong:
  the user tried it (0.73's Flip button) and it did nothing. What that bit means isn't known; it's 1 in both frames
  above. Whether it's needed hasn't been tested. Both frames are in `KnownCan.frames`.
- **Replay (0.75, not yet tried in the car):** `can/CanReplay.kt`. `CanRecording` writes SavvyCAN's GVRET CSV (µs) and reads
  it and the pre-0.75 format; it hasn't been opened in SavvyCAN itself yet. `CanReplay.refused` is an allow-list (0x200-0x35F
  without 0x25C, 0x374-0x4FF, 11-bit only), stricter than `CanSend`. `ReplaySearch` halves by ID, then by the last ID's
  different frames. One ID's frames are sent 50 ms apart for at least 3 s in all, as the car only follows a frame while it's
  sent. The idea is NetHunter's SequenceFinder; other tools compared: SavvyCAN, can-utils, Cabana. Fuzzing left out on purpose.
- **Send tab (0.73, 0.74):** Flip removed in 0.74; Find's Send buttons use the whole frame the car sent after each
  button (`Candidate.frames`). `encode` keeps the frame's length; whole frames are saved in `filesDir/can_frames.csv`
  (not in Save CSV).
  The open tab and the frame being made live in `CanController`: upright and sideways are different layouts, so
  `rememberSaveable` lost them when the phone was turned.
- **Other sends have done nothing visible.** 0x360, 0x281 and 0x282 were sent (up to 5 frames, 100 ms apart) with no visible
  effect; the "then changed" bytes looked like background noise. The dash security (car and padlock) light was on
  around then and cleared with an ignition off/on; whether sending caused it is unknown. The brake bits are status
  only, so sending them isn't expected to light the lamps. The 0x282 indicator test (16:14) was sent with both indicators off
  (byte 5 = 81; left on is 91), so it tested nothing: repeat it with 0.70. 0x281 with A/C on (byte 1 = 10) ×20 did nothing.
- `can/CanCodes.kt`: `CanCode` is a DBC-style signal (Intel `@1` / Motorola `@0`, start bit as in DBC),
  `raw/value/text/encode`. Saved as CSV (`CanCodesCsv`) in `filesDir/can_codes.csv`; Save/Load CSV for
  sharing.
- `can/KnownCan.kt`: known messages, unchecked except those with `checked = true` (see above):
  - comma.ai opendbc (MIT), `dbc/generator/subaru/_subaru_preglobal_2015.dbc` (imported by its 2015 Outback
    and 2017 Forester files): 0x002, 0x0D0-0x0D4, 0x140, 0x141, 0x144, 0x148, 0x152, 0x282, 0x360, 0x374,
    0x3D1. Fetched 2026-12-19. The EyeSight/LKAS ones (0x160-0x167, 0x25C, 0x370/371) are left out.
  - 2016 WRX capture (github.com/afreiday/2016-wrx-can-ids, also amilanir; no licence, facts only):
    0x375 door locks and doors, 0x281 climate (fan, air to, defrost, auto, A/C, rear demister, recirculate,
    temperature raw), 0x152 handbrake. Left out where the capture contradicts itself: 0x6D1 odometer
    formula, 0x282 seatbelt values, 0x152 turn signals, 0x140 pedal bytes, the 0x281 LOW/HIGH temperatures.
  - The RomRaider forum threads on 2008 STI / 2012 WRX CAN IDs (0x513 wheel speeds; 0x514, 0x600, 0x620)
    couldn't be read (403).
- `can/CanBus.kt`: `CanLive` (rows, rates, when each byte changed); `CanFinder` (quiet phase marks noisy
  bits; act phase keeps each ID's changes; `results()` scores bits by marks with a change within
  −1.5/+2.5 s, consistency of the value 2.5 s after each label's marks, and changes away from marks);
  `CanSend` limits (10 s a hold, 50-2000 ms, 7DF-7EF and 18DAxxxx blocked, refused if 0x140 rpm > 0, needs the
  parked tick) and `changedAfter` (bytes of other IDs that changed after sending but hadn't in the 1 s before).
- Hold to send: `awaitEachGesture` on a `pointerInput(Unit)`, with an `AtomicBoolean` the send loop checks. Until 0.69 the
  gesture was keyed on `sending`, so it restarted when sending began and letting go never stopped the send; it also ended at
  the Frames count. It takes every move, so the page can't scroll or swipe away mid-hold. Tested on the emulator with a fake
  cable (scratch copy).
- Sent frames are confirmed by the cable's loopback echo (`ats5 3 1`, packet type 0x20) or TX-done (0x10). That the real
  cable echoes raw CAN is **not checked yet**; "no confirmation" may only mean it doesn't.
- **Controlling the A/C from the phone (looked into 2026-12-19): no known CAN command.** Subaru's training booklet
  (Module 602, June 2013, static.nhtsa.gov/odi/tsbs/2013/MC-10065771-3639.pdf, pp. 10-11) puts the auto A/C unit and the
  combination meter on a separate 125 kbit/s body bus, with the body unit (BIU) as gateway to the 500 kbit/s bus we are on.
  Its low-speed wiring diagram for the **2012 WRX-STI** (p. 23) shows exactly that: BIU, meter, auto A/C control panel
  (i88, pins 19 LgR and 20 P) and audio (i85, pins A11 LgR and A12 P). So 0x281 and 0x282 here are probably copies the
  BIU passes on, which fits sends of them doing nothing. ae64.com/20-pin-pinout.htm says the 2008 Impreza radio plug carries that body
  bus. Its levels are the fault-tolerant 0-5 V kind (p. 22), so the OpenPort and common CAN boards don't fit it.
  No A/C command was found for it. Surest route: a small board (e.g. ESP32) pressing the panel's button contacts,
  with 0x281 to show the result. Don't fake the compressor request to the ECU: it would bypass the A/C unit's protection.
- Possible next steps: the body unit's diagnostic "active tests" (door locks, lights) as the dealer tool
  does them, once its address is known; graphing a code over time.

## K-line cable (`transport/SerialKLineLink.kt`, 0.76)

Asked for on 2026-12-29: the user's cable is a red "VAG 409.1 KKL" from AliExpress, sold as FTDI FT232RL + 9241A.
**Works in the car** (user, 2026-12-29 16:18, 0.76): cable "FTDI FT232R USB UART", ECU id read, 168 of 621 parameters,
fast poll at 13.7 samples/s, logging, with the Innovate wideband (Prolific) on the same USB hub; the right adapter was
picked for each. DTR on / RTS off is fine on this cable. Other chips (CH340 etc.) are untested.

- `LinkKind.SERIAL_KLINE`: the same `SsmKLine` protocol as the OpenPort's K-line, over a plain serial port at 4800 8N1.
  Codes, learning values, scan and fast poll come with it. CAN, the CAN bus page and flashing still need the OpenPort.
- **Echo:** the K-line returns everything sent. `KLineFrames` (now shared with `OpenPort2KLineLink`) skips it by its
  addresses. No echo at all means no power, no K-line or the wrong adapter, so that has its own message.
- **Reading:** one thread with 250 ms reads, as Android can lose bytes when short USB reads time out. `close()` waits for it.
  FTDI latency timer 4 ms, DTR on, RTS off (RTS drives the L-line on some cables; a guess, look here first if a cable
  gives no echo). Timeouts allow for the time a request takes on the wire (127 bytes = 265 ms).
- **On opening** it listens for 150 ms and sends the 20-byte break if an ECU left in fast poll is still streaming.
- **Which adapter:** `SerialKLineLink.pick`: the one chosen (prefs `kLineAdapter`, vendor:product id), else the first
  FTDI one no turned-on plugin was given, else any. Plugins never get the K-line cable while it's in use
  (`ExternalSensors.findAdapters`). When reopening after ignition off, only the same kind of adapter is accepted.
- With an OpenPort connection chosen and no OpenPort, the error names any serial adapter and says what to choose.

## External sensors (Plugins)

RomRaider's Plugins menu, ported in V1.3.6. Formats come from RomRaider's `com.romraider.logger.external.*` sources.

- **Hardware (tested by the user on 2026-12-05):** phone → USB-C hub → OpenPort 2.0 and a USB-to-serial
  adapter together. The user's adapter is a Prolific PL2303 (COM5 on Windows), wired to an Innovate LC-1.
  With both on the hub, the OpenPort read learning values while a serial-terminal app showed the LC-1's bytes.
- **Serial driver:** `com.github.mik3y:usb-serial-for-android:3.8.1` (MIT, from JitPack; the repository is
  limited to that group in `settings.gradle.kts`). It handles Prolific, FTDI, CH340, CP210x and CDC.
  `transport/UsbSerial.kt` lists the adapters, leaving out the OpenPort (0403:CC4D), and opens them at 8N1.
- **Decoders:** `logger/external/ExternalPlugins.kt` has the 14 plugins in RomRaider's menu order, each
  with its baud, sensors and a decoder (`push` a byte, maybe get a reply to send; `idle` after 1 s of
  silence; `opening`/`closing` commands). Most only listen. NAW asks with 0x07; Ecotrons sends
  CONNECT/START/STOP; TXS sends the logger number. Phidget is listed but can't be turned on (native
  library, no Android build). The LM-2 MTS plugin isn't in RomRaider's menu, so it's left out.
- **Innovate (LC-1):** MTS at 19200. Header `b0&0xB2==0xB2`, `b1&0x80`; status `(b0>>2)&7`: 0 is a
  reading, 4 warming up (nothing shown), 6 an error (shown as minus the code).
  `AFR = (lambda+500)·AF/10000`, capped at 20.33. Statuses 1 (O2 % in free air), 2 (free-air
  calibration running), 3 (needs free-air calibration) and 5 (heater calibration) are shown under the
  plugin, not as values.
- **Parameters:** each sensor is a `LoggerParam.External` (id `X_<PLUGIN>_<KEY>`, category "External
  sensors"), added to the protocol's params by `LoggerEngine`. They're always in the supported and
  known sets, so "Only this ECU's parameters" and Scan ECU don't hide them.
- **Running (`ui/ExternalSensors.kt`):** plugins that are turned on (prefs `extPlugins`, adapter choice
  `extPort_<id>`) start when the ECU connects and stop on disconnect. Each runs on its own IO coroutine
  and retries every 3 s. A plugin uses its chosen adapter or the first free one. Values older than 2 s
  show as "—". The poll loop merges `external.readings` with the ECU's, so gauges, graphs, alarms and the
  CSV get them. When only external sensors are ticked, it publishes every 50 ms.
- **Demo:** the emulator has no USB serial, so the demo copy swaps `ExternalSensors.findAdapters` for
  `FakeSerial` (a fake Prolific adapter sending Innovate packets). Never in the real source.
- **Not tested on real hardware:** every plugin except Innovate. Plugin choices aren't saved in profiles.

## ROM editor (`core/rom`, `ui/RomController.kt`, `ui/RomScreens.kt`)

- **Definitions (RomRaider):** from the same ECU definition the learning view uses
  (bundled `ecu_defs_combined.xml` or the imported one). `RomDefinitionParser.forImage` reads the
  file twice: once for every `<romid>`, to find the ROM whose `internalidstring` is at its
  `internalidaddress` in the image, then for the tables of that ROM and its `base` chain only. Tables
  are merged base first, attribute by attribute; axes merge by `type`. AZ1N100M → 32BITBASE_AZ1N100M
  gives 321 tables (58 3D, 153 2D, 110 switches). The user's own `RR_AZ1N100M.xml` gives the same 321
  and no MerpMod tables; those are only in EcuFlash's metadata.
- **EcuFlash definitions (`core/rom/EcuFlashDefinition.kt`):** the user picks several files at once
  (persisted URIs in pref `ecuFlashDefs`). The ROM is matched by `<romid>`. Its `<include>`s are found by
  xmlid among the picked files, deepest first, and a missing one is named in the error. Scalings are shared
  by name; ROM files match child axes by name (then type, then position); `bloblist` scalings become
  switches. Formats are printf-style (`%.2f`, `%02x`), handled in `RomScaling`. EcuFlash axes have no
  logger id, so `AXIS_PARAMS` maps axis names to the parameter RomRaider's defs use most for that name
  (Engine Speed P8, Engine Load E32, Coolant Temperature P2, ...). If the ROM isn't in the picked files,
  the RomRaider definition is used and the card says so.
- **AZ1N100M from EcuFlash's metadata:** AZ1N100M.xml + 32BITBASE.xml give 320 tables (EcuFlash says 325:
  four trouble codes and "Minimum IPW" are only in the ROM's file, with no base description). Every switch
  matches a state; the maps match EcuFlash. **MerpMod:** 32BITBASE.xml describes the MerpMod tables, but
  AZ1N100M.xml gives none of them an address, so EcuFlash shows those categories empty too. They appear
  only for a MerpMod-patched ROM, whose patcher supplies its own XML.
- **Byte order:** everything is read big-endian. RomRaider's 32-bit defs mark float axes
  `endian="little"`, but the values in AZ1N100M are big-endian (checked against EcuFlash).
- **Layout:** 3D data is row by row (rpm rows, load fastest) unless `swapxy`. A 2D table runs along
  its one axis and is shown as a single row. Static axes use their `<data>` labels.
- **Files:** `.bin` as is; Intel HEX if the file starts with `:` and is text (a binary renamed `.hex`
  is read as binary). It's saved in the format it came in.
- **Checksums:** Subaru's table, 0x480 bytes before the end (0xFFB80 on 1 MB ROMs): up to 17 entries of
  start, end (inclusive), checksum; the words in the range plus the checksum add up to 0x5AA5A55A.
  AZ1N100M has 11 ranges. Save as… fixes them all. Checked: an edited save differed from the
  original only in the cell and checksum entry 0, and every checksum was valid.
- **Editing:** values go through `to_byte`, rounded and clamped to the storage type. `bump` moves at
  least one stored step, so +0.2° on a 0.35° map still moves. The original bytes are kept for change
  marks and Undo.
- **Live trace:** an axis's `logparam` names the logger parameter (E32 load, P8 rpm, ...); aliases
  map E32 to P200. Readings are converted to the axis's units where it knows how (°F/°C and
  pressures). `axisPosition` gives a fractional index, clamped at the ends. The recorded trace counts
  readings per nearest cell in the controller, so it keeps recording on other tabs.
- **Map units (0.52, 2026-12-13, user's request; `core/rom/MapUnits.kt`):** °C/°F, bar/kPa/psi and
  km/h/mph, one choice per kind for every map, saved as `romUnits`. Not chosen = as the definition has
  it, which is the default. `RomTable.inUnits` gives a copy of the table whose `RomScaling`s convert
  after `expression` and before `to_byte`, so cells, axes, steps, Set…, the trace and its picture all
  follow and the stored bytes don't change. A units text counts only if the unit is at its end or in
  the last brackets: "Target Boost (psia) Compensation (%)" and "Atmospheric Pressure (psi) Multiplier"
  aren't converted. Every temperature in the bundled definitions is an absolute one; a temperature
  *difference* would be converted wrongly. Checked on AZ1N100M: 80 tables have such units, and 327
  cells read in metric and written back keep their values. This also fixed the live position on axes
  named like "Coolant Temp (Degrees F)" when the logger reads °C: it wasn't converted before.
- **Map graphs (0.52, 2026-12-13, user's request; `ui/MapGraph.kt`):** Graph/Table on an open map
  (`RomController.graph`, kept between maps, not saved). 2D: a line. 3D: a surface on a Canvas
  (orthographic, cells drawn far to near), in the table's heat colours. Breakpoints are spaced by value
  when the axis goes steadily one way, else evenly (`GraphMath.positions`). Tapping a point selects the
  same cell as in the table, so editing works. The live position is drawn in cyan. Checked on the
  emulator with AZ1N100M, upright and sideways; **the live position on a graph isn't tried in the car**.
  Since 0.57 (user's request, chosen from two mockups) the graphs show the recorded trace as the table does:
  cells are the surface's corners, so a visited one lights the quarter of each patch that meets it, with a white
  line between visited and not; the rest is dimmed. On a line, visited points get a white ring. Time spent isn't
  shown on the graphs, and Save image is still the table.
- **UI:** an open table fills the Diagnostics tab, so the tab bar and insets stay right (a full-screen
  dialog drew under the navigation bar). The open table is kept in `RomController.openTable`.
- **Not done:** see the end of this file.

## Flashing (`flash/`, `ui/FlashController.kt`, `ui/FlashScreen.kt`)

- **History:** built as RR Logger V2 on branch `v2-flash` (from V1.4.4, b9c2ebf, 2026-12-09;
  2.0.0-beta1, id `dev.rrlogger.v2`). That work, commit cf03131, is what ZZubiRomer 0.50 starts from.
- **What it is:** a port of FastECU's "subarucan" method
  ([FastECU 2b78301](https://github.com/miikasyvanen/FastECU/tree/2b7830156de3ada116583f83a5ecee87c9a06c5c),
  `flash_ecu_subaru_denso_sh7058_can.cpp`) for SH7058 CAN ECUs, using the existing OpenPort code.
  Background and the protocol tables: `docs/flashing-feasibility.md`.
- **State:** Compare and Test write are on. Real write is built but behind the "Bench testing" switch
  (off every time the page opens, a checkbox, then WRITE typed) until the bench tests in MANUAL.md
  ("Bench tests before real writes") pass. Everything has only run against `SimulatedEcu` (unit tests,
  and the emulator with a scratch copy that swapped in the simulator; no demo code is in the source).
- **Files:** `SubaruCrypto.kt` (seed/key, payload cipher, kernel prep, CRC32), `Sh7058.kt` (the
  16-block table; `eraseAddress()` refuses FB01–FB08 and anything not in the table), `Kernel.kt`
  (kernel frames, `Recovery` flush frames), `FlashLink.kt` (OpenPort ISO15765 on 7E0/7E8, battery via
  `atr 16`, raw CAN frames), `FlashJournal.kt`, `Flasher.kt` (the whole sequence). Kernel:
  `assets/flash/ssmk_can_tp_sh7058.bin` + `KERNEL-SOURCE.txt`; the app checks its SHA-256 before upload.
- **Kernel not rebuilt:** no sh-elf-gcc on this PC, so it's the prebuilt from FastECU-kernels 686043e
  (identical to FastECU's copy). Rebuilding and comparing is a to-do. EcuFlash's kernel isn't used.
- **CRC32 correction:** the kernel's CRC32 is reflected with polynomial **0x5AA5A55A**, not the zip
  polynomial the feasibility doc first said ("123456789" → 80C032AB). Golden values for the seed/key,
  cipher and CRC were made from a line-by-line C# copy of FastECU's C and are in `FlashCryptoTest`.
- **Differences from FastECU:** kernel ID sent as one 5-byte frame; no empty trailing `B6` chunk after
  the kernel upload; ECU restart with the kernel's `FF C8` reset after the final verify (FastECU never
  resets, it tells you to switch the ignition off); on resume of a compare or test write the app sends
  `21` again so the flash stays locked; nothing is restarted while a block reads blank.
- **Kernel quirks found in its source:** an erase address that isn't an exact block start erases
  block 0 (FB01), so `Sh7058.eraseAddress()` only takes table entries. Its ISO-TP receive waits forever
  for the rest of a cut-off multi-frame message, so after a drop it must be fed.
- **Resume:** each run starts with a kernel ID request. If the kernel answers, it skips login. If not,
  it flushes: the journal (`files/flash-journal.txt`, written with fsync + rename) saves each erase and
  commit before it's sent, and the flush sends that message's own remaining frames over raw CAN. With
  no saved message it sends 80 filler frames that complete any half message as an erase/commit at
  0x0E0000 (FB16, which a write can rewrite) or a CRC; blank filler would complete an erase at 0 = FB01.
  In compare/test sessions the flash is locked, so nothing is written either way. Then it compares and
  rewrites only blocks that differ. Up to 5 reconnects × 3 resumes. A session left "erasing" without a
  verified write blocks the reset and shows "LEAVE THE IGNITION ON".
- **Tests:** `app/src/test/java/dev/zzubiromer/flash/` (49 tests, 10 of them for reading): crypto golden values, the block
  table, kernel frames, and 25 Flasher scenarios against `SimulatedEcu` (the erase bug, the receive
  hang, AND-only flash, stuck blocks, drops before/after/mid message, power loss, unplugged cable,
  low battery, wrong ECU, forgetful journal).
- **Read ROM from ECU (0.53, 2026-12-13, user's request; `Flasher.read`, `ui/ReadRomScreen.kt`):** login and
  kernel upload as for Compare, then the kernel's command **03** (`cmd_read_area`, checked in its source:
  4-byte address, 2-byte length; reply `43` + data), 0x400 bytes at a time like FastECU's `read_mem`. It never
  sends `20`, `22`, `24` or `25`.
  - Each block is checked against the kernel's CRC (FastECU doesn't) and read again if it's wrong, 3 tries;
    a ROM that isn't fully checked is never returned or saved. Pages already read are kept over a drop.
  - No ROM to compare ids with, so the CAL ID is looked up in the ECU definition (imported, else built-in):
    memmodel SH7058 and flashmethod subarucan goes ahead (`Flasher.ecuType`), another type is always refused.
  - **Read anyway (0.54, user's request, as EcuFlash needs no definition to read):** a CAL ID that isn't listed stops
    before the login with `Failed.unlisted` (its CAL ID and ECU ID). The page offers **Read anyway…** with a
    checkbox, and that yes only counts for the same two ids. An ECU that gives neither id isn't offered it.
  - Refused while the journal holds an unfinished write. If another tool's kernel is running and a block is
    blank, the ROM is read but the ECU isn't restarted.
  - Saved by `FlashController` before the run is shown as finished. `FlashProgress` is shared by both pages.
  - **Works in the car since 0.62** (below). Before that only against `SimulatedEcu` (10 tests, and on the emulator: the saved file was byte-identical to the
    simulated AZ1N100M). First try on the car: compare the file with EcuFlash's, and note how long it takes.
- **First session in the car (0.54, 2026-12-13 18:30, 2014 STI, S25+):**
  - **Works on the real ECU:** `atr 16`, the ids, login, kernel upload and start, all 16 block CRCs (login to
    last CRC about 2 s). The user reports Compare passed too.
  - **Test write was not really tested:** the ROM was the one in the ECU, so there was nothing to send. The locked
    erase, transfers and commits haven't run on a real ECU. Reading the ROM hasn't been tried either.
  - **No reset reply:** the kernel queues the reply and resets at once (`die()`), so it can be lost. 0.55 asks the
    ECU for its CAL ID instead, up to 6 times, half a second apart. **Not confirmed in the car yet.**
  - **Centre diff lights flashed** on the first start, gone after ignition off/on. Probably the DCCD unit noting
    the ECU's missing CAN messages. The app now says to switch off for 10 s after every run.
  - **Cable lost when the phone was locked** (18:34:01, just after the login): the phone no longer saw the
    cable, it came back in about 4 s, then didn't answer `ati` until 18:37:21, also after replugging. Why it dropped
    isn't known. Two faults found and fixed in 0.55: flashing had no foreground service (the logger has), and a
    failed open left the USB connection and its reader thread open, which could take the next try's answers
    (`OpenPortFlashLink.open/close`, `flashLinkClosesTheCableAfterAFailedOpen`). **Whether that cures it isn't proven.**
  - **Battery:** 12.70 V to 12.46 V in 7 minutes with the ignition on; refused under 12.5 V. The message rounded
    12.48 up to "12.5", now two decimals.
  - Live trace on a 3D graph works in the car. Save image saves the table view, as from the table.
- **Second session in the car (0.61, 2026-12-14 20:01, no charger, 11.87 to 12.37 V):**
  - **Compare passed** with a changed ROM: FB10, FB15 and FB16 differ. **Test write passed** on those three: locked erase, transfers,
    buffer checks, and every block's CRC unchanged afterwards. The restart check (0.55) also works on the real ECU.
  - **Read ROM failed** on the first page, 3 of 3 tries, twice: 1080 bytes for 1024. The OpenPort sends a long reply in
    several packets and repeats the 4-byte CAN id in each; only the first was dropped (14 x 4 = 56 extra). FastECU's
    J2534_linux.cpp drops them all. **Fixed in 0.62** in `OpenPort2CanLink.exchange` (`longCanReplyLosesTheRepeatedIds`);
    short replies, so compare and test write, were never affected. A logger reply over CAN long enough to be split
    would have been too. A wrong page now logs the packet sizes. **Proven in the car, next line.**
  - Live trace on the 3D graph and the enlarged gauges work with live data.
- **Third session in the car (0.62, 2026-12-14 21:20):** **the whole ROM was read** and saved, every block's CRC right first time,
  in under about a minute (start to the next run: 64 s). **Compare with the saved file: all 16 blocks the same.** The first read
  began with two rounds of filler frames because the 0.61 reads had left a session in the journal: harmless, the login followed.
  Starts at 12.05 and 12.16 V were refused, as they should be. Not compared with a file read by EcuFlash.
- **Battery limits (0.56, user's decision 2026-12-13):** a read, compare or test write starts from 12.2 V
  (`MIN_READ_VOLTS`), a write from 12.5 V (`MIN_START_VOLTS`); no block starts below 12.0 V.
- **Results under their step (0.56, user's request):** `FlashResult(fc, mode)` sits under each step's card and
  scrolls into view when a run starts, when its blocks appear and when it ends; `FlashLog` stays lower down.
- **Bench to-do (before real writes go on):** see MANUAL.md. In short: `atr 16` format and long
  `att` writes on the real cable; the raw-CAN flush on a hung kernel (cable pulled mid-`22`, mid-erase,
  mid-commit); the `FF C8` reset; power cut mid-write then login without IDs; the bootloader's `B6` and
  `31` replies and timing; the `10 03`/`10 43` session; a full write and verify on a spare ECU; test
  write on the bench then the car; erase/commit timeouts; the battery limits; wake lock and screen;
  rebuilding the kernel.

## Rename to ZZubiRomer (0.50, 2026-12-10)

- **Why:** RomRaider asked that their artwork not be used, and the user chose a name of its own:
  **ZZubiRomer**, with version numbering restarted at **0.50** (versionCode 50).
- **What:** RR Logger V2 (commit cf03131 on `v2-flash`) was copied without its git history into a
  new folder, `ZZubiRomer`, for a new GitHub repository. The old `RRLogger` folder and repository
  are left as they were (the user plans to delete the old repository).
- Package and application id `dev.rrlogger` → `dev.zzubiromer` (folders too), app class
  `ZZubiRomerApp`, theme `ZZubiRomerTheme` / `Theme.ZZubiRomer`, prefs file `zzubiromer`, Gradle
  project `ZZubiRomer`. No `.v2` suffix: it's one app now, and installs as a new app next to RR Logger.
- Saved files go to `Download/ZZubiRomer` (performance files `zzubiromerSlip_`, `zzubiromerDyno_`,
  `zzubiromerPull_`). Log, trouble-code and learning-value files are `zzubiromerLog_`, `zzubiromerDTC_` and `zzubiromerLTV_` since 0.63 (user's request; they were RomRaider's `romraiderlog_`,
  `romraiderDTC_` and `romraiderLTV_` before; the log's columns are still RomRaider's format). ROMs read from the ECU go to `Download/ZZubiRomer/Rom Tunes` (`FlashController.ROM_FOLDER`).
- Profiles: header `ZZubiRomer profile 1`, extension `.zzprofile`. RR Logger profiles
  (`RRLogger profile 1`, `.rrprofile`) still open with **Browse**; `ProfileTest` covers it.
- Artwork: see "Look". The default skin is labelled "Default" instead of "Default (RomRaider)".
- **Manual screenshots:** all current since 2026-12-16 (see "Manual" above).

## Licence and sharing

- **GitHub:** RR Logger was a private repository (started 2026-11-29). ZZubiRomer starts a new
  repository with fresh history (no old commits, so no old author email or RomRaider artwork in it),
  created and published by the user with GitHub Desktop. `.gitignore` leaves out the APK (`dist/`),
  signing keys, car logs and `local.properties`. Published by the user on 2026-12-11. Still to do: check the Subaru skins carry no Subaru badge artwork.

- GPL v3 since 2026-12-09 (user's decision), before that GPL v2. The port is derived from RomRaider
  and bundles its definition files; RomRaider is "GPL v2 or any later version", which allows taking
  up v3. The reason was to allow FastECU-derived flashing code later (FastECU and its kernels are
  GPL v3; see `docs/flashing-feasibility.md`). `LICENSE` is the FSF's verbatim GPL v3 text
  (SHA-256 8CEB4B9E…B903). RomRaider's credits stay in the README and source headers; the bundled
  usb-serial-for-android library is MIT, which is compatible. Versions up to 1.4.4 went out as v2.
  Anyone given the APK is entitled to the source.
- The CAN bus page's known codes use comma.ai opendbc's Subaru definitions (MIT licence, compatible with the
  GPL) and facts from a 2016 WRX capture (no licence given; only the IDs and bit meanings are used, credited).
- The RomRaider project asked that their artwork not be used (2026-12-10), so none of it is in
  ZZubiRomer. Their definition files and the port's code stay, credited, under the GPL.

## Not done / next steps

- **Left out for now (user's decision):** TCU logging, and a wideband through the OpenPort's own
  2.5 mm jack (the Plugins use a separate USB-to-serial adapter instead).
- Other RomRaider logger features not ported: the OBD/NCS/DS2 protocols, and Bluetooth
  ELM327/OBDLink adapters.
- **Phase 2 (Bluetooth ELM327): dropped** (user's decision, 2026-11-30). It can't match the OpenPort's
  logging: Extended parameters and learning values are unlikely over it, and it's slower.
- **Dropped (user's decision, 2026-11-29):** Android Auto (Google blocks sideloaded Car App Library
  apps in real cars); reopened 2026-12-31, see "Android Auto deck" under Building. The ROM editor was dropped then too, but was added in V1.4.0 at the user's request.
- **ROM editor, not done:** flashing the car from the phone (it is behind a bench-testing switch
  until bench tests pass; see "Flashing"), editing axes,
  BitwiseSwitch tables, and a trace that averages a logged value (such as AFR) per cell.
- **Head unit:** Pioneer DMH-Z5350BT, wired Android Auto only (the user has a wireless adapter, which leaves the phone's USB port free). The deck build runs on it when parked; no way found to
  use its USB port for the OpenPort. No HDMI; the AV input shows video only when parked with the
  handbrake on (manual p. 60). An Android tablet is the suggestion if a bigger screen is wanted.
- **iPhone port:** dropped (user's decision); iOS apps can't use the OpenPort over USB.
