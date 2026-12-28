# Salustua

An open source sports app for Android, in the making. *Salus tua* is Latin for "your health".

The goal is one app that records indoor cycling, rowing and running, with heart rate from a cheap band, and hands
the workouts to Health Connect. This first version is only a **sensor test**. It

- reads the live heart rate of an H59 band, also while Gadgetbridge is connected to it;
- reads exercise bikes, heart rate straps and cadence sensors that follow the Bluetooth standard;
- saves a measurement as a workout in Health Connect;
- keeps a log to share.

Needs Android 14 or later. The app has no internet access.

## Please note

This is a hobby project, made for one person's phone, band and machines. It is unfinished, comes without support or
warranty, and may change or stop at any time.

- It is **not a medical device**. Heart rate comes from a cheap wrist sensor and can be wrong; never base health
  decisions on it.
- Later figures such as calories, power and rowing distance will be estimates.
- Not affiliated with Gadgetbridge, Strava, Health Sync, Samsung, VirtuFit or any other brand named here.

## Installing

Add `https://github.com/jeroen-zzx/salustua` to [Obtainium](https://github.com/ImranR98/Obtainium), or take the APK
from the releases.

## Building

`./gradlew :app:testDebugUnitTest :app:assemblePreview`, with JDK 17 and the Android SDK.

## Credits and licence

[AGPL-3.0](LICENSE). The protocol of the band was worked out from
[Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0).
