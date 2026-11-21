# Privacy

FT8UA has no ads, analytics or counters. Log, settings and passwords are stored only on your device. Below is everything the app sends to the internet, where and when.

## What is sent
| Where | What | When |
|---|---|---|
| **PSK Reporter** (pskreporter.info) | your callsign and locator; who you heard: callsign, frequency, signal/noise ratio, time; app name and version | Options → Log → **Upload to PSK Reporter** (enabled by default); only after VOX is confirmed, not in test air |
| PSK Reporter | query for your callsign — who heard you | **Heard me (PSK)** on the “Map” and “Received me…” hints while transmitting |
| **QRZ.com** | QRZ login and password (only on qrz.com); correspondent callsigns for lookup | only if you connected to QRZ.com |
| QRZ Logbook | your QSOs (ADIF) with logbook API key | only if **Upload QSOs to QRZ Logbook** is enabled or upload button pressed |
| **UARO server** (ft8ua.uaro.org.ua) — remote access | device ID, callsign, version; screen (air, log, status) — only in your browser on the site | only if you enabled **Remote access**. The app checks the sign-in password itself; the server never sees it. Transmitting from the site needs a separate permission |
| UARO server — report | archive: version, platform, settings without passwords, PIN, keys and e-mail, event log, last QSOs and decodes; after crash — error text | **alpha version** (number 0.x) — automatically every 6 h and after a crash, with your callsign; off — toggle at top of “Help & report” or Options → Alpha version. Regular version — only with your consent (**Crash report — automatic**). Stored for up to 30 days, seen only by the author |
| UARO server — updates | "what is the latest version" request (includes your version number) | once every 12 hours (**Check automatically**) or by button; download and install — only by your action |
| Time servers (pool.ntp.org, time.google.com, time.cloudflare.com) | request for accurate time | automatically every 30 minutes and by **Sync time** button |
| hamqsl.com, country-files.com | propagation forecast and country directory requests | automatically, without your data |
| Esri (server.arcgisonline.com) | satellite map tile requests for displayed area | only when satellite layer is enabled on the “Map” |
| clients3.google.com | check if internet is available (lamp) | automatically, without your data |

## What is NOT sent
- QRZ passwords, API keys and remote access password — nowhere except to QRZ itself (login, password, key). They are not included in reports.
- Full log — nowhere except QRZ Logbook (if enabled). Reports include only the last 100 QSOs.
- Audio and WAV recordings — not sent.
- GPS coordinates — only for clock and locator on device; only locator is sent to network (to PSK Reporter).
- The app does not send QSL e-mails by itself: it opens your mail program, and you send the e-mail.

## How to disable
- PSK Reporter — Options → Log → **Upload to PSK Reporter**.
- QRZ — Options → QRZ.com → **Disconnect**.
- Remote access — Options → Remote access (disabled by default).
- Auto crash report — toggle at top of “Help & report” window.
- Auto update check — Options → Updates → **Check automatically**.
