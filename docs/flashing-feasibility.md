> This study was written on 9 Dec 2026, when the app was called RR Logger. It was renamed ZZubiRomer at version 0.50.

# Flashing from the phone: feasibility study

**Status:** research only. No flashing code is in ZZubiRomer, and none should go in until the bench tests in section 7 have passed.
**Car:** 2014 EDM Subaru STI, ROM `AZ1N100M`, ECU ID `8B32783107`, Denso SH7058S (1 MB flash), reflashed over CAN (`subarucan` in EcuFlash).
**Studied:** FastECU at commit [`2b78301`](https://github.com/miikasyvanen/FastECU/tree/2b7830156de3ada116583f83a5ecee87c9a06c5c) (5 Dec 2026) and FastECU-kernels at commit [`686043e`](https://github.com/miikasyvanen/FastECU-kernels/tree/686043e2b11ef0d9097dbdc3ad96231dc07fff5b) (28 Nov 2026).
**Date:** 9 Dec 2026.

Links below are pinned to those commits, so line numbers stay correct even after the projects change.

---

## Short answer

**Go for a bench-tested port. No-go for flashing the car until then.**

- FastECU already has everything needed for this exact ECU. There is a flasher for "Denso SH7058S 2007+ CAN" whose alias is literally `subarucan`. It has a flashing kernel **with full source code**. And on Linux it drives the OpenPort 2.0 with the same text commands ZZubiRomer already uses on the phone.
- ZZubiRomer's existing CAN link is about 80 % of the transport a flasher needs. The flash logic itself is roughly 1,000–1,500 lines of Kotlin plus tests. It's a weeks-of-evenings job, not months.
- **The blocker was the licence, not the code.** FastECU and its kernels are GPL **v3**, and the app (then called RR Logger) was GPL v2. **Done 9 Dec 2026:** it is now GPL v3 (section 1), which is allowed because RomRaider is "v2 or later".
- **The kernel survives a dropped phone.** It runs from RAM, keeps the ECU's watchdog fed and never times out. While the ignition stays on, a new phone or laptop can reconnect and redo the write, and FastECU's own flow is built for exactly that (section 5). Two catches need bench proof, though. One is a hang in the kernel's CAN receive code. The other is whether the car's own bootloader can still be reached after a power loss mid-write.
- Don't test on the car first. Test on a spare SH7058 ECU on the bench, with someone who can recover it in boot mode (section 7).

---

## 1. Licences: can ZZubiRomer reuse FastECU's code and kernels?

| What | Licence | Where it says so |
|---|---|---|
| FastECU (the PC app, including the SH7058 CAN flasher) | GPL v3 | [`LICENSE`](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/LICENSE), [`README.md`](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/README.md) ("licensed under GPLv3") |
| FastECU-kernels (kernel source and prebuilt `.bin` files) | GPL v3 "or any later version" | [`COPYING.txt`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/COPYING.txt), [`README.txt`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/README.txt), file headers such as [`main.c`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/main.c) ("(c) fenugrec … GPLv3") |
| ZZubiRomer (RR Logger until 0.50) | GPL v3 since 9 Dec 2026 (`ZZubiRomer/LICENSE`); GPL v2 before that | README and `NOTES.md` record the change |
| RomRaider (what ZZubiRomer is derived from) | GPL v2 **or later** | e.g. [`ECUExec.java` header](https://github.com/RomRaider/RomRaider/blob/master/src/main/java/com/romraider/ECUExec.java) |

What this means (not legal advice):

- **GPL v3 code can't go into a GPL v2-only app.** A Kotlin rewrite of FastECU's flash routine (its command layout, seed/key tables and payload cipher) would count as a derived work of GPL v3 code. RR Logger couldn't ship it while it was GPL v2.
- **The fix is easy and legitimate.** RomRaider allows "version 2 or any later version", so ZZubiRomer can be relicensed to GPL v3 (or "GPL v2 or later", shipped as v3). ZZubiRomer's new code is the user's own, so the user can make that choice. To do it, replace `LICENSE` with the GPL v3 text, add a note to the README and NOTES, and keep RomRaider's copyright notices. After that, FastECU-derived code is fine.
- **The kernel `.bin` is a separate program.** It runs on the ECU, not the phone, and gets sent over the cable as data. Bundling it next to the app is arguably "mere aggregation", which even GPL v2 allows. Once ZZubiRomer is GPL v3 the question goes away anyway. Either way, GPL v3 requires the matching source to be offered. Link the exact FastECU-kernels commit, or better, build the `.bin` ourselves from that commit (section 6).
- **Credit to give:** FastECU (miikasyvanen), the kernel authors fenugrec and rimwall (the kernel comes from fenugrec's nisprog/npkern), and FastECU's contributors as listed in its README.
- **Still off-limits:** EcuFlash's kernel ("OpenECU Subaru SH7058 OCP CAN Kernel V1.07") is Tactrix's. It must not be copied, extracted or bundled. FastECU's kernel is a different, independent program, so nothing from EcuFlash is needed.

---

## 2. Does FastECU have its own SH7058 CAN kernel, with source?

**Yes.** Source and binaries live in the separate repo [miikasyvanen/FastECU-kernels](https://github.com/miikasyvanen/FastECU-kernels/tree/686043e2b11ef0d9097dbdc3ad96231dc07fff5b). The prebuilt binaries are also copied into FastECU's own [`kernels/`](https://github.com/miikasyvanen/FastECU/tree/2b7830156de3ada116583f83a5ecee87c9a06c5c/kernels) folder.

- FastECU's protocol table maps `alias="subarucan"` ("Subaru … 32bit DBW Denso 2007+ CAN (SH7058S/1MB)") to the kernel **`ssmk_can_tp_sh7058.bin`**, loaded at RAM address **`0xFFFF3000`**. See [`config/protocols.cfg` line 349](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/config/protocols.cfg#L349). The same section has variants for COBB and EcuTek-flashed ECUs. A stock `AZ1N100M` ECU uses the plain one.
- The kernel is built by [`compile.sh`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/compile.sh) as `build "SH7058 Denso CAN-TP kernel" SH7058 CAN_TP FLASH`, using the [`Makefile`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/Makefile), the linker script [`ldscripts/lkr_subaru_7058.ld`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/ldscripts/lkr_subaru_7058.ld) and [`doc/COMPILING.txt`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/doc/COMPILING.txt). It needs a SuperH cross-compiler (`sh-elf-gcc`).
- The main source files:
  - [`cmd_parser.c`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/cmd_parser.c): the command loop, the CAN/ISO-TP receive and send code, and every command handler.
  - [`iso_cmds.h`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/iso_cmds.h): the command numbers.
  - [`platf.h`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/platf.h#L29): buffer sizes and the watchdog period.
  - [`pl_flash_705x_180nm.c`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/pl_flash_705x_180nm.c): SH7058 erase and write, following the Renesas datasheet procedure.
  - [`mfg_ssm.c`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/mfg_ssm.c): Subaru board setup, i.e. the watchdog pin PB15 and the flash-write-enable pin PD8.
  - [`platf_7055.c`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/platf_7055.c#L56): the timer interrupt that toggles the watchdog.
  - [`doc/SubaruKernel.txt`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/doc/SubaruKernel.txt): Subaru-specific notes (external watchdog, FWE pin, UBC write trap).
- The kernel announces itself with an ID string such as "FastECU Subaru SH7058 iso15765 Kernel v1.00".
- One gap: FastECU-kernels is a fork lineage of fenugrec's npkern. Its version header is filled in at build time (`NPK_COMMIT "x-N/A"`), so we can't prove the checked-in `.bin` matches the source byte for byte. **Build it ourselves** from the pinned commit and compare against the shipped `.bin`. If they differ, use our own build and record why.

---

## 3. The flash sequence for a 2014 EDM STI (FastECU's `subarucan` method)

All of this is in [`modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp`](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp). The link is ISO 15765 (ISO-TP) at 500 kbit/s on 11-bit IDs: the tester sends on **0x7E0**, the ECU answers on **0x7E8**. That's the same setup ZZubiRomer's CAN logger already uses.

### 3.1 Before the kernel (talking to the ECU's own Denso bootloader)

| Step | Request (hex) | Expected reply | Notes |
|---|---|---|---|
| 0. Is a kernel already running? | `BE EF 00 01 01` | `BE EF …  41 <ID text>` | [line 188](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L188). If it answers, skip straight to 3.3. This is why EcuFlash's log shows "kernel get version" failing first: every tool asks this first. |
| 1. SSM ECU ID | `AA …` | `EA …` (5-byte ID, e.g. `8B32783107`) | Information only |
| 2. VIN / CAL ID / CVN | `09 02`, `09 04`, `09 06` | `49 02 …`, `49 04 …`, `49 06 …` | Standard OBD mode 09. CAL ID should read `AZ1N100M`: **check it matches the ROM file before going on.** |
| 3. Extended session | `10 03`, then `10 43` | `50 03` / `50 43` | Either may be refused. FastECU remembers which one worked. |
| 4. Security access, seed | `27 01` | `67 01 s1 s2 s3 s4` | [line 463](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L463) |
| 5. Security access, key | `27 02 k1 k2 k3 k4` | `67 02` | Key from `generate_seed_key()` ([line 1746](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L1746)) and `calculate_seed_key()` ([line 1896](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L1896)): 16 rounds of a small Feistel-style cipher over a table of 16 words and a 32-entry nibble table. About 40 lines; easy to port and unit-test. COBB and EcuTek ROMs use different tables (same file). |
| 6. Programming session | `10 02` (or `10 42`) | `50 02` / `50 42` | |

### 3.2 Uploading the kernel into RAM ([`upload_kernel()`, line 649](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L649))

1. Pad the kernel file to a multiple of 128 bytes. Then replace its last 4 bytes with a checksum so that the 32-bit word sum equals **`0x5AA5A55A`**.
2. Encrypt the whole payload with `encrypt_payload()` ([line 1947](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L1947)). It's the same cipher as the key, with 4 rounds and fixed keys `C85B 32C0 E282 92A0`.
3. `34 04 33 FF 30 00 LL LL LL` (RequestDownload to `0xFF3000`, length) → `74 20`.
4. Then 128-byte chunks: `B6 AA AA AA <128 bytes>`, one per address step. About 30 KB at most (the RAM window is `0xFFFF3000`, 36 KB), so around 230 messages.
5. `37` (RequestTransferExit) → `77`.
6. `31 01 02 02 02` (start routine: jump into the kernel) → `71`.
7. Ask for the kernel ID again (`BE EF 00 01 01`) to confirm it's running.

### 3.3 The kernel's own protocol (framing `BE EF <len hi> <len lo> <cmd> <args>`)

Defined in [`iso_cmds.h`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/iso_cmds.h) and handled in [`cmd_parser.c`, `cmd_loop()` line 1396](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/cmd_parser.c#L1396). A good reply echoes `cmd | 0x40`. An error reply is `7F <cmd> <code>`.

| Cmd | Name | Args | What it does |
|---|---|---|---|
| `01` | Kernel ID | – | Returns the ID text |
| `02` | CRC32 | addr (4), len (4) | CRC32 of flash in that range; FastECU's `crc32()` matches. **Correction (V2 port):** it's a reflected CRC32 with polynomial 0x5AA5A55A, not the standard zip polynomial (CRC of "123456789" = 80C032AB) |
| `03` | Read area | addr, len | Reads ROM (used for "read ROM") |
| `04` | Programming voltage | – | **Fake: always reports 560/50 = 11.2 V** ([line 434](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/cmd_parser.c#L434)). Don't trust it. Read battery voltage from the OpenPort instead (section 4). |
| `05` | Max message size | – | `0x200` (512 bytes) |
| `06` | Max block size | – | `0x1000` (4 KB flash buffer) |
| `20` | Flash enable | – | Runs the flash init checks and unlocks erase/write |
| `21` | Flash disable | – | Same checks, but locks erase/write. **"Test write" mode:** erase returns "OK" without erasing and commit only checks the CRC ([`pl_flash_705x_180nm.c` line 383](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/pl_flash_705x_180nm.c#L383)) |
| `22` | Write flash buffer | addr (4), 512 bytes | Copies into the 4 KB RAM buffer; 8 of these fill it |
| `23` | Validate buffer | addr, len (2), crc32 | Checks the RAM buffer's CRC; doesn't write flash |
| `24` | Commit buffer | addr, len (2), crc32 | Writes 4 KB to flash, re-reads it, compares CRC32 ([line 617](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/cmd_parser.c#L617)) |
| `25` | Erase block | addr (4) | Erases the erase block starting at that address ([line 505](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/cmd_parser.c#L505)) |
| `FF C8` (no `BEEF`) | Reset | – | Replies `FF C8`, then deliberately stops feeding the watchdog so the ECU reboots into the new ROM |

### 3.4 Write flow ([`write_mem()`, line 1025](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L1025))

1. **Compare.** Send a `02` CRC request for each of the 16 erase blocks and compare against the ROM file ([`check_romcrc()`, line 1173](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L1173)).
2. Send `05`, `06`, then `20` (real write) or `21` (test write).
3. For each block that differs ([`flash_block()`, line 1509](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L1509)):
   1. `25` erases the block (3 s reply timeout in FastECU).
   2. Repeat for every 4 KB of the block: 8 × `22` (512 bytes each, 800 ms timeout each), then `24` commit with the CRC32 of those 4 KB (3 s timeout).
4. **Verify.** Run all 16 CRCs again. Any mismatch means the write is reported as failed, with the message *"Don't power off your ECU, kernel is still running and you can try flashing again!"* ([line 1120](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L1120)).

### 3.5 Block layout (SH7058, 1 MB; [`kernelmemorymodels.h` line 192](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/kernelmemorymodels.h#L192))

| Blocks (EcuFlash names) | Address range | Size each |
|---|---|---|
| FB01–FB08 | `0x00000`–`0x07FFF` | 4 KB (8 blocks) |
| FB09 | `0x08000`–`0x1FFFF` | 96 KB |
| FB10–FB16 | `0x20000`–`0xFFFFF` | 128 KB (7 blocks) |

This matches your EcuFlash log exactly: 16 blocks, 4 KB up to `0x8000`, then `0x18000`, then `0x20000` each. The small blocks at the bottom hold the reset vectors and the Denso bootloader. **An Android flasher should refuse to erase FB01–FB08, full stop.** Map and calibration edits never touch them. If a ROM differs there, it belongs on a bench.

### 3.6 Timing

- FastECU's reply timeouts: 2 s for bootloader steps, 800 ms per 512-byte write, 3 s for CRC, erase and commit ([`flash_ecu_subaru_denso_sh7058_can.h`](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.h)). Pauses between bootloader steps are 50 ms.
- The kernel's watchdog timer is set for roughly 3.3–6.6 ms toggles (`WDT_MAXCNT 2060`, [`platf.h`](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/platf.h)) and runs from an interrupt, so slow host replies don't matter.
- Your EcuFlash run took about 11 s for two changed blocks. FastECU sends 512-byte writes with a reply after each (EcuFlash uses 2 KB), so expect it to be somewhat slower per block. A typical map change is still well under a minute. A full 1 MB write might take a few minutes. These are estimates; measure on the bench.

### 3.7 Two kernel bugs or risks found while reading

1. **A wrong erase address erases block 0.** `platf_flash_eb()` searches the block table for the address but starts at `blockno = 0`, and its "bad block" check can never trigger. So an address that isn't an exact block start quietly erases **FB01**, the block holding the bootloader ([`pl_flash_705x_180nm.c` line 383](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/pl_flash_705x_180nm.c#L383)). FastECU's PC side only ever sends correct block starts, so it's safe there. But a port **must** check every erase address against the 16-entry table, and must never send `25` for FB01–FB08. It's worth reporting upstream.
2. **The ISO-TP receive in the kernel never times out.** If the phone dies halfway through sending a multi-frame message (every 512-byte write is about 75 CAN frames), the kernel sits in `can_get_message()` waiting for the remaining "consecutive frames" and ignores anything else ([line 1285](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/cmd_parser.c#L1285)). See section 5 for what that means for recovery.

---

## 4. How FastECU drives the OpenPort 2.0, compared with ZZubiRomer

- **Windows:** FastECU loads the Tactrix J2534 DLL ([`serial_port/J2534_win.cpp`](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/serial_port/J2534_win.cpp)).
- **Linux:** FastECU skips the DLL and talks to the cable's USB serial port with the **same ASCII command set ZZubiRomer uses**: `ata`, `ato`, `ats`, `atf`, `att`, `atc`, `atz`, plus `atr 16` to read battery voltage and `atv` to set a pin voltage ([`serial_port/J2534_linux.cpp`](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/serial_port/J2534_linux.cpp)). So the cable's own firmware handles ISO-TP segmentation, flow control and padding. Neither FastECU nor ZZubiRomer cuts CAN frames by hand.
- **CAN setup for flashing** ([`serial_port_actions_direct.cpp`](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/serial_port/serial_port_actions_direct.cpp)): ISO15765, 500 kbit/s, 11-bit IDs, loopback off, flow-control filter 7E8 ↔ 7E0. Those are the settings ZZubiRomer's `OpenPort2CanLink.open()` already uses (`ZZubiRomer/app/src/main/java/dev/zzubiromer/transport/OpenPort2Link.kt`). No baud-rate or bus-timing change happens at any point. The kernel stays at 500 kbit/s on the same IDs, so nothing like EcuFlash's K-line speed switching is needed.

What ZZubiRomer has, and what a flasher still needs:

| Need | ZZubiRomer today (`OpenPort2.kt`, `OpenPort2Link.kt`) | Gap |
|---|---|---|
| Raw USB to the cable, `ata`/`ato`/`ats`/`atf`/`att`/`atc`/`atz` | Yes | – |
| ISO-TP send with padding, 7E0/7E8 flow-control filter | Yes (`TX_ISO15765_FRAME_PAD`, `FLOW_CONTROL_FILTER`) | – |
| Multi-frame receive | Yes; `exchange()` joins the start, data and end indications and skips `7F xx 78` "pending" replies | Needs to handle the kernel's `BE EF`-framed replies and `7F` errors that aren't SSM |
| Large sends (517-byte kernel writes, 132-byte kernel upload chunks) | Should work, since the cable segments any `att` up to 4,095 bytes, but logging has only ever sent short requests | **Test** large `att` writes. Wait for the TX-done indication before the next write, with a proper timeout on that indication |
| Long timeouts (3 s and up for erase/commit) | `exchange(request, timeoutMs)` takes a timeout | Fine; give each command its own timeout |
| Battery voltage | Not implemented | Add `atr 16` (FastECU reads pin 16 in mV). Refuse to start below about 12.5 V |
| Raw CAN channel (protocol 5) | Not implemented | Only needed for the ISO-TP hang recovery in section 5. Small addition |
| Seed/key, payload cipher, kernel upload, kernel client, block planner | None | The actual port; see section 6 |
| Keeping the phone awake and the USB connection alive | Logging is fine with short drops | Flashing needs a wake lock, screen on, no battery optimisation, a wired phone charger if possible, and no other app touching USB |

---

## 5. Recovery when the connection drops mid-flash

**What the code says:**

- **The kernel stays alive in RAM.** `cmd_loop()` is a `while (1)` with no idle timeout on CAN builds ([`cmd_parser.c` line 1396](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/cmd_parser.c#L1396)). The external watchdog is fed by a timer interrupt, not by the host ([`platf_7055.c` line 56](https://github.com/miikasyvanen/FastECU-kernels/blob/686043e2b11ef0d9097dbdc3ad96231dc07fff5b/platf_7055.c#L56)). It only goes away when the ignition is switched off or power drops, when it gets the `FF C8` reset command, or when it crashes.
- **An erase or commit that has started will finish.** Both run to completion inside the kernel. The host only waits for the reply, so losing the phone mid-command doesn't stop the flash operation halfway. Only the reply is lost.
- **A new tool can pick up the session.** FastECU's first step is always "is a kernel already running?" (`BE EF … 01`). If one answers, it skips security access and kernel upload ([line 188](https://github.com/miikasyvanen/FastECU/blob/2b7830156de3ada116583f83a5ecee87c9a06c5c/modules/ecu/flash_ecu_subaru_denso_sh7058_can.cpp#L188)). It then re-runs the 16-block CRC compare and rewrites only the blocks that differ. A half-written or blank block always shows as different, so it gets erased and written again. A different phone or a laptop running FastECU could do this, because it's the same kernel and protocol. **EcuFlash can't**: its kernel and protocol are different. You have to finish with the same family of tool that started.
- **Catch 1: the ISO-TP hang.** If the drop happened halfway through sending a 512-byte write, the kernel waits forever for the remaining consecutive frames and ignores new requests. A reconnecting tool would see "no kernel" and might try a full bootloader login, which won't work either. Fix: on reconnect, if the kernel doesn't answer, send up to about 80 dummy ISO-TP consecutive frames (`21 …`–`2F …`) as raw CAN on 0x7E0. That fills the kernel's buffer. The resulting junk message gets rejected as a bad command. Then ask for the ID again. This needs the raw-CAN channel from section 4, and **must be proven on the bench**.
- **Catch 2: powering off mid-flash.** With the ignition off, the kernel is gone. Whether the ECU can still be reflashed over OBD then depends on whether the Denso bootloader in the low 4 KB blocks still starts and accepts `27`/`34`/`B6` with a broken calibration area. The low blocks are never touched in a normal flash, so this is likely, but the sources don't prove it. **Test it on the bench**: erase a high block on purpose, power-cycle, and see whether a normal OBD flash recovers it.
- **What needs boot mode on the bench:** anything that kills the Denso bootloader itself, such as a damaged FB01–FB08, the "wrong erase address" bug above, or a corrupted reset vector. The SH7058 then has to be started in its factory boot mode with the case open: mode pins set, FWE held high, the chip's serial port wired to a USB-serial adapter, and 12 V from a bench supply. It is then programmed with a separate tool. FastECU doesn't offer SH7058 boot mode today (its README lists boot mode only for older Unisia Jecs ECUs). That's why the first tests need someone who already has this set up.

**What an Android flasher should do on any drop:** show "Leave the ignition ON. Don't start the car. Reconnect the cable or use another phone or laptop." Automatically retry reconnecting (kernel ID → flush → ID). Then resume with a CRC compare. Never send `FF C8` until the final verify passes.

---

## 6. Port plan and size estimate

New package `dev.zzubiromer.flash`, kept out of the logging code. Rough Kotlin sizes:

| Piece | Lines | Notes |
|---|---|---|
| Transport additions (`atr 16` voltage, raw CAN channel, TX-done waits, per-command timeouts) | 150–250 | Changes to `OpenPort2.kt` and `OpenPort2Link.kt` |
| Seed/key and payload cipher | 100 | Pure functions; test against known seed→key pairs from EcuFlash or FastECU logs |
| Bootloader login and kernel upload | 200–300 | |
| Kernel client (`BEEF` framing, the 11 commands, error decoding) | 250–350 | |
| Block planner, CRC compare, write/commit loop, final verify, resume | 250–350 | Hard rules: exact 16-block table only, never FB01–FB08, CAL ID and ROM ID must match |
| Fake ECU and kernel simulator for unit tests, including injected drops | 400–600 | Lets most testing happen without hardware |
| UI and safety checks (battery voltage, ignition-on prompts, wake lock, resume screen, logs) | 300–500 | |
| Kernel `.bin` built from FastECU-kernels source, with source link and build notes | – | Needs `sh-elf-gcc` on the PC |
| **Total** | **≈1,700–2,500** | Plus relicensing ZZubiRomer to GPL v3 first |

Rough effort: 3–5 weekends of coding and simulator tests, then several bench sessions. Order of work:

1. Relicense to GPL v3 (done 9 Dec 2026). Build the kernel from source and compare it with the shipped `.bin`.
2. **Read-only on the car (safe):** bootloader login, kernel upload, kernel ID, the 16-block CRC compare against your saved ROM, then `FF C8` reset. If you only read and compare, nothing is erased. That said, the ECU is sitting in a kernel rather than its own program, so do it engine off, ignition on.
3. **Test write on the bench, then on the car:** the full flow with `21` (flash locked). Erase pretends to succeed and commit only checks CRCs, so the whole data path is exercised without touching flash.
4. **Real write, bench only:** change one 128 KB calibration block, then pull the USB mid-write on purpose, kill the app, and switch the power off. Recover each time.
5. Only after all of that: one real write on the car, with a laptop and EcuFlash on hand as backup.

**Main risks**

- The phone or its USB hub drops out during flashing, which has already happened during logging. The kernel survives that, but recovery needs the ISO-TP flush to work and the ignition to stay on.
- Battery voltage sags during a long write (fan, lights). Use a charger or battery support, and check voltage before and during the write.
- The wrong-address erase bug in the kernel. Wrong CAL ID or ROM file. A COBB or EcuTek-modified ECU needs a different key table. Mitigation: strict checks before any erase.
- Licence mistakes. Mitigation: relicense first, credit properly, ship source.
- Flash wear: these chips are rated for about 100 erase cycles per block. That's fine for occasional tuning, but don't use flashing as live tuning.

**Bench hardware to test safely**

- A **spare Denso SH7058S ECU** of the same family (ideally 2008–2014 STI/WRX/Forester CAN), not the car's.
- A **12–14 V bench power supply** (3 A or more), with a switch for "ignition".
- A **bench harness or pigtail**: power, ground, ignition and CAN-H/CAN-L to an OBD socket (with a 120 Ω termination if the ECU board lacks it), so the OpenPort plugs in as on the car.
- **Boot-mode recovery**: an SH7058 boot-mode wiring setup (mode/FWE pins, a 5 V USB-serial adapter on the chip's SCI port) and software that can write a full ROM that way, plus a known-good full ROM image for that ECU.
- The same Android phone, USB-OTG hub and OpenPort 2.0 as in the car. A Windows laptop with EcuFlash and FastECU as reference tools.

---

## 7. Recommendation

**Go**, on these conditions:

1. Relicense ZZubiRomer to GPL v3 before any FastECU-derived code goes in. **(Done 9 Dec 2026.)**
2. Phase 1 is read and compare only, plus test-write mode. Nothing that erases.
3. No real write until a volunteer with a spare SH7058 ECU and boot-mode recovery has run steps 3–4 of section 6 on the bench. That includes the deliberate USB pulls and a power cut.
4. The flasher refuses FB01–FB08, checks every erase address against the block table, checks CAL ID and battery voltage, and never sends a reset before verify passes.

If no bench tester can be found, **no-go**: keep flashing on the laptop with EcuFlash. ZZubiRomer's ROM editor already produces correctly checksummed ROMs for it.
