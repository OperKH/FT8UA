# FT8UA — in short

## Start in 3 steps
1. **Options → Station:** callsign and locator. Without them TX is disabled.
2. **Options → Transceiver:** how the app keys the radio.
   - **VOX** — audio from the phone goes to the radio's DATA input, VOX on the radio is on. The app can't read the radio's frequency: after every band change set the same frequency on the radio and press **Done**.
   - **CAT** — USB or Bluetooth cable. Select the model and port, then press **CAT test** and **PTT**.
3. **Level:** **Tuning tone** (10 s on air) and the 🔊 button. Raise the volume until the ALC barely moves.

The app keeps time by itself (internet, GPS, stations on air). On a phone, allow **Background operation**, otherwise receiving stops when the screen is off.

## Tabs
- **Air** — all stations you hear. A highlighted row means you are being called. “worked” — you already have a QSO with this station on this band. “new on band” — a new country on this band. Green “Received me…” — the station heard you. To call a station, swipe its row to the right on a phone or click it on a PC.
- **Calling** — the current QSO and the TX panel: **CQ**, QSO steps, **TX**. The app completes the QSO and logs it after RR73/73.
- **Spectrum** — the waterfall. Tap a clear spot to move your TX frequency there.
- **Map** — lines to your QSOs. **Heard me (PSK)** — who received you.
- **Log** — QSOs, filter, calendar with a daily report. Each QSO has **QRZ**, **QSL**, **Edit**.
- **Options** — each item has a note below it.

The band button at the top selects the frequency and shows the propagation forecast. The line with a dot below it is the station status: green — all OK; yellow or red — tap it to see the cause.

## AUTO
**AUTO** on the **Calling** tab — the app looks for CQs, calls and completes QSOs by itself. Turn AUTO off (Esc on a PC) and transmitting stops. Whom to call first and when to stop: Options → Autopilot. Stations from russia and belarus are never shown or called.

## Log, QRZ, QSL
- The log is copied automatically to “Downloads/FT8UA/<callsign>/ft8ua_log.adi”.
- ADI from other programs: Options → Log → **Import log (ADI)**.
- **QRZ.com** (subscription required): QSOs are uploaded to QRZ Logbook automatically; a QSL card can be e-mailed to the other station. Card design: Options → QSL card.

## From a computer
Options → Remote access. At home, open the address shown there in a browser. From outside, set a password and sign in at ft8ua.uaro.org.ua. Transmitting from there works only if you allowed it. After sign-in, the station page address contains your session: do not share it. A session lasts 4 hours. To close all sessions: Options → Remote access → «Sign out everywhere».

## Transceiver
For every radio: mode USB (or USB-D / U-DIG / DATA), filter not narrower than 2.7 kHz. Turn off noise reduction, NB, compressor and equalizer. FT8 transmits for 13 s continuously: run a QRP radio at no more than half its rated power.

**Control** (Options → Transceiver):
- **VOX** — the app only sends audio; TX is keyed by the VOX of the radio or interface (SignaLink). The app doesn't know the frequency: after a band change press **Done**.
- **CAT** — TX and frequency via cable commands. The radio follows the band selected in the app.
- **RTS / DTR** — TX via a serial port line (Digirig, home-made interfaces). Frequency via CAT if a model is selected.
- **OmniRig** (Windows) — if OmniRig already controls your radio: model **OmniRig (Windows)**, port **OmniRig 1** or **OmniRig 2**. The radio model, port and PTT are set up in the OmniRig window. The option appears only when OmniRig is installed.
- **Hamlib rigctld** (Windows, Linux, macOS) — if rigctld controls your radio: model **Hamlib rigctld**, port **rigctld 127.0.0.1:4532**. The radio model, port and baud rate are set when starting rigctld. The option appears when rigctld is running.

**Levels:**
- RX: empty-band noise in the green zone of the meter, not red. Adjust on the radio (USB/DATA output level), not the speaker volume.
- TX: **Tuning tone** (10 s on air) and the 🔊 volume in the app. Raise until power stops rising (ALC barely moves), then back off a little. An overdriven signal splatters onto neighbours and decodes worse.

## Not decoding / not transmitting / nobody hears me
Start with the lamp — the line with a dot under the band button. Tap it to see the cause.

### Not decoding
- Dark waterfall, level at zero — no audio. Check the cable, audio input (Options → Audio), radio output level; on a phone — microphone permission.
- Red waterfall, the lamp reports overload — lower the level on the radio (not in the app).
- Signals visible but no decodes — the radio frequency must match the app, mode USB (not LSB), filter ≥ 2.7 kHz.
- **Δt** beyond ±1 s for all stations — clock: **Sync time** (Options → Station).

### Not transmitting
- TX won't turn on — check callsign and locator (Options → Station); with VOX press **Done**.
- The app transmits but the radio doesn't. With VOX — check VOX on the radio (interface) and the volume. With CAT — **Radio check** (Options → Transceiver); port, model, CI-V and baud rate must match the radio menu.
- The radio switches to transmit but there is no power — in the radio menu select USB (not the microphone) as the transmit audio source; on a PC check the audio output and volume.
- CAT not responding — try another port, put ferrites on the cable; on a PC close other programs using the port. **CAT test** tries other baud rates itself and keeps the one the radio answers on.
- The radio shows two COM ports — only one is needed: the one where **CAT test** shows the frequency. If they are named Enhanced and Standard — Enhanced.
- The radio hangs in TX or power jumps — RF on the cable: ferrites, a shorter USB cable, lower power.

### Nobody hears me
- Open **Heard me (PSK)** on the **Map**. If you are heard, the cause is propagation or a pile-up, not your station.
- Check the level with the tone: ALC near zero. An overdriven signal is audible but not decoded.
- TX frequency — on a clear spot of the waterfall (**Spectrum** → tap) or **Auto-pick a free TX frequency**.
- Check the antenna and SWR. With CAT (ICOM) the app warns about high SWR or ALC and stops TX at SWR ≥ 3 (Options → Transceiver → **Alarms**).

### Other
| What you see | What to do |
|---|---|
| The phone “falls asleep” | Options → Notifications and background → **Background operation** → allow |
| “Audio lost”, TX stopped | USB audio dropped out from RF pickup during TX. Ferrites on both ends of the USB cable, a shorter cable, no USB hub, antenna away from the device. Then reconnect the cable |
| The app closed | An alpha version sends its log to the author by itself; a release version offers to on next start |

Still stuck? Message UT3UTX on Telegram: what you did and when.
