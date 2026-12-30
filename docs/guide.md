# The Dormouse guide

Everything it does, in detail. For the short version, see the [README](../README.md).

## Standby

The standby home breathes, blinks, looks around, wakes when you touch it and sleeps from
bedtime (10:30pm by default, see **Wind down**) to 5am. Hold the face to pair it with Muse, Meta's personal assistant. It keeps the screen on while it's in
front, drifting and dimming to reduce burn-in. Turn the phone sideways for a landscape layout
with the face beside the clock or card. The daytime DayClock can show weather, the next alarm and
a line that rotates each minute among available events, music and deliveries. Nights stay dim and black.

Swipe down on standby or hold a card to open **Customize**. Under **Landscape clock**, tap a preview
and choose **Done**. The previews use the same sample time in your chosen 12- or 24-hour format.
Hearth is the default. Dot, Tall, Word, StandBy, Blob and Night appear on daytime landscape standby.
Portrait, bedtime and calls keep Hearth. Picking Night changes the clock style and leaves Wind down alone.

**Clock font** changes what the time is set in: Plain (the default), Thin, Soft, Pillow, Station, Book, Ink or Typed. It applies to
Hearth both ways up, to bedtime, and to the small clock on cards and in calls. The other landscape clocks keep their own type.

Room brightness follows the light sensor
by default. You can also wake the face briefly with a nearby hand or by moving the phone. Both options
start off and need the corresponding sensor. Readings stay on the phone and are never saved or logged.
A light or proximity reading outside the sensor's own range is ignored. A sensor wake leaves the two-tap night gesture intact. The daytime clock shifts a few extra pixels
each minute. Sideways, the whole home also grows and shrinks a little about its middle over an hour and a half, day and night, so
the thick strokes of the digits never rest in one place. The face, clock, line, cards, call row, Hey Muse switch and what's being said dim briefly every
five quiet minutes and further after half an hour. These three burn-in options are on by default and can be
switched off in Customize. Customize also chooses a 24-hour clock (follows the phone by default) and whether the next alarm shows (on).
With large text, choices of three or more stack one per line and bedtimes show two per row, so no label is cut off,
and in portrait the drifting face, clock and line stay on screen.
If a saved setting is damaged, it falls back to its default, and card kinds you hid stay hidden.
While Customize or the journal page is open, taps, holds and swipes don't reach standby underneath. A ring or a call
closes both; during a call, a Muse card already showing stays up.

With TalkBack, the face is read first. Opening Customize or a card announces its name, not the card's contents.
When several cards share a name, each is numbered, such as "Reminder 1 of 2", in its title.
A card, Customize or the journal page that is closing stops being read straight away, even while it fades.
During a call or a ring, the line under the face is read out when it changes, and so are update messages in Customize.

## Talking

Tap the face and speak. You can speak over Muse to interrupt a reply, in an ordinary voice; a card on screen gives way to your words. While Muse is talking, the phone
keeps the microphone to itself and only cuts in after about a third of a second of real speech, so its own voice,
room noise, a cough or a door never stop a reply. Tap **End** or the face to end the call. At night the first tap only wakes it.
The call also ends by itself about ten seconds after Muse finishes if nobody speaks, and leaving the app ends it too.
In a call your words appear on screen as you say them, made out by Android's own recognizer on the phone from the same
sound Muse gets. It works separately from Muse, in the phone's language, so now and then it reads a word differently.
Hanging up never waits for a slow reply to finish, and leaving pairing cancels it at any point from the
moment you tap to start, even while it is still checking the network. Pairing again straight after a cancel starts cleanly:
the earlier cancel can't stop it. If Android grants only some of the nearby-devices permissions, pairing doesn't start.
A late tap on **End**, landing after the call has already ended, can't dismiss a ring that has arrived since.

## Camera

**Camera sharing** is prepared but not available. Meta's SDK can play video from Muse but can't send it from the
phone yet, so this build never shows the camera switch and never opens the camera, although Android lists the
camera permission. Muse is told it can't turn the camera on.

## Incoming calls

**Incoming calls** use `call.ring` while connected. Tap Answer or the face to talk, or Decline
to dismiss. Ringing stops after 30 seconds, and Answer or Decline does nothing once it has. **When Muse calls** in Customize picks Sound (chime and buzz,
the default), Vibrate or Silent; the phone's own silent and vibrate switch still wins, and it's quieter at night. A foreground service tries to keep the paired link
connected even with the screen off. It tries again as soon as a network becomes usable, including
after a per-app network switch or Data Saver unblocks it, but not on signal changes. **Ring when I’m
closed** in Customize is off by default. Enable it and allow notifications to receive calls away from
standby. Android’s full-screen alert setting controls whether a call can light the lock screen. The microphone waits for an answer.

## Hey Muse

**Hey Muse** is off by default. Once paired, tap **Hey Muse off** beside the date or alarm to enable it.
While it's on, the microphone is listening continuously, including at night, and a few characters beside
**Hey Muse** stir with the sound in the room and lie flat when it's quiet. Only that loudness is shown; nothing is kept.
Tap the same switch to stop. The choice survives restarts. Detection pauses when standby loses focus,
during pairing, while ringing and on calls, and resumes afterwards without changing your choice. If the
microphone permission is gone, it switches itself off. If something else has the microphone, it says **Hey Muse, no mic
yet** and tries again every half minute until it works. If the detector can't start at all, it switches off
and shows **Hey Muse unavailable**. The background link service never uses the microphone.

Say it and carry on talking: the phone says it's listening at once and keeps your words while the call connects.

Detection runs on the phone. Standby frames are discarded. A detection starts a Muse call and audio
from then on can reach Muse, including up to ten seconds buffered in memory while connecting.
The experimental model can miss a wake or trigger by mistake. Two copies listen side by side, one of
them to the same sound played a tenth faster, so an unhurried or quiet voice is enough. Nearby talk or a TV can still wake it now and then. A wake call ends if the SDK hears
no speech in the first five seconds of captured audio. Tap the face to hang up at any time.

## Cards

**Cards** appear alongside the face, even during a conversation. Paired Muse can use `cards.show`
for city weather, today’s events, an alarm, playback, a reminder, a delivery, a movie, a short message, or an answer to anything else.
A movie card shows one screening as a ticket stub or up to four showtimes, leaving out today's that have started.
Leave out booking codes. An answer is sent as parts (a title, rows, figures, a note) and the phone picks the layout.
Plans that moved are shown with what each time was, and a list too long for the screen turns page by page, by itself or with a tap beside the face.
The device guide lists each component and its fields. A new card replaces the last Muse card,
so the deck never holds two, and swiping past it still returns to standby.
It fades on dismissal, `cards.clear`, call end or expiry after 30 seconds (later for a list with pages). Customize can hide a
kind, and **Back to standby after** sets how long an untouched card stays (10, 30 or 60 seconds; 30 by default).
A Muse weather card whose high is below its low shows neither the high nor the low. Ringing takes priority.
If a ring or removal closes a card mid-swipe, letting go does nothing to whatever shows next. Likewise a tap on
a button that lands after its card has changed does nothing.

Card text has line breaks and text-direction controls removed, and long text is shortened with an ellipsis.
This applies to Muse cards, calendar titles, reminders, journal previews and music titles. Calendar events
with no title, or with a missing or unreadable start, end or all-day flag, are left out; an event with no duration
still shows on its day. Cancelled events are left out, and the same event listed twice at the same start shows once.
Events keep their real order even in the hour when the clocks go back. Anyone nearby can read the display. Send public information only. Keep secrets,
codes and transcripts out of cards. Showing a card alone never schedules anything or controls playback.
Tap **Remind me** on a future reminder card to save it locally. When you ask Muse to remind you,
`reminders.add` can save one directly, up to six days ahead, by local time or minutes from now.
It takes a 24-hour `HH:MM` time (with an optional `YYYY-MM-DD` date) or whole minutes, never both, and turns
down anything else. Mark it done or snooze it on the phone; a snoozed reminder stays one card. Done then
Undo in quick succession counts both taps, even before the screen redraws, and two quick snoozes save the same
later time the card shows. A snooze moves the reminder in one step, so it never shows at both times, and a snooze past
midnight keeps its new time after a restart. Dormouse holds up to 64
saved reminders; a damaged saved reminder is skipped and doesn't use up a place. **Remind me** saves once: a tap after the card has expired, faded or been replaced saves nothing.
Alarm and reminder cards, and the alarm under the clock, show their time in the phone's current time zone, and
the cards refresh when the day or the time zone changes. A Muse alarm or reminder time that happens twice when the
clocks go back uses the later one once the first has passed. An alarm card appears in Dormouse’s deck, so use Clock for an alarm.
Muse gets no calendar, alarm, playback or reminder data.

## Journal

**Journal** is a card of its own. Tap **Write** to add a line and, if you like, a few more. The card previews each
entry's title and first line; the saved entry stays whole. Sideways, while the evening question shows, the card
previews one entry fewer so **Write** stays in view. **Save** lights up only for a title of up to 80 characters
on one line, with up to 1,000 characters below it. A day holds 40 entries; after that
the page says **Today’s journal is full.** Entries stay on the phone and are never sent anywhere. A damaged or oversized line in the journal file, including one with anything after its entry, is skipped and
doesn't count toward the 40, and a half-written last line never runs into the next entry. Two Customize switches, both off by default: **Evening question** brings the journal forward
once at 10pm to ask what got in the way today, and **Muse can add entries** lets Muse use `journal.add`
when you ask it to. Muse can only add. It can't read, list or delete entries.

## Wind down

**Wind down** is on by default. At bedtime (10:30pm unless you choose 8pm to 11:30pm) standby dims for the night
and a short card shows tomorrow's alarm and the expected high. At 5am a morning brief shows the weather.
Calendar events and reminders appear in briefs only if you turn on **Show events and reminders automatically**.
Turning Wind down off keeps the daytime look all night.

## Live music

**Live music** is off by default. Hold a card to open Customize (if the deck is empty, hold beside
the face). Turn on **Follow phone playback**, then tap **Allow notification access** and enable
**Dormouse music controls** in Android. This is a broad system grant. Dormouse reads only media
sessions while the home screen is active. It doesn't read notification text or save song details.
Switch tracking off in Customize to stop, or use **Manage notification access** to revoke the grant.

Swipe to see the track and artist. A track whose title is blank or only invisible characters shows no card. Invisible padding before a title or artist
is dropped, so the words show instead of a lone ellipsis, and a field the player fills with something other than text is ignored.
The DayClock line shows a track playing on the phone until it ends.
Playing sessions come first, with TIDAL preferred among ties.
Tap previous, play/pause or next, or tap or drag the position bar. Available controls depend on
the player. During a conversation, playing music can come forward once if the screen is free.
It recedes like the other cards. A Muse playback card remains read-only.

## Weather

Weather defaults to **Contai**. Choose a city in Customize. Weather uses fixed city coordinates sent to [Open-Meteo](https://open-meteo.com/).
A good forecast is kept for 15 minutes and a failed check is retried after a minute. A reply with an implausible
temperature or a malformed weather code, one over 64 KB or one taking longer than 15 seconds is ignored, so no
weather card shows until a later check succeeds. Calendar access
requires permission. Alarm actions open the phone’s Clock app.

## What Muse can do here

Muse can read the battery level and whether it's charging (`device.health`), ring
(`call.ring`), show or clear a card (`cards.show`, `cards.clear`), save a reminder (`reminders.add`) and, only
with **Muse can add entries** on, add a journal entry (`journal.add`). If Android reports no usable battery level,
the percentage is left out; a malformed reading is reported to Muse as unavailable. None of these return calendar, alarm,
reminder, journal or playback data. Any other command, including near-miss spellings of these, is refused.
Meta's SDK also offers a shell and file access; this app leaves both out.
With Hey Muse off, the microphone is used only for calls you start or answer. The camera is never used.

## A chat of its own

Calls go to Muse's main chat. To keep them in a side chat, put its ID in the app's private `files/side_chat`; on a debug
build, `adb shell "run-as com.sh1vvy.companion sh -c 'echo CHAT_ID > files/side_chat'"`. If Muse won't start a call there,
the call goes to the main chat instead. Delete the file to go back.

## Updates

Hold a card to open Customize and scroll down for the installed version and build number.
**Check GitHub for updates** is off by default. Turning it on contacts GitHub for the latest
public release immediately and whenever you open Customize. GitHub sees the connection’s IP address.
There is no background polling. A reply that isn't plain, complete JSON, repeats a field, has a field of the wrong type, is over 1 MB or lists
more than one Dormouse APK is refused, and Customize says it couldn't check.
Tap **Download update** and keep Customize open while it downloads.
Tap **Install update** to open Android’s installer. If prompted, allow installs from Dormouse,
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

For local APKs on macOS or Linux, set `ANDROID_HOME` (usually `~/Library/Android/sdk` on macOS) and install
NDK `28.2.13676358` there, or point `ANDROID_NDK_HOME` at that NDK. From the repository root run

```sh
tools/build-wakeword.sh              # once per checkout and after deleting the root build directory
./gradlew :app:recordPaparazziDebug   # run the tests and redraw the screens in app/src/test/snapshots
./gradlew :app:lintDebug :app:assembleDebug
./gradlew :app:installDebug           # onto a connected phone
```

Gradle caches task outputs in each checkout's `.gradle/build-cache/` because Android resource outputs can
refer to another worktree's manifest. Dependency downloads stay shared. If an existing checkout has stale
outputs, run `./gradlew --no-build-cache clean :app:assembleDebug` once after building the runner.

Unit tests and lint can run without the native runner, but packaging an APK can't: `checkWakewordRunner`
stops the build until `tools/build-wakeword.sh` has written it. Without a `local.properties`, set `ANDROID_HOME`.
The Python tests run outside Gradle:

```sh
PYTHONDONTWRITEBYTECODE=1 uv run -q --no-project --python 3.11 --with 'cryptography==42.0.8' \
  --with 'websockets==17.2' app/src/test/python/test_companion_link.py
```

On 30 December 2026 that was 735 Gradle unit tests and 149 Python tests, all passing. Lint reports eight warnings and one hint,
mostly newer library versions and no x86_64 build for ChromeOS, left in place on purpose. The coroutines BOM is a test-only
pin that keeps Paparazzi's coroutines at the app's 1.8.1, so recheck it whenever the app's coroutines version changes.

### Building with Hey Muse

The **Hey Muse** GitHub Actions workflow builds the arm64 runner, runs the tests and packages a debug APK. It runs
on demand and on pull requests that touch the app, the Gradle build files or wrapper, the runner script or the workflow.
CI signs with a temporary debug key. To keep an existing pairing, build with the original local signing key.
The artifact also includes the native library and notices under the two generated build folders.

`tools/build-wakeword.sh` fetches the
[matching SDK runner](https://github.com/facebookincubator/muse-gadget-sdk/tree/761f983d3670eebe3bd8c917dd642cb24f507a1c/linux/wakeword),
uses its checksum-verified dependencies and invokes NDK Clang directly. No CMake is required.
Gradle picks up `build/wakeword/arm64-v8a/libmuse_wakeword.so` and `build/wakeword-assets/`.
Debug and release APK packaging fails if the runner is missing or empty.

## Fonts

All are shipped as static files. Four are only for the clock and unmodified: National Park (Pillow), Big Shoulders (Station),
Instrument Serif (Book) and Gloock (Ink). Big type is Inter Tight, cut by `tools/clock-font-instances.sh` and `tools/word-fonts.sh`. Small
labels and Muse itself are Geist Mono. Some Material body text is Google Sans Flex, cut by `tools/font-instances.sh`.
