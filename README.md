# Companion (working title)

A calm companion for the old Android phone in your drawer: a small face in the dark, the time, and the
one thing that matters right now. Built for AMOLED, so most of the screen is switched off.

![Five moods: morning, evening, awake, asleep and woken at night](standby-moods.png)

**Today:** the standby home. It breathes, blinks, looks around, wakes when you touch it and sleeps from
10:30pm to 5am. Hold the face to pair it with Muse, Meta's personal assistant. It keeps the screen on while it's in
front, drifting and dimming so nothing burns in.

**Talking:** tap the face and speak. It listens, thinks and answers out loud, and another tap on its face ends the call. At night
the first tap only wakes it. Leaving the app ends the call too.

**What Muse can see:** this phone's battery level and whether it's charging. Meta's SDK also offers a shell
and file access; this app leaves both out. The microphone is on only during a call you start.

## Build

JDK 17 or newer, Android SDK 36, and Python 3.11 on your PATH (or its path in `COMPANION_PYTHON`). Runs on
64-bit ARM phones with Android 8 or later. Pairing needs your own SDK token from
[gadgets.muse.ai](https://gadgets.muse.ai/settings/sdk-tokens), pasted on the phone. Never put one in this repo.

```sh
./gradlew :app:installDebug           # onto a connected phone
./gradlew :app:recordPaparazziDebug   # run the tests and redraw the screens in app/src/test/snapshots
```

Independent project, not made or endorsed by Meta. The typeface is Google Sans Flex, under the
[SIL Open Font License](app/src/main/assets/licenses/google_sans_flex_OFL.txt).

`vendor/muse-gadget-sdk` is Meta's [Muse Gadget SDK](https://github.com/facebookincubator/muse-gadget-sdk),
unmodified, under Apache 2.0. The Bluetooth pairing and the voice call follow the approach of
[muse-gadget-everywhere](https://github.com/hypery11/muse-gadget-everywhere), also Apache 2.0.
