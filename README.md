# Salustua

An open source sports app for Android, in the making. *Salus tua* is Latin for "your health".

It records exercise bike, rowing and running workouts on the phone itself. It

- reads the live heart rate of an H59 band, also while Gadgetbridge is connected to it;
- reads exercise bikes (cadence only), heart rate straps and cadence sensors that follow the Bluetooth standard;
- estimates power and distance for a rowing machine without a connection, from level, strokes and time;
- follows a run by GPS, with pace, kilometre times that it can speak, climb by barometer and pausing by itself;
- keeps a history with charts and routes;
- hands workouts to Health Connect, from where an app such as Health Sync can pass them on to Strava;
- imports GPX, TCX and FIT files and Strava exports, exports TCX, and makes backups.

Needs Android 14 or later. Maps (OpenStreetMap) and weather (Open-Meteo) are off until you switch them on; without
them the app does not use the internet.

## Please note

This is a hobby project, made for one person's phone, band and machines. It is unfinished, comes without support or
warranty, and may change or stop at any time.

- It is **not a medical device**. Heart rate comes from a cheap wrist sensor and can be wrong; never base health
  decisions on it.
- Calories, power and rowing distance are estimates. GPS distance and climb have errors too.
- Not affiliated with Gadgetbridge, Strava, Health Sync, Samsung, VirtuFit or any other brand named here.

## Installing

Add `https://github.com/jeroen-zzx/salustua` to [Obtainium](https://github.com/ImranR98/Obtainium), or take the APK
from the releases.

## Building

`./gradlew :app:testDebugUnitTest :app:assemblePreview`, with JDK 17 and the Android SDK.

## Credits and licence

[AGPL-3.0](LICENSE). The protocol of the band was worked out from
[Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0). The icons follow [Lucide](https://lucide.dev)
(ISC). Maps are © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, weather data by
[Open-Meteo](https://open-meteo.com) (CC BY 4.0).
