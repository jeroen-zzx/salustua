<h1 align="center">Salustua</h1>

<p align="center"><b>One app for all your training. On your phone, without an account.</b><br>
<i>Salus tua</i> is Latin for "your health".</p>

<p align="center">
  <img src="docs/images/hero.webp" alt="Salustua on an unfolded phone during a ride, with a run and a strength workout beside it" width="100%">
</p>

<p align="center">
  <a href="https://github.com/jeroen-zzx/salustua/releases/latest"><b>Download</b></a> ·
  <a href="#installing"><b>Install with Obtainium</b></a> ·
  <a href="#everything-it-does"><b>Everything it does</b></a>
</p>

- **Eight sports**: running, cycling, walking, exercise bike, rowing, strength, tennis and padel, and imports of anything else.
- **Yours alone**: no account, no ads, no tracking. Maps and weather are off until you switch them on; without them the app
  does not use the internet.
- **Works with what you have**: cheap H59 bands, Bluetooth heart rate straps, cadence sensors and exercise bikes.
- **Made for folding phones**, and just as good on any other with Android 14 or later.

## A look inside

<table>
  <tr>
    <td width="33%"><img src="docs/images/plans.webp" alt="Two running plans with their steps"></td>
    <td width="33%"><img src="docs/images/live.webp" alt="A ride that follows a plan, with the time left in this step"></td>
    <td width="33%"><img src="docs/images/segments.webp" alt="The segments of a run with distance, pace and heart rate"></td>
  </tr>
  <tr>
    <td valign="top"><b>Plan it</b><br>Intervals by time, by distance or until you tap, in blocks that repeat.</td>
    <td valign="top"><b>Do it</b><br>It vibrates and speaks at every step. Or tap <i>Segment</i> whenever you like.</td>
    <td valign="top"><b>See how it went</b><br>Every segment with its distance, pace and heart rate.</td>
  </tr>
  <tr>
    <td><img src="docs/images/strength.webp" alt="A strength workout with a superset and the rest counting down"></td>
    <td><img src="docs/images/route.webp" alt="The route and figures of a run"></td>
    <td><img src="docs/images/records.webp" alt="Records and minutes per week"></td>
  </tr>
  <tr>
    <td valign="top"><b>Lift</b><br>Supersets, rest, what you lifted last time, and the next day of your schedule.</td>
    <td valign="top"><b>Go outside</b><br>Route, pace, climb and weather, with kilometre times spoken along the way.</td>
    <td valign="top"><b>Get better</b><br>Records and progress for each sport.</td>
  </tr>
</table>

<sub>The workouts in these pictures are made up.</sub>

## Installing

- **With updates**: add `https://github.com/jeroen-zzx/salustua` to [Obtainium](https://github.com/ImranR98/Obtainium).
- **By hand**: take the APK from the [latest release](https://github.com/jeroen-zzx/salustua/releases/latest).

Needs Android 14 or later. In English and Dutch.

## Everything it does

**While you train**
- Meters you choose, in the size and order you choose, separately per sport and for a folded and an unfolded screen.
- Segments by one key, also from the notification, and names for them from warming up to cooling down if you like.
- Plans that vibrate and speak at every step. An H59 band can vibrate along (new, and not yet proven on every band).
- Sets, repetitions and weights, freely or along your own days of training, with warm-up sets and which plates go on the bar.
- Push-ups, sit-ups and pull-ups that the phone counts: with your nose on the screen, against your chest or in your pocket. Freely, towards a number, or as a challenge of 30, 60 or 90 days that goes by your own test.
- Strokes on a rowing machine, counted by the phone in your trouser pocket, with strokes per minute, power and distance as you go (new, and not yet proven on a real machine). You can always correct the number, or enter it all by hand.
- Progress for every sport and exercise, from a week up to three years.
- A voice that tells what you choose, every so many kilometres or minutes: distance, pace, speed, time and heart rate.
- Training by heart rate or by pace: a warning when it gets too high or too low, too fast or too slow.
- Your route while you are on it, over a map if you want.
- How it goes on your lock screen: time, distance, pace, heart rate, the step of your plan or the rest that counts down.
- Goes on with the screen off, and says so when the phone stops GPS to save its battery.
- Score keeping for tennis and padel.
- Keys for the music or podcast of any app, and a video app next to it or a small window on top of it.
- Pausing by itself outside, and pausing or stopping from the notification.

**Afterwards**
- A history with charts, routes and heart rate zones, weekly goals, training load and records.
- The same route again: how much faster or slower than last time, and than your fastest.
- Fitness and fatigue as lines over months.
- Notes, and cutting a workout to length when you forgot to stop.
- Advice on going all out today, from sleep, resting heart rate and recent training.
- Heart rate limits per sport that learn from how hard it felt, or that you set yourself.
- Steps, sleep, resting heart rate and oxygen from Health Connect.

**Sensors**
- Heart rate, steps, battery and oxygen of an H59 band, also while Gadgetbridge is connected to it (measuring oxygen on
  demand is a trial: the command comes from a related ring).
- Exercise bikes, heart rate straps and cadence sensors that follow the Bluetooth standard. With a strap and a band at the same time the strap
  counts, and the band takes over when it falls silent.
- Rowing machines without a connection: power and distance are estimated from level, strokes and time. The phone
  can count the strokes.

**Your data**
- Goes to Health Connect if you want, from where an app such as Health Sync can pass it on to Strava.
- Imports GPX, TCX and FIT files and Strava exports, and exports TCX with your segments as laps.
- Backups, also by themselves in a folder you choose.
- A lock with a fingerprint, face or the phone's own lock.

## Please note

This is a hobby project, made for one person's phone, band and machines. It is unfinished, comes without support or
warranty, and may change or stop at any time.

- It is **not a medical device**. Heart rate comes from a cheap wrist sensor or a strap and can be wrong; never base health
  decisions on it.
- The advice on training and the heart rate limits are rules of thumb. When you do not feel well, do not go by them.
- Calories, power, oxygen, and the speed and distance of a rowing machine or exercise bike are estimates. GPS distance and climb have errors too.
- Not affiliated with Gadgetbridge, Strava, Health Sync, Samsung, VirtuFit or any other brand named here.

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
