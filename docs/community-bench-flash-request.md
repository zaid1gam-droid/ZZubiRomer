# Draft forum post: looking for a bench-flash volunteer

*(Draft to copy into a forum such as RomRaider, FastECU or a Subaru tuning community. Edit freely.)*

---

**Title:** Looking for someone with an SH7058 bench setup to help test an open-source Android flasher (Denso CAN, OpenPort 2.0)

Hi all,

I've been building **ZZubiRomer**, an open-source (GPL) Android port of the RomRaider logger. It talks to a **Tactrix OpenPort 2.0** over raw USB from the phone and already logs reliably over K-line and CAN. It also has a ROM editor that saves ROMs with corrected checksums. For now I still flash those ROMs with EcuFlash on a laptop.

I'd like to add **flashing from the phone** for Denso SH7058 CAN ECUs, built on the open-source work of **FastECU** (its `subarucan` flash method and its GPL SH7058 CAN kernel, which comes from fenugrec's nisprog/npkern). I've written up a feasibility study. The protocol is well understood. The kernel runs from RAM and survives a dropped USB connection as long as the ignition stays on, so a second device can reconnect and finish. The plan is to never touch the bootloader blocks.

**My car:** 2014 EDM STI, ROM `AZ1N100M`, Denso SH7058S, flashed over CAN. Cable: OpenPort 2.0 on an Android phone through USB-OTG.

**I won't test this on a car until it has survived abuse on a bench.** So I'm looking for someone who has, or can put together:

- a **spare Denso SH7058/SH7058S ECU** (ideally a 2008–2014 STI/WRX/Forester CAN unit)
- a **bench supply and harness** (12–14 V, ignition switch, CAN to an OBD socket)
- **boot-mode recovery** for the SH7058, i.e. a way to rewrite the whole ROM with the case open if something goes badly wrong
- ideally an OpenPort 2.0 and an Android phone, though I can send test builds and instructions

**What testing would look like** (step by step; you can stop at any point):

1. Read only: log in to the bootloader, upload the kernel, CRC-compare all 16 blocks against a known ROM, reset. Nothing erased.
2. "Test write" mode: the full flash flow with flash writes locked in the kernel.
3. Real write of a single calibration block, then pull the USB on purpose mid-write and kill the app, and check it recovers from the same phone, another phone and a laptop.
4. A deliberate power cut mid-write, to see whether the normal OBD flash path can still recover it.

Everything will be open source, and logs and results will be shared publicly. I'm happy to cover postage or a donor ECU if that helps. It's a hobby project, though, so I can't offer much more than thanks and credit.

If you're interested, or know someone with a bench setup who might be, please reply here or send me a private message.

Thanks!
