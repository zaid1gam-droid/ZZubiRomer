# ZZubiRomer

An Android app (Kotlin + Jetpack Compose) for Subaru ECUs: a live data logger, a ROM editor and
(in beta) ECU flashing. It talks to the ECU over SSM through a **Tactrix OpenPort 2.0** plugged
into the phone's USB port. It began as a port of the logger in
[RomRaider](https://github.com/RomRaider/RomRaider), and was called RR Logger until version 0.50.

Not an official RomRaider, FastECU, Tactrix or Subaru product.

**Tested on one car only:** a 2014 EDM Impreza STI (ROM AZ1N100M) with a Samsung S25+. Other
Subarus may work but haven't been tried. See [NOTES.md](NOTES.md) for what has been tested.

**How to use it:** see the [user manual](MANUAL.md).

## Features

- **Connections:** K-line, CAN, or CAN + K-line together, with fast poll on K-line. Logging also works over a
  VAG KKL 409.1 K-line cable (since 0.76, tested with one FTDI cable)
- **Dashboard:** dials, tiles or live graphs, lowest/highest values, per-parameter alarms with a
  beep, optional redline and knock warnings, night mode
- **Your layout:** drag gauges into order, set everything up offline, and save it as a profile
- **CSV logs** in RomRaider's format, in `Download/ZZubiRomer`. A log is saved when the car is
  switched off, or optionally carries on in the same file when it's back on. Optionally the rear
  defogger button starts and stops recording, as in RomRaider.
- **Background logging** with the screen off or another app open
- **Trouble codes:** read, save and clear
- **Learning values:** IAM, A/F learning and the fine knock-learning table, saved as a picture and CSV
- **Logs page:** open a saved log on the phone, with each channel's graph stacked, a cursor that reads every
  value, pinch zoom and a jump to the next knock, and a MAF scaling tool that works out corrected MAF Sensor
  Scaling values from closed-loop trims or the wideband
- **CAN bus page:** listen to the OBD port's CAN bus, find what a button changes, keep named codes (with known
  Subaru messages from comma.ai's opendbc and a 2016 WRX capture built in), and send test frames within safe limits
- **Performance:** 0-100 km/h, 0-60 mph and quarter-mile timer with a time slip, and a road dyno
  with a dyno sheet, from saved car profiles. Save or share both, and compare up to 4 saved pulls on one chart.
- **Parameters:** standard, Extended, calculated and switches, filtered to the connected ECU, with
  a scan that hides the ones it won't answer
- **External sensors:** a wideband or other serial gauge (Innovate, AEM, PLX and others) on a
  USB-serial adapter, shown and logged alongside the ECU's values
- **ROM editor:** open a ROM (.bin or .hex) with RomRaider's or EcuFlash's definitions, change its
  maps, and save it with the checksums corrected. A live trace shows where the engine is on a map,
  and can record every cell it visits. Maps can be shown as 2D or 3D graphs, in metric or
  imperial units.
- **Read ROM from ECU (beta):** copy the ECU's whole ROM to a file on the phone, checked block by
  block. For SH7058 ECUs flashed over CAN. Works on a 2014 STI (since 0.62).
- **Flash (beta):** compare a ROM with the ECU block by block, and a test write with the flash
  locked, using FastECU's SH7058 CAN kernel. Real writes are built but for bench testing only;
  flash the car with EcuFlash for now. See the manual's Flash section.
- **Definitions included:** RomRaider's `logger_STD_EN_v370.xml` and an ECU definition file. You can
  load your own.
- Four skins

Not included: TCU logging.

## Safety

- Reading values doesn't change anything in the ECU. **Clear codes does:** it sends an ECU reset,
  which clears the trouble codes **and the learned values**. The app asks first. Do it with the
  ignition on and the engine off.
- **Flashing can leave the ECU unable to start.** Real writes stay switched off until they've been
  tested on a bench ECU. See [docs/flashing-feasibility.md](docs/flashing-feasibility.md).
- Don't operate the phone while driving.
- There is no warranty. You use it at your own risk.

## Install

You need Android 10 or newer, an OpenPort 2.0, and a USB data cable or OTG adapter. For logging only, a VAG KKL
409.1 K-line cable can replace the OpenPort.

1. Download the newest `ZZubiRomerV<version>.apk` from this repository's **Releases** page, if one
   has been published. Otherwise build it (below).
2. Open it on the phone and allow installing from that source.
3. **Take the micro-SD card out of the OpenPort** and plug it into the car and the phone.
4. Turn the ignition on, choose a connection on the **Connect** page, press **Connect** and allow
   USB access.

| Connection | Use it for |
|---|---|
| K-line | Standard and Extended parameters. Slower. |
| CAN | Fast, standard parameters. The ECU may refuse Extended ones. |
| CAN + K-line | Both at once, where the car supports both. |

Then tick parameters on the **Parameters** page, watch and **Record** them on the **Dashboard**, and
use **Diagnostics** for trouble codes, learning values, the ROM editor and flashing, and
**Performance** for timed runs and the road dyno, and **Logs** to look through a saved log.

If the cable isn't found or stops responding, check the USB cable first. The phone has to power the
OpenPort, so some phones may need a powered OTG hub.

## Build

Open the folder in Android Studio and press Run, or with JDK 21 and the Android SDK installed:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. All the artwork (the
launcher icon, the themed icon and the banner logos) is generated by `tools/make_logo.ps1` from
one design, saved as `tools/icon.svg`.

## Licence and credits

GNU General Public License, version 3 (see [LICENSE](LICENSE)). This is a derivative of RomRaider,
which is licensed under the GPL "version 2 or any later version"; ZZubiRomer takes up version 3.

- [RomRaider](https://github.com/RomRaider/RomRaider): the logger this is ported from and its
  definition files. ZZubiRomer doesn't use RomRaider's artwork.
- The OpenPort 2.0 USB commands come from the open-source Linux
  [J2534 library](https://github.com/dschultzca/j2534) by NikolaKozina and Dale Schultz
- Flashing is a port of [FastECU](https://github.com/miikasyvanen/FastECU)'s "subarucan"
  method (GPL v3) by miikasyvanen and the FastECU contributors. It uploads the
  `ssmk_can_tp_sh7058.bin` kernel from
  [FastECU-kernels](https://github.com/miikasyvanen/FastECU-kernels/tree/686043e2b11ef0d9097dbdc3ad96231dc07fff5b)
  (GPL v3), built on fenugrec's npkern and rimwall's work; see
  `app/src/main/assets/flash/KERNEL-SOURCE.txt`. EcuFlash's kernels are not used.
- USB-serial adapters: [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) (MIT)

Subaru, WRX and STI are trademarks of their owner and are used only to describe compatibility and
the skins.
