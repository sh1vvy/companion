# Companion (working title)

A calm companion for the old Android phone in your drawer: a small face in the dark, the time, and the
one thing that matters right now. Built for AMOLED, so most of the screen is switched off.

![Five moods: morning, evening, awake, asleep and woken at night](standby-moods.png)

**Today:** the standby home. It breathes, blinks, looks around, wakes when you touch it and sleeps from
10:30pm to 5am. Hold the face to pair it with Muse, Meta's personal assistant. It keeps the screen on while it's in
front, drifting and dimming to reduce burn-in. Turn the phone sideways for a landscape layout
with the face beside the clock or card. The daytime DayClock can show weather, the next alarm and
a line that rotates each minute among available events, music and deliveries. Nights stay dim and black.

Swipe down on standby or hold a card to open **Customize**. Room brightness follows the light sensor
by default. You can also wake the face briefly with a nearby hand or by moving the phone. Both options
start off and need the corresponding sensor. Readings stay on the phone and are never saved or logged.
A sensor wake leaves the two-tap night gesture intact. The daytime clock shifts a few extra pixels
each minute. The face and clock dim briefly every five quiet minutes and further after half an hour.

**Talking:** tap the face and speak. You can speak over Muse to interrupt a reply. While Muse is talking, the phone
keeps the microphone to itself and only cuts in after about a third of a second of real speech, so its own voice,
room noise, a cough or a door never stop a reply. Tap the face again to end the call. At night the first tap only wakes it.
Leaving the app ends the call too.

**Incoming calls** use `call.ring` while connected. Tap Answer or the face to talk, or Decline
to dismiss. Ringing stops after 30 seconds. A foreground service tries to keep the paired link
connected even with the screen off. **Ring when I’m closed** in Customize is off by default.
Enable it and allow notifications to receive calls away from standby. Android’s full-screen alert
setting controls whether a call can light the lock screen. The microphone waits for an answer.

**Hey Muse** is off by default. Once paired, tap **Hey Muse off** beside the date or alarm to enable it.
The filled dot and **Hey Muse on** mean the microphone is listening continuously, including at night.
Tap the same switch to stop. The choice survives restarts. Detection pauses when standby loses focus,
during pairing, while ringing and on calls. The background link service never uses the microphone.

Detection runs on the phone. Standby frames are discarded. A detection starts a Muse call and audio
from then on can reach Muse, including up to ten seconds buffered in memory while connecting.
The experimental model can miss a wake or trigger by mistake. A wake call ends if the SDK hears
no speech in the first five seconds of captured audio. Tap the face to hang up at any time.

**Cards** appear alongside the face, even during a conversation. Paired Muse can use `cards.show`
for city weather, today’s events, an alarm, playback, a reminder, a delivery, a movie or a short message.
A movie card shows one screening as a ticket stub or up to four showtimes. Leave out booking codes.
The device guide lists each component and its fields. A new card replaces the last Muse card.
It fades on dismissal, `cards.clear`, call end or expiry after 30 seconds. Customize can hide a
kind or shorten the time on screen. Ringing takes priority.

Anyone nearby can read the display. Send public information only. Keep secrets, codes and transcripts
out of cards. Showing a card alone never schedules anything or controls playback.
Tap **Remind me** on a future reminder card to save it locally. When you ask Muse to remind you,
`reminders.add` can save one directly, up to six days ahead, by local time or minutes from now.
Mark it done or snooze it on the phone. It appears in Companion’s deck, so use Clock for an alarm.
Muse gets no calendar, alarm, playback or reminder data.

**Live music** is off by default. Hold a card to open Customize (if the deck is empty, hold beside
the face). Turn on **Follow phone playback**, then tap **Allow notification access** and enable
**Companion music controls** in Android. This is a broad system grant. Companion reads only media
sessions while the home screen is active. It doesn't read notification text or save song details.
Switch tracking off in Customize to stop, or use **Manage notification access** to revoke the grant.

Swipe to see the track and artist. Playing sessions come first, with TIDAL preferred among ties.
Tap previous, play/pause or next, or tap or drag the position bar. Available controls depend on
the player. During a conversation, playing music can come forward once if the screen is free.
It recedes like the other cards. A Muse playback card remains read-only.

Weather defaults to **Contai**. Choose a city in Customize. Weather uses fixed city coordinates sent to [Open-Meteo](https://open-meteo.com/). Calendar access
requires permission. Alarm actions open the phone’s Clock app.

**What Muse can see:** this phone's battery level and whether it's charging. Meta's SDK also offers a shell
and file access; this app leaves both out. With Hey Muse off, the microphone is used only for calls you start or answer.

## Updates

Hold a card to open Customize and scroll down for the installed version and build number.
**Check GitHub for updates** is off by default. Turning it on contacts GitHub for the latest
public release immediately and whenever you open Customize. GitHub sees the connection’s IP address.
There is no background polling. Tap **Download update** and keep Customize open while it downloads.
Tap **Install update** to open Android’s installer. If prompted, allow installs from Companion,
return and tap Install again. Android asks for confirmation. You can revoke that access afterwards.

For maintainers, increment Android’s `versionCode` and use a three-part `versionName`. For example,
publish a stable GitHub release tagged `v0.0.2` with one signed `companion-2.apk` for version
`0.0.2`, build `2`. Use the same signing key as the installed app. The updater compares build numbers,
checks the GitHub asset’s SHA-256 and size, then checks the package and version. Android enforces
signing compatibility. A workflow artifact alone won't appear here. Never uninstall to work around
a signing mismatch, as that erases pairing.

## Build

JDK 17 or newer, Android SDK 36, and Python 3.11 on your PATH (or its path in `COMPANION_PYTHON`). Runs on
64-bit ARM phones with Android 8 or later. Pairing needs your own SDK token from
[gadgets.muse.ai](https://gadgets.muse.ai/settings/sdk-tokens), pasted on the phone. Never put one in this repo.

```sh
./gradlew :app:installDebug           # onto a connected phone
./gradlew :app:recordPaparazziDebug   # run the tests and redraw the screens in app/src/test/snapshots
```

### Building with Hey Muse

The **Hey Muse** GitHub Actions workflow builds the arm64 runner, runs the tests and packages a debug APK.
CI signs with a temporary debug key. To keep an existing pairing, build with the original local signing key.
The artifact also includes the native library and notices under the two generated build folders.

For local builds on macOS or Linux, set `ANDROID_HOME` and install NDK `28.2.13676358` there, or set
`ANDROID_NDK_HOME` to that NDK. From the repository root run `tools/build-wakeword.sh` before
`./gradlew :app:assembleDebug`. Repeat after deleting the root build directory. The script fetches the
[matching SDK runner](https://github.com/facebookincubator/muse-gadget-sdk/tree/761f983d3670eebe3bd8c917dd642cb24f507a1c/linux/wakeword),
uses its checksum-verified dependencies and invokes NDK Clang directly. No CMake is required.
Gradle picks up `build/wakeword/arm64-v8a/libmuse_wakeword.so` and `build/wakeword-assets/`.
Without the runner, enabling Hey Muse shows “unavailable” and leaves tap-to-talk working.

Independent project, not made or endorsed by Meta. The typeface is Instrument Sans, under the
[SIL Open Font License](app/src/main/assets/licenses/instrument_sans_OFL.txt).

`vendor/muse-gadget-sdk` is Meta's [Muse Gadget SDK](https://github.com/facebookincubator/muse-gadget-sdk),
unmodified, under Apache 2.0. The Bluetooth pairing and the voice call follow the approach of
[muse-gadget-everywhere](https://github.com/hypery11/muse-gadget-everywhere), also Apache 2.0.
