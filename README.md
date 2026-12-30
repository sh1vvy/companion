<p align="center">
  <img src="docs/dormouse.gif" width="100%" alt="The word Dormouse in large white type on black. Beside it a small creature made of typed characters sleeps, wakes, and turns into a sun, a steaming bowl, a film reel, a record and a moon before dozing off again.">
</p>

<p align="center">
  <b>For the old Android phone in your drawer.</b><br>
  It dozes on your desk, tells you the time, and wakes when you say <i>Hey Muse</i>.
</p>

<p align="center">
  <a href="#talk-to-it">Talk to it</a> &nbsp;·&nbsp;
  <a href="#it-becomes-the-answer">Cards</a> &nbsp;·&nbsp;
  <a href="#what-it-keeps-to-itself">Privacy</a> &nbsp;·&nbsp;
  <a href="#make-one">Make one</a> &nbsp;·&nbsp;
  <a href="docs/guide.md">Full guide</a>
</p>

<br>

<img src="docs/home.png" width="100%" alt="The home screen: 16:40 in huge digits with Muse sitting between the hour and the minutes. Below, the date and weather, the Hey Muse switch, the next alarm, and a walk by the sea at 17:30 in red.">

Dormouse gives [Muse](https://muse.ai), Meta's personal assistant, somewhere to live. Most of the screen stays switched off.
What's left is the time, one line about your day, and a small creature that breathes, blinks and looks around.

There are two materials. **Solid type** is anything settled: the time, a word you've said, an answer. **Characters** are anything
alive: Muse, your voice, a word on its way. And at most one thing on the screen is red, the thing you were looking for.

## Talk to it

<img src="docs/listening.png" width="100%" alt="Someone is mid-sentence. A mound of characters rises from the bottom of the screen with their voice, and letters fly up out of it to form the words Put the kettle.">

Tap Muse, or turn on **Hey Muse** and just say it. Your voice piles up along the bottom edge and your words fly out of it as you speak.
Muse answers out loud, with its own words keeping pace. Talk over it whenever you like and it stops to listen.

## It becomes the answer

<img src="docs/cards.png" width="100%" alt="Six cards. Good morning, with Muse as a sun. Masala chai, with Muse as a steaming bowl. A film ticket for Past Lives, with Muse as a reel. A delivery, with Muse as a parcel. Coffee near you, with Muse as a map pin. A clear night at 17 degrees, with Muse as a moon.">

Ask about a film and Muse turns into the reel. Ask for a recipe and it's the bowl. Each answer is one big thing, with the few facts
that go with it underneath, and long lists turn their own pages.

It also rings when Muse calls you, holds your reminders and a small journal, shows what's playing, and wishes you good night.

<img src="docs/upright.png" width="100%" alt="Four upright screens: a morning clock, listening, two plans that have swapped times, and Muse asleep in the dark at 11:48.">

## What it keeps to itself

- **Hey Muse is off until you turn it on.** The name is recognized on the phone, and nothing is sent until it hears it. It can wake by
  mistake now and then.
- **Muse can show things here, not look around.** It can read the battery, ring, show a card, set a reminder and, if you allow it, add to the journal. Your calendar, alarms,
  journal and music are never sent back to it.
- **The camera is never opened,** and Meta's shell and file access are left out.
- **What you say isn't saved or logged by the app.** The words on screen live in memory until the next turn. The call itself goes to Muse.

The [guide](docs/guide.md) covers every switch, permission and limit.

## Make one

You need a 64-bit Android phone (8 or later) that you don't mind leaving plugged in, your own
[Muse Gadget SDK token](https://gadgets.muse.ai/settings/sdk-tokens), JDK 17, the Android SDK with NDK `28.2.13676358`, and Python 3.11.

```sh
tools/build-wakeword.sh       # once, for Hey Muse
./gradlew :app:installDebug   # onto a connected phone
```

Then hold Muse to pair it. Paste the token on the phone, never into this repo. If a build complains, the guide has
[the longer version](docs/guide.md#build).

It's built in the open, a little each day, and lived with on a OnePlus 7. Expect rough edges. [DESIGN.md](DESIGN.md) explains how it
should look and why.

## Thanks

Dormouse is an independent project, not made or endorsed by Meta or Google.

- [Muse Gadget SDK](https://github.com/facebookincubator/muse-gadget-sdk) by Meta, unmodified in `vendor/`, under Apache 2.0.
- [muse-gadget-everywhere](https://github.com/hypery11/muse-gadget-everywhere), whose approach to Bluetooth pairing and voice calls this
  follows, also Apache 2.0.
- [Inter Tight](app/src/main/assets/licenses/inter_tight_OFL.txt), [Geist Mono](app/src/main/assets/licenses/geist_mono_OFL.txt),
  [Instrument Serif](app/src/main/assets/licenses/instrument_serif_OFL.txt), [Gloock](app/src/main/assets/licenses/gloock_OFL.txt),
  [National Park](app/src/main/assets/licenses/national_park_OFL.txt), [Big Shoulders](app/src/main/assets/licenses/big_shoulders_OFL.txt) and
  [Google Sans Flex](app/src/main/assets/licenses/google_sans_flex_OFL.txt)
  ([trademark note](app/src/main/assets/licenses/google_sans_flex_TRADEMARKS.md)), under the SIL Open Font License.
- Weather from [Open-Meteo](https://open-meteo.com/).
