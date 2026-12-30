# Wordle Lite

An ad-free, instant Android client for the New York Times daily Wordle, with a home-screen widget.

![Wordle Lite — mid-game and solved](mockup.png)

## Why

The official app makes you sit through an ad that outlasts the puzzle. This one opens straight
into the board, plays the **exact same word** as NYT, and puts your streak on a 2×1 widget.

## Features

- **Same word as NYT.** It reads NYT's public daily endpoint, so hints and results always match
  what your friends are looking at.
- **No ads, no accounts, no analytics, no tracking.** One HTTPS request per day, and only when
  that day's word isn't already cached.
- **Correct puzzle number** in the share text — `Wordle 2,019 4/6` with the standard emoji grid.
- **2×1 home-screen widget** showing today's status and your streak, one tap to play.
- Tile-flip reveal, haptics on a rejected word, and a result panel that replaces the keyboard
  once you're done.
- **The answer is never visible until the puzzle is over.**

## Install

Download the APK from the [latest release](../../releases/latest) and open it on your phone.

Android will warn about installing from an unknown source, and Play Protect will flag it as
"unsafe app blocked" — that is simply what a self-signed APK looks like. Tap **More details →
Install anyway**.

Requires Android 8.0 (API 26) or newer. Tested on a Pixel 11 Pro.

## Build

No Gradle, no AndroidX. The whole build is `aapt2 → javac → d8 → zipalign → apksigner`, which
keeps it fast and dependency-free.

```bash
./toolchain/setup.sh   # one time: JDK 17 + Android SDK 35 into toolchain/ (~800 MB, no sudo)
./build.sh             # -> dist/wordle-lite.apk
```

`build.sh` honours `JAVA_HOME` and `ANDROID_HOME` when they are already set, so CI uses the
runner's SDK rather than the local one. `VERSION_CODE` and `VERSION_NAME` are overridable.

### Tests

The scoring and puzzle-number logic is pure Java, so it runs on the JVM with no device or
emulator:

```bash
javac -source 8 -target 8 -bootclasspath "$ANDROID_HOME/platforms/android-35/android.jar" \
  -encoding UTF-8 -d out app/src/com/mattv/wordlelite/Game.java test/Test.java
java -cp out com.mattv.wordlelite.Test
```

Covers the duplicate-letter scoring cases that break naive implementations, plus the puzzle
number against independently verified anchors (`#0` = 2021-06-19, `#1000` = 2024-03-15,
`#2019` = 2026-12-29).

## Layout

```
app/                 manifest, resources, Java sources, bundled word list
test/Test.java       JVM test harness
build.sh             the entire build
toolchain/setup.sh   JDK + Android SDK installer (no sudo)
mockup.html          pixel-accurate HTML mockup of the UI
.github/workflows/   CI: tests, APK artifact, release on tag
```

## How it gets the word

NYT publishes the daily puzzle as public, unauthenticated JSON:

```
https://www.nytimes.com/svc/wordle/v2/YYYY-MM-DD.json
-> {"id":936,"solution":"imply","print_date":"2026-12-29","days_since_launch":2019,...}
```

`days_since_launch` is the puzzle number. The `id` field is **not** — it is an unstable internal
id that jumps between consecutive days, which is why an earlier version of this app displayed
the wrong number. The bundled word list is used only to validate guesses, never to choose the
answer.

## Credits

Word list from [tabatkins/wordle-list](https://github.com/tabatkins/wordle-list).

Not affiliated with, endorsed by, or connected to The New York Times. "Wordle" is a trademark of
The New York Times Company.

## License

MIT — see [LICENSE](LICENSE).
