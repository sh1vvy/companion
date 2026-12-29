"""Finds the list inside a sentence: "Regal 11am, 5:20pm. Contai 2pm." is two places with their times.

Muse often sends what it's about to say as one line. Only a line that is plainly a list is taken apart; anything
unsure is left as words, because a time put beside the wrong thing is worse than a plain sentence.
"""

import re


_CLOCK = r"(?:\d{1,2}(?:[:.][0-5]\d)?\s?[ap](?:\.\s?m\.|m\b)|(?:[01]?\d|2[0-3]):[0-5]\d(?![\d:]))"
_RUN = re.compile(rf"(?<![\w:.]){_CLOCK}(?:\s*(?:,\s*(?:and\s+)?|/|&|\band\b)\s*{_CLOCK})*", re.I)
_CHANGE = re.compile(
    rf"([^.;,|•]+?)\s*(?:\b(?:is|was|has|been)\s+)*(?:\b(?:moved|shifted|pushed|changed|rescheduled|switched)\b"
    rf"[a-z ]{{0,12}}\bfrom\s+({_CLOCK})\s+to\s+({_CLOCK})|:?\s*({_CLOCK})\s*(?:→|->)\s*({_CLOCK}))", re.I)
_BREAK = re.compile(r"(?<=[.!?])\s+|\s*;\s*|\s*[|•]\s*|\s+·\s+")
_NUMBERED = re.compile(r"(?:^|\s)\d{1,2}[.)]\s+(?=\D)")
_LEADING = re.compile(r"^(?:[\s,:;.–—-]+|(?:and|then|plus|also)\b)+", re.I)
_TRAILING = re.compile(r"(?:[\s,:;–—-]+|\b(?:and|then|at|is|are|on|now at|starts|begins|showing|shows)\s*)+$", re.I)
# Words of a real sentence, where a time isn't simply beside a thing.
_SENTENCE = re.compile(
    r"\b(?:should|will|would|can|could|so|because|but|if|when|while|you|your|i|we|it|its|they|have|has|had|need|not|no|"
    r"to|by|until|till|before|after|around|about|from|between|moved|or)\b|['’](?:s|ll|re|ve)\b\s+\w+ing\b|\d\s*(?:,|/|&|and)?\s*$", re.I)
_FILM = re.compile(r"\b(?:films?|movies?|cinemas?|imax|[23]d|inox|pvr|screenings?|showtimes?)\b", re.I)


def _minutes(run):
    """The times of one run as minutes, or None when it can't be known which half of the day they're in."""
    found = [(int(h), int(m or 0), (half or "").lower()) for h, m, half in
             re.findall(r"(\d{1,2})(?:[:.](\d\d))?\s?([ap](?=\.|m))?", run, re.I)]
    if any(h > 23 or (half and not 1 <= h <= 12) for h, _, half in found):
        return None
    if not any(half for *_, half in found):
        # "19:30" and "09:45" are clear; "7:30" alone isn't.
        sure = any(h > 12 for h, *_ in found) or re.search(r"\b0\d:", run)
        return [h * 60 + m for h, m, _ in found] if sure else None
    out = [((h % 12) + (12 if half == "p" else 0)) * 60 + m if half else None for h, m, half in found]
    # "2:15, 5:30 and 8 pm": the ones without a half fall in order beside the ones that have it.
    for i in reversed(range(len(out) - 1)):
        if out[i] is None and out[i + 1] is not None:
            h, m, _ = found[i]
            options = [h * 60 + m] if h > 12 else [(h % 12) * 60 + m, (h % 12 + 12) * 60 + m]
            out[i] = max((o for o in options if o < out[i + 1]), default=None)
    for i in range(1, len(out)):
        if out[i] is None and out[i - 1] is not None:
            h, m, _ = found[i]
            options = [h * 60 + m] if h > 12 else [(h % 12) * 60 + m, (h % 12 + 12) * 60 + m]
            out[i] = min((o for o in options if o > out[i - 1]), default=None)
    return None if None in out else out


def _times(run):
    found = _minutes(run)
    return found and [f"{t // 60:02}:{t % 60:02}" for t in found]


def times(value):
    """Times given in any plain way ("11:00 AM", ["11am", "5:20pm"], "09:45, 23:10") as HH:MM, or None if it isn't only times."""
    if isinstance(value, str):
        value = [value]
    if not isinstance(value, list) or not value or not all(isinstance(v, str) for v in value):
        return None
    run = ", ".join(v.strip() for v in value)
    # A list that says HH:MM throughout is taken at its word.
    if all(re.fullmatch(r"(?:[01]\d|2[0-3]):[0-5]\d", v.strip()) for v in value):
        return [v.strip() for v in value]
    return _times(run) if _RUN.fullmatch(run) else None


def _thing(words):
    """What a time is beside, tidied, or None when it's part of a sentence."""
    text = _TRAILING.sub("", _LEADING.sub("", words)).strip(" .")
    return text[0].upper() + text[1:] if text and len(text) <= 40 and len(text.split()) <= 7 and not _SENTENCE.search(text) else None


def _changes(text):
    rows, rest, end = [], [], 0
    for found in _CHANGE.finditer(text):
        rest.append(text[end:found.start()])
        end = found.end()
        what, (old, new) = _thing(found[1]), [t for t in found.groups()[1:] if t]
        old, new = _times(old), _times(new)
        if not (what and old and new):
            return None
        rows.append({"text": what, "at": new[0], "was": old[0]})
    rest.append(text[end:])
    return (rows, [r for r in map(_loose, rest) if r]) if rows and not any(map(_RUN.search, rest)) else None


def _loose(words):
    return _LEADING.sub("", words).strip(" ,;")


def _beside(text, least=2):
    """Rows of things with times beside them, before or after, when there are at least [least] times."""
    runs = list(_RUN.finditer(text))
    between = [text[a:b] for a, b in zip([0] + [r.end() for r in runs], [r.start() for r in runs] + [len(text)])]
    times = [_times(r.group()) for r in runs]
    if not runs or None in times or sum(map(len, times)) < least:
        return None
    rows, notes = [], []
    if not _loose(between[0]):   # "10am Gym, 2pm Review"
        for t, words in zip(times, between[1:]):
            first, *more = _BREAK.split(words.strip(" ,:–—-"))
            what = _thing(first)
            if what is None or len(t) != 1:
                return None
            rows.append({"text": what, "at": t[0]})
            notes += map(_loose, more)
    else:
        for i, (t, words) in enumerate(zip(times, between)):
            *before, last = _BREAK.split(words)
            joined = i and not before and not re.match(r"\s*(?:[,.;:|•]|and\b|then\b)", words)
            if joined:   # "Gym 6pm with Riya, dinner 8pm"
                aside, comma, last = last.partition(",")
                if not comma or len(aside.strip()) > 40:
                    return None
                rows[-1]["note"] = aside.strip()
            what = _thing(last)
            if what is None:
                return None
            rows.append({"text": what, "times": t})
            notes += map(_loose, before)
        notes += map(_loose, _BREAK.split(between[-1]))
        if len(rows) > 1 and all(len(r["times"]) == 1 for r in rows):
            rows = [{**{k: v for k, v in r.items() if k != "times"}, "at": r["times"][0]} for r in rows]
    if any(len(r.get("times", ())) > 12 for r in rows):
        return None
    return rows, [n for n in notes if n.strip(".")]


def _items(text):
    """ "1. Boil 2. Steep", "Milk; tea; sugar" or "Milk • Tea": a list without times."""
    numbered = _NUMBERED.split(text)
    parts = numbered[1:] if len(numbered) > 2 else re.split(r"\s*[;|•]\s*", text)
    lead = [numbered[0].strip(" :")] if len(numbered) > 2 and numbered[0].strip() else []
    parts = [p.strip(" .,") for p in parts if p.strip(" .,")]
    if len(parts) < 2 or any(len(p) > 40 for p in parts):
        return None
    return [{"text": p} for p in parts], lead


def line(text):
    """One line of a list with its time or times in it, as rows, or None."""
    found = _changes(text) or _beside(text, 1)
    if not found:
        return None
    rows, notes = found
    if notes and "note" not in rows[-1]:
        rows[-1]["note"] = " ".join(notes)
    return rows


def read(title, text):
    """An answer's parts found in [text], or None to leave it as words."""
    found = _changes(text) or _beside(text) or (None if _RUN.search(text) else _items(text))
    if found is None:
        return None
    rows, notes = found
    if not title:
        if not notes or len(notes[0]) > 40:
            return None
        title = notes.pop(0).rstrip(".:")
    if len(rows) > 24:
        return None
    note = " ".join(n if n[-1] in ".!?" or i == len(notes) - 1 else n + "." for i, n in enumerate(notes)).rstrip(".")
    card = {"title": title, "rows": rows, "note": note}
    if _FILM.search(f"{title} {text}") and any("times" in r or "at" in r for r in rows):
        card["look"] = "reel"
    return {k: v for k, v in card.items() if v}
