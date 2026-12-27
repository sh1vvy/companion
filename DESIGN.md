# Hearth

Use warm cream for the time and ember for accents on true black. Keep the avatar and the time side by side in landscape and stacked in portrait. Give the face room to move. Listening words appear as dots along the bottom edge, without a box.

## Standby

Keep the drift margin, digit shift, dimming and night ink intact. Use bundled Google Sans Flex with the narrow clock family and tabular figures. Fit the time on one line inside the available width before applying the compact animation. Check both orientations at double text size and full drift.

Daytime weather and alarm chips are read-only. Let a long place name give way to the temperature. Keep the date and rotating line on black. The wake switch is a separate control. Keep night free of new surfaces and continuous decorative motion.

## Clock gallery

Optional faces for a quiet sideways day standby: Dot, Tall, Word, StandBy, Blob and Night, named in `ClockFace` so each can be asked for by name. Hearth stays the default and keeps night, calls, rings, cards, pairing and portrait. Lavender-white on true black, violet only for the cloud and quiet tones, red only for what's next and the analog pivot. Inter Tight for words and numerals, Space Grotesk for labels, no rounded type. Faces drift and dim like the Hearth clock, and the cloud is on every face. During rotation the chosen clock flows into the top-right corner at the same design and never leaves the screen.

## Controls and overlays

Group related settings and give each action at least a 48 dp touch target. Wrap labels or stack actions as space tightens. Keep call actions widely separated and pair weather symbols with text.

Customize and the journal editor open over standby and settle into full-screen pages. Keep their title and action rows in the page. Retain back handling and hide outgoing actions from accessibility. Leave permission prompts, settings and package installation to Android.

Show indeterminate progress only during update checks and downloads. Keep the status in text so it can be announced without relying on motion.

## Words

Sideways and out of a call, weather, music, reminders, today and Muse's messages show as words over the whole screen: no card, panel or box. Inter Tight for the words, Space Grotesk for small capital labels, nothing rounded. One word per screen goes red (`WordAccent`); everything else is cream or its dimmer variant on true black. Icons come from the one solid set in `WordScreen.kt`, drawn at cap height on the baseline.

Each piece has its own zone (`WordLayouts.kt`). Zones never overlap each other, the corner clock seat (top right) or Muse's seat (bottom right), and text only shrinks to fit its zone. Keep it scattered: pieces hang from at least two different edges, sizes vary widely, and no more than two pieces share the left margin. `WordLayoutsTest` checks all of this. Look at the `WordsPictures` snapshots after any change. If a screen starts to look like a grid, move the pieces. Alarm, delivery, movie, journal, briefs and every portrait screen keep their cards.
