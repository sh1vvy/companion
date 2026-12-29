"""Public, display-only card components. No caller-defined templates or retained content."""

import datetime
import json
import re

import card_prose


# A backstop for common credentials and codes. The sender must still use public content only.
SENSITIVE = re.compile(
    r"mgst_|bearer\s|sk-[a-z0-9_-]{12,}|-----begin .*private key|"
    r"\b(?:pass(?:word|code)|api[ _-]?key|secret|token|otp)\b|\b\d{4,}\b", re.I,
)


MAX_RAW_TEXT = 1000
MAX_RAW_ITEMS = 24


def line(limit):
    def valid(value):
        return (isinstance(value, str) and 0 < len(value) <= limit and value.isprintable()
                and bool(value.strip()) and not SENSITIVE.search(value))
    return valid


def _clip(text, limit):
    if len(text) <= limit:
        return text
    trimmed = text.strip()
    if len(trimmed) <= limit:
        return trimmed
    cut = trimmed[:limit - 1]
    space = cut.rfind(" ")
    if space >= limit * 3 // 5:
        cut = cut[:space]
    clipped = cut.rstrip(" ,;:-") or trimmed[:limit - 1]
    return clipped + "…"


def _text(limit):
    def clean(value):
        if not (isinstance(value, str) and 0 < len(value) <= MAX_RAW_TEXT
                and value.isprintable() and value.strip() and not SENSITIVE.search(value)):
            return None
        return _clip(value, limit)
    return clean


def integer(low, high):
    return lambda value: type(value) is int and low <= value <= high


def _integer(low, high):
    return lambda value: value if type(value) is int and low <= value <= high else None


def _boolean(value):
    return value if type(value) is bool else None


def clock(value):
    return isinstance(value, str) and bool(re.fullmatch(r"(?:[01][0-9]|2[0-3]):[0-5][0-9]", value))


def _clock(value):
    return value if clock(value) else None


def day(value):
    if not isinstance(value, str) or len(value) != 10:
        return False
    try:
        return datetime.date.fromisoformat(value).isoformat() == value
    except ValueError:
        return False


def _day(value):
    return value if day(value) else None


def fields(required, optional):
    checks = {**required, **optional}
    return lambda row: (isinstance(row, dict) and required.keys() <= row.keys() <= checks.keys()
                        and all(checks[k](v) for k, v in row.items()))


def _fields(required, optional):
    def clean(row):
        if not isinstance(row, dict) or not (required.keys() <= row.keys()):
            return None
        out = {}
        for k, check in required.items():
            cleaned = check(row[k])
            if cleaned is None:
                return None
            out[k] = cleaned
        for k, check in optional.items():
            if k not in row or row[k] is None:
                continue
            cleaned = check(row[k])
            if cleaned is None:
                return None
            out[k] = cleaned
        return out
    return clean


def rows(limit, valid):
    return lambda value: isinstance(value, list) and len(value) <= limit and all(map(valid, value))


def _rows(limit, clean_item):
    def clean(value):
        if not isinstance(value, list) or len(value) > MAX_RAW_ITEMS:
            return None
        out = []
        for item in value:
            cleaned = clean_item(item)
            if cleaned is None:
                return None
            if len(out) < limit:
                out.append(cleaned)
        return out
    return clean


def _scan_safe(value, key=None, depth=0):
    if depth > 6:
        return False
    if isinstance(value, str):
        if len(value) > MAX_RAW_TEXT or not value.isprintable():
            return False
        if key == "date" and day(value):
            return True
        return not SENSITIVE.search(value)
    if isinstance(value, dict):
        return (len(value) <= 32
                and all(isinstance(k, str) and len(k) <= 64 and k.isprintable() and not SENSITIVE.search(k)
                        and _scan_safe(v, k, depth + 1) for k, v in value.items()))
    if isinstance(value, list):
        return len(value) <= MAX_RAW_ITEMS and all(_scan_safe(v, key, depth + 1) for v in value)
    return value is None or type(value) in (int, float, bool)


# What Muse can turn into for an answer. Weather, music and the rest choose their own.
LOOKS = "page ticket reel pin bowl ball swap timer bell parcel record sun moon cloud".split()


def _look(value):
    return (value if value in LOOKS else "cloud") if isinstance(value, str) and value else None


title = line(40)
degrees = integer(-100, 70)
_title = _text(40)
_degrees = _integer(-100, 70)

# Each entry supplies required and optional fields, a working guide example, and when Muse should choose it.
COMPONENTS = {
    "weather": ({"city": title, "now_c": degrees, "summary": title},
                {"high_c": degrees, "low_c": degrees,
                 "hours": rows(5, fields({"at": clock, "c": degrees}, {}))},
                {"city": "Contai", "now_c": 23, "summary": "Clear", "high_c": 26, "low_c": 18,
                 "hours": [{"at": "09:00", "c": 24}]}),
    "today": ({"events": rows(16, fields({"title": title}, {"at": clock, "was": clock}))}, {"date": day},
              {"events": [{"at": "10:00", "title": "Walk", "was": "09:00"}]}),
    "alarm": ({"at": clock}, {"date": day, "repeats": title}, {"at": "05:00", "repeats": "Weekdays"}),
    "playback": ({"title": title, "artist": title, "length_s": integer(1, 86400),
                  "position_s": integer(0, 86400), "playing": lambda v: type(v) is bool},
                 {"service": title},
                 {"title": "Daybreak", "artist": "June", "length_s": 180, "position_s": 12, "playing": True}),
    "reminder": ({"title": title, "at": clock}, {"date": day}, {"title": "Water the plants", "at": "16:00"}),
    "delivery": ({"title": title}, {"detail": line(80), "steps": rows(3, fields(
        {"when": title, "what": title}, {"done": lambda v: type(v) is bool}))},
        {"title": "On the way", "detail": "By noon", "steps": [{"when": "Earlier", "what": "Dispatched"}]}),
    "movie": ({"title": title},
              {"cinema": title, "date": day, "timings": rows(12, clock), "format": title, "seats": title, "screen": title},
              {"title": "Past Lives", "cinema": "INOX Junction", "timings": ["19:30"], "format": "IMAX", "seats": "G12, G13"}),
    "answer": ({"title": title}, {"topic": title, "note": line(80), "look": lambda v: v in LOOKS,
        "rows": rows(24, fields({"text": title}, {"at": clock, "label": title, "times": rows(12, clock), "note": title,
                                                 "was": title, "pick": lambda v: type(v) is bool})),
        "facts": rows(4, fields({"label": title, "value": title}, {}))},
        {"title": "Two films tonight", "topic": "INOX", "look": "reel",
         "rows": [{"text": "Past Lives", "times": ["19:30", "22:15"], "pick": True}]}),
    "generic": ({"text": line(160)}, {"title": title}, {"title": "A pause", "text": "Time for a stretch"}),
}

CUES = {
    "weather": "forecast",
    "today": "schedule; `was` on moved events",
    "alarm": "wake-up time",
    "playback": "music",
    "reminder": "preview; reminders.add saves",
    "delivery": "order tracking",
    "movie": "one film, its showtimes or ticket",
    "answer": "everything else: lists, options, scores, travel, prices, recipes, changes",
    "generic": "one plain sentence",
}

NORMALIZERS = {
    "weather": _fields({"city": _title, "now_c": _degrees, "summary": _title},
                       {"high_c": _degrees, "low_c": _degrees,
                        "hours": _rows(5, _fields({"at": _clock, "c": _degrees}, {}))}),
    "today": _fields({"events": _rows(16, _fields({"title": _title}, {"at": _clock, "was": _clock}))}, {"date": _day}),
    "alarm": _fields({"at": _clock}, {"date": _day, "repeats": _title}),
    "playback": _fields({"title": _title, "artist": _title, "length_s": _integer(1, 86400),
                         "position_s": _integer(0, 86400), "playing": _boolean},
                        {"service": _title}),
    "reminder": _fields({"title": _title, "at": _clock}, {"date": _day}),
    "delivery": _fields({"title": _title},
                        {"detail": _text(80), "steps": _rows(3, _fields(
                            {"when": _title, "what": _title}, {"done": _boolean}))}),
    "movie": _fields({"title": _title},
                     {"cinema": _title, "date": _day, "timings": _rows(12, _clock),
                      "format": _title, "seats": _title, "screen": _title}),
    "answer": _fields({"title": _title}, {
        "topic": _title, "note": _text(80), "look": _look,
        "rows": _rows(24, _fields({"text": _title}, {"at": _clock, "label": _title, "times": _rows(12, _clock),
                                                    "note": _title, "was": _title, "pick": _boolean})),
        "facts": _rows(4, _fields({"label": _title, "value": _title}, {}))}),
    "generic": _fields({"text": _text(160)}, {"title": _title}),
}

VALIDATORS = {name: fields(required, optional) for name, (required, optional, _) in COMPONENTS.items()}
EXAMPLES = "\n".join(
    f"- {name} ({CUES[name]}): {json.dumps(dict(component=name, **example), separators=(',', ':'))} Also {', '.join(k for k in optional if k not in example) or 'nothing'}."
    for name, (_, optional, example) in COMPONENTS.items()
)
# Muse always sees a command's own description, but the guide only if it asks for it. So what matters most is here.
HOW = (
    "Show one public card, even during conversation. It is a glance, not a caption: never put a list, times or figures "
    "in a sentence. Send component answer with one row per thing, covering everything you are about to say, e.g. "
    + json.dumps({"component": "answer", "title": "Dune today", "topic": "Hindi 3D", "look": "reel", "rows": [
        {"text": "Regal, Town A", "times": ["11:00", "17:20"]}, {"text": "Odeon, Town B", "times": ["09:45", "12:30", "23:10"]}]},
        separators=(",", ":"))
    + ". For the owner's day use component today with events; after moving or swapping plans send it again with `was` "
    "(the old HH:MM) on each moved event. One card at a time: a new one replaces the last, so never split an answer "
    "over several. Times are local 24-hour HH:MM. More in device.guide. Never send secrets or transcripts."
)
ABOUT = {
    "title": "The answer itself in 2 to 5 words, up to 40 characters.",
    "topic": "What it is about, small, up to 40 characters.",
    "rows": "Up to 24 objects, best first; a long list turns page by page: text, and any of times (list of HH:MM), at (HH:MM) or label, note, was, pick (true on the best).",
    "facts": "Up to 4 objects: label, value. For scores, prices, gates.",
    "events": "For today. Up to 16 objects: title, at (HH:MM), and was (HH:MM) if it just moved.",
    "timings": "For movie, one film at one cinema. Up to 12 HH:MM.",
    "text": "For generic: one plain sentence with no list, times or figures.",
    "note": "One short line under the answer, up to 80 characters.",
    "look": "One of " + ", ".join(LOOKS) + ".",
}

SPECS = {"cards.show": {
    "description": HOW,
    "required": {},
    "optional": {
        "component": {"type": "string", "description": ", ".join(COMPONENTS) + ". Use answer for any list, times, options or figures."},
        **{key: {"type": kind, "description": ABOUT.get(key, "See device.guide for component fields and limits.")}
           for kind, keys in (("string", "city summary title artist service text at date repeats detail cinema format seats screen topic note look"),
                              ("integer", "now_c high_c low_c length_s position_s"),
                              ("boolean", "playing"), ("array", "events steps hours timings rows facts"))
           for key in keys.split()},
    },
}, "cards.clear": {
    "description": "Dismiss the current Muse card.",
    "required": {}, "optional": {},
}}


# Where an answer in a shape of Muse's own making keeps each part, likeliest first.
_TITLE = ("title", "heading", "name", "headline")
_NOTE = ("text", "detail", "summary", "message", "body", "subtitle", "note", "description")
_ROW_TEXT = ("text", "title", "name", "what", "film", "movie", "event", "item", "option", "step",
             "cinema", "theatre", "theater", "venue", "mall", "place", "location", "city", "town")
_ROW_TOWN = ("city", "town", "area", "location")
_ROW_LABEL = ("label", "at", "time", "when", "start", "date", "day", "amount", "quantity", "rank")
_ROW_TIMES = ("times", "timings", "showtimes", "shows", "slots", "time", "at", "when", "value", "note", "detail")
_ROW_NOTE = ("note", "detail", "value", "price", "score", "venue", "cinema", "where", "format", "language", "summary", "status")
_ROW_WAS = ("was", "from", "before", "old")
_NOT_FACTS = re.compile(r"(?:^|_)(?:id|url|uri|link|image|poster|icon|type|colou?r|date|look|source)$")
_ANSWER_KEYS = {"title", "topic", "note", "look", "rows", "facts"}
_ROW_KEYS = {"text", "at", "label", "times", "note", "was", "pick"}


def _word(value):
    """A short value as words, or None. Whole numbers pass the same backstop as text."""
    if type(value) in (int, float) and abs(value) < 1e6:   # false for NaN and infinity
        value = f"{value:g}" if type(value) is float else str(value)
    return _title(value)


def _first(row, keys, clean=_word):
    return next((v for v in (clean(row.get(k)) for k in keys) if v is not None), None)


def _with(text, town):
    """ "Odeon" in "Town B", when both fit and it isn't said already."""
    both = f"{text}, {town}"
    return both if town and town.lower() not in text.lower() and len(both) <= 40 else text


def _any_rows(value, town=None):
    """Every row found in a list, a table keyed by name, or one row, however its parts are called."""
    if isinstance(value, list):
        return [row for item in value for row in _any_rows(item, town)]
    if isinstance(value, str):
        if not re.search(r"[^\W\d_]", value) or card_prose.times(value):   # a time or a number, of nothing
            return []
        rows = card_prose.line(value) if _title(value) else None
        if rows is None:
            rows = [{"text": value}] if _title(value) else []
        return [dict(r, text=_with(r["text"], town)) for r in rows]
    if not isinstance(value, dict):
        text = _word(value)
        return [{"text": text}] if text else []
    text = _first(value, _ROW_TEXT)
    label = _first(value, _ROW_LABEL)
    inner = {k: v for k, v in value.items() if isinstance(v, (list, dict)) and not card_prose.times(v) and k not in _ROW_TIMES}
    if inner:   # a town with its cinemas, each with their times
        return [row for v in inner.values() for row in _any_rows(v, text or town)]
    if text is None and label is None:   # {"Regal": ["11:00", "17:20"], "Odeon": "8pm"}
        table = [{"text": _title(k), "times": card_prose.times(v)} for k, v in value.items()]
        return table if table and all(r["text"] and r["times"] for r in table) else []
    found = next((t for t in (card_prose.times(value.get(k)) for k in _ROW_TIMES) if t and len(t) > 1), None)
    found = found or next((card_prose.times(value[k]) for k in _ROW_TIMES[:5] if card_prose.times(value.get(k))), None)
    if text and not found and "label" not in value:   # the times may be in the words themselves
        whole = next(value[k] for k in _ROW_TEXT if _word(value.get(k)) is not None)
        within = card_prose.line(whole) if isinstance(whole, str) else None
        if within and len(within) == 1:
            value = {**value, **within[0]}
            text, found = value["text"], value.get("times")
            label = _first(value, _ROW_LABEL)
    row = {"text": _with(text or label, _first(value, _ROW_TOWN) or town)}
    if found:
        row["times"] = found
    elif text and label:
        at = card_prose.times(label)
        row["at" if at else "label"] = at[0] if at else label
    used = {row["text"], text, label}
    loose = next((v for v in (value.get(k) for k in _ROW_TIMES) if isinstance(v, list)), []) if not found else []
    note = next((n for n in (_word(value.get(k)) for k in _ROW_NOTE) if n and n not in used and not (found and card_prose.times(n))), None)
    note = note or _title("  ".join(filter(None, map(_word, loose))))
    was = _first(value, _ROW_WAS)
    if note:
        row["note"] = note
    if was:
        row["was"] = (card_prose.times(was) or [was])[0]
    if value.get("pick") is True:
        row["pick"] = True
    return [row]


def _any_answer(name, data):
    """Lists and figures under names of Muse's own, laid out as an answer. None when there's nothing but words."""
    lists = {}
    for key, value in data.items():
        if not isinstance(value, (list, dict)) or key == "facts":
            continue
        only = card_prose.times(value) if isinstance(value, list) else None
        if only:   # times on their own belong to the place, or to the name they're under
            place = _first(data, ("cinema", "theatre", "theater", "venue", "place")) if key in _ROW_TIMES else _title(key.replace("_", " "))
            lists[key] = [{"text": place or _first(data, _TITLE) or "Times", "times": only}]
        else:
            lists[key] = _any_rows(value)
    if lists and all(len(r) == 1 and "times" in r[0] for r in lists.values()):
        found = [r[0] for r in lists.values()]
    else:
        found = max(lists.values(), key=len, default=[])
    facts = _rows(4, _fields({"label": _title, "value": _title}, {}))(data.get("facts")) or []
    timed = [card_prose.times(f["value"]) for f in facts]
    if not found and any(len(t or ()) > 1 for t in timed) and all(timed):   # "Regal": "11am, 5:20pm" is a row
        found, facts = [{"text": f["label"], "times": t} for f, t in zip(facts, timed)], []
    if not facts:
        facts = [{"label": k.replace("_", " ").strip().capitalize(), "value": v} for k, v in (
            (k, _word(v)) for k, v in data.items()
            if k not in _TITLE + _NOTE + ("topic",) and k.strip(" _") and not _NOT_FACTS.search(k.lower())
        ) if v and len(v) <= 24 and len(k) <= 24 and v not in {r["text"] for r in found}][:4]
    if not found and not facts:
        return None
    heading = _first(data, _TITLE)
    note = _first(data, _NOTE, _text(80))
    named = _title(re.sub(r"[_-]", " ", name).strip().title()) if name not in ("generic", "answer") else None
    if heading is None:
        heading, note = (named, note) if named or not note else (_title(note), None)
    if heading is None:
        return None
    topic = _word(data.get("topic"))
    shared = {r.get("note") for r in found}
    if topic is None and len(found) > 1 and len(shared) == 1 and None not in shared:   # said once, not on every row
        topic = shared.pop()
        found = [{k: v for k, v in r.items() if k != "note"} for r in found]
    look = _look(data.get("look")) or ("reel" if name.startswith(("movie", "film", "showtime", "cinema")) else None)
    card = {"title": heading, "topic": topic, "note": note, "look": look, "rows": found[:24], "facts": facts}
    # Whatever it was made from, it leaves through the same checks as any answer.
    shaped = NORMALIZERS["answer"]({k: v for k, v in card.items() if v})
    return shaped and dict(component="answer", **{k: v for k, v in shaped.items() if v})


def _as_sent(key, data):
    """Whether an answer or a movie uses only the names and forms it was asked to, so nothing is lost by taking it as it is."""
    if key == "movie":
        return not data.keys() - {"title", "cinema", "date", "timings", "format", "seats", "screen"}
    rows, facts = data.get("rows", []), data.get("facts", [])
    return not data.keys() - _ANSWER_KEYS and isinstance(rows, list) and isinstance(facts, list) and all(
        isinstance(r, dict) and not r.keys() - _ROW_KEYS and not (r.keys() <= {"text", "pick"} and card_prose.line(str(r.get("text"))))
        and not card_prose.times(r.get("note")) for r in rows
    ) and not any(isinstance(f, dict) and len(card_prose.times(f.get("value")) or ()) > 1 for f in facts)


def _loosely(key, data):
    """An answer or a movie whose parts came under other names or in other forms."""
    if key == "movie" and not any(isinstance(v, dict) or (isinstance(v, list) and (k not in _ROW_TIMES or not card_prose.times(v)))
                                  for k, v in data.items()):
        found = next((t for t in (card_prose.times(data.get(k)) for k in _ROW_TIMES[:5]) if t), None)
        if found:
            cleaned = NORMALIZERS["movie"]({**data, "timings": found})
            return cleaned and dict(component="movie", **cleaned)
    elif (shaped := _any_answer(key, data)) is not None:
        return shaped
    words = _first(data, _NOTE, _text(160))
    heading = _first(data, _TITLE)
    if heading and words and words != heading:
        topic = _first(data, ("topic", "cinema"))
        return {k: v for k, v in dict(component="answer", title=heading, topic=topic, note=_clip(words, 80), look=_look(data.get("look"))).items() if v}
    return None


def _fallback_generic(name, data):
    """Best-effort generic card for an unknown component with safe, displayable text."""
    if not (_title(name) and re.fullmatch(r"[A-Za-z0-9 _.-]+", name.strip())):
        return None
    title_raw = next((data[k] for k in ("title", "heading", "name") if isinstance(data.get(k), str) and data[k].strip()), None)
    body_raw = next((data[k] for k in ("text", "detail", "summary", "message", "body", "subtitle")
                     if isinstance(data.get(k), str) and data[k].strip()), None)
    if body_raw is None and title_raw is None:
        return None
    if body_raw is None:
        body_raw = title_raw
        title_raw = name.replace("_", " ").replace("-", " ").strip().title()
    elif title_raw is None:
        title_raw = name.replace("_", " ").replace("-", " ").strip().title()
    text_clean = _text(160)(body_raw)
    title_clean = _title(title_raw)
    if text_clean is None:
        return None
    out = {"component": "generic", "text": text_clean}
    if title_clean is not None and title_clean.lower() != text_clean.lower():
        out["title"] = title_clean
    return out


def _from_words(card, data):
    """A card that's only words, taken apart when the words are plainly a list. Reads them whole, before any clipping."""
    words = {"generic": "text", "answer": "note"}.get(card["component"])
    if words not in card or card.get("rows") or card.get("facts"):
        return card
    whole = next((data[k] for k in _NOTE if isinstance(data.get(k), str) and _clip(data[k], 160 if words == "text" else 80) == card[words]), None)
    found = whole and card_prose.read(card.get("title"), whole)
    if not found:
        return card
    shaped = NORMALIZERS["answer"]({**{k: card[k] for k in ("topic", "look") if k in card}, **found})
    return dict(component="answer", **shaped) if shaped and len(shaped.get("rows", ())) == len(found["rows"]) else card


def normalize(params):
    """Validates and normalizes `cards.show` params, with graceful fallback for unknown components and oversized data."""
    params = _shorten(_tidy(params))
    card = _normalize(params)
    card = card and _from_words(card, params)
    # A title alone says nothing. Refused, so Muse is asked for the rest and its spoken words stay on screen.
    return None if card and card["component"] in ("answer", "movie") and card.keys() <= {"component", "title", "topic", "look"} else card


def _shorten(params):
    """A very long answer keeps its first rows rather than being refused whole. The other cards stay strict."""
    if not isinstance(params, dict) or not isinstance(params.get("component", ""), str) \
            or params.get("component") in COMPONENTS.keys() - {"answer", "generic"}:
        return params
    return {k: v[:MAX_RAW_ITEMS] if isinstance(v, list) and len(v) <= 10 * MAX_RAW_ITEMS else v for k, v in params.items()}


_DATED = re.compile(r"\b((?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?(?:\s+\d{1,2}(?:st|nd|rd|th)?)?),?\s+20\d\d\b", re.I)
_MOMENT = re.compile(r"\d{4}-\d\d-\d\d[T ]([01]\d|2[0-3])(:[0-5]\d)(?::\d\d(?:\.\d+)?)?(?:Z|[+-]\d\d:?\d\d)?")


def _tidy(value, depth=0):
    """Harmless forms made plain before the checks: lists sent as text, line breaks, full moments, years after a month."""
    if depth > 6:
        return value
    if isinstance(value, dict):
        return {k: _tidy(v, depth + 1) for k, v in value.items()}
    if isinstance(value, list):
        return [_tidy(v, depth + 1) for v in value]
    if not isinstance(value, str) or len(value) > 4 * MAX_RAW_TEXT:
        return value
    if value.strip()[:1] in ("[", "{"):
        try:
            inner = json.loads(value)
        except (ValueError, RecursionError):
            inner = None
        if isinstance(inner, (list, dict)):
            return _tidy(inner, depth + 1)
    if len(value) > MAX_RAW_TEXT:
        return value
    moment = _MOMENT.fullmatch(value.strip())
    if moment:
        return moment[1] + moment[2]
    return _DATED.sub(r"\1", re.sub(r"(?<=\S)[ \t]*[;,]?[ \t]*\r?\n\s*(?=\S)", "; ", value))


def _normalize(params):
    if not isinstance(params, dict) or not _scan_safe(params):
        return None
    data = params.copy()
    name = data.pop("component", "generic")
    if not isinstance(name, str) or not name.strip():
        return None
    key = name.strip().lower()
    if key not in NORMALIZERS or (key == "generic" and (data.get("rows") or data.get("facts"))):
        if key != "generic" and not (_title(name) and re.fullmatch(r"[A-Za-z0-9 _.-]+", name.strip())):
            return None
        shaped = _any_answer(key, data)
        if shaped is not None:
            return shaped
    if key in ("answer", "movie") and not (_as_sent(key, data) and NORMALIZERS[key](data)):
        return _loosely(key, data)
    if key in NORMALIZERS:
        cleaned = NORMALIZERS[key](data)
        if cleaned is None:
            return None
        if key == "playback" and cleaned["position_s"] > cleaned["length_s"]:
            cleaned["position_s"] = cleaned["length_s"]
        # A high below the low can't both be right, so show neither rather than guess which is wrong.
        if key == "weather" and cleaned.get("high_c", 100) < cleaned.get("low_c", -101):
            del cleaned["high_c"], cleaned["low_c"]
        return dict(component=key, **cleaned)
    return _fallback_generic(name, data)


def _why(params):
    """What Muse should change. Fixed words only, never anything it sent."""
    if not isinstance(params, dict) or not _scan_safe(_shorten(_tidy(params))):
        return "leave out years, long numbers and codes (write 1,499), and anything over 24 rows. Then send it again."
    name = params.get("component", "generic")
    key = name.strip().lower() if isinstance(name, str) else ""
    key = key if key in COMPONENTS else "answer"
    example = json.dumps(dict(component=key, **COMPONENTS[key][2]), separators=(",", ":"))
    return f"nothing was shown. Send it again now in this form, with every row: {example}"


TIP = ("That came as one sentence. If the answer has several things, times or figures, send it again now as component answer "
       "with one row per thing.")


def dispatch(events, command, params, timeout_ms=None):
    invalid = {"ok": False, "error": "invalid card parameters"}
    try:
        if command == "cards.clear":
            if params != {}:
                return invalid
            events.clearCard()
        elif command == "cards.show":
            card = normalize(params)
            if card is None:
                return {"ok": False, "error": f"{invalid['error']}: {_why(params)}"}
            events.showCard(json.dumps(card))
            if card["component"] == "generic" or (card.get("rows") and not any(isinstance(v, list) for v in params.values())):
                return {"ok": True, "payload": {"accepted": True, "tip": TIP}}
        else:
            return {"ok": False, "error": "unsupported command"}
    except Exception:
        return {"ok": False, "error": "card unavailable"}
    return {"ok": True, "payload": {"accepted": True}}
