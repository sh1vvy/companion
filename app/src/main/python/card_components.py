"""Public, display-only card components. No caller-defined templates or retained content."""

import datetime
import json
import re


# A backstop for common credentials and codes. The sender must still use public content only.
SENSITIVE = re.compile(
    r"mgst_|bearer\s|sk-[a-z0-9_-]{12,}|-----begin .*private key|"
    r"\b(?:pass(?:word|code)|api[ _-]?key|secret|token|otp)\b|\b\d{4,}\b", re.I,
)


def line(limit):
    def valid(value):
        return (isinstance(value, str) and 0 < len(value) <= limit and value.isprintable()
                and bool(value.strip()) and not SENSITIVE.search(value))
    return valid


def integer(low, high):
    return lambda value: type(value) is int and low <= value <= high


def clock(value):
    return isinstance(value, str) and bool(re.fullmatch(r"(?:[01][0-9]|2[0-3]):[0-5][0-9]", value))


def day(value):
    if not isinstance(value, str) or len(value) != 10:
        return False
    try:
        return datetime.date.fromisoformat(value).isoformat() == value
    except ValueError:
        return False


def fields(required, optional):
    checks = {**required, **optional}
    return lambda row: (isinstance(row, dict) and required.keys() <= row.keys() <= checks.keys()
                        and all(checks[k](v) for k, v in row.items()))


def rows(limit, valid):
    return lambda value: isinstance(value, list) and len(value) <= limit and all(map(valid, value))


title = line(40)
degrees = integer(-100, 70)
# Each entry supplies required and optional fields plus a working guide example.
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

VALIDATORS = {name: fields(required, optional) for name, (required, optional, _) in COMPONENTS.items()}
EXAMPLES = "\n".join(
    f"- {json.dumps(dict(component=name, **example))} Optional: {', '.join(optional)}."
    for name, (_, optional, example) in COMPONENTS.items()
)
SPECS = {"cards.show": {
    "description": "Show one public card even during conversation. See device.guide. Never send secrets or transcripts.",
    "required": {},
    "optional": {
        "component": {"type": "string", "description": ", ".join(COMPONENTS) + ". Defaults to generic."},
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


def dispatch(events, command, params, timeout_ms=None):
    invalid = {"ok": False, "error": "invalid card parameters"}
    try:
        if command == "cards.clear":
            if params != {}:
                return invalid
            events.clearCard()
        elif command == "cards.show":
            if not isinstance(params, dict):
                return invalid
            data = params.copy()
            name = data.pop("component", "generic")
            if not isinstance(name, str) or name not in VALIDATORS or not VALIDATORS[name](data):
                return invalid
            if name == "playback" and data["position_s"] > data["length_s"]:
                return invalid
            events.showCard(json.dumps(dict(component=name, **data)))
        else:
            return {"ok": False, "error": "unsupported command"}
    except Exception:
        return {"ok": False, "error": "card unavailable"}
    return {"ok": True, "payload": {"accepted": True}}
