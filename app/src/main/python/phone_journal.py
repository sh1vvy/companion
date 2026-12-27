"""`journal.add`: Muse adds an entry to the owner's journal on the phone, when asked.

Off unless the owner switches "Muse can add entries" on in Customize, and offered to Muse only then. Add only,
on purpose: nothing about the journal is ever returned, so Muse can't read, list or delete what's in it through
this. Entries are kept on the phone alone. Their words are never logged, here or in Kotlin.
"""

import json

import card_components as cc

ERROR = {"ok": False, "error": "entry not saved"}
OFF = {"ok": False, "error": "the journal is off for Muse on this phone"}
TITLE_CHARS = 80
BODY_CHARS = 1000


def _body(value):
    # Several lines are fine; the same backstop for secrets as anything else that reaches the screen.
    return (isinstance(value, str) and 0 < len(value) <= BODY_CHARS and bool(value.strip())
            and all(c == "\n" or c.isprintable() for c in value) and not cc.SENSITIVE.search(value))


_VALID = cc.fields({"title": cc.line(TITLE_CHARS)}, {"body": _body})

SPECS = {"journal.add": {
    "description": "Add an entry to the owner's journal on Companion, only when they ask. Add only. See device.guide.",
    "required": {"title": {"type": "string", "description": f"The entry in a line, up to {TITLE_CHARS} characters."}},
    "optional": {"body": {"type": "string", "description": f"More of it in their words, up to {BODY_CHARS} characters."}},
}}

GUIDE = f"""
When the owner asks to journal something, invoke `journal.add` once, e.g. {{"title": "Bus was late again", "body":
"Missed the 9:10, waited forty minutes"}}. Use their words; add nothing they didn't say. It is kept only on the phone.
It's add only: nothing in the journal can be read, listed or changed from here, so don't offer to.
"""


def allowed(events):
    try:
        return events.journalAllowed() is True
    except Exception:
        return False


def dispatch(events, command, params, timeout_ms=None):
    if command != "journal.add":
        return {"ok": False, "error": "unsupported command"}
    # Asked each time, so switching it off in Customize takes effect at once.
    if not allowed(events):
        return OFF
    if not _VALID(params):
        return {"ok": False, "error": "invalid journal parameters"}
    try:
        saved = events.addJournal(json.dumps(params))
    except Exception:
        return ERROR
    return {"ok": True, "payload": {"saved": True}} if saved else ERROR
