# Nivert

[Polska wersja: README.pl.md](README.pl.md)

An Android launcher with widgets and three themes: **Fluid glass**, **Palette** and **Classic**.
This is a test version. The interface is in English or Polish, following your phone's language.

<p align="center">
  <img src="docs/zrzuty/home.jpg" width="24%" alt="Home screen in the Fluid glass theme: weather, phone status, quick controls and icons">
  <img src="docs/zrzuty/today.jpg" width="24%" alt="Today view: home screen mode, weather, photos, checklist and screen time">
  <img src="docs/zrzuty/theme.jpg" width="24%" alt="Theme choice: Fluid glass, Palette, Classic">
  <img src="docs/zrzuty/settings.jpg" width="24%" alt="Nivert settings">
</p>

## What it does
- **Widgets:** a clock in three styles, weather, calendar, day arc, checklist, habits, steps, phone and headphone battery, currencies, quick contacts, notifications, timer, music, photos, calculator and screen time. Many of them open into a card with details, such as a currency converter or steps from the last 7 days. They can be stacked, and widgets from other apps can stand next to them
- **Widget creator:** your own card made of blocks, such as the time, weather, steps and battery
- **Three themes**, light and dark. In Fluid glass, cards refract the wallpaper and show rain, snow and fog on the glass
- **3D wallpaper:** the person in your photo stands in front of the clock and moves as you tilt the phone. One photo for the home and lock screens
- **Animations** for changing pages and unlocking: Accordion, Cascade and Domino
- **App library** with categories, folders, dock, app lock and hidden apps, and home screen modes for different times of day
- **Search** for apps and contacts, with a calculator and a currency and unit converter
- **Icons:** Colour, Dark, Tinted and Glass styles, plus icon packs and websites added from the browser
- **Island** at the top of the screen: music, timer, download progress and new notifications
- **Screen time** with your own daily limit and a comparison with yesterday
- **Backup** to a file, with optional password encryption

## Installation
Android 10 or newer. The full glass effect needs Android 13.

1. Download `Nivert.apk` from the [latest release](https://github.com/k0k0n/nivert/releases/latest).
2. Open the file and allow your browser or file manager to install apps.
3. Press the home button and choose **Nivert**.

Nivert finds later versions on its own, in **Nivert settings → Updates and what's new**.

### Android blocks notification access
On Android 13 and newer, this access can be blocked at first for apps installed from outside a store (*Restricted settings*).

1. Try to turn on notification access for Nivert. The system will say that the setting is restricted.
2. Open **your phone's Settings → Apps → Nivert**.
3. Tap the three-dot menu and choose **Allow restricted settings**.
4. Turn the access on again.

On Samsung phones, **Auto Blocker** may stop the installation (Settings → Security and privacy → Auto Blocker). Turn it off to install Nivert.

## Privacy
No account, no ads, no tracking. Every permission is optional. Details: [PRIVACY.md](PRIVACY.md).

## Reporting bugs
Open an [issue](https://github.com/k0k0n/nivert/issues/new/choose) in English or Polish, with your phone model, Android version and Nivert version.
Issues are public, so cover anything private in your screenshots.

## For developers
Kotlin 2.0 and Jetpack Compose, one activity, `minSdk 29`, `targetSdk 36`, Java 17. Code comments are in Polish.

```bash
./gradlew testReleaseUnitTest   # tests, including the whole launcher without an emulator
./gradlew lintRelease           # Android Lint
./gradlew assembleDebug         # APK for testing
```

- `app/src/main/java/app/nivert/launcher/`: all of the code
  - `StartScreen.kt`: the order of home screen layers. The state is in `StartStage.kt`, whose description says what is in the `Start*.kt` files
  - `LauncherViewModel.kt`: home screen layout, app list and saving
  - `LauncherStateCodec.kt`: format of the saved state and backups
- `app/src/main/res/raw/changelog.md`: changes in the current version, also used as the release notes

Every push to `main` runs the tests and lint, then builds a signed APK and publishes the release `v<versionName>-b<versionCode>`.
A release is created only when `app/build.gradle.kts` has a new `versionCode` and `versionName`.

## License
[GPL-3.0](LICENSE). You may use, change and share Nivert, but changed versions you share must also be open source under this license.

Weather data: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0). Exchange rates: [Rates By Exchange Rate API](https://www.exchangerate-api.com), and [NBP](https://api.nbp.pl/) in Poland. Separating people from the background in photos: [U²-Net](https://github.com/xuebinqin/U-2-Net) (Apache 2.0, [licence](licenses/U2-Net.txt)).
