"""Public, display-only card components. No caller-defined templates or retained content."""

import datetime
import json
import re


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
    "today": ({"events": rows(3, fields({"title": title}, {"at": clock}))}, {"date": day},
              {"events": [{"at": "10:00", "title": "Walk"}]}),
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
              {"cinema": title, "date": day, "timings": rows(4, clock), "format": title, "seats": title, "screen": title},
              {"title": "Past Lives", "cinema": "INOX Junction", "timings": ["19:30"], "format": "IMAX", "seats": "G12, G13"}),
    "generic": ({"text": line(160)}, {"title": title}, {"title": "A pause", "text": "Time for a stretch"}),
}

CUES = {
    "weather": "forecast, sky, rain (default Contai if city unstated)",
    "today": "schedule, agenda, calendar, meetings",
    "alarm": "wake-up time, alarm check",
    "playback": "song, track, album, music playing",
    "reminder": "task nudge preview (use reminders.add to save)",
    "delivery": "parcel, shipment, food/order tracking, ETA",
    "movie": "films, showtimes, ticket stub, seats",
    "generic": "flights, trains, scores, recipes, prices, any other answer",
}

NORMALIZERS = {
    "weather": _fields({"city": _title, "now_c": _degrees, "summary": _title},
                       {"high_c": _degrees, "low_c": _degrees,
                        "hours": _rows(5, _fields({"at": _clock, "c": _degrees}, {}))}),
    "today": _fields({"events": _rows(3, _fields({"title": _title}, {"at": _clock}))}, {"date": _day}),
    "alarm": _fields({"at": _clock}, {"date": _day, "repeats": _title}),
    "playback": _fields({"title": _title, "artist": _title, "length_s": _integer(1, 86400),
                         "position_s": _integer(0, 86400), "playing": _boolean},
                        {"service": _title}),
    "reminder": _fields({"title": _title, "at": _clock}, {"date": _day}),
    "delivery": _fields({"title": _title},
                        {"detail": _text(80), "steps": _rows(3, _fields(
                            {"when": _title, "what": _title}, {"done": _boolean}))}),
    "movie": _fields({"title": _title},
                     {"cinema": _title, "date": _day, "timings": _rows(4, _clock),
                      "format": _title, "seats": _title, "screen": _title}),
    "generic": _fields({"text": _text(160)}, {"title": _title}),
}

VALIDATORS = {name: fields(required, optional) for name, (required, optional, _) in COMPONENTS.items()}
EXAMPLES = "\n".join(
    f"- {name} ({CUES[name]}): {json.dumps(dict(component=name, **example))} Optional: {', '.join(optional)}."
    for name, (_, optional, example) in COMPONENTS.items()
)
SPECS = {"cards.show": {
    "description": "Show one public card even during conversation. See device.guide. Never send secrets or transcripts.",
    "required": {},
    "optional": {
        "component": {"type": "string", "description": ", ".join(COMPONENTS) + ". Unknown names fall back to generic."},
        **{key: {"type": kind, "description": "See device.guide for component fields and limits."}
           for kind, keys in (("string", "city summary title artist service text at date repeats detail cinema format seats screen"),
                              ("integer", "now_c high_c low_c length_s position_s"),
                              ("boolean", "playing"), ("array", "events steps hours timings"))
           for key in keys.split()},
    },
}, "cards.clear": {
    "description": "Dismiss the current Muse card.",
    "required": {}, "optional": {},
}}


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


def normalize(params):
    """Validates and normalizes `cards.show` params, with graceful fallback for unknown components and oversized data."""
    if not isinstance(params, dict) or not _scan_safe(params):
        return None
    data = params.copy()
    name = data.pop("component", "generic")
    if not isinstance(name, str) or not name.strip():
        return None
    key = name.strip().lower()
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
                return invalid
            events.showCard(json.dumps(card))
        else:
            return {"ok": False, "error": "unsupported command"}
    except Exception:
        return {"ok": False, "error": "card unavailable"}
    return {"ok": True, "payload": {"accepted": True}}
