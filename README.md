# J-Trak

J-Trak is an Android app for precision juggling practice. It watches you through your phone's camera, finds the peak of every throw, and shows how consistent your throws are, in each round and over weeks of practice.

![A four-ball round: each throw flashes one of two circles above the juggler while the points add up](docs/images/roundstart.gif)

I'm working on four and five balls, and my throws kept wandering. So I made this app to help me see it and fix it. Maybe it'll help you too. It's free and open source. There's a quick tour at [jtrak.app](https://jtrak.app).

## Why target practice

More balls leave less room for a stray throw. J-Trak puts two circles, the targets, at the top of your pattern, and you try to peak every throw inside them. One way to use it: raise the targets to four-ball height and practice with three until your throws group tightly, then add a ball.

## Features

**While you juggle**

- **Targets that fit your pattern.** Throw a few, tap **Suggest**, and the targets go where your throws peak. Drag to move or resize them.
- **Feedback on every throw:** a flash, a sound and a buzz tell you whether it hit.
- **A fun point system.** A throw earns more the closer it peaks to the center of the target. Juggle 10 seconds without stopping and points double; after 20 seconds they count four times. [See if you can improve each time](https://www.imdb.com/title/tt0701060/quotes/?item=qt3100075&ref_=ext_shr_lnk).
- **Three modes:** **Basic**; **Beat**, with a metronome for an even tempo; and **Sniper**, where the targets shrink over the last 20 seconds.
- **3, 4 or 5 balls,** ordinary or LED. No special equipment. Five-ball (and more) tracking is not fully trained and tested yet ([CONTRIBUTORS WANTED](#can-you-juggle-five-or-more)).

**After each round**

![The dots of a round fill in around the two targets, then the view switches to the paths of the throws](docs/images/peakstrails.gif)

- **Picture:** a dot for every peak, light early in the round and dark late, or the full path of each throw.
- **Numbers:** accuracy, left against right, how far your peaks spread, tempo, and how the end of the round compared with the start.
- **Charts:** whether your pattern creeps up, down or sideways as the round goes on.

![Scrolling through a round's numbers and charts](docs/images/endofround.gif)

**Over time**

Like a fitness app, J-Trak keeps a log of your practice.

![The round history: trend charts, a practice calendar and a list of rounds](docs/images/history.gif)

- **Trends** in points, spread and accuracy, with tempo, longest run and beat steadiness if you want them.
- **A practice calendar** of the days you juggled.
- **Every round, ready to reopen,** up to the newest 1000. Limit the list to one ball count or round length to compare like with like.
- **Patterns:** label a round with a name or siteswap, such as `552`.
- **Export and import,** so your history can move to another phone.

## Privacy

The app has no network permission. Your video is analyzed on the phone, and nothing leaves it unless you export a file yourself.

## What you need

- A 64-bit ARM phone with Android 8.0 or newer and a front camera, ideally one that records at 60 fps.
- Juggling balls in red, green, blue, purple, white or light blue. A different color for each ball works best. LED balls need to be switched on.
- Something to prop the phone up sideways, about 6.5 feet (2 m) away.

## Installing

### Android

1. On your phone, download the APK from the [latest release](https://github.com/fraziern/j-trak/releases/latest) and open it.
2. If Android asks, allow your browser to install unknown apps.
3. Open J-Trak. A short tutorial walks you through the setup.

J-Trak does not update itself, so look at the release page for new versions. Installing one over the old one keeps your history.

**To build it yourself,** you need git, JDK 21 and the Android SDK ([setup](docs/android.md)). With USB debugging on and the phone plugged in:

```bash
git clone https://github.com/fraziern/j-trak.git
cd j-trak/android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Desktop (in development)

A browser version for desktop Chrome or Edge has the same basic idea, with a webcam or a video file. It is still in development and differs from the Android app, for example in how it scores. You need [Node.js](https://nodejs.org/) 22.18 or newer, and ideally a GPU:

```bash
git clone https://github.com/fraziern/j-trak.git
cd j-trak/web
npm install
npm run build
npm run preview    # open http://localhost:4173
```

The [user guide](docs/user-guide.md) covers how to use it.

## Quick start

A short tutorial in the app walks you through this:

1. **Prop up the phone** sideways with the front camera facing you, and tap **Ready**.
2. **Start with three balls and throw a few times.** Each throw leaves a dot at its peak.
3. **Tap Suggest** to put the targets around your peaks. **Edit targets** moves and resizes them.
4. **Tap Start,** step back during the countdown, and aim for the circles.
5. **Look at the dots.** If they're scattered, that's what to work on next.

**For the best tracking,** turn the lights on, stand in front of a plain wall with no window behind you, and wear a plain shirt that doesn't match your balls. Place the phone so it can see your hands and your highest throw ([more tips](docs/user-guide.md#best-setup-for-tracking)).

## Good to know

- J-Trak has been tested on one phone (a Galaxy Z Fold 7), mostly indoors, with one juggler and a few sets of balls. Other phones, rooms and balls may track less well.
- Five balls are supported, but the tracking is not fully trained and tested for them yet, so expect more missed throws than with three or four.
- Phones get warm in long rounds, and tracking slows down. Start cool, unplug the phone, and rest between rounds ([more](docs/user-guide.md#android-app-heat-in-long-rounds)).
- Uninstalling the app deletes your history, so export it first.

## Can you juggle five or more?

I'm looking for videos of **five or more balls** to finish training and testing J-Trak for five, and to go beyond it. If you can help, the mobile app has a video submission feature in the settings menu. TIA!

## More information

- [User guide](docs/user-guide.md#android-app): every feature and setting, and troubleshooting
- [Development notes](docs/development.md) and [Android setup](docs/android.md): for contributors
- [Training](training/README.md): the ball detector and how to train your own
- [Deployment](web/DEPLOYMENT.md): hosting the web app
- Specifications: [Android](android/SPEC.md), [web](web/SPEC.md)

## License

[AGPL-3.0](LICENSE). The ball detector is based on Ultralytics YOLO (AGPL-3.0). If you distribute the app or host a modified version, you must offer its source to its users: see the notes for [Android](android/DEPLOYMENT.md#8-agpl-30-obligations-for-a-distributed-apk) and the [web app](web/DEPLOYMENT.md#4-agpl-30-obligations).
