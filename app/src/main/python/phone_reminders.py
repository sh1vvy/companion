"""`reminders.add`: Muse sets a reminder on the phone when its owner asks for one.

Write-only on purpose. Nothing about the reminders already kept, or the calendar, alarm or cards, is
returned, so Muse can't read what's on the phone through this.
"""

import json

import card_components as cc

ERROR = {"ok": False, "error": "reminder not saved"}
# Up to six days ahead, so the card's weekday can't be mistaken for today's.
MAX_IN_MIN = 6 * 24 * 60

_VALID = cc.fields({"title": cc.line(80)},
                   {"at": cc.clock, "date": cc.day, "in_min": cc.integer(1, MAX_IN_MIN)})

SPECS = {"reminders.add": {
    "description": "Set a reminder on Companion, only when the owner asks. See device.guide.",
    "required": {"title": {"type": "string", "description": "What to remember, up to 80 characters."}},
    "optional": {
        "at": {"type": "string", "description": "Local HH:MM. Next occurrence unless date is given."},
        "date": {"type": "string", "description": "YYYY-MM-DD, with at, up to 6 days ahead."},
        "in_min": {"type": "integer", "description": f"Minutes from now, 1 to {MAX_IN_MIN}, instead of at."},
    },
}}

GUIDE = f"""
When the owner asks to be reminded, invoke `reminders.add` once, e.g. {{"title": "Water the plants", "at": "16:00"}}
or {{"title": "Stretch", "in_min": 20}}. Give at (with optional date) or in_min, not both, up to 6 days ahead. It is kept on the phone,
shown as a card when due, and can be ticked off or snoozed there. Never add one the owner didn't ask for.
"""


def valid(params):
    if not isinstance(params, dict) or not _VALID(params):
        return False
    # Exactly one way of saying when; a date only qualifies a time.
    return ("at" in params) != ("in_min" in params) and ("date" not in params or "at" in params)


def dispatch(events, command, params, timeout_ms=None):
    if command != "reminders.add":
        return {"ok": False, "error": "unsupported command"}
    if not valid(params):
        return {"ok": False, "error": "invalid reminder parameters"}
    try:
        # Kotlin decides the moment in the phone's own time zone, and refuses one already past.
        saved = events.addReminder(json.dumps(params))
    except Exception:
        return ERROR
    return {"ok": True, "payload": {"saved": True}} if saved else ERROR
