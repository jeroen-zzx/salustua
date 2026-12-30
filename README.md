# Salustua

An open source sports app for Android, in the making. *Salus tua* is Latin for "your health".

It records exercise bike, rowing, running, walking, cycling, tennis, padel and strength workouts on the phone itself. It

- reads heart rate, steps, battery and oxygen of an H59 band, also while Gadgetbridge is connected to it (measuring
  oxygen on demand is a trial: the command comes from a related ring);
- reads exercise bikes, heart rate straps and cadence sensors that follow the Bluetooth standard;
- shows the meters you choose, in the size and order you choose, separately per sport and for a folded and an unfolded
  screen;
- splits a workout into segments with one key, with time, distance and heart rate for each, and names them from warming up
  to cooling down if you like;
- follows plans you make beforehand, with steps by time, distance or until you tap, and blocks that repeat. It vibrates and
  speaks at every step, on an H59 band too;
- learns per sport which heart rates are low, middle and high for you, from the kinds of segments you choose and how hard a workout
  felt, or takes your own limits;
- keeps sets, repetitions and weights of strength workouts, freely or along your own days of training, with supersets, rest
  per exercise, what you lifted last time, and the next day of your schedule ready for you;
- shows records and progress per sport;
- gives advice on going all out today, from sleep, resting heart rate and recent training;
- has keys for the music or podcast of any app, and with your permission shows which song plays;
- opens a video app next to it on the unfolded screen, or goes on as a small window on top of any other app;
- can be paused and stopped from its notification;
- keeps the score in tennis and padel;
- estimates power and distance for a rowing machine without a connection, from level, strokes and time;
- follows a run, walk or ride by GPS, with pace, kilometre times that it can speak, climb by barometer and pausing by itself;
- keeps a history with charts and routes, weekly goals and training load, next to steps, sleep, resting heart rate and
  oxygen from Health Connect;
- lets you set the shine, the colour and how strongly the light follows the phone;
- can be locked with a fingerprint, face or the phone's own lock;
- hands workouts to Health Connect, from where an app such as Health Sync can pass them on to Strava;
- imports GPX, TCX and FIT files and Strava exports, exports TCX, and makes backups, also by itself in a folder
  you choose.

Needs Android 14 or later. Maps (OpenStreetMap) and weather (Open-Meteo) are off until you switch them on; without
them the app does not use the internet.

## Please note

This is a hobby project, made for one person's phone, band and machines. It is unfinished, comes without support or
warranty, and may change or stop at any time.

- It is **not a medical device**. Heart rate comes from a cheap wrist sensor and can be wrong; never base health
  decisions on it.
- The advice on training and the heart rate limits are rules of thumb. When you do not feel well, do not go by them.
- Calories, power, oxygen, and the speed and distance of a rowing machine or exercise bike are estimates. GPS distance and climb have errors too.
- Not affiliated with Gadgetbridge, Strava, Health Sync, Samsung, VirtuFit or any other brand named here.

## Installing

Add `https://github.com/jeroen-zzx/salustua` to [Obtainium](https://github.com/ImranR98/Obtainium), or take the APK
from the releases.

## Building

`./gradlew :app:testDebugUnitTest :app:assemblePreview`, with JDK 17 and the Android SDK.

## Security

Every build, and once a week without one, looks up all libraries in the app at [osv.dev](https://osv.dev): a known flaw
stops the release. A new or changed library also stops it, until it is accepted in `app/gradle.lockfile`. Another check
looks for keys, passwords and personal data in the repository. Actions are pinned to an exact version, and the job that
publishes runs none of the project's code.

## Credits and licence

[AGPL-3.0](LICENSE). The protocol of the band was worked out from
[Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0). The icons follow [Lucide](https://lucide.dev)
(ISC). The typeface is [Outfit](https://github.com/Outfitio/Outfit-Fonts) ([OFL](third_party/outfit/OFL.txt)), the
blur behind the dock is [Haze](https://github.com/chrisbanes/haze) (Apache-2.0). The command to measure oxygen comes from
[colmi_r02_client](https://github.com/tahnok/colmi_r02_client). Maps are © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, weather data by
[Open-Meteo](https://open-meteo.com) (CC BY 4.0).
