# ZZubiRomer user manual

ZZubiRomer shows and records live data from a Subaru's engine computer (ECU) on an Android phone,
using a Tactrix OpenPort 2.0 cable. It began as an unofficial port of the RomRaider logger and adds a ROM editor and ECU flashing.

It has been tested on one car: a 2014 EDM Impreza STI with a Samsung S25+. Other Subarus may work
but haven't been tried. The screenshots were taken on that phone, most of them in the car.

## Contents

1. [Safety](#1-safety)
2. [What you need](#2-what-you-need)
3. [Install](#3-install)
4. [Quick start](#4-quick-start)
5. [Connect page](#5-connect-page)
6. [Parameters page](#6-parameters-page)
7. [Dashboard page](#7-dashboard-page)
8. [Alarms and warnings](#8-alarms-and-warnings)
9. [Live graphs](#9-live-graphs)
10. [Recording](#10-recording)
11. [Performance page](#11-performance-page)
12. [Diagnostics page](#12-diagnostics-page)
13. [Logs page](#13-logs-page)
14. [CAN bus page](#14-can-bus-page)
15. [Saved files](#15-saved-files)
16. [Skins](#16-skins)
17. [Troubleshooting](#17-troubleshooting)
18. [Glossary](#18-glossary)

## 1. Safety

- **Don't operate the phone while driving.** Set everything up while parked, mount the phone, and
  let it record. Alarms are there so you don't have to watch the screen.
- Logging only reads from the ECU. The one feature that changes it is **Clear codes**, which
  resets the ECU. See [Clear codes](#clear-codes). ZZubiRomer can also read the ROM out of the ECU, and compare and test-write a
  ROM; real writes are for bench testing only. See [Flash (beta)](#flash-beta).
- Alarms and warnings are an aid, not engine protection. They can be late, or missed if the
  connection drops.
- The app comes with no warranty. Have a qualified tuner interpret anything that worries you.

## 2. What you need

- A phone with **Android 10 or newer** that supports USB OTG (USB host)
- A **Tactrix OpenPort 2.0**, for everything in this manual. Bluetooth adapters aren't supported.
- Or, for logging, trouble codes and learning values only, a **USB K-line cable** such as a VAG KKL 409.1
  (since 0.76). See [K-line cable](#k-line-cable).
- A **USB data cable** from the phone to the OpenPort, or an OTG adapter with the OpenPort's own
  cable. Charge-only cables don't work.
- The OpenPort's **micro-SD card taken out**
- Optional, for a wideband or gauge (see [Plugins](#plugins)): a **USB-to-serial adapter** and a
  **USB-C hub** (data, not charge-only) so the OpenPort and the adapter plug in together

## 3. Install

1. Copy the newest `ZZubiRomerV<version>.apk` (the number is its version) to the phone and open it.
2. If Android asks, allow installing apps from that source, then press **Install**.
3. Open the app. Allow notifications: the notification shows that logging is running and has a
   **Disconnect** button.

The logger and ECU definitions are already inside the app, so there's nothing else to load.

**Updating:** install the new APK over the old one. Your settings are kept. If Android refuses, the
APK was signed on a different computer. You'd have to uninstall first, which loses your settings but
not the saved logs.

**Coming from RR Logger:** ZZubiRomer is the same app under a new name, so it installs as a new app
next to RR Logger and starts with default settings. Load your old profile with **Profile → Browse**
(see [Profile](#profile)), then uninstall RR Logger when you're happy. Old logs stay in
`Download/RRLogger`; new ones go to `Download/ZZubiRomer`.

## 4. Quick start

1. Plug the OpenPort into the car's OBD port and the phone. Turn the **ignition on** (the engine can
   be off or running).
2. On **Connect**, choose a connection and press **Connect**. Allow USB access when asked. The
   status at the top changes to **Connected**.
3. On **Parameters**, tick what you want to see.
4. On **Dashboard**, watch the values. Press **Record** to save them and **Stop** to finish.
5. Find the log in the phone's `Download/ZZubiRomer` folder.
6. When you're done, press **Disconnect** on the Connect page before unplugging the cable.

**Moving around:** tap **⋮** for the app's pages: **Connect**, **Parameters**, **Dashboard**, **Performance**,
**Diagnostics**, **Logs** and **CAN bus**. **Skins** is below them. Or **swipe left or right** to go to the next or previous page. With the
phone upright, the page's icon and name are under the logo. Swiping doesn't change the page while a ROM map,
**Flash…** or **Read from ECU…** is open, or when you drag on a graph.

<img src="docs/images/menu.jpg" width="280" alt="The menu open, with the pages and Skins">

## 5. Connect page

<img src="docs/images/connect.jpg" width="280" alt="Connect page">

### Connection

| Option | What it reads | Speed | Use it when |
|---|---|---|---|
| **OpenPort 2.0 – K-line** | Standard and Extended | Slowest | The car doesn't support the others, or as a fallback |
| **OpenPort 2.0 – CAN** | Standard. The ECU may refuse Extended ones, unless its ROM is patched for CAN logging. | Fast | You don't need Extended parameters, or your ROM is patched |
| **OpenPort 2.0 – CAN + K-line** | Standard over CAN and Extended over K-line | Fast; Extended values update less often | The car supports both |
| **K-line cable (VAG KKL 409.1)** | Standard and Extended | Slowest | You have a K-line cable instead of an OpenPort |

As a guide, most Subarus before about 2008 need **K-line**. On the test car, CAN reads no Extended
parameters and **CAN + K-line** is the best choice, at about 80 rows a second with 13 parameters. If
K-line can't be opened in that mode, the app carries on over CAN alone.

Change the connection while disconnected.

### K-line cable

A cheap USB cable with a K-line chip, sold as **VAG KKL 409.1**, can be used instead of an OpenPort. Plug it into the
OBD port and the phone (with an OTG adapter), turn the ignition on, choose **K-line cable (VAG KKL 409.1)** and press **Connect**.

> **Tested with one cable:** a VAG KKL 409.1 with an FTDI FT232R chip, on a 2014 EDM STI, on a USB hub together with an
> Innovate wideband. These cables vary: some have a copied or different USB chip, so another one may not work.

- **Works with it:** the dashboard, logging, trouble codes, learning values, Performance and the ROM editor's live trace.
- **Needs an OpenPort:** the CAN connections, the CAN bus page, and reading, comparing or flashing the ROM.
- **With a wideband adapter plugged in too**, the app takes the FTDI adapter that no plugin has been given as the
  K-line cable. If it picks the wrong one, choose it under **Cable**, which shows below this option when there's more
  than one adapter.

### Fast poll

The ECU streams values instead of being asked each time, for about twice the speed on K-line. Leave
it on. It isn't used on CAN, or when you select too many parameters for one K-line request (about 40
bytes' worth).

### Continue log after ignition off

Decides what happens to a recording when the car is switched off. See
[Switching the car off](#switching-the-car-off).

### Rear defogger starts the log

Lets you start and stop recording from the driver's seat with the rear defogger button, as in
RomRaider. See [Recording with the rear defogger](#recording-with-the-rear-defogger).

### Connecting

- **Connect**, at the top right, opens the cable and the ECU. If it fails, the reason is shown and the button becomes
  **Retry**.
- Once connected, the ECU ID is shown with a **Disconnect** button.
- Logging carries on with the screen off or another app open. The notification shows the speed and
  the rows recorded.

### Plugins

<img src="docs/images/plugins.jpg" width="280" alt="Plugins card with the list open">

Wideband controllers and gauges, read alongside the ECU, as in RomRaider's **Plugins** menu. They
connect through a USB-to-serial adapter (Prolific, FTDI, CH340, CP210x), not through the OpenPort.

**Setting up (for example an Innovate LC-1):**
1. Plug a USB-C hub into the phone. Plug the OpenPort and the USB-to-serial adapter into the hub.
2. Connect the LC-1's serial cable to the adapter.
3. On **Connect**, under **Plugins**, check the adapter is listed (press **Refresh** if you plugged it
   in after opening the app). Press **Choose…** and turn on **Innovate Wideband AFR**.
4. Press **Connect**. Allow USB access for the adapter when asked. Tick the box to always open ZZubiRomer
   for it, if there is one, and Android stops asking each time (since 0.77). The plugin's line says
   **Reading from …** once values arrive.
5. On **Parameters**, tick its sensor under **External sensors**.

- Plugins run only while the app is connected to the ECU.
- **Choose…** lists every plugin; **Hide list** shows only those turned on.
- With more than one adapter plugged in, pick which one each plugin uses from the menu under it.
- **Phidget InterfaceKit** can't be turned on: it needs Phidget's own driver, which has no Android
  version.
- Only the Innovate plugin has been tried with real hardware. Plugins aren't saved in profiles.

What the line under a plugin means:

| Message | Meaning |
|---|---|
| Starts when you connect | It's on; it'll start with the ECU connection |
| Reading from … | Values are arriving |
| Data is coming, but no readings yet (warming up?) | The device is sending, but no usable value yet. The LC-1 does this while its sensor heats up. |
| The device says: … | The controller is sending, but not a reading: warming up, in free air, needing a free-air calibration, or an error code. The Log has the details. |
| Nothing from the device on … | The adapter is open but nothing arrives: check the wiring and that the device is powered |
| No USB-to-serial adapter found | Check the hub and adapter, then press Refresh |

### Profile

<img src="docs/images/profile.jpg" width="280" alt="Profile card">

A profile keeps everything you've set up: the connection options, the selected parameters and their
order and units, alarms, redlines, dial scales and the look. It doesn't include the definition files.

- **Save** asks for a name and writes it to `Download/ZZubiRomer/profiles`. Saving under a name that
  exists replaces it.
- **Load** lists the profiles saved on this phone. **Browse** opens one from anywhere else, such as a
  profile someone sent you, or one from before the app was reinstalled. Profiles saved by RR Logger,
  this app's old name (`.rrprofile` files in `Download/RRLogger/profiles`), open with **Browse** too.
  Loading replaces your current
  settings. Disconnect first.

The name shown is the profile last saved or loaded. Changes you make afterwards aren't in it until you
save again.

### Logger definition

The list of parameters and trouble codes the app knows. **Default** is RomRaider's
`logger_STD_EN_v370.xml`. **+ Logger file** loads another `logger_*.xml` from the phone. Both are
available only while disconnected.

### Log

The last messages, newest at the bottom: connections, recordings, alarms (in red) and errors. It's cleared
when the app closes. To share it, long-press the text, select it and copy.

## 6. Parameters page

<img src="docs/images/parameters.jpg" width="280" alt="Parameters page">

- **Tick** a parameter to show and record it. Fewer parameters give a faster rate.
- **Search** by name, or by exact id such as `P8`.
- **Only this ECU's parameters** lists what the connected ECU (or the last one, when offline)
  should support. Turn it off to see everything in the definition.
- **Scan ECU** reads each listed parameter and hides the ones the ECU won't answer. The result is
  remembered for that ECU and that connection type. Stop recording first.
- Tap a **section heading** to minimise or expand it, or use **Minimise all** and **Expand all**.
- **Clear** unticks everything.

The selection can't be changed while recording, because the file's columns are fixed.

**Types of parameter**
- **Standard:** common values such as rpm and coolant temperature
- **Extended** (names ending in `*`): values read from memory addresses specific to your ECU
- **Calculated:** worked out from others, such as Volumetric Efficiency
- **Switches:** on or off
- **External sensors:** values from the [Plugins](#plugins), such as a wideband's AFR. They're always
  listed. A ticked one shows "—" until its plugin is turned on and sending. They don't slow the ECU
  parameters.

**How many to tick**

Each parameter is read in turn, so the more you tick, the less often each one is read. Twice as
many parameters means about half the samples per second for each.

- **For tuning logs** (fuelling, knock): tick only what you'll look at, usually 10 to 20. Fast
  events such as knock are easier to catch at a higher rate.
- **Extended parameters** come over K-line, which is much slower than CAN. A few are fine, but each
  one costs more than a standard one. In CAN + K-line mode they're read separately, so they slow
  each other rather than the CAN parameters.
- **Calculated parameters** are worked out from others, which are read too.
- Watch the samples per second at the top of the Dashboard. If it drops a lot, untick something.

## 7. Dashboard page

| Dials, the first one enlarged | Tiles | Night |
|---|---|---|
| <img src="docs/images/dials.jpg" width="240" alt="Dials"> | <img src="docs/images/tiles.jpg" width="240" alt="Tiles"> | <img src="docs/images/night.jpg" width="240" alt="Night mode"> |

The top line shows samples per second. In CAN + K-line mode with Extended parameters selected, it
shows both rates. The gauges update up to 20 times a second to keep the phone cooler (since 0.78); recordings,
alarms, MIN and MAX use every sample.

| Control | What it does |
|---|---|
| **Share** (next to Record) | Opens `Download/ZZubiRomer` to pick logs, then Android's share menu. Hold a file to select several. |
| **Connect** | Shown in place of Record until the app is connected. Connects with the cable and mode chosen on the Connect page. |
| **Record / Stop** | Starts and stops a recording |
| **Disconnect** | Shown while connected (since 0.78). Saves the recording, if there is one, and disconnects from the car. On a narrow screen, such as a car's deck, it's a power symbol and Share is left out. |
| **Graph** | Live graphs instead of gauges ([section 9](#9-live-graphs)) |
| **Dials** | On: round gauges. Off: tiles. |
| **Night** | Black and amber, with the screen dimmed while the Dashboard is open |
| **Reset** | Clears MIN, MAX, the graph history and highlighted alarms |

**Holding the phone sideways**

<img src="docs/images/sideways.jpg" width="560" alt="Dashboard held sideways, with two enlarged gauges">

<img src="docs/images/graph-sideways.jpg" width="560" alt="Combined graph held sideways">

The logo is left out and the gauges or graphs use the whole width. **⋮** and a dot showing the connection
are at the top right. The other pages keep them in a narrow strip on the right. Graphs sit two across, and a combined graph has its names beside
it. You can turn the phone while recording.

**Arranging the gauges**
- **Hold a gauge and drag it** to a new place, like an icon on the home screen. Drag to the top or bottom
  edge to scroll. The order is saved, and new recordings use it for their columns.
- To pick a gauge up, hold its dial or name, not the alarm switch below it.
- **To make a gauge bigger,** hold it without moving, let go, turn on **Increase gauge size** and press **Save**. It
  takes the space of two gauges, with a larger dial or number. With the phone sideways it takes half the width, so
  two of them fill the screen. You can do this to as many as you like, and
  they stay where they are in the order. If a big one leaves a gap, drag a gauge to fill it. The sizes are
  remembered, and saved in profiles. On a screen too narrow for two gauges side by side, nothing changes.

**Not connected:** the selected gauges still show, so you can arrange them and set alarms, scales and
units. With **Graph** on, the graphs show the end of the last session, until you connect again, press
Reset or close the app.

**On each gauge**
- **Tap** it to change units, for example °F to °C. Units can also change during a recording, but the
  column heading won't, so set them first.
- **The dial's scale** comes from the definition. Where it gives none, such as for engine speed, the app
  uses a usual one and widens it if a value goes past it. **Reset** puts it back. It never
  sets a redline by itself.
- **To set the scale yourself,** hold the gauge without moving, let go, and enter a **Minimum** and **Maximum** under **Dial
  scale**, then **Save**. Use **+/−** for negative numbers. **Automatic scale** goes back. It's kept per gauge and units, and also applies to
  the bar on a tile. A scale you set doesn't widen: past its end, the needle stays at the end.
- **MIN** and **MAX** are the lowest and highest values since you connected or pressed Reset.
- The **switch at the bottom** turns the alarm on or off. Tap its text, or **hold the gauge
  and let go**, to set the alarm or redline.
- Switch parameters show a green (**ON**) or red (**OFF**) light, and have no MIN, MAX or alarm. Holding one only
  offers **Increase gauge size**.
- **N/A** means the ECU refuses that parameter, or there's no recent value. **—** means no reading yet.

The screen doesn't lock by itself while this page is showing, unless you press the power button. On the other
pages, the phone's normal screen timeout applies; logging carries on with the screen off.

## 8. Alarms and warnings

| A gauge's settings | An alarm going off |
|---|---|
| <img src="docs/images/alarm.jpg" width="240" alt="A gauge's settings window"> | <img src="docs/images/alarm-on.jpg" width="240" alt="A gauge highlighted red by its alarm"> |

### Setting an alarm

1. Tap **Set alarm** under a gauge, or hold the gauge and let go.
2. Turn **Alarm** on and choose **Above** or **Below**.
3. Enter the **Threshold**. Use **+/−** for a negative value.
4. Choose whether to **Beep**, then press **Save**.

Examples:

| Parameter | Setting | Warns when |
|---|---|---|
| Engine Speed | Above 6500 rpm | The engine goes over 6500 rpm |
| Feedback Knock Correction | Below -1.4 degrees | More than 1.4° of timing is pulled |
| Coolant Temperature | Above 220 F | The engine is running hot |

These are examples only. Ask your tuner what suits your car.

When it goes off, the gauge flashes red for at least a second, the beep repeats while the value is
past the threshold, and the Log gets a line (at most one every 10 seconds per parameter). An alarm
goes off only **past** the threshold, not exactly on it.

The gauge then **stays highlighted until you press Reset**, so you can see afterwards what went off, even
once you've disconnected. Changing the alarm or turning it off also clears it.

Alarms belong to a parameter **and its units**. If you change a gauge from °F to °C, set its alarm
again for °C. Both are remembered.

### Beep

The beep always plays from the **phone's own speaker**, even with Bluetooth connected, at the **media
volume**. Turn that up first.

### Redline and knock warnings

**Nothing warns by itself.** Every alarm and warning is off until you set it.

A redline is a quieter alternative to an alarm: the gauge flashes red at its value or above, without a
beep, a Log line or staying highlighted. Hold the gauge, let go, turn on **Redline warning** (with **Alarm** off) and
enter the **Redline**. The text under the gauge then shows it.

On a parameter with "knock" in its name, the switch is **Redline and knock warning**. With it on, the gauge
also flashes as soon as the value goes negative, meaning the ECU is pulling timing. The redline can
be left empty.

An alarm that's on takes the place of both.

## 9. Live graphs

| Separate | Combined |
|---|---|
| <img src="docs/images/graph.jpg" width="260" alt="Separate graphs"> | <img src="docs/images/combined.jpg" width="260" alt="Combined graph"> |

Turn on **Graph** on the Dashboard.

- **Last 30 s:** tap it to change between 10, 30, 60 and 120 seconds.
- **Combine:** up to 8 lines in one graph, each with its **own scale**, so heights can't be compared
  between lines. Tap a name to hide its line.
- **Pause:** freezes the picture. Logging and recording carry on. **Resume** goes back to live.
- **Tap or drag sideways** on a graph to read the values at that moment. Tap again to clear.
- On separate graphs, an alarm's threshold is a dashed red line when it's in view. Tap a graph's
  name to change its units.

## 10. Recording

1. Connect, tick your parameters and set their units.
2. Press **Record** on the Dashboard. The row count appears in red.
3. Press **Stop** to save. Disconnecting also saves.

The file is written to the phone every second, so little is lost if Android closes the app.

### On an Android Auto deck

Since 0.79, a separate deck app can show your gauges on an Android Auto deck and has its own **Record** and **Stop** button.
Since 0.80 it also has a Performance page.
It's in private testing and can't be downloaded yet.

- ZZubiRomer stays on the phone and does the logging. Connect there, or press **Connect** on the deck (since 0.83): it connects with
  the cable and module set on the phone. If the phone asks for USB access, allow it there.
- The deck shows two dials and four tiles, in the Dashboard's order. Gauges you enlarge on the Dashboard become the dials.
- A gauge turns red when it does on the Dashboard.
- While recording, REC and the row count show at the top left.
- **Performance** (top right) swaps to the timer: press **Arm** with the car stopped, then launch. It shows the time, speed and distance,
  then the 0-100 km/h, 0-60 mph, 1/8 and 1/4 mile results. It's the same timer as on the phone. Since 0.81 the time slip of
  a run armed on the deck is saved by itself, in `Download/ZZubiRomer/performance`, unless you cancel it.
- **Dyno**, on the timer's page (since 0.82), swaps to the road dyno, and **Timer** swaps back. Set the car, gear, A/F source and units
  first, on the phone or under **More**. Press **Arm**, slow to about 2500 rpm in 3rd or 4th, then hold full throttle to near the limiter and lift. It shows
  rpm, speed and time during the pull, then peak wheel power and torque, the engine estimate, peak boost and the A/F ratio at peak power.
  The dyno sheet is saved by itself in the same folder. If the pull can't be worked out, the reason shows and its readings are saved
  instead. Nothing is saved by itself if you press **Cancel**.
- **Gauges** goes back to the gauges. While the timer or the dyno is armed, only what it needs is read, so the gauges mostly show a dash.
- **More** (since 0.83) shows only while the car stands still. As soon as it moves, the deck goes back to the gauges. It's also hidden
  while the timer or the dyno is armed, or if the ECU's speed can't be read.
  - **Gauges on the deck:** pick a place (two dials, four tiles), then a parameter: first those ticked on the phone, or **All** for the rest.
    Picking one that isn't ticked ticks it on the phone too, so it's also recorded. While recording, only ticked ones can be picked.
    The phone's Dashboard keeps its own order. **Same as phone** makes the deck follow the Dashboard again.
  - **Trouble codes:** read them, or clear them with the ignition on and the engine off. Clearing also resets what the ECU has learned.
  - **Dyno setup:** car, gear, A/F source, units and SAE correction. Weight and tyre size are set on the phone.
  - **Logs:** your latest recordings, with their length and peak figures.
  - **Disconnect** saves the recording first, if there is one.
  - Long lists are split into groups, as some cars only allow short ones. The ROM editor, flashing and the CAN page stay on the phone.
- Use the timer and the dyno on a track or closed road only, with a passenger working the deck.
- Set it up while parked, and leave the deck alone while driving.

### Switching the car off

The **Continue log after ignition off** switch on the Connect page decides what happens.

**Off (the default):** the log is saved and recording stops. Once the ECU stops answering, the app
disconnects.

**On:** the log pauses, and continues in the **same file** when the car is back on.
- While the ECU is silent, the status shows **Car off**. The log waits for up to an hour, then is
  saved.
- To finish early, press **Stop** on the Dashboard or **Save and disconnect** on the Connect page.
- The time column keeps counting, so you'll see a jump in the file.
- After a longer stop, it can take about 3 seconds to resume, so the engine start may be missed.

"Switched off" means the engine stopped for 1 second, the ignition switch reads off, or the ECU or
cable stopped answering. **A stall counts too.** Having the ignition on without starting the engine
doesn't end a recording.

### Recording with the rear defogger

Turn on **Rear defogger starts the log** on the Connect page. Then, while connected:
- **Defogger on** starts recording the ticked parameters, just like pressing **Record**.
- **Defogger off** saves the log.

Things to know:
- The app watches the Rear Defogger Switch (S20) by itself, so you don't have to tick it.
- If the defogger is already on when you connect, recording starts straight away.
- **Record** and **Stop** still work. A log you started or stopped by hand is left alone until you
  next press the defogger button.
- Many cars switch the defogger off by themselves after a while (often about 15 minutes), which
  also saves the log. Press it again to start a new one.
- The console says whether the ECU gives the switch. If it doesn't, the option does nothing.

### Reading the file

- It's a CSV file in RomRaider's format, for RomRaider, MegaLogViewer or Excel.
- The first column is time in **milliseconds** since the start. Switches are 1 or 0.
- In CAN + K-line mode, Extended values update less often than the rest, so they repeat over several
  rows. For up to about half a second after the car restarts, they can be from before the stop.
- Volumetric Efficiency can spike when the engine stops or the throttle opens suddenly.

## 11. Performance page

<img src="docs/images/performance.jpg" width="280" alt="Performance page">

A timer for 0-100 km/h, 0-60 mph and the quarter mile, and a road dyno. Both work out their
results from the ECU's own readings, so they're estimates, not official times or a chassis dyno.

**Use them on a track or a closed road only, and let a passenger handle the phone.**

Not connected? **Connect first.** shows under the timer's and the Road dyno's headings, with a **Connect**
button that connects with the connection chosen on the Connect page, so you needn't leave the page.

While a run is armed, the app reads only what it needs (speed, rpm, throttle, intake temperature,
air pressure, A/F and boost) so readings come as often as possible.

**Boost above 18.4 psi:** the standard **Manifold Relative Pressure** can't show more than 18.43 psi. Since 0.84 the dyno reads
**Manifold Relative Pressure (4-byte)**, or another reading without that limit, if the ECU has one and answers it. For the Dashboard,
the deck and recordings, tick the 4-byte one yourself on the Parameters page. Dyno sheets made before 0.84 can show too little boost.

**Recording at the same time:** if you're recording, the app reads all your ticked parameters as
well, so the timer and dyno get fewer readings:
- **Timer:** fewer readings make the times less precise. The time slip shows how many readings a
  second it got. Many is best; under about 20 a second, treat the times as rough.
- **Dyno:** fewer readings give fewer points along the curve, so it's more jagged and the peaks are
  less certain.

For the most accurate results, stop recording first. If you want a log of the run too, tick only a
few standard parameters, for example knock, timing and A/F, and leave Extended ones off.

### Car

The dyno needs the car's details, so it can turn rpm into road speed and acceleration into power.
**Impreza WRX STI 2014** is set up already.

- **Change** picks another car.
- **Edit** changes this one.
- **New** starts a copy you can rename and change.

| Setting | Notes |
|---|---|
| **Weight** | With driver, passenger and fuel, in kg. This matters most: 10 % too heavy reads 10 % too much power. |
| **Tyre size** | As on the tyre, e.g. 245/40R18. |
| **Gear ratios** | 1st to top, separated by spaces. |
| **Final drive** | e.g. 3.900. |
| **Drag coefficient, frontal area, rolling resistance** | Air and tyre drag. The defaults suit an Impreza. |
| **Drivetrain loss** | Used only for the engine estimate under the chart, e.g. 20 %. |

Car profiles are saved with your profile (see [Profile](#profile)), so they move with it to another
phone.

### Timer

1. Press **Arm**.
2. Stop the car. The timer waits until it reads 0 km/h.
3. Launch. Timing starts as the car moves.

It stops at the quarter mile, when the car slows down, or after 60 seconds. A run that ends early
still shows the marks it reached.

<img src="docs/images/timeslip.jpg" width="260" alt="Time slip">

The time slip shows:
- **60', 330', 1/8 mile, 1000', 1/4 mile:** elapsed times, from a 1 ft rollout as at a drag strip.
- **1/8 and 1/4 MPH:** trap speeds, the average over the last 66 ft.
- **0-60 mph and 0-100 km/h:** from when the car moves, without rollout.

The ECU reports speed in whole km/h and reads the wheels, so a spinning tyre makes the car look
faster than it is. Expect the times to be within a tenth or two of a timing slip.

### Road dyno

<img src="docs/images/road-dyno.jpg" width="280" alt="The Road dyno card, with the gear, the A/F source and the units">

1. Choose a gear, or leave **Auto** to work it out from rpm and speed. 3rd or 4th is best: lower
   gears are over too quickly.
2. Press **Arm**.
3. Slow to about 2500 rpm, then hold full throttle to near the limiter, and lift.

The pull starts when the accelerator pedal is at 90 % or more, and ends when you lift, or when the
revs drop (clutch, a shift or wheelspin). Any time held on the rev limiter is left out.

The app watches the **pedal**, not the throttle plate. On a drive-by-wire Subaru the ECU opens the
plate fully with the pedal only part-way down, then moves it on its own during a pull, so the plate
doesn't show what your foot is doing. (On an ECU without a pedal reading it falls back to the plate.)

If a pull can't be worked out, the reason shows on the Road dyno card, and the Log on the Connect page
says why it ended. **Save readings** saves what was read, as `zzubiromerPull_yyyyMMdd-HHmmss.csv`, so
you can look at it or send it for checking.

<img src="docs/images/dyno.jpg" width="600" alt="Dyno sheet">

The sheet shows wheel power (red) and torque (blue) by rpm, with peaks marked by dots and their
figures above the chart, and A/F and boost below when they're available. The A/F panel's title says
where its figures came from. Under the chart is an
engine estimate, using the drivetrain loss. Once a sheet is saved the button reads **Saved**;
**Share** then sends the saved files instead of making a copy.

- **A/F ratio from** appears when a wideband plugin is turned on (see Plugins on the Connect page).
  Choose the wideband rather than the **ECU front sensor**: the front sensor can't read richer than
  about 11.1, so under boost it shows a flat line at that figure instead of the real mixture. The
  wideband doesn't need to be ticked on the Parameters page. If its plugin is turned off, **Arm**
  says so.
- **kW and Nm** switches units from hp and lb-ft.
- **SAE correction** corrects to standard air (25 °C, 99 kPa) using intake temperature and air
  pressure. It lets runs on hot and cold days be compared.

For the best results:
- Use a flat, straight road on a calm day.
- Do a run each way, and average them, to cancel slope and wind.
- Keep the tyre pressures right, and the weight accurate.

### Save and Share

**Save** writes the picture and a CSV file of the readings to `Download/ZZubiRomer/performance`.
**Share** saves them too, then sends the picture, for example to WhatsApp or email.
**Open** shows the files in `Download/ZZubiRomer/performance`. Tap one to open it: a picture opens in
the gallery, a CSV in a spreadsheet app. There's also an **Open** button at the bottom of the screen,
so the folder can be opened before a run.

### Compare pulls

Put up to 4 saved pulls on one chart: before and after a change to the tune, or a run each way on the
same road.

| Three pulls and their average | Sideways, closer |
|---|---|
| <img src="docs/images/compare-pulls.jpg" width="240" alt="Compare pulls with three pulls, the average on"> | <img src="docs/images/compare-sheet.jpg" width="480" alt="Two pulls and their average, with peaks and the change from the base"> |

1. Under **Compare pulls** on the Road dyno card, press **Compare…**.
2. Pick the `zzubiromerDyno_….csv` files from `Download/ZZubiRomer/performance` (press and hold the first
   one to pick several). These are saved with each dyno sheet; the pictures can't be compared.
3. **Add pull…** adds more, up to 4. **Remove** takes one off; **Close** clears them all.

The chart shows power in red and torque in blue, as on the sheet. The newest pull is a solid line, and older
ones are dashed, dotted, then dash-dot. Under the chart, each pull has its peaks and how much more (green)
or less (red) it made than the oldest, which is marked **base**.

**Average** adds the pulls averaged, as a wide pale band, over the rpm all of them reached. A run each way
on the same road, averaged, cancels out most of the wind and slope.

**Save picture** saves the sheet as `zzubiromerCompare_….png` in `Download/ZZubiRomer/performance`, and
**Share** sends it. The **kW and Nm** switch changes its units. If the pulls used different corrections
(SAE and uncorrected), the sheet says so: they don't compare like with like.

Dyno sheets saved before 0.64 have no date inside them; the date in their file name is used, so don't
rename them.

## 12. Diagnostics page

| Codes and learning values | Learning values read |
|---|---|
| <img src="docs/images/diagnostics.jpg" width="240" alt="Diagnostics page"> | <img src="docs/images/learning.jpg" width="240" alt="Learning values"> |

Connect first. The ignition must be on.

### Read codes

Lists the trouble codes that are set. **Current** means the fault is present now; **Stored** means
it's kept in memory. **Save** writes the result to a file, even when no codes are set.

### Clear codes

> **This resets the ECU.** It clears the trouble codes **and all learned values**: IAM, knock
> learning, A/F learning and idle. The car may run differently until it relearns.

1. Read and save the codes first, because clearing removes them. Stop any recording.
2. Ignition **on**, engine **off**.
3. Press **Clear codes…**, read the message, then press **Reset ECU**.
4. The app waits a few seconds and reads the codes again.
5. Turn the ignition off for 10 seconds.

A code that comes back points to a fault that still needs fixing.

### Read learning values

Shows what the ECU has learned:
- **IAM:** ignition advance multiplier. 1.000 is its highest value.
- **A/F learning:** fuel corrections by airflow range. Blue (positive) adds fuel, and red (negative)
  removes it.
- **Fine learning knock correction:** stored timing corrections by rpm and load. Negative values,
  in red, mean the ECU has learned to pull timing there.

Over plain CAN, the app switches to K-line to read these and then back, so stop recording first.

**Save** writes a picture, laid out like desktop RomRaider's, and a CSV file.

The ECU definition supplies the table ranges. If yours isn't included, press **Import ecu_defs.xml**
to load another, or **Default** to go back.

### ROM editor

Opens a copy of your ECU's ROM file to see and change its maps, as in RomRaider and EcuFlash. It
doesn't need the car, and it never writes to the ECU: flash the saved file with EcuFlash on a computer.

> Changing a ROM can damage the engine. Only change what you understand, and keep the original file.

1. Copy the ROM file (`.bin` or `.hex`) to the phone, for example to `Download`, or get it from the car with
   [Read ROM from ECU](#read-rom-from-ecu-beta).
2. Press **Open ROM…** and pick it. The app finds the ROM's id in the ECU definition (the same one
   the learning values use) and lists its tables by category. It also says whether the checksums
   are right.
3. Tap a category, then a table. **Search tables** finds one by name.

| ROM editor | Live trace on a map |
|---|---|
| <img src="docs/images/rom-editor.jpg" width="240" alt="ROM editor card"> | <img src="docs/images/trace.jpg" width="240" alt="Live trace on the open-loop fuel map"> |

The ROM stays open: next time the app starts it opens the same file again by itself, until you
press **Close**. The categories you opened and the search stay as you left them, and **‹ Back** from
a map returns to the same place in the list. A saved profile also keeps the ROM and the EcuFlash
files picked, and loading it opens that ROM. If the open ROM has unsaved changes, it's left alone.
If the file has been moved or deleted, the app starts without it.

**Reading a map:** the colours run from blue (lowest) through red to yellow (highest), as in
EcuFlash. The axis names and units are above the table. **About** shows the definition's description.

**Graph:** press **Graph** above a map to see it as a graph, and **Table** to go back.
- A map with one axis is a line. A map with two axes is a 3D surface in the table's colours: drag to
  turn it, pinch to zoom, double-tap to put it back.
- Tap a point to select it. Its value and position show at the top, and the edit buttons work as they do
  on the table.
- While connected, a cyan marker shows where the engine is.
- A recorded trace shows here too, and builds up as you drive. On a 3D surface the areas visited stay bright
  inside a white outline, and the rest is dimmed. On a line, the points visited have a white ring and the rest
  is faint. **Clear trace** brings the full colours back. How long the engine spent in each cell shows on the
  table and in the saved picture.
- A single value or a switch has no graph.

| 2D map | 3D map | 3D map with a recorded trace |
|---|---|---|
| <img src="docs/images/graph-2d.jpg" width="240" alt="MAF sensor scaling as a line"> | <img src="docs/images/graph-3d.jpg" width="240" alt="Open-loop fuel map as a 3D surface"> | <img src="docs/images/graph-3d-trace.jpg" width="240" alt="Visited areas bright, the rest dimmed"> |

**Units:** press **Units** above a map to choose °C or °F, bar, kPa or psi, and km/h or mph. **Metric**
and **Imperial** set all three. The choice is for every map and is remembered. **As defined** shows what
the definition file uses.
- The button is there when the map has a temperature, pressure or speed. Other units, such as g/rev,
  degrees of timing and air/fuel ratio, stay as they are.
- Only what's shown changes. You type and step values in the unit shown, and the ROM stores the same
  numbers as before.

**Changing values:**
- Tap a cell to select it. To select a block, tap one corner, then long-press the opposite corner.
- **+** and **−** change the selection by the definition's fine and coarse steps. If a step is
  smaller than the ROM can store, the value moves one stored step instead.
- **Set…** gives the cells one value; **%…** changes them by a percentage (−3 takes off 3 %).
- **Undo** puts the selected cells back as they were when the file was opened.
- Changed cells are bold with a white corner mark, and changed tables are marked in the list.
- Switches show their states: tap one to choose it.

**Holding the phone sideways:** the map gets the whole screen. The menu is hidden until **‹ Back**.
The axis names and **Units** move into **About**, the trace switch joins the title row, and the edit buttons stand
in a column beside the map once a cell is selected. **Done** clears the selection and gives the map
back its full width.

**Saving:** **Save as…** corrects the checksums and writes a new file in the same format, named
`<name>_edited`. The original file isn't touched.

**Live trace:** while connected (or while a trace is recording), the screen stays on as long as a
map is open, as on the Dashboard. A map shows where the engine is on it: the current cell has a
thick cyan frame, easy to see from the driver's seat, and a cyan dot marks the exact point between
breakpoints. Values outside an axis are held at its end, as
the ECU does. The line above the map shows the axis values and, where the definition names one, the
value the ECU took from the map.
- A map follows the logger parameters its definition names for its axes, for example Engine
  Load (E32) and Engine Speed (P8). If one isn't ticked, the app says which and offers **Log it**.
  If the ECU doesn't answer E32, it offers Engine Load (Calculated) (P200) instead.
- **Record trace** keeps a record of every cell the engine visits while it's on, even with the
  screen on another page. Cells never visited are dimmed; visited cells are outlined, more thickly
  where the engine spent longer. **Clear trace** starts again.
- **Save image** (**Save** when the phone is sideways) writes the map and its trace as a picture to
  `Download/ZZubiRomer`, named `trace_<table>_<date>_<time>.png`. It's always the table, even when saved
  from the graph. Like the screen, it dims cells never
  visited and outlines the visited ones. Each visited cell also shows the share of the time the engine
  spent there. The heading gives the ROM, the axes, when it was saved and how many samples it holds.
  It's available once the trace has some cells.

  <img src="docs/images/trace-image.jpg" width="560" alt="A saved trace picture, with the share of time in each cell">


**Definitions:** the tables come from RomRaider's ecu_defs.xml (the one set under Learning values)
unless you pick EcuFlash's:
1. Copy the files from EcuFlash's `rommetadata` folder on your computer to the phone: your ROM's file
   (for example `subaru\Impreza STi\AZ1N100M.xml`) and every file it includes (`subaru\Bases\32BITBASE.xml`).
   A MerpMod-patched ROM comes with its own XML: copy that too.
2. Press **Use EcuFlash XML…** and select them all at once (long-press the first, tap the others, then
   **Select**). If one is missing, the app says which.
3. **Use RomRaider's** goes back. You can't change definitions while a ROM has unsaved changes.

If the ROM isn't in the EcuFlash files, the RomRaider definition is used and the card says so. With
EcuFlash's files the live trace goes by the axis names (Engine Speed, Engine Load, Coolant Temperature
and so on).

The MerpMod categories you see in EcuFlash are empty for a stock ROM: their tables only get an
address in a MerpMod-patched ROM's own XML.

### Read ROM from ECU (beta)

Copies the whole ROM (1 MB) out of the car and saves it on the phone, like EcuFlash's **Read from
ECU**. Nothing in the ECU's flash is erased or written. No ROM file is needed first.

> **Status: works on a 2014 STI since 0.62.** The whole ROM was read in about a minute, and Compare then matched all 16 blocks.
> Versions up to 0.61 stopped at the first page ("1080 bytes instead of 1024"). No other car has been tried. After your first read,
> open the saved file and run **Compare** to check it.

It's for SH7058 ECUs flashed over CAN, such as the 2014 EDM STI. The app looks up the ECU's CAL ID in the
ECU definitions first:
- **Listed as that kind:** it goes ahead.
- **Listed as another kind:** it stops. This app can't read those.
- **Not listed** (an unusual ROM, or a tune that changed the CAL ID): it stops and shows **Read anyway…**. Only use it
  if you know the ECU is an SH7058 flashed over CAN. Another kind should refuse the login, but it could hang until
  the ignition is switched off for 10 seconds. The maps of a ROM like this don't show in the editor until you
  add a definition for it.

An ECU whose tune has locked the login can't be read.

1. Ignition ON, engine OFF, lights, fan and radio off. A battery charger is best: it doesn't start below 12.2 V.
2. Disconnect the logger (Connect page).
3. **Diagnostics** → ROM editor → **Read from ECU…** → **Read ROM**. Keep the page open until it finishes.
   Each of the 16 blocks turns green once its CRC matches the ECU's own.
   Don't lock the phone.
4. When it's finished, switch the ignition OFF for 10 seconds before starting the engine (see
   [After a run](#after-a-run)).

The file is saved as `Download/ZZubiRomer/Rom Tunes/<CAL ID>_read_<date>_<time>.bin`. **Open in editor** opens it, and
**Save a copy…** puts another copy where you choose. Keep the first one you read as a backup of what was in the car.

A block that comes across wrong is read again, up to 3 times. If it still doesn't match, nothing is
saved. After a cable drop the app reconnects and carries on where it stopped. **Stop at a safe point**
ends the read and restarts the ECU.

### Flash (beta)

Open a ROM in the ROM editor and press **Flash…**. It uses FastECU's "subarucan" method and its SH7058 CAN kernel, so it's
for CAN-flashed SH7058 ECUs such as the 2014 EDM STI.

> **Status: compare and test write only.** Both have passed on a 2014 STI (0.61, three blocks). Real writes have been tested against a simulator but never
> on an ECU. Until the [bench tests](#bench-tests-before-real-writes) have passed, flash the car with
> EcuFlash on a laptop.

**Before you start:** ignition ON, engine OFF, lights, fan and radio off. Put a battery charger or
support unit on the battery (not a jump pack): compare and test write don't start below 12.2 V or a write below 12.5 V, and a write stops before a
block if the battery drops below 12.0 V. Charge the phone, push the cable in firmly and don't use a hub
with other devices on it. Disconnect the logger first. The screen stays on while it works, and Back is
blocked until it finishes.

The ROM must be 1 MB with its CAL ID at 0x2004, and the ECU's ID and CAL ID must match the ROM (so you
can't flash an AZ1N100M file into a different ECU). It must have correct checksums for a test write
or a write; save it from the ROM editor first.

**When to connect:** you don't need to connect within a few seconds of turning the ignition on. The app logs in
through the ECU's normal diagnostics. It doesn't keep the connection open between runs: each one logs in, does its
job, restarts the ECU and lets go of the cable. You can do several in a row, also with different ROMs, with the
ignition left on. If a login is refused, switch the ignition off for 10 seconds and try again.

**Don't lock the phone during a run.** In the first test on a car the phone lost the cable when it was locked. If the
app says the OpenPort isn't answering, unplug both ends of the cable for 5 seconds.

#### After a run

Switch the ignition OFF for 10 seconds before starting the engine. While the app talks to the ECU, the ECU doesn't
send its usual messages to the car's other control units, and they can keep a warning on (on a 2014 STI the
centre diff lights flashed until the ignition was switched off and on).

| Compare: all the same | Compare: three blocks differ | Test write |
|---|---|---|
| <img src="docs/images/compare.jpg" width="240" alt="Compare result: all 16 blocks match"> | <img src="docs/images/compare-differs.jpg" width="240" alt="Compare result: three blocks differ"> | <img src="docs/images/test-write.jpg" width="240" alt="Test write passed"> |

**1. Compare (read only).** Logs in to the ECU's bootloader, uploads FastECU's kernel into the ECU's
RAM, asks it for a CRC of each of the 16 flash blocks and compares them with the ROM. The grid shows
each block: green the same, amber different, outlined FB01–FB08 (the bootloader area). Then it restarts
the ECU. Nothing is erased or written.

**2. Test write (nothing written).** It only tests blocks that differ, so with the ROM that's already in the ECU it
stops after comparing ("Nothing to test"). Does everything a write does for the blocks that differ (erase,
512-byte transfers, a CRC check of each 4 KB) but with the kernel's flash locked, so the erase and
write are only pretended. At the end it checks every block's CRC is the same as before and restarts the
ECU. Use this to check the cable, phone and battery hold up for a full run.

**3. Write (bench testing only).** Off every time the page opens. Turning on **Bench testing** needs
you to tick that it's a spare ECU on a bench and that you can recover it in boot mode, and **Write to
ECU…** needs WRITE typed. It compares first and rewrites only the blocks that differ, never FB01–FB08,
then checks every block and only then restarts the ECU.

The progress and result show under the step you pressed, and the page scrolls to them. The log is further down.
Each run's log is saved as `Download/ZZubiRomer/flash_<mode>_<date>.txt`.

**Risks.** A write erases flash blocks. If the cable is pulled, the phone dies or the battery drops in
the middle of a block, that block is blank and the ECU won't start until it's written again. FB01–FB08
are never erased, so the bootloader survives and the ECU can still be flashed, but in the worst case
(the kernel and bootloader both unreachable) recovery means opening the ECU and using boot mode.

**If something goes wrong:**
1. **Leave the ignition ON.** Don't start the car and don't switch it off: the kernel is still running
   in the ECU's RAM and the app can carry on where it stopped.
2. Read the message on the page. If it says nothing was erased, it's safe to switch off.
3. Plug the cable back in and open Flash… again with the same ROM. A banner says a run was interrupted.
   Run the same step again: the app finds the running kernel, clears any half-sent message, compares and
   rewrites only the blocks that differ.
4. After a cable drop the app reconnects by itself up to 5 times, and resumes up to 3 times.
5. If the ignition was switched off mid-write, switch it back on and run Write again with the same ROM:
   the bootloader is still there. The ECU may not report its IDs with a blank block, so the app accepts
   that only when the ROM is the one the interrupted run used.
6. If none of that works, flash the ROM with EcuFlash on a laptop, or recover the ECU in boot mode.

The app never restarts the ECU while a block is blank or before the final check passes.

#### Bench tests before real writes

Real writes stay a bench-only option until all of these have passed on a **spare ECU on a bench**
with boot-mode recovery ready:

1. Compare and test write on the bench, then on the car (`atr 16` battery reading, long OpenPort writes,
   the bootloader's replies to the kernel upload and start, and the `10 03` / `10 43` session request).
2. A full real write and verify of a changed ROM, then the restart (`FF C8` reset) and the car starting.
3. The USB cable pulled on purpose during a 512-byte transfer, an erase and a commit, then resume
   (this tests the raw-CAN flush that clears the kernel's half-received message).
4. Power cut during a write, then a second run logging in to the bootloader without the ECU's IDs.
5. Erase and commit times against the app's timeouts, and the 12.5 V / 12.2 V / 12.0 V battery limits.
6. The phone with the screen off, another app in front and a low phone battery during a write.
7. The kernel built from FastECU-kernels' source matching the included binary.

## 13. Logs page

Look through a saved recording on the phone, without a computer.

While connected, **Disconnect** is at the top (since 0.80). It saves the recording, if there is one, and disconnects from the car. It isn't
shown while **Continue log after ignition off** is on; use the one on the Dashboard or Connect page then.

| Upright | Sideways |
|---|---|
| <img src="docs/images/logs.jpg" width="240" alt="A log with boost, wideband, knock and timing stacked, and the cursor"> | <img src="docs/images/logs-sideways.jpg" width="480" alt="The same log sideways, with the buttons in one row"> |

1. Press **Open…** and pick a log from `Download/ZZubiRomer`: a `zzubiromerLog_….csv`, a `romraiderlog_….csv`
   from before 0.63, or a log from RomRaider.
2. Up to four channels are picked to start: engine speed, boost, a wideband and feedback knock, if the log
   has them. Tap a channel's name to take it off, or **Channels…** to choose up to 6; its title counts them, e.g. **2/6 picked**.

Each channel gets its own graph, one above the other, on its own scale, sharing one time line.

- **Drag** along the graphs to move the cursor. Every channel's value at that moment shows at the top right of
  its graph, and the time (from the start of the log) under the cursor.
- **Two fingers:** pinch to zoom in on part of the log, and slide to move along it. **Show all** goes back to the
  whole log.
- **Next knock** moves the cursor to the next time a knock channel shows a new knock: the correction pulling
  back (further) below zero, or a knock count going up. When there's none after the cursor, it says so.
- Sideways, the buttons and channels share one row that scrolls, so the graphs get the height.

When a log has more readings than the screen has dots, each dot shows the lowest and highest readings in it,
so a short knock spike isn't lost when zoomed out. Swiping to another page works above the graphs, not on
them. The log stays open while you use other pages.

### MAF scaling

Works out how far the **MAF Sensor Scaling** table is off at each MAF voltage, from your logs, and can put
the corrected values into the ROM open in the ROM editor. Press **MAF scaling…** (sideways) or **MAF…**
(upright) under the graphs. The log open on the Logs page is used; **Add log…** adds more, and the more
driving they cover, the better. **‹ Back to the log**, or the phone's Back, returns to the graphs.

| Logs and readings | Both: closed loop and wideband |
|---|---|
| <img src="docs/images/maf-top.jpg" width="240" alt="MAF scaling with two logs, the ROM open and Closed loop picked"> | <img src="docs/images/maf-both.jpg" width="240" alt="Both: blue closed-loop dots at low voltage, orange wideband dots at high, and the green line of changes"> |

**Readings from:**

- **Closed loop** (CL/OL Fueling 8, cruising and light throttle): the ECU trims the fuel to hit 14.7, so
  A/F Correction #1 + A/F Learning #1 is how much the MAF is off. +4 % means it reads 4 % low there, so the
  table value goes up 4 %.
- **Open loop (wideband)** (CL/OL Fueling 10, under boost): the wideband against the A/F the ECU commanded
  (Final Fueling Base), plus A/F Learning #1, which the ECU uses in open loop too. Leaner than commanded
  means more air than the MAF said.
- **Both:** each where the ECU was in that mode.

Log these: Mass Airflow Sensor Voltage, Mass Airflow, A/F Correction #1, A/F Learning #1, CL/OL Fueling,
Coolant Temperature, Throttle Opening Angle or Accelerator Pedal Angle, and for open loop Final Fueling Base
and the wideband. The tool says which are missing.

**Filters** (change them under **Filters…**): readings with the coolant under 75 °C are left out. In closed
loop, readings while the airflow changes faster than 10 % a second, or within 2 s of the throttle moving,
are left out: the trims lag behind. In open loop, a reading counts only with the pedal at 80 % or more, after
1 s in open loop, and the wideband is read 0.3 s later (the exhaust takes that long to reach it). The pedal
rule matters: after you lift, the ECU stays in open loop while it cuts fuel, and the wideband reads nothing
like the commanded mixture.

The chart shows every reading (blue closed loop, orange open loop) and the change worked out at each of the
table's voltages (green). Within the green band, ±2 %, is near enough. The table lists each voltage with
readings: how many, the change, and the value now and after. A voltage with fewer than 10 readings stays as
it is. **Smooth** evens the changes out over neighbouring voltages; **Limit ±5 % per step** caps each one.

**Apply to MAF Sensor Scaling** changes the table in the ROM editor (marked as edited, like a change by hand).
**Undo** puts it back. Check the table on the Diagnostics page, save the ROM, flash it, log again, and repeat
until it's within about ±2 %. After Apply the table keeps showing that step: the same logs mustn't be used
twice. **Save CSV** saves the results as `zzubiromerMaf_….csv`. Nothing goes to the ECU from here.

| The table and Apply | After Apply | In the ROM editor |
|---|---|---|
| <img src="docs/images/maf-table.jpg" width="200" alt="The table of voltages with readings, change, now and new, then Smooth, Limit and Apply"> | <img src="docs/images/maf-applied.jpg" width="200" alt="Applied, with Undo, Save CSV and the message"> | <img src="docs/images/maf-rom.jpg" width="200" alt="Mass Airflow / Engine Load with MAF Sensor Scaling marked changed"> |

Without a ROM open, the tool still shows the changes, at a spread of voltages, but can't apply them.

## 14. CAN bus page

Listen to the car's CAN bus, find what a button or switch changes on it, keep what you find as named codes,
and send test frames. The OpenPort talks on the OBD port's CAN bus (pins 6 and 14, 500 kbit/s), which on a
2008-2014 Impreza carries the engine, transmission, VDC/ABS, steering angle, cluster and body unit (BIU).

The logger and this page can't use the cable at the same time, so the app switches for you: **Listen** disconnects the
logger first (saving a recording), and **Connect** stops the listening here. A short message says which one is being
disconnected. While a flash is running, neither can start.

| Listen pressed | Connect pressed |
|---|---|
| <img src="docs/images/switch-to-can.jpg" width="240" alt="CAN bus page listening, with the message Disconnecting the logger"> | <img src="docs/images/switch-to-logger.jpg" width="240" alt="Dashboard connected, with the message Disconnecting CAN bus listening"> |

Press **Listen** with the ignition on. The top line shows how many frames a second come in, and how many IDs.

**What to expect:** status shows up well: doors, lights, brake, speed, rpm, the A/C request. Making things
happen by sending is harder, but it can be done: on a 2014 EDM STI, sending **374** switches the **rear demister**
for as long as you keep sending it (see [Send](#send)). Door locks are wired to the body unit, so there may be no message that locks
them, and the car keeps sending its own frames, so a change lasts only while you send yours. The dealer
tool works doors through the body unit's diagnostics instead; this page doesn't do that.

### Live

<img src="docs/images/can-live.jpg" width="280" alt="Live tab: a row per ID, with changed bytes highlighted and what they mean">

One row per ID: how many times a second it comes, and its 8 bytes. Bytes that changed in the last second are
highlighted. Under an ID, your codes and the known ones say what its bytes mean, e.g.
`Engine speed: 850 rpm`.

- **Pause** freezes the list; **Changing only** shows only IDs that changed in the last 2 s.
- **Record** saves every frame to `Download/ZZubiRomer/can/zzubiromerCan_….csv` when you press **Stop**. Frames sent from the Send tab are in it too, marked Tx.
  The file opens in **SavvyCAN**, a free PC program for studying CAN recordings (File, Load Log File, GVRET Logs).
- Tap a row to put that frame on the Send tab.

### Find

<img src="docs/images/can-find.jpg" width="280" alt="Find tab: Quiet, then Press and mark">

1. **Quiet:** press **Start** and touch nothing for 5 s. Whatever changes then (engine speed, counters,
   clocks) is noise and is left out.
2. **Press and mark:** use the car's button and tap the matching button in the app at the same moment. Name
   them to suit, e.g. **Lock** and **Unlock**. Do it at least 3 times each way, holding each for about 4 s: the value is read 2.5 s after the tap.

The list shows the bits that changed near your marks, best first: **6/6 marks** (changed every time),
**same each time** (the same value after each Lock, and after each Unlock), and no changes in between.
**Save…** keeps one as a code, with its values named after your buttons. **Send Lock…** and **Send Unlock…** (named after
your buttons) open the Send tab with the whole frame the car itself sent after that button.

Bytes and bits count from 0: byte 0 is the first byte, bit 0 the 01 bit of a byte. A code's **start bit** is
byte × 8 + bit.

### Codes

<img src="docs/images/can-codes.jpg" width="280" alt="Codes tab: the known Subaru codes with their values now">

**Your codes** are kept on the phone. Each has a name, ID, start bit and length, and optionally a factor,
offset and unit, value names (e.g. `0=Locked; 1=Unlocked`), notes, and **Works on this car**. The window shows the
code as hex bytes too, as on the Send tab. **Save CSV**
puts a copy in `Download/ZZubiRomer/can` to share or edit in a spreadsheet; **Load CSV…** adds the codes from one.

**Known Subaru codes** are what others have worked out on similar Subarus: comma.ai's opendbc (2015 Outback,
2017 Forester) and a 2016 WRX capture. They include speed, wheel speeds, rpm, pedal, brake, gear, cruise
buttons, lights, indicators, seatbelt, temperatures, doors, door locks and climate control. **✓ marks the
ones seen working on a 2014 EDM STI** (so far the brake, doors, door locks, driver's seatbelt, A/C, Auto and rear demister); for the rest the IDs and bits may differ. **On this bus** shows only the IDs your car sends. Check
one against the car, then **Copy** it to your codes and tick **Works on this car**.

### Send

<img src="docs/images/can-send.jpg" width="280" alt="Send tab: the warning, the parked tick, ID, bytes and Hold to send">

**Only with the engine off and the car parked, ignition on.** Frames sent here reach every module on the bus.

1. Tick **Engine off, car parked**.
2. Enter the ID and bytes in hex, tap a row on Live, or press **Send…** on Find or Codes. **Car's bytes now** puts in the
   car's latest frame. Use as many bytes as the car does: a module may ignore a shorter frame, and **Fill in the rest**
   adds the missing ones.
3. Change something, by typing or with the buttons further down. Tapping a value, e.g. **on**, only changes the bytes
   above. Nothing is sent yet.
4. **Every**, right under the bytes, sets how far apart the frames go (50 ms or more).
5. **Hold to send.** It keeps sending while you hold, for up to 10 s, and stops when you let go. A quick tap sends one or
   two frames.

What you send lasts only while you send it: the car's own frame takes over again as soon as you let go.

**Save…** keeps the ID and bytes under a name; **Use** in Saved frames puts them back. The ones
marked **known ✓** come with the app and worked on a 2014 EDM STI.

**The rear demister (2014 EDM STI):** under Saved frames, tap **Use** by *Rear demister on* or *Rear demister off*, then
hold **Hold to send**. It stays on (or off) while you hold, then goes back to what the car's own 374 says.

| 374 | Bytes |
|---|---|
| On | `00 28 00 00 80 00 00 00` |
| Off | `00 00 00 00 80 00 00 00` |

If the page says the frame is **the same as the car's own**, nothing in it has been changed yet: tap a value first,
e.g. Left indicator **on**.

The **Sent** list shows each send and, 1.5 s later, how many frames the cable confirmed on the bus, and which other
bytes changed that hadn't been changing just before: what the frame may have done.

Sending is refused when: the box isn't ticked; the engine is running (0x140 reports rpm above 0); the ID is
an OBD or ECU diagnostic one (7DF-7EF, used for logging and flashing); or there
is less than 50 ms between frames.

### Replay

Plays back a recording made while you pressed one of the car's buttons. If the car does it again, the app halves the
recording, step by step, until the message responsible is left. Use it when Find's results don't do anything on Send.

1. **Record:** press **Record**, wait 3 s, press the car's button on and off a few times, 3 s apart, then **Stop**. 15 to
   20 s is plenty; only the first minute is used. **Load…** opens an earlier recording, or one from SavvyCAN.
2. **What to play:** the IDs whose bytes changed are ticked. One that never changed can't hold the button press.
3. **Play and narrow down:** put the car back to how it was (e.g. A/C off), tick **Engine off, car parked, ignition on**
   and press **Play**. Watch the car and answer **Did the car react?** Each answer gives the next half to play. **Back**
   undoes an answer. When one message is left, **Send…** opens it on the Send tab, where you can save it.

The car follows a message only while it's being sent, so watch during the replay. If nothing reacts to the whole
recording, the button probably can't be worked with the messages this page plays.

**Never played:** IDs below 200, 25C, 360-373 and 500 and up, as Subarus use those for steering, brakes, engine, gearbox
and diagnostics. Replay is refused with the engine running, and stops if you leave the tab or the app. If a warning
light comes on, stop, and switch the ignition off and on.

## 15. Saved files

Everything is saved in the phone's `Download/ZZubiRomer` folder.

| File | Contents |
|---|---|
| `zzubiromerLog_yyyyMMdd_HHmmss.csv` | A recording (`romraiderlog_` before 0.63) |
| `zzubiromerDTC_yyyyMMdd-HHmmss.csv` | Trouble codes (`romraiderDTC_` before 0.63) |
| `zzubiromerLTV_yyyyMMdd-HHmmss.png` | Learning values, as a picture (`romraiderLTV_` before 0.63) |
| `zzubiromerLTV_yyyyMMdd-HHmmss.csv` | Learning values, for Excel |
| `Rom Tunes/<CAL ID>_read_yyyyMMdd_HHmmss.bin` | A ROM read from the ECU (in `Download/ZZubiRomer` itself before 0.63) |
| `flash_<mode>_yyyyMMdd_HHmmss.txt` | The log of a ROM read, compare or test write |
| `performance/zzubiromerSlip_yyyyMMdd-HHmmss.png` and `.csv` | A time slip, and its readings |
| `performance/zzubiromerDyno_yyyyMMdd-HHmmss.png` and `.csv` | A dyno sheet, and its readings |
| `performance/zzubiromerPull_yyyyMMdd-HHmmss.csv` | The readings of a pull, saved with **Save readings** |
| `performance/zzubiromerCompare_yyyyMMdd-HHmmss.png` | A compare sheet of saved pulls |
| `zzubiromerMaf_yyyyMMdd-HHmmss.csv` | MAF scaling results |
| `can/zzubiromerCan_yyyyMMdd_HHmmss.csv` | A CAN bus recording, in SavvyCAN's GVRET CSV format (its own format before 0.75) |
| `can/zzubiromerCanCodes_yyyyMMdd-HHmmss.csv` | Your CAN codes, saved to share or edit |

Uninstalling the app doesn't delete them.

## 16. Skins

<img src="docs/images/sti.jpg" width="280" alt="WRX STI skin">

Tap **⋮**, then **Skins**, to choose **Default**, **Subaru**, **Subaru WRX** or **Subaru
WRX STI**.

## 17. Troubleshooting

| Problem | What to try |
|---|---|
| **No OpenPort 2.0 found** | Check both ends of the cable, and that it's a data cable or OTG adapter. Take the micro-SD card out. If the phone can't power it, try a powered OTG hub. |
| **No K-line cable found** | Check the cable and the OTG adapter. The USB chip has to be FTDI, CH340, Prolific or CP210x. |
| **Nothing came back from the K-line cable, not even an echo** | Check that it's pushed into the OBD port and the ignition is on. With another adapter plugged in, choose the right one under **Cable** on the Connect page. Otherwise the cable may be faulty. |
| **No ECU response (K-line cable)** | The cable works but the ECU didn't answer. Turn the ignition on and press **Retry**. |
| **USB permission denied** | Press **Retry** and allow access. If Android doesn't ask, replug the cable. |
| **Android asks about USB access every time** | Tick the box to always open ZZubiRomer for that device before pressing **OK**. Each adapter has its own question. |
| **The OpenPort isn't answering** | Unplug the USB end from the phone, wait 5 seconds, plug it back in and connect again. |
| **The OpenPort stopped accepting data** | The same. If it keeps happening, suspect a worn cable, or lint in the phone's port. |
| **No ECU response** | Turn the ignition on. Try another connection type. |
| **Poll error** lines in the Log | One or two are harmless, for example while starting the engine. After five in a row the app disconnects, or waits if it's continuing a log. |
| **K-line could not be opened alongside CAN** | The app tried three times and is logging over CAN only. With the engine running, disconnect and connect again. |
| **A parameter shows N/A** | The ECU refuses it on this connection. Extended parameters may need K-line. |
| **A parameter is missing** | Turn off **Only this ECU's parameters**. A scan may have hidden it: **Scan ECU** again to check. |
| **A parameter can't be ticked** | Stop recording first. |
| **Slow rate** | Tick fewer parameters, keep Fast poll on, or use CAN + K-line. |
| **No beep** | Turn up the media volume. Check that the alarm and its **Beep** are on. |
| **Logging stops with the screen off** | In Android's settings, set the app's battery use to **Unrestricted**. |
| **Timer or dyno: Arm is greyed out** | Connect first. Only one run can be armed at a time. |
| **Timer or dyno: "This ECU doesn't give..."** | The timer needs Vehicle Speed; the dyno also needs Engine Speed and Throttle Opening Angle. |
| **Timer doesn't start** | It waits to read 0 km/h first. Stop fully, then launch. |
| **Dyno: "The pull covered only ... rpm"** | The pull ended early. The Log says why: you lifted, the revs dropped, or the 40 s limit. Start lower (about 2500 rpm) in 3rd or 4th and keep the pedal flat to near the limiter. |
| **Dyno reads too high or low** | Check the car's weight, tyre size and gearing. Use 3rd or 4th gear, on a flat road. |
| **Learning values: ECU isn't in the definition** | Import an `ecu_defs.xml` that includes your ROM. |

If a problem keeps coming back, copy the Log **before** replugging the cable. It records what the
app tried.

## 18. Glossary

| Term | Meaning |
|---|---|
| **A/F** | Air/fuel |
| **CAN** | The faster of the two connections to the ECU |
| **DTC** | Diagnostic trouble code |
| **ECU** | Engine control unit, the engine's computer |
| **IAM** | Ignition advance multiplier |
| **K-line** | The older, slower connection to the ECU |
| **Load** | How much air the engine takes in per revolution (g/rev) |
| **LTV** | Learning table values |
| **ROM** | The software in the ECU |
| **SSM** | Subaru Select Monitor, the protocol used to talk to the ECU |

ZZubiRomer is free software under the GNU GPL, version 3. It isn't an official RomRaider, Tactrix or
Subaru product.
