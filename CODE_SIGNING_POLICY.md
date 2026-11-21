# Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by [SignPath Foundation](https://signpath.org/).

## What is signed
Only the Windows installer `FT8UA-<version>-setup.exe`, built from this repository by the GitHub Actions workflow
[`.github/workflows/windows.yml`](.github/workflows/windows.yml) (`tools/pack_windows.sh`). Nothing built outside that
workflow is signed. Third-party components bundled in the installer (Eclipse Temurin runtime, libraries in `lib/`) are
open source; their licenses are listed in [NOTICE](NOTICE).

## Team roles
- Committers and reviewers: [ut3utx-73](https://github.com/ut3utx-73) (UT3UTX)
- Approvers (sign releases): [ut3utx-73](https://github.com/ut3utx-73) (UT3UTX)

All team members use multi-factor authentication for GitHub and SignPath.

## Privacy
FT8UA connects to other systems only for the features listed below. Full list (Ukrainian):
[ft8ua.uaro.org.ua/download/#dani](https://ft8ua.uaro.org.ua/download/#dani), and in the app: *Довідка і звіт → Приватність*.

- **Diagnostic log (alpha versions 0.x only)** — sent to the UARO server every 6 hours and after a crash: callsign,
  decoded messages, QSOs, errors, settings with passwords, keys and e-mail removed. On by default in alpha builds and
  shown in the app; can be turned off (*Довідка і звіт*). Release versions (1.0+) do not send it.
- **PSK Reporter** — heard callsigns, frequency, SNR, own callsign and locator (can be turned off).
- **QRZ.com** — only if the user enters their own QRZ login or API key.
- **Remote access via ft8ua.uaro.org.ua** — only if the user enables it.
- **Service requests** — update check (ft8ua.uaro.org.ua), time sync (NTP), cty.dat prefix list, HAMQSL propagation data.

No data is sold or shared with third parties.

---

**Українською.** Підписується лише установник Windows, зібраний з цього репозиторію в GitHub Actions. Підпис — безкоштовно
від SignPath.io, сертифікат SignPath Foundation. Що програма надсилає в мережу — [ft8ua.uaro.org.ua/download/#dani](https://ft8ua.uaro.org.ua/download/#dani).
