# Type and characters

Two materials. **Solid type** is anything settled: the time, a word already said, a card. **Characters** are anything alive: Muse, a voice, a word on its way. Text to be read is never made of characters.

## Shared language

True black. Ink #F4F4F1, grey #A1A19D, and one red #FF2A3F for the single thing on screen worth finding: a time, a temperature, the mark on a progress bar. At most one red per screen, and none when nothing is pressing. No purple, no glow, no panels, no icons on standby, calls or cards. Settings and the page you write the journal on may keep a quiet container so they read as controls.

Inter Tight Medium at -0.045 em for everything big. Geist Mono for small labels, in sentence case. Google Sans Flex is left only for Material body text. Screens are set from one left margin (52 dp sideways) and one bottom line of labels.

## Muse

A body of characters (`face/Body.kt`, `face/Characters.kt`) with two white rectangular eyes. The grid stays with the screen and the body moves across it, so it shimmers as it breathes. At rest it is a cloud. With a card it becomes what the card is about (see Cards), always with the same two eyes. It turns from one form to another by dissolving, cell by cell. It is on every screen, and it's an original shape, not anyone's character art.

## Standby

Sideways, Muse is the colon between the hour and the minutes. The digits keep one size all day. The space at both ends of the screen is always equal, measured to the visible edge of the digits, and Muse sits in the middle of the gap between them. One line of labels sits below: date and weather, the Hey Muse switch, then the alarm and what's next; with nothing next, the weather or the switch takes the right end so the line stays balanced. While Hey Muse listens, a few characters beside its name stir with the room. The drift is small sideways (8 dp each way) so the screen always looks centred, and larger up and down. The digits' strokes are wider than that drift, so sideways the whole home also breathes in size about its middle, down to 88% and back over 97 minutes: far too slow to see, always centred, and no stroke rests in one place. At night the same clock is very dim with Muse asleep; woken at night, the digits come up only part of the way. Upright, Muse sits over the time. Keep the drift, digit shift, dimming and 48 dp targets.

## Calls

The voice is a mound of characters on the bottom edge that rises with loudness. Words fly up out of it and settle as big type, top left. Muse's words come out of Muse at the pace it speaks, for as long as it speaks, and the page never empties while its voice goes on. A word is put right in place when the recognizer thinks better of it. Only words really heard or really said are shown; they live in memory until the next turn. The mound never covers the controls. With Remove animations on, words appear in place.

A ring is the name, Muse, and two big words far apart: Answer and Decline. Each chime sends out rings of characters.

## Cards

Every card is one composition over the whole screen (`WordLayouts.kt`, `WordScreen.kt`), sideways and upright, in and out of a call. They share a frame: a small label top left, level with the clock; one big thing from the left edge; the facts that go with it along the bottom, each under a small label (or, for a list, beside it in one column); touches as plain words. Sideways Muse is on the right. Upright Muse is on top, over the words.

What makes each one its own is the middle, and what Muse turns into:

| Card | What leads | The line of characters | Muse |
| --- | --- | --- | --- |
| Weather | The temperature, as big as it goes | From the day's low to its high | Sun, cloud, sun behind cloud, rain, snow, storm, moon |
| Today | The next thing and its time | The day from 6 am, a stop for each event | Sun by day, moon by night; upright it moves across the day |
| Alarm | The hour | None | A bell, swinging |
| Music | The song | How far along; drag or tap it | A record, turning |
| Reminder | What, then when | None | A dial emptying over the last hour |
| Delivery | Where it is | The way, a stop for each step | A parcel; upright it rides the line |
| Movie | The film, then the ticket as figures | None | A film reel |
| Journal | The last thing written, or the evening question | None | A page that fills as you write |
| Answer | The answer itself, in a few words | None | What it's about: page, ticket, reel, pin, bowl, ball, two arrows |
| Message, briefs | Muse's words, or the greeting | None | Muse itself; moon or sun |

### Answers

Anything without a card of its own arrives as parts, never as a layout, and the parts decide how it looks:

- **A list:** the answer, then three or four rows at a time (up to five upright). A row is a small label, what it is, and anything more at the end; a long end goes under its line upright, and sideways too when three rows or fewer have names too long to share it. Times that get a line of their own are the big line, with the place small over them: they're what was asked for. Today, the next showing is red and those that have started step back.
- **One thing that changed:** what it is, its new time or place in red, and what it was in grey.
- **One thing at several times:** the answer, the thing, and its times as figures. If it's about today, the next one is red.
- **Figures:** the answer, then up to four figures, each under its label.
- **Only words:** the answer, then a note.

A list too long for the screen turns page by page: the title and Muse stay put, only the rows change, and the corner says where you are ("4–6 of 11"). It turns by itself every seven seconds, once through and back to the start; a tap beside Muse turns it at once.

One row may be the one to notice, and it's the red one. A day in which something moved says Swapped or Moved, with the new times lit, what each was, and the rest in grey. A shape Muse makes up itself is read for the same parts, and so is a sentence that is plainly a list. A sentence that isn't stays a sentence.

A line of characters always measures something real: `=` is behind, `-` is ahead, `o` is a stop, `#` is now. When there's nothing to measure there is no line. Zones never overlap each other, the clock, the touches or Muse, and text only shrinks to fit; `WordLayoutsTest` checks that both ways up.

## Clock gallery

Optional faces for a quiet sideways day standby: Dot, Tall, Word, StandBy, Blob and Night, named in `ClockFace`. Hearth stays the default and keeps night, calls, rings, cards, pairing and portrait. The gallery shares the ink, the fonts and the character cloud. In Customize, compare faces at one static sample time and show the selection with a check and a border.

### Clock font

The time can be set in one of eight fonts (`ClockFont`), and only the time: Muse's words and cards stay in Inter Tight, so the app keeps one voice. Digits stand equally tall in every font and only shrink if a wide font needs the room beside Muse. The size is set by the font's widest digit, so it never changes through the day. A new font has to look different from the rest at a glance, read across a room, and ship its licence.

## Controls and overlays

Every action has at least a 48 dp target, even when it looks like a plain word. Customize and the journal editor open over standby and settle into full-screen pages. Retain back handling and hide outgoing actions from accessibility. Leave permission prompts and package installation to Android. Show indeterminate progress only while something is really happening, and keep the status in text.

After any change, look at the Paparazzi pictures and at the real phone, from arm's length and in the dark.
