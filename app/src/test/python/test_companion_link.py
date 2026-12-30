"""Run from the project folder: uv run --python 3.11 --with cryptography --with websockets app/src/test/python/test_companion_link.py"""

import asyncio
import base64
import contextlib
import io
import datetime
import json
import logging
import re
import os
import pathlib
import struct
import sys
import tempfile
import threading
import time
import types
import unittest
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parents[4]
sys.path[:0] = [str(ROOT / "app/src/main/python"), str(ROOT / "vendor/muse-gadget-sdk/src")]

import card_components  # noqa: E402
import companion_link  # noqa: E402
import phone_journal  # noqa: E402
import phone_reminders  # noqa: E402
from musegadget import config, identity, link_client, muse_api, network, server_hosts, tls  # noqa: E402
from musegadget.ble_framing import ChunkAssembler, encode_chunks  # noqa: E402
from musegadget.streaming import HTTPStatusError  # noqa: E402


class FakeRadio:
    def __init__(self, problem=None):
        self.problem, self.closed, self.sent = problem, 0, []

    def open(self, name, on_write, on_disconnect):
        self.name, self.on_write = name, on_write
        return self.problem

    def close(self): self.closed += 1
    def mtu(self): return 163
    def disconnect(self): pass

    def send(self, packet):
        self.sent.append(packet)
        return True


class Events:
    def __init__(self): self.opened = threading.Event()
    def onOpen(self, name): self.name = name; self.opened.set()
    def health(self): return '{"battery_percent": 46, "charging": true}'


class LinkTest(unittest.TestCase):
    def setUp(self):
        network.is_online = lambda *a, **k: True
        tls.client_context = lambda: None

    def start(self, radio, events, home):
        result = []
        thread = threading.Thread(target=lambda: result.append(companion_link.pair(home, radio, events)))
        thread.start()
        return thread, result

    def test_network_return_and_shutdown_wake_sdk_retry_only(self):
        from musegadget.service import Service

        completed = []

        async def run(service):
            companion_link.network_available()
            await asyncio.sleep(0)
            for signal in (companion_link.network_available, companion_link.disconnect):
                wait = asyncio.create_task(service._sleep(60))
                await asyncio.sleep(0)
                self.assertFalse(wait.done())
                signal()
                await asyncio.wait_for(wait, 1)
                completed.append(service._stop.is_set())
            await asyncio.wait_for(service._sleep(60), 1)

        with tempfile.TemporaryDirectory() as home, mock.patch.object(Service, "run", run), \
                mock.patch.object(identity, "load_or_create"), mock.patch.object(config, "sdk_token", return_value=None):
            self.assertEqual(companion_link.connect(home, "Companion", mock.Mock()), "stopped")
        self.assertEqual(completed, [False, True])
        self.assertIsNone(companion_link._connection)

    def test_late_signals_after_loop_shutdown(self):
        loop = asyncio.new_event_loop()
        loop.close()
        with mock.patch.object(companion_link, "_connection", (loop, mock.Mock())), \
                mock.patch.object(companion_link, "_call", (7, loop, mock.Mock())):
            companion_link.disconnect()
            companion_link.network_available()
            companion_link.hang_up(7)

    def test_answers_the_muse_app_then_cancels(self):
        radio, events = FakeRadio(), Events()
        with tempfile.TemporaryDirectory() as home:
            thread, result = self.start(radio, events, home)
            self.assertTrue(events.opened.wait(10))
            self.assertRegex(events.name, r"^MuseGadget[0-9A-F]{6}$")
            for packet in encode_chunks(b'{"action":"get_device_info"}', 163):
                radio.on_write(packet)
            deadline = time.time() + 5
            reply, assembler = None, ChunkAssembler()
            while reply is None and time.time() < deadline:
                while radio.sent and reply is None:
                    reply = assembler.feed(radio.sent.pop(0))
                time.sleep(0.02)
            info = json.loads(reply)
            self.assertEqual(info["type"], "device_info")
            self.assertTrue(info["network_ready"])
            companion_link.cancel_pairing()
            thread.join(5)
            self.assertEqual(result, ["window_closed"])
            self.assertGreaterEqual(radio.closed, 1)

    def test_never_opens_setup_offline(self):
        network.is_online = lambda *a, **k: False
        radio, events = FakeRadio(), Events()
        with tempfile.TemporaryDirectory() as home:
            thread, result = self.start(radio, events, home)
            thread.join(10)
        self.assertEqual(result, ["offline"])
        self.assertFalse(events.opened.is_set())

    def test_a_cancel_before_setup_opens_is_kept(self):
        probes = []

        def probe(*_, **__):   # cancelled while the network is checked, before the server exists
            probes.append(1)
            if len(probes) == 1:
                companion_link.cancel_pairing()
            return True

        network.is_online = probe
        radio, events = FakeRadio(), Events()
        with tempfile.TemporaryDirectory() as home:
            thread, result = self.start(radio, events, home)
            thread.join(5)
        self.assertFalse(thread.is_alive())
        self.assertEqual(result, ["window_closed"])
        self.assertFalse(events.opened.is_set())
        self.assertFalse(hasattr(radio, "name"))   # the radio never opened
        self.assertIsNone(companion_link._pairing)

        # A late cancel, after it ended, leaves the next setup alone.
        companion_link.cancel_pairing()
        network.is_online = lambda *a, **k: True
        with tempfile.TemporaryDirectory() as home:
            thread, result = self.start(radio, events, home)
            self.assertTrue(events.opened.wait(10))
            companion_link.cancel_pairing()
            thread.join(5)
        self.assertEqual(result, ["window_closed"])

    def test_says_why_bluetooth_wont_start(self):
        radio = FakeRadio("off")
        with tempfile.TemporaryDirectory() as home:
            thread, result = self.start(radio, Events(), home)
            thread.join(10)
        self.assertEqual(result, ["bluetooth:off"])
        self.assertEqual(radio.closed, 1)

    def test_ring_only_requests_an_invitation(self):
        events = mock.Mock(spec=["ring"])
        events.ring.side_effect = [True, False]
        phone = companion_link.PhoneStatus(events)
        self.assertIn("`call.ring`", companion_link.GUIDE)
        self.assertFalse(phone.run("call.ring", {"answer": True})["ok"])
        events.ring.assert_not_called()
        for status in ("ringing", "busy"):
            self.assertEqual(phone.run("call.ring", {}), {"ok": True, "payload": {"status": status}})
        self.assertEqual(events.ring.call_args_list, [mock.call(), mock.call()])

    def test_card_sequence_only_forwards_accepted_updates_in_order(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        phone = companion_link.PhoneStatus(events)
        large = {"text": "a" * 1000}
        self.assertTrue(phone.run("cards.show", large)["ok"])
        self.assertFalse(phone.run("cards.show", {"text": "b" * 1001})["ok"])
        self.assertFalse(phone.run("cards.clear", {"component": "generic"})["ok"])
        self.assertTrue(phone.run("cards.show", large)["ok"])
        row = {"title": "Walk"}
        today = {"component": "today", "events": [row] * 24}
        self.assertTrue(phone.run("cards.show", today)["ok"])
        today["events"].append(row)
        self.assertFalse(phone.run("cards.show", today)["ok"])
        for _ in range(2):
            self.assertTrue(phone.run("cards.clear", {})["ok"])
        self.assertTrue(phone.run("cards.show", {"text": "Next"})["ok"])

        clipped = {"component": "generic", "text": "a" * 159 + "…"}
        self.assertEqual([name for name, _, _ in events.mock_calls],
                         ["showCard", "showCard", "showCard", "clearCard", "clearCard", "showCard"])
        self.assertEqual([json.loads(call.args[0]) for call in events.showCard.call_args_list],
                         [clipped, clipped, {"component": "today", "events": [row] * 16},
                          {"component": "generic", "text": "Next"}])

    def test_cards(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        phone = companion_link.PhoneStatus(events)
        for bad in (None, [], {}, {"text": 3}, {"text": " "}, {"text": "a\x00b"}, {"text": "a" * 1001}):
            self.assertFalse(phone.run("cards.show", bad)["ok"])
        self.assertFalse(phone.run("cards.clear", {"text": "a"})["ok"])
        self.assertFalse(events.mock_calls)
        result = phone.run("cards.show", {"text": "stretch"})
        self.assertEqual(result, {"ok": True, "payload": {"accepted": True, "tip": card_components.TIP}})
        self.assertEqual(json.loads(events.showCard.call_args.args[0]), {"component": "generic", "text": "stretch"})
        self.assertTrue(phone.run("cards.show", {"title": "Today", "text": "stretch"})["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0])["title"], "Today")
        # Oversized text/title and harmless extra keys degrade gracefully rather than failing.
        self.assertTrue(phone.run("cards.show", {"text": "a" * 161, "title": "b" * 41, "url": "x"})["ok"])
        clipped = json.loads(events.showCard.call_args.args[0])
        self.assertEqual(clipped["component"], "generic")
        self.assertEqual(len(clipped["text"]), 160)
        self.assertTrue(clipped["text"].endswith("…"))
        self.assertEqual(len(clipped["title"]), 40)
        self.assertTrue(clipped["title"].endswith("…"))
        self.assertNotIn("url", clipped)
        self.assertTrue(phone.run("cards.clear", {})["ok"])
        events.clearCard.assert_called_once_with()
        events.showCard.side_effect = ValueError("private")
        self.assertEqual(phone.run("cards.show", {"text": "private"}),
                         {"ok": False, "error": "card unavailable"})

    def test_component_guide_and_validation(self):
        from musegadget import device_guide
        device_guide.check(companion_link.GUIDE)
        self.assertIn("Contai", companion_link.GUIDE)
        self.assertIn("Camera sharing is unavailable", companion_link.GUIDE)
        self.assertIn("You cannot turn it on", companion_link.GUIDE)
        self.assertNotIn("Durgapur", companion_link.GUIDE)
        events = mock.Mock()
        phone = companion_link.PhoneStatus(events)
        for name, (required, optional, example) in card_components.COMPONENTS.items():
            self.assertTrue(set(required) | set(optional) <= set(card_components.SPECS["cards.show"]["optional"]))
            params = dict(component=name, **example)
            self.assertIn(json.dumps(params, separators=(",", ":")), companion_link.GUIDE)
            self.assertIn(card_components.CUES[name], companion_link.GUIDE)
            self.assertTrue(phone.run("cards.show", params)["ok"])
            self.assertEqual(json.loads(events.showCard.call_args.args[0]), params)
        for movie in (
            {"component": "movie", "title": "In the Mood for Love", "cinema": "INOX Junction"},
            {"component": "movie", "title": "Past Lives", "cinema": "INOX Junction", "date": "2026-12-28",
             "timings": ["14:15", "18:30", "21:45", "23:10"], "format": "2D · English", "screen": "Audi 2"},
        ):
            self.assertTrue(phone.run("cards.show", movie)["ok"])
            self.assertEqual(json.loads(events.showCard.call_args.args[0]), movie)
        events.reset_mock()
        for bad in ({"component": "other"}, {"component": [], "text": "x"},
                    {"component": "weather", "city": "York", "now_c": True, "summary": "Rain"},
                    {"component": "alarm", "at": "24:01"},
                    {"component": "alarm", "at": "12:00", "date": "2026-02-29"},
                    {"component": "delivery", "title": "a", "steps": [{"what": "b"}]},
                    {"component": "movie"},
                    {"component": "movie", "title": "Past Lives", "timings": ["25:00"]},
                    {"component": "movie", "title": "Past Lives", "date": "2026-02-29"},
                    {"component": "movie", "title": "Past Lives", "seats": "PNR 123456"},
                    {"component": "movie", "title": "Past Lives", "note": "secret token"},
                    {"component": "flight", "title": "IndiGo", "text": "OTP 9876"},
                    {"text": "a" * 170 + " otp 9999"},
                    {"text": "Code 123456"}, {"text": "password=example"}, {"text": "a\u202eb"}):
            self.assertTrue(phone.run("cards.show", bad)["error"].startswith("invalid card parameters"))
        self.assertFalse(events.mock_calls)

    def test_graceful_fallback_for_unknown_and_oversized_cards(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        phone = companion_link.PhoneStatus(events)

        # Unknown components are laid out from their parts, and plain words fall back to generic.
        self.assertTrue(phone.run("cards.show", {
            "component": "flight", "title": "IndiGo 6E", "text": "Boarding at Gate 4", "gate": 4,
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "answer", "title": "IndiGo 6E", "note": "Boarding at Gate 4",
                          "facts": [{"label": "Gate", "value": "4"}]})

        self.assertTrue(phone.run("cards.show", {
            "component": "recipe_tip", "detail": "Simmer ginger and cardamom for five minutes",
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "generic", "title": "Recipe Tip",
                          "text": "Simmer ginger and cardamom for five minutes"})

        self.assertTrue(phone.run("cards.show", {"component": "note", "title": "Pick up groceries"})["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "generic", "title": "Note", "text": "Pick up groceries"})

        # Oversized arrays are trimmed to component limits; unknown extra keys and None optionals are dropped.
        self.assertTrue(phone.run("cards.show", {
            "component": "today", "events": [{"title": f"Event {i}", "extra": "x"} for i in range(17)],
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "today", "events": [{"title": f"Event {i}"} for i in range(16)]})

        self.assertTrue(phone.run("cards.show", {
            "component": "Movie", "title": "Past Lives", "cinema": None, "poster_url": "https://example.com",
            "timings": [f"{h}:00" for h in range(10, 24)],
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "movie", "title": "Past Lives",
                          "timings": [f"{h}:00" for h in range(10, 22)]})

        self.assertTrue(phone.run("cards.show", {
            "component": "weather", "city": "Contai", "now_c": 23, "summary": "Clear", "humidity": 65,
            "hours": [{"at": f"0{i}:00", "c": 20 + i} for i in range(1, 7)],
        })["ok"])
        weather = json.loads(events.showCard.call_args.args[0])
        self.assertEqual(len(weather["hours"]), 5)
        self.assertNotIn("humidity", weather)

        # Playback position past length is clamped gracefully.
        self.assertTrue(phone.run("cards.show", dict(
            card_components.COMPONENTS["playback"][2], component="playback", position_s=195,
        ))["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0])["position_s"], 180)

        # Extra keys on reminder are dropped without breaking the card.
        self.assertTrue(phone.run("cards.show", {
            "component": "reminder", "title": "Stretch", "at": "09:00", "done": True,
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "reminder", "title": "Stretch", "at": "09:00"})

    def test_any_shape_of_answer_becomes_rows_and_facts(self):
        def shape(**params):
            card = card_components.normalize(params)
            if card is not None:
                self.assertEqual(card_components.normalize(card), card)
            return card
        self.assertEqual(
            shape(component="movies", films=[{"title": "Past Lives", "timings": ["19:30", "22:15"], "cinema": "INOX"},
                                             {"title": "Dune", "timings": ["7:30 PM"]}]),
            {"component": "answer", "title": "Movies", "look": "reel", "rows": [
                {"text": "Past Lives", "times": ["19:30", "22:15"], "note": "INOX"}, {"text": "Dune", "times": ["19:30"]}]})
        self.assertEqual(
            shape(component="schedule_change", changes=[{"event": "Gym", "from": "18:00", "time": "19:30"}]),
            {"component": "answer", "title": "Schedule Change", "rows": [{"text": "Gym", "at": "19:30", "was": "18:00"}]})
        self.assertEqual(shape(title="Tea", rows=["Boil", "Steep"])["rows"], [{"text": "Boil"}, {"text": "Steep"}])
        self.assertEqual(shape(title="Won", text="By 6", facts=[{"label": "India", "value": "212/4"}]),
                         {"component": "answer", "title": "Won", "note": "By 6", "facts": [{"label": "India", "value": "212/4"}]})
        self.assertEqual(shape(component="answer", title="Yes", note="It is", look="dragon")["look"], "cloud")
        # Figures under names of their own pass the same backstop as words: no codes, links or odd numbers.
        for extra in ({"n": 987654}, {"n": 9876.0}, {"url": "example.com"}, {"image_id": 7}, {"n": float("nan")}, {"n": True}, {"n": 2 ** 200}):
            self.assertEqual(shape(component="code", title="Hi", **extra), {"component": "generic", "text": "Hi", "title": "Code"}, extra)
        for refused in ({"rows": [{"text": "OTP 9876"}]}, {"rows": [{"text": "a\x00b"}]}, {"pin_code": "123456"}):
            self.assertIsNone(shape(component="note", title="Hi", **refused), refused)
        self.assertIsNone(shape(component="bad/name!", title="Hi", rows=["a"]))
        self.assertIsNone(shape(component="answer", rows=[{"text": "a"}]))
        for empty in ("answer", "movie"):   # a title alone is sent back, with how to send the rest
            result = card_components.dispatch(mock.Mock(spec=[]), "cards.show", {"component": empty, "title": "Dune"})
            self.assertIn('"component":"%s"' % empty, result["error"])

    def test_times_survive_whatever_form_they_come_in(self):
        names, towns = ("Regal City Centre", "Odeon Garden Mall", "Plaza Junction"), ("Town A", "Town B", "Town B")
        want = [["11:00", "17:20"], ["10:45", "20:45"], ["09:45", "10:20", "12:30", "23:10"]]
        spoken = [[datetime.datetime.strptime(t, "%H:%M").strftime("%I:%M %p").lstrip("0") for t in w] for w in want]
        rows = [dict(text=n, times=w) for n, w in zip(names, want)]
        said = [", ".join(w) for w in spoken]
        forms = {
            "as asked": dict(rows=rows),
            "am and pm": dict(rows=[dict(text=n, times=w) for n, w in zip(names, spoken)]),
            "one string of times": dict(rows=[dict(text=n, times=w) for n, w in zip(names, said)]),
            "other names": dict(rows=[dict(cinema=n, city=c, showtimes=w, format="3D") for n, c, w in zip(names, towns, spoken)]),
            "another list": dict(cinemas=[dict(name=n, city=c, timings=w) for n, c, w in zip(names, towns, want)]),
            "label and value": dict(rows=[dict(label=n, value=w) for n, w in zip(names, said)]),
            "in the note": dict(rows=[dict(text=n, note=w) for n, w in zip(names, said)]),
            "facts": dict(facts=[dict(label=n, value=w) for n, w in zip(names, said)]),
            "lines": dict(rows=[f"{n}, {c}: {w}" for n, c, w in zip(names, towns, said)]),
            "all in the text": dict(rows=[dict(text=f"{n} {w}") for n, w in zip(names, said)]),
            "json": dict(rows=json.dumps(rows)),
            "json rows": dict(rows=[json.dumps(r) for r in rows]),
            "a table": dict(rows=dict(zip(names, want))),
            "its own keys": dict(zip(names, want)),
            "by town": dict(cities=[dict(city="Town A", cinemas=[dict(name=names[0], times=want[0])]),
                                    dict(city="Town B", cinemas=[dict(name=n, times=w) for n, w in zip(names[1:], want[1:])])]),
            "a sentence": dict(text="; ".join(f"{n}: {w}" for n, w in zip(names, said))),
            "separate lines": dict(text="\n".join(f"{n} – {w}" for n, w in zip(names, said))),
            "a long note": dict(note=". ".join(f"{n} {w}" for n, w in zip(names, said))),
            "full moments": dict(rows=[dict(text=n, times=[f"2026-12-30T{t}:00+05:30" for t in w]) for n, w in zip(names, want)]),
            "a year": dict(note="Wednesday, December 30, 2026", rows=rows),
        }
        for component in ("answer", "movie"):
            for form, parts in forms.items():
                with self.subTest(component=component, form=form):
                    card = card_components.normalize(dict(component=component, title="Dune", **parts))
                    self.assertEqual([r["times"] for r in card["rows"]], want)
                    self.assertTrue(all(r["text"].startswith(n) for r, n in zip(card["rows"], names)))
                    self.assertEqual(card_components.normalize(card), card)
        self.assertEqual(card_components.normalize(dict(component="answer", title="Dune", **forms["other names"]))["topic"], "3D")
        one = card_components.normalize({"component": "movie", "title": "Dune", "cinema": "Regal", "timings": ["11am", "5:20pm"]})
        self.assertEqual(one, {"component": "movie", "title": "Dune", "cinema": "Regal", "timings": ["11:00", "17:20"]})
        # Still a code when it isn't a date, whatever wraps it.
        for code in ('[{"text": "Pin 2026"}]', "Pin\n2026", "2026-12-30T11:00 4821"):
            self.assertIsNone(card_components.normalize({"component": "answer", "title": "Dune", "rows": code}), code)

    def test_a_sentence_that_is_a_list_is_taken_apart(self):
        def read(text, title="A title"):
            return card_components.normalize({"text": text, **({"title": title} if title else {})})
        # The kind of line Muse sends when asked for showtimes.
        self.assertEqual(read("Regal Hindi 3D 11am, 5:20pm. No English today.", "Avengers Doomsday today"),
                         {"component": "answer", "title": "Avengers Doomsday today", "note": "No English today", "look": "reel",
                          "rows": [{"text": "Regal Hindi 3D", "times": ["11:00", "17:20"]}]})
        three = read("Regal, Town A 11am, 5:20pm; Odeon 10:45am, 8:45pm; Plaza 9:45, 10:20, 12:30 and 11:10pm. Hindi 3D only.")
        self.assertEqual([(r["text"], r["times"]) for r in three["rows"]], [
            ("Regal, Town A", ["11:00", "17:20"]), ("Odeon", ["10:45", "20:45"]), ("Plaza", ["09:45", "10:20", "12:30", "23:10"])])
        self.assertEqual(read("10am gym, 2pm Review and 7:30 pm Dinner")["rows"],
                         [{"text": "Gym", "at": "10:00"}, {"text": "Review", "at": "14:00"}, {"text": "Dinner", "at": "19:30"}])
        self.assertEqual(read("Gym 6pm with Riya, dinner 8pm")["rows"],
                         [{"text": "Gym", "at": "18:00", "note": "with Riya"}, {"text": "Dinner", "at": "20:00"}])
        self.assertEqual(read("Gym moved from 6 pm to 7:30 pm, dinner 7:30 pm → 6 pm")["rows"],
                         [{"text": "Gym", "at": "19:30", "was": "18:00"}, {"text": "Dinner", "at": "18:00", "was": "19:30"}])
        self.assertEqual([r["text"] for r in read("1. Boil water 2. Add tea 3. Steep")["rows"]], ["Boil water", "Add tea", "Steep"])
        self.assertEqual(read("Two films tonight. Past Lives 19:30, 22:15. Dune 18:00", "")["title"], "Two films tonight")
        # Anything unsure stays words: a time beside the wrong thing is worse than a sentence.
        for words in ("The rain should ease by 4 pm, so the walk at 6 pm is clear.", "Open 6 am to 10 pm, closed Sunday",
                      "7, 9 and 11 pm", "Screen 2, 7:30 pm and 10 pm", "Regal 7:30, 10:15", "Next at 25:00, 26:00 pm",
                      "Dinner moved to 8:30 pm", "Tickets for 2 at 7pm and 9pm", "On time · Boarding at Gate 4 from 6:15 pm",
                      "Time for a stretch"):
            self.assertEqual(read(words), {"component": "generic", "title": "A title", "text": words}, words)

    def test_reading_a_sentence_is_quick_whatever_it_is(self):
        for piece in ("1 ", "11am, ", "a, ", "moved from ", ". ", "1. ", ";", "11am and ", "9:45 ", "x moved from 6 pm to "):
            start = time.monotonic()
            card_components.normalize({"title": "A", "text": (piece * 1000)[:1000]})
            self.assertLess(time.monotonic() - start, .5, piece)

    def test_a_sentence_gets_a_tip_and_parts_do_not(self):
        def sent(**params):
            return card_components.dispatch(mock.Mock(), "cards.show", params)["payload"]
        tipped = {"accepted": True, "tip": card_components.TIP}
        self.assertEqual(sent(title="A", text="Regal 11am, 5:20pm"), tipped)
        self.assertEqual(sent(text="Dinner's ready"), tipped)
        self.assertEqual(sent(component="answer", title="A", rows=[{"text": "B"}]), {"accepted": True})
        self.assertEqual(sent(component="answer", title="Canberra", note="Halfway"), {"accepted": True})
        self.assertEqual(sent(component="weather", city="Contai", now_c=23, summary="Clear"), {"accepted": True})

    def test_the_command_itself_says_how_to_answer(self):
        # Muse always has the command's description; it has to ask for the guide.
        example = json.loads(re.search(r"\{.*\]\}", card_components.HOW)[0])
        self.assertEqual(card_components.normalize(example), example)
        self.assertEqual(card_components.SPECS["cards.show"]["description"], card_components.HOW)
        self.assertLessEqual(set(card_components.ABOUT), set(card_components.SPECS["cards.show"]["optional"]))

    def test_the_guide_fits_with_everything_on(self):
        from musegadget import device_guide
        events = mock.Mock(spec=["journalAllowed"])
        events.journalAllowed.return_value = True
        device_guide.check(companion_link.guide(events))

    def test_reminders_are_write_only_and_checked(self):
        events = mock.Mock(spec=["addReminder"])
        events.addReminder.return_value = True
        phone = companion_link.PhoneStatus(events)
        self.assertIn("`reminders.add`", companion_link.GUIDE)
        for good in ({"title": "Water the plants", "at": "16:00"}, {"title": "Stretch", "in_min": 20},
                     {"title": "Call home", "at": "09:30", "date": "2026-12-28"}):
            self.assertEqual(phone.run("reminders.add", good), {"ok": True, "payload": {"saved": True}})
            self.assertEqual(json.loads(events.addReminder.call_args.args[0]), good)
        events.reset_mock()
        for bad in (None, [], {}, {"title": "Walk"}, {"at": "09:00"},
                    {"title": "Walk", "at": "09:00", "in_min": 5}, {"title": "Walk", "in_min": 5, "date": "2026-12-28"},
                    {"title": "Walk", "in_min": 0}, {"title": "Walk", "in_min": 6 * 24 * 60 + 1},
                    {"title": "Walk", "in_min": True}, {"title": "Walk", "at": "9:00"},
                    {"title": "a" * 81, "at": "09:00"}, {"title": "Walk", "at": "09:00", "repeat": "daily"},
                    {"title": "Code 123456", "at": "09:00"}, {"title": "a\nb", "at": "09:00"}):
            self.assertEqual(phone.run("reminders.add", bad), {"ok": False, "error": "invalid reminder parameters"})
        self.assertFalse(events.mock_calls)
        # Kotlin's refusal (past, full) or failure says nothing about why, or about what's already kept.
        events.addReminder.return_value = False
        self.assertEqual(phone.run("reminders.add", {"title": "Walk", "at": "09:00"}),
                         {"ok": False, "error": "reminder not saved"})
        events.addReminder.side_effect = ValueError("private")
        self.assertEqual(phone.run("reminders.add", {"title": "Walk", "at": "09:00"}),
                         {"ok": False, "error": "reminder not saved"})

    def test_journal_is_off_unless_allowed_and_add_only(self):
        events = mock.Mock(spec=["journalAllowed", "addJournal"])
        events.journalAllowed.return_value = False
        events.addJournal.return_value = True
        phone = companion_link.PhoneStatus(events)
        entry = {"title": "Bus was late again", "body": "Missed the 9:10.\nWaited forty minutes."}
        # Off: not offered, not in the guide, and refused without touching the journal.
        self.assertNotIn("journal.add", phone.specs(node_id="x"))
        self.assertNotIn("journal.add", companion_link.commands(events))
        self.assertNotIn("journal.add", companion_link.guide(events))
        self.assertEqual(phone.run("journal.add", entry), phone_journal.OFF)
        events.addJournal.assert_not_called()
        # On: offered and added, and nothing comes back but that it went in.
        events.journalAllowed.return_value = True
        self.assertIn("journal.add", phone.specs(node_id="x"))
        self.assertIn("journal.add", companion_link.commands(events))
        self.assertIn("`journal.add`", companion_link.guide(events))
        from musegadget import device_guide
        device_guide.check(companion_link.guide(events))
        for good in (entry, {"title": "Tea on the roof"}):
            self.assertEqual(phone.run("journal.add", good), {"ok": True, "payload": {"saved": True}})
            self.assertEqual(json.loads(events.addJournal.call_args.args[0]), good)
        spec = phone_journal.SPECS["journal.add"]
        self.assertEqual(set(spec["required"]) | set(spec["optional"]), {"title", "body"})
        events.addJournal.reset_mock()
        for bad in (None, [], {}, {"body": "no title"}, {"title": ""}, {"title": "a" * 81},
                    {"title": "ok", "body": "b" * 1001}, {"title": "ok", "body": " "}, {"title": "a\nb"},
                    {"title": "ok", "id": 3}, {"title": "ok", "delete": True}, {"title": "Code 123456"},
                    {"title": "ok", "body": "password=example"}, {"title": "ok", "body": "a\u202eb"}):
            self.assertEqual(phone.run("journal.add", bad), {"ok": False, "error": "invalid journal parameters"})
        events.addJournal.assert_not_called()
        # There is nothing else to ask of it.
        for command in ("journal.read", "journal.list", "journal.delete", "journal.search"):
            self.assertEqual(phone.run(command, {}), {"ok": False, "error": "unsupported command"})
        # A refusal or failure in Kotlin never echoes the entry.
        events.addJournal.return_value = False
        self.assertEqual(phone.run("journal.add", entry), {"ok": False, "error": "entry not saved"})
        events.addJournal.side_effect = ValueError("Bus was late again")
        self.assertEqual(phone.run("journal.add", entry), {"ok": False, "error": "entry not saved"})
        # Switched off again: refused at once, even before Muse hears the list changed.
        events.journalAllowed.return_value = False
        self.assertEqual(phone.run("journal.add", entry), phone_journal.OFF)
        events.journalAllowed.side_effect = RuntimeError("bridge")
        self.assertEqual(phone.run("journal.add", entry), phone_journal.OFF)

    def test_health_rejects_invalid_bridge_status(self):
        events = mock.Mock()
        phone = companion_link.PhoneStatus(events)
        for raw in ('bad', 'null', '[]', '{}', '{"charging": false, "extra": 1}', '{"charging": 1}', '{"charging": "false"}',
                    *('{"charging": true, "battery_percent": ' + value + '}'
                      for value in ('-1', '101', 'true', '0.5', '"46"', 'NaN', 'null'))):
            with self.subTest(raw=raw):
                events.health.return_value = raw
                self.assertFalse(phone.run("device.health", {})["ok"])
        events.health.side_effect = RuntimeError("bridge")
        self.assertFalse(phone.run("device.health", {})["ok"])

    def test_health_allows_unknown_percentage_and_endpoints(self):
        events = mock.Mock()
        phone = companion_link.PhoneStatus(events)
        for status in ({"charging": False}, {"charging": True, "battery_percent": 0},
                       {"charging": False, "battery_percent": 100}):
            events.health.return_value = json.dumps(status)
            self.assertEqual(phone.run("device.health", {}), {"ok": True, "payload": status})

    def test_standby_command_allowlist(self):
        phone = companion_link.PhoneStatus(Events())
        self.assertEqual(set(phone.specs(node_id="x")),
                         {"device.health", "call.ring", "cards.show", "cards.clear", "reminders.add"})
        self.assertEqual(phone.run("device.health", {})["payload"]["battery_percent"], 46)
        for command in ("system.run", "file.read", "file.write"):
            self.assertFalse(phone.run(command, {"command": "id"})["ok"])

    def test_logs_never_carry_exception_text(self):
        import io
        import logging
        stream = io.StringIO()
        root = logging.getLogger()
        saved = root.handlers[:], root.level
        root.handlers[:] = [logging.StreamHandler(stream)]
        try:
            with tempfile.TemporaryDirectory() as home:
                companion_link._configure(home)
                companion_link._configure(home)   # every pair, connect and talk configures again
            self.assertEqual(len(root.handlers), 1)
            try:
                raise ValueError("mgst_secret-token-and-words")
            except ValueError:
                logging.getLogger("musegadget.ble_setup").exception("setup command failed")
            logging.getLogger("musegadget").info("stack", stack_info=True)
            # The SDK logger itself is silenced (its messages can carry remote text);
            # the class-names-only formatter still guards every other logger.
            self.assertGreater(logging.getLogger("musegadget").getEffectiveLevel(), logging.CRITICAL)
            try:
                raise ValueError("mgst_secret-token-and-words")
            except ValueError:
                logging.getLogger("companion").exception("setup command failed")
            text = stream.getvalue()
            self.assertIn("setup command failed", text)
            self.assertIn("(ValueError)", text)
            self.assertNotIn("mgst_", text)
            self.assertNotIn("Traceback", text)
            self.assertNotIn("Stack", text)
            self.assertGreaterEqual(logging.getLogger("websockets").getEffectiveLevel(), logging.WARNING)

            # Paths that skip a logger's own message: a task's failure nobody awaited (asyncio puts its repr in
            # the message), an uncaught error on another thread, and an unraisable one. All go to stderr.
            stream.seek(0)
            stream.truncate()
            self.assertEqual(len(logging.getLogger("asyncio").filters), 1)   # configured twice, filtered once

            async def forgotten():
                async def fail():
                    raise ValueError("mgst_forgotten-task")
                task = asyncio.get_running_loop().create_task(fail())
                await asyncio.sleep(0)
                del task
            asyncio.run(forgotten())
            import gc
            gc.collect()

            def fail_on_a_thread():
                raise ValueError("mgst_thread")
            thread = threading.Thread(target=fail_on_a_thread)
            with mock.patch("sys.stderr", io.StringIO()) as stderr:
                thread.start()
                thread.join()

                class Unraisable:
                    def __del__(self):
                        raise ValueError("mgst_unraisable")
                Unraisable()
                gc.collect()
            text = stream.getvalue() + stderr.getvalue()
            self.assertIn("a background task failed", text)
            self.assertIn("a thread stopped (ValueError)", text)
            self.assertIn("an error was ignored (ValueError)", text)
            self.assertNotIn("mgst_", text)
            self.assertNotIn("Traceback", text)
        finally:
            root.handlers[:], level = saved
            root.setLevel(level)
    def test_malformed_cards_leave_the_display_untouched(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        for params in (
            [{"text": "Stretch"}],
            {"component": ["generic"], "text": "Stretch"},
            {"component": "weather", "city": "Contai", "now_c": "23", "summary": "Clear"},
            {"component": "note", "text": "Stretch", "extra": [{"label": "bad\x00line"}]},
        ):
            with self.subTest(params=params):
                result = card_components.dispatch(events, "cards.show", params)
                self.assertTrue(not result["ok"] and result["error"].startswith("invalid card parameters: "))
        events.showCard.assert_not_called()
        events.clearCard.assert_not_called()

    def test_card_components_limits_clipping_and_safety_boundaries(self):
        # _clip edge cases: exact fit, whitespace padding fit, word boundary, mid-word, trailing punctuation.
        self.assertEqual(card_components._clip("exact", 5), "exact")
        self.assertEqual(card_components._clip("  fits  ", 5), "fits")
        self.assertEqual(card_components._clip("Hello world, more words", 15), "Hello world…")
        self.assertEqual(card_components._clip("Hi supercalifragilistic", 10), "Hi superc…")
        self.assertEqual(card_components._clip("---------------", 10), "---------…")

        # Sensitive pattern backstop across credential shapes, while valid ISO date bypasses 4-digit check.
        self.assertIsNotNone(card_components.normalize({"component": "alarm", "at": "06:30", "date": "2028-02-29"}))
        for secret in (
            "mgst_abc", "Bearer xyz", "sk-abcdefghijkl",
            "-----BEGIN RSA PRIVATE KEY-----", "api_key=x", "api-key x",
            "passcode 12", "my secret", "token here", "otp soon", "pin 1234",
        ):
            self.assertIsNone(card_components.normalize({"text": secret}), secret)
        # Sensitive or oversized keys, excess nesting depth, excess keys, and excess raw list length are rejected.
        self.assertIsNone(card_components.normalize({"text": "ok", "secret": "harmless"}))
        self.assertIsNone(card_components.normalize({"text": "ok", "k" * 65: "v"}))
        self.assertIsNone(card_components.normalize({f"k{i}": "v" for i in range(33)} | {"text": "ok"}))
        nested = {"a": {"b": {"c": {"d": {"e": {"f": {"g": "deep"}}}}}}}
        self.assertIsNone(card_components.normalize({"text": "ok", "extra": nested}))
        self.assertIsNone(card_components.normalize({
            "component": "today", "events": [{"title": f"E{i}"} for i in range(25)],
        }))
        # Up to MAX_RAW_ITEMS (24) trims to component limit, but an invalid item past the limit still rejects the list.
        trimmed = card_components.normalize({
            "component": "today", "events": [{"title": f"E{i}"} for i in range(24)],
        })
        self.assertEqual(len(trimmed["events"]), 16)
        self.assertIsNone(card_components.normalize({
            "component": "today",
            "events": [{"title": f"E{i}"} for i in range(3)] + [{"title": ""}],
        }))

        # Numeric range and strict type boundaries.
        self.assertIsNotNone(card_components.normalize({"component": "weather", "city": "Contai", "now_c": -100, "summary": "Cold"}))
        self.assertIsNotNone(card_components.normalize({"component": "weather", "city": "Contai", "now_c": 70, "summary": "Hot"}))
        for bad_c in (-101, 71, 23.5, False):
            self.assertIsNone(card_components.normalize({"component": "weather", "city": "Contai", "now_c": bad_c, "summary": "X"}))
        self.assertIsNotNone(card_components.normalize({
            "component": "playback", "title": "T", "artist": "A", "length_s": 1, "position_s": 0, "playing": False,
        }))
        self.assertIsNotNone(card_components.normalize({
            "component": "playback", "title": "T", "artist": "A", "length_s": 86400, "position_s": 86400, "playing": True,
        }))
        for bad_pb in (
            {"length_s": 0, "position_s": 0, "playing": True},
            {"length_s": 86401, "position_s": 0, "playing": True},
            {"length_s": 60, "position_s": -1, "playing": True},
            {"length_s": 60, "position_s": 0, "playing": 1},
        ):
            self.assertIsNone(card_components.normalize({"component": "playback", "title": "T", "artist": "A", **bad_pb}))

        # Unknown component character whitelist and title==text deduplication.
        self.assertIsNone(card_components.normalize({"component": "bad/name!", "text": "hello"}))
        self.assertEqual(
            card_components.normalize({"component": "note", "text": "Note"}),
            {"component": "generic", "text": "Note"},
        )
        # Direct dispatch edge cases: unsupported command and clearCard failure.
        events = mock.Mock(spec=["showCard", "clearCard"])
        self.assertEqual(card_components.dispatch(events, "cards.other", {}), {"ok": False, "error": "unsupported command"})
        events.clearCard.side_effect = RuntimeError("boom")
        self.assertEqual(card_components.dispatch(events, "cards.clear", {}), {"ok": False, "error": "card unavailable"})

    def test_reminders_and_journal_python_boundaries(self):
        # Reminder boundaries: in_min 1..8640, title len 80, leap day vs non-leap, clock 00:00..23:59.
        for ok in (
            {"title": "a" * 80, "in_min": 1},
            {"title": "Max", "in_min": phone_reminders.MAX_IN_MIN},
            {"title": "Leap", "at": "00:00", "date": "2028-02-29"},
            {"title": "Late", "at": "23:59"},
        ):
            self.assertTrue(phone_reminders.valid(ok), ok)
        for bad in (
            {"title": "Neg", "in_min": -1},
            {"title": "Bad clock", "at": "24:00"},
            {"title": "Bad leap", "at": "10:00", "date": "2026-02-29"},
            {"title": "Date only", "date": "2026-12-28"},
        ):
            self.assertFalse(phone_reminders.valid(bad), bad)
        self.assertEqual(
            phone_reminders.dispatch(mock.Mock(), "reminders.list", {}),
            {"ok": False, "error": "unsupported command"},
        )

        # Journal boundaries: exact lengths, multiline \n allowed, \r and \t rejected, strict `is True` check.
        events = mock.Mock(spec=["journalAllowed", "addJournal"])
        events.addJournal.return_value = True
        for truthy in (1, "yes", [True]):
            events.journalAllowed.return_value = truthy
            self.assertFalse(phone_journal.allowed(events))
        events.journalAllowed.return_value = True
        self.assertTrue(phone_journal.dispatch(events, "journal.add", {"title": "a" * 80, "body": "b" * 1000})["ok"])
        self.assertTrue(phone_journal.dispatch(events, "journal.add", {"title": "Ok", "body": "line1\nline2"})["ok"])
        for bad_body in ("line1\r\nline2", "a\tb", "sk-abcdefghijkl", "Bearer abc"):
            self.assertEqual(
                phone_journal.dispatch(events, "journal.add", {"title": "Ok", "body": bad_body}),
                {"ok": False, "error": "invalid journal parameters"},
            )
        self.assertEqual(
            phone_journal.dispatch(events, "journal.other", {}),
            {"ok": False, "error": "unsupported command"},
        )

    def test_alarm_and_reminder_time_parsing_edges(self):
        # Midnight, noon, 23:59, and leap day are accepted across cards.show and reminders.add.
        for ok_card in (
            {"component": "alarm", "at": "00:00"},
            {"component": "alarm", "at": "12:00"},
            {"component": "alarm", "at": "23:59", "date": "2028-02-29"},
            {"component": "reminder", "title": "Midnight", "at": "00:00"},
            {"component": "reminder", "title": "Noon", "at": "12:00", "date": "2026-12-31"},
            {"component": "today", "events": [{"title": "Midnight", "at": "00:00"}, {"title": "Noon", "at": "12:00"}]},
            {"component": "weather", "city": "Contai", "now_c": 23, "summary": "Clear",
             "hours": [{"at": "00:00", "c": 20}, {"at": "12:00", "c": 26}, {"at": "23:59", "c": 19}]},
            {"component": "movie", "title": "Past Lives", "timings": ["00:00", "12:00", "23:59"]},
        ):
            self.assertIsNotNone(card_components.normalize(ok_card), ok_card)

        for ok_rem in (
            {"title": "Midnight", "at": "00:00"},
            {"title": "Noon", "at": "12:00"},
            {"title": "End", "at": "23:59", "date": "2026-12-31"},
        ):
            self.assertTrue(phone_reminders.valid(ok_rem), ok_rem)

        # Malformed clock strings, Unicode digits, seconds, whitespace, and non-strings are rejected.
        bad_clocks = (
            "24:00", "23:60", "09:60", "-1:00", "9:00", "09:0",
            "09:00:00", "09:00\n", " 09:00", "09:00 ", "09:00Z", "12:00 pm",
            "٠٩:٣٠", "", "   ", 900, None, True, ["09:00"],
        )
        for bad_at in bad_clocks:
            self.assertFalse(card_components.clock(bad_at), repr(bad_at))
            self.assertIsNone(card_components.normalize({"component": "alarm", "at": bad_at}), repr(bad_at))
            self.assertIsNone(
                card_components.normalize({"component": "reminder", "title": "Walk", "at": bad_at}),
                repr(bad_at),
            )
            self.assertFalse(phone_reminders.valid({"title": "Walk", "at": bad_at}), repr(bad_at))

        # Malformed dates (including ISO week dates, Unicode digits, invalid leap day, non-strings) are rejected.
        bad_dates = (
            "2026-02-29", "2026-13-01", "2026-12-32", "0000-01-01",
            "2026-W01-1", "٢٠٢٦-١٢-٢٧", "2026-1-1", "2026-12-28T09:00",
            "2026-12-28\n", "", 20261228, True,
        )
        for bad_date in bad_dates:
            self.assertFalse(card_components.day(bad_date), repr(bad_date))
            self.assertIsNone(
                card_components.normalize({"component": "alarm", "at": "07:00", "date": bad_date}),
                repr(bad_date),
            )
            self.assertFalse(
                phone_reminders.valid({"title": "Walk", "at": "07:00", "date": bad_date}),
                repr(bad_date),
            )

        # reminders.add strictly rejects None optional fields and non-int in_min.
        for bad_rem in (
            {"title": "Walk", "at": "07:00", "date": None},
            {"title": "Walk", "at": "07:00", "in_min": None},
            {"title": "Walk", "in_min": 10.0},
            {"title": "Walk", "in_min": 10.5},
            {"title": "Walk", "in_min": "10"},
            {"title": "Walk", "in_min": False},
        ):
            self.assertFalse(phone_reminders.valid(bad_rem), repr(bad_rem))

    def test_alarm_bounds_extreme_dates_and_rapid_show_clear(self):
        # Extreme valid ISO dates (past-dated alarm card behaviour preserved; waiting on shivvy) vs out-of-range.
        for date in ("0001-01-01", "9999-12-31"):
            cleaned = card_components.normalize({"component": "alarm", "at": "06:30", "date": date, "repeats": "Daily"})
            self.assertEqual(cleaned, {"component": "alarm", "at": "06:30", "date": date, "repeats": "Daily"})
        for bad_date in ("-0001-01-01", "10000-01-01", "+9999-12-31"):
            self.assertIsNone(card_components.normalize({"component": "alarm", "at": "06:30", "date": bad_date}))

        # Rapid alarm show/clear sequence dispatches cleanly without state corruption.
        events = mock.Mock(spec=["showCard", "clearCard"])
        for i in range(100):
            at = f"{(i // 60) % 24:02d}:{i % 60:02d}"
            self.assertTrue(card_components.dispatch(events, "cards.show", {"component": "alarm", "at": at})["ok"])
            if i % 3 == 0:
                self.assertTrue(card_components.dispatch(events, "cards.clear", {})["ok"])
        self.assertEqual(events.showCard.call_count, 100)
        self.assertEqual(events.clearCard.call_count, 34)

    def test_wrong_type_payloads_are_refused_by_every_command(self):
        events = mock.Mock(spec=["showCard", "clearCard", "addReminder", "addJournal", "journalAllowed", "ring",
                                 "health"])
        events.journalAllowed.return_value = True
        phone = companion_link.PhoneStatus(events)
        # Not objects at all: what a direct caller, or a future SDK that stops coercing, could pass.
        for params in (None, [], ["title"], "title", 0, 1.5, True, b"{}", ("title", "Walk")):
            for command in ("cards.show", "reminders.add", "journal.add", "cards.clear", "call.ring"):
                with self.subTest(command=command, params=repr(params)):
                    result = phone.run(command, params)
                    self.assertFalse(result["ok"])
                    self.assertEqual(set(result), {"ok", "error"})
        # Keys that JSON can't produce, and extra keys on the strict commands.
        for params in ({1: "x", "text": "Hi"}, {None: "x", "text": "Hi"}, {("a",): "x", "text": "Hi"}):
            self.assertIsNone(card_components.normalize(params), repr(params))
            self.assertFalse(phone_reminders.valid(dict(params, title="Walk", at="07:00")), repr(params))
            self.assertFalse(phone_journal._VALID(dict(params, title="Bus")), repr(params))
        self.assertFalse(phone_reminders.valid({"title": "Walk", "in_min": 5, "note": "x"}))
        self.assertFalse(phone_journal._VALID({"title": "Bus", "mood": "fine"}))
        self.assertFalse(phone.run("cards.clear", {"component": "weather"})["ok"])
        self.assertFalse(phone.run("call.ring", {"loud": True})["ok"])
        for name in ("showCard", "clearCard", "addReminder", "addJournal", "ring"):
            getattr(events, name).assert_not_called()

    def test_journal_and_reminder_payload_fuzz_never_crashes_or_passes_over_limit(self):
        # Malformed, unicode, oversized and nested values in every field of both strict commands. Each call
        # returns a plain refusal or a save; whatever reaches Kotlin is valid JSON within the documented limits.
        # (Emoji at the limit are left out on purpose: Python/Kotlin length counting is still to be decided.)
        deep_list, deep_dict = [], {}
        node, nest = deep_list, deep_dict
        for _ in range(5000):
            node.append([])
            node = node[0]
            nest["a"] = {}
            nest = nest["a"]
        weird = (None, True, False, 0, -1, 2 ** 4000, 1.5, float("nan"), float("inf"), "", " ", "\n", "x" * 81,
                 "x" * 1001, "x" * 100_000, "\ud800", "a\udfffb", "a‮b", "a\x00b", "a b", "​",
                 "﻿", "é" * 41, "\U0001F600" * 81, "٠٩:٣٠", "٢٠٢٦-١٢-٢٧", "09:00\n", "Walk\n",
                 "-----BEGIN " + "a" * 990, "token", "1234", b"Walk", bytearray(b"Walk"), [], {}, ["Walk"],
                 {"title": "Walk"}, deep_list, deep_dict, object())
        events = mock.Mock(spec=["journalAllowed", "addJournal", "addReminder"])
        events.journalAllowed.return_value = True
        events.addJournal.return_value = True
        events.addReminder.return_value = True
        bases = ({}, {"title": "Walk"}, {"title": "Walk", "at": "09:00"}, {"title": "Walk", "in_min": 5})
        refusals = ({"ok": False, "error": "invalid journal parameters"},
                    {"ok": False, "error": "invalid reminder parameters"})
        with contextlib.redirect_stdout(io.StringIO()) as out, contextlib.redirect_stderr(io.StringIO()) as err, \
                self.assertNoLogs(level="DEBUG"):
            for command in ("journal.add", "reminders.add"):
                for base in bases:
                    for key in ("title", "body", "at", "date", "in_min", "note"):
                        for index, value in enumerate(weird):
                            params = dict(base, **{key: value})
                            result = companion_link._run(events, command, params)
                            self.assertIn(result, (*refusals, {"ok": True, "payload": {"saved": True}}),
                                          (command, key, index))
                            json.dumps(result, allow_nan=False)
                # Whole payloads that aren't a flat object of fields.
                for params in (deep_list, deep_dict, {str(i): "x" for i in range(10_000)}, {"title": deep_dict}):
                    self.assertIn(companion_link._run(events, command, params), refusals)
        self.assertEqual((out.getvalue(), err.getvalue()), ("", ""))
        for call in events.addJournal.call_args_list:
            entry = json.loads(call.args[0])
            self.assertLessEqual(entry.keys(), {"title", "body"})
            self.assertTrue(0 < len(entry["title"]) <= phone_journal.TITLE_CHARS and entry["title"].isprintable())
            self.assertLessEqual(len(entry.get("body", "")), phone_journal.BODY_CHARS)
            self.assertFalse(any(card_components.SENSITIVE.search(v) for v in entry.values()))
        for call in events.addReminder.call_args_list:
            reminder = json.loads(call.args[0])
            self.assertTrue(phone_reminders.valid(reminder), reminder)
            self.assertTrue(0 < len(reminder["title"]) <= 80)
        # The clean cases did get through, so the refusals above aren't just everything being refused.
        self.assertTrue(events.addJournal.called and events.addReminder.called)

    def test_wrong_types_in_every_card_field_are_refused_or_dropped(self):
        weird = (None, True, 0, -1, 2 ** 70, 1.5, float("nan"), float("inf"), "", " ", "x" * 1001,
                 "\ud800", "a‮b", "a b", "a\x00b", [], {}, [[[[[[[[]]]]]]]], ["x"] * 25)
        for name, (required, optional, example) in card_components.COMPONENTS.items():
            for key in (*required, *optional):
                for value in weird:
                    params = dict(dict(example, note="A note") if name == "answer" else example, component=name)
                    params[key] = value
                    with self.subTest(component=name, key=key, value=repr(value)[:20]):
                        card = card_components.normalize(params)
                        if value is None and key in optional:
                            self.assertNotIn(key, card)   # an absent optional, as JSON null
                        elif card is not None:
                            # Only ever a clean card: no wrong type slips through to Kotlin.
                            self.assertEqual(card_components.normalize(card), card)
                            json.dumps(card, allow_nan=False).encode("utf-8")
        # Non-finite and huge numbers outside the known fields never reach the card.
        for extra in (float("nan"), float("inf"), 2 ** 200):
            self.assertEqual(card_components.normalize({"text": "Hi", "x": extra}), {"component": "generic", "text": "Hi"})

    def test_text_fields_refuse_invisible_controls_and_surrogates(self):
        for bad in ("a‮b", "a​b", "a b", "a b", "a\x00b", "a\x1bb", "a\rb", "\ud800", "a﻿b"):
            with self.subTest(bad=repr(bad)):
                self.assertIsNone(card_components.normalize({"text": bad}))
                self.assertIsNone(card_components.normalize({"component": "note", "text": bad}))
                self.assertFalse(phone_reminders.valid({"title": bad, "in_min": 5}))
                self.assertFalse(phone_journal._VALID({"title": bad}))
                self.assertFalse(phone_journal._VALID({"title": "Bus", "body": bad}))
        # Raw text is refused past 1000 characters (before trimming), and reminder/journal titles past 80.
        self.assertIsNotNone(card_components.normalize({"text": "a " * 500}))
        self.assertIsNone(card_components.normalize({"text": "a " * 500 + "a"}))
        self.assertIsNone(card_components.normalize({"component": "note", "body": "a" * 1001}))
        self.assertFalse(phone_reminders.valid({"title": "a" * 81, "in_min": 5}))
        self.assertFalse(phone_journal._VALID({"title": "a" * 81}))
        self.assertFalse(phone_journal._VALID({"title": "Bus", "body": "a" * 1001}))
        # An unknown component's name is refused when it is too long or carries a secret.
        self.assertIsNone(card_components.normalize({"component": "n" * 1001, "text": "Hi"}))
        self.assertIsNone(card_components.normalize({"component": "token", "text": "Hi"}))

    def test_weather_high_below_low_shows_neither(self):
        base = {"component": "weather", "city": "Contai", "now_c": 20, "summary": "Clear"}
        self.assertEqual(card_components.normalize(dict(base, high_c=12, low_c=30)), base)
        self.assertEqual(card_components.normalize(dict(base, high_c=-100, low_c=70)), base)
        for kept in ({"high_c": 25, "low_c": 25}, {"high_c": 26, "low_c": 18}, {"high_c": -100}, {"low_c": 70}):
            self.assertEqual(card_components.normalize(dict(base, **kept)), dict(base, **kept), kept)
        events = mock.Mock(spec=["showCard"])
        card_components.dispatch(events, "cards.show", dict(base, high_c=5, low_c=6))
        self.assertEqual(json.loads(events.showCard.call_args.args[0]), base)

    def test_largest_payloads_are_checked_quickly(self):
        # Past the SDK's 128 KiB message limit, built to make the secrets backstop work hardest.
        slow = ("-----begin " * 91)[:1000]
        heavy = {"text": "Hi", **{f"k{i}": [slow] * 24 for i in range(31)}}
        nested = {"text": "Hi", "a": [[[[["x" * 1000] * 3] * 3] * 3] * 3] * 3}
        for params in (heavy, nested, dict(heavy, title="Walk", at="07:00")):
            start = time.monotonic()
            card_components.normalize(params)
            phone_reminders.valid(params)
            phone_journal._VALID(params)
            self.assertLess(time.monotonic() - start, 1)


class FakeAudio:
    """Kotlin's CallAudio: a quiet microphone, and a speaker that plays at once."""

    def __init__(self): self.open, self.heard, self.next = True, b"", 0
    def isOpen(self): return self.open
    def queueBytes(self): return 8 * 1920
    def queuedBytes(self): return 0
    def capturedBytes(self): return 0
    def outputLatency(self): return 0.0
    def inputLatency(self): return 0.0
    def clearCapture(self): pass
    def flush(self): return 0

    def read(self):   # a frame every 40 ms, as a real one gives
        if time.monotonic() < self.next:
            return None
        self.next = time.monotonic() + 0.04
        return bytes(1920)

    def write(self, pcm):
        self.heard += pcm
        return self.open


class CallEvents:
    def __init__(self): self.seen, self.ready = [], threading.Event()
    def showCard(self, data): self.seen.append(json.loads(data)["component"])
    def addReminder(self, data): self.seen.append("reminder:" + json.loads(data)["title"]); return True
    def clearCard(self): self.seen.append("clear")
    def onReady(self): self.seen.append("ready"); self.ready.set()
    def onThinking(self, now): self.seen.append("thinking" if now else "done")
    def onSpoken(self, text): self.seen.append("said:" + text)
    def onHush(self): self.seen.append("hush")
    def onVoice(self, seconds): self.voiced = getattr(self, "voiced", 0) + seconds


class FakeStream:
    def __init__(self, muse): self.muse = muse
    async def half_close(self): pass
    async def aclose(self): pass

    async def wait_response(self):
        if self.muse.status != 200:
            raise HTTPStatusError(self.muse.status, b"")
        if self.muse.refuses == "status" and self.muse.starts[-1].get("thread_id"):
            raise HTTPStatusError(404, b"")

    async def send_body(self, data, check=None):
        if check:
            check()
        event = json.loads(data)
        if event["type"] == "response.cancel":
            self.muse.cancelled.append(event["response_id"])
        if event["type"] == "input_audio_buffer.append":
            self.muse.on_input(base64.b64decode(event["audio"]))
        if event["type"] == "hatch.voice.call.start":
            self.muse.call_id = event["call_id"]
            self.muse.starts.append(event)

    async def __aiter__(self):
        chat = self.muse.starts[-1].get("thread_id")
        yield self.line({"type": "hatch.voice.session", "call_id": self.muse.call_id, "session_id": "s",
                         **({"thread_id": chat} if chat and not self.muse.refuses else {})})
        for event in self.muse.script:
            await asyncio.sleep(0.05)
            yield self.line(event)
        while self.muse.stays and not self.muse.ended:
            await asyncio.sleep(0.01)

    @staticmethod
    def line(event): return json.dumps(event).encode() + b"\n"


class FakeMuse:
    """Stands in for LinkSession; the SDK's own VoiceCall runs on top of it."""

    def __init__(self, script=(), status=200, stays=False):
        self.cancelled = []
        self.on_input = lambda pcm: None
        self.script, self.status, self.stays, self.ended = script, status, stays, 0
        self.starts, self.refuses = [], None   # what each call asked for; how a side chat is turned down

    def __call__(self, **options):
        self.options = options
        return self

    async def run(self, stop): await stop.wait()
    async def wait_transport_ready(self, timeout): pass
    async def stream_request(self, *args, **kwargs): return FakeStream(self)

    async def request(self, method, path, *args, **kwargs):
        self.ended += path == "/voice/end-call"
        return {"ok": True, "response": {"ok": True, "result": {"ok": True}}}


class WakeTest(unittest.TestCase):
    @mock.patch.dict("os.environ")
    def test_missing_or_truncated_runner_fails_before_capture(self):
        from musegadget.wakeword import WakeWordUnavailableError

        with tempfile.TemporaryDirectory() as native:
            runner = pathlib.Path(native) / "libmuse_wakeword.so"
            for data in (None, b"", b"\x7fELF"):
                with self.subTest(data=data):
                    if data is not None:
                        runner.write_bytes(data)
                    microphone = mock.Mock()
                    with self.assertRaises(WakeWordUnavailableError):
                        companion_link.listen_for_wake(native, microphone)
                    microphone.read.assert_not_called()

    @mock.patch.dict("os.environ")
    @mock.patch("musegadget.wakeword._load_library")
    def test_rejected_embedded_model_fails_before_capture(self, load):
        from musegadget.wakeword import WakeWordUnavailableError

        load.return_value.ww_runner_create.return_value = None
        microphone = mock.Mock()
        with self.assertRaises(WakeWordUnavailableError):
            companion_link.listen_for_wake("/native", microphone)
        microphone.read.assert_not_called()

    @mock.patch.dict("os.environ")
    @mock.patch("musegadget.wakeword.WakeWordDetector")
    def test_either_detector_wakes_and_both_are_released(self, factory):
        for heard in ("default", "high"):
            with self.subTest(heard=heard):
                made = {}

                def make(sensitivity):
                    made[sensitivity] = mock.MagicMock()
                    detector = made[sensitivity].__enter__.return_value
                    detector.resampler.return_value.feed.side_effect = lambda pcm: (sensitivity, pcm)
                    detector.feed.side_effect = [False, sensitivity == heard]
                    return made[sensitivity]

                factory.side_effect = make
                microphone = mock.Mock()
                microphone.read.side_effect = [bytearray(b"aa"), bytearray(b"bb")]
                microphone.faster.side_effect = [bytearray(b"a"), bytearray(b"b")]
                self.assertTrue(companion_link.listen_for_wake("/native", microphone))
                self.assertEqual(set(made), {"default", "high"})
                for sensitivity, sound in (("default", [b"aa", b"bb"]), ("high", [b"a", b"b"])):
                    detector = made[sensitivity].__enter__.return_value
                    self.assertEqual([c.args[0] for c in detector.feed.call_args_list], [(sensitivity, x) for x in sound])
                    detector.resampler.return_value.close.assert_called_once()
                    made[sensitivity].__exit__.assert_called_once()

    @mock.patch.dict("os.environ")
    @mock.patch("musegadget.wakeword.WakeWordDetector")
    def test_cancellation_never_fires(self, factory):
        microphone = mock.Mock()
        microphone.read.return_value = None
        self.assertFalse(companion_link.listen_for_wake("/native", microphone))
        microphone.faster.assert_not_called()
        factory.return_value.__enter__.return_value.feed.assert_not_called()
        self.assertEqual(factory.return_value.__enter__.return_value.resampler.return_value.close.call_count, 2)
        self.assertEqual(factory.return_value.__exit__.call_count, 2)

    @mock.patch.dict("os.environ")
    @mock.patch("musegadget.wakeword.WakeWordDetector")
    def test_wake_errors_always_release_native_handles_and_quiet_logs(self, factory):
        import logging
        detector = factory.return_value.__enter__.return_value
        resampler = detector.resampler.return_value

        logging.getLogger("musegadget").setLevel(logging.INFO)
        microphone = mock.Mock()
        microphone.read.side_effect = RuntimeError("stalled")
        with self.assertRaises(RuntimeError):
            companion_link.listen_for_wake("/native", microphone)
        self.assertGreater(logging.getLogger("musegadget").getEffectiveLevel(), logging.CRITICAL)
        self.assertEqual(resampler.close.call_count, 2)
        self.assertEqual(factory.return_value.__exit__.call_count, 2)

        factory.reset_mock()
        detector = factory.return_value.__enter__.return_value
        resampler = detector.resampler.return_value
        detector.feed.side_effect = RuntimeError("inference")
        microphone = mock.Mock()
        microphone.read.return_value = bytearray(1920)
        with self.assertRaises(RuntimeError):
            companion_link.listen_for_wake("/native", microphone)
        self.assertEqual(resampler.close.call_count, 2)
        self.assertEqual(factory.return_value.__exit__.call_count, 2)

        factory.reset_mock()
        detector = factory.return_value.__enter__.return_value
        detector.resampler.side_effect = MemoryError("no memory")
        with self.assertRaises(MemoryError):
            companion_link.listen_for_wake("/native", mock.Mock())
        factory.return_value.__exit__.assert_called_once()


class TalkTest(unittest.TestCase):
    def talk(self, muse, audio=None, during=None, state=config.VALID, wake=False, events=None, chat=None):
        audio, events, result = audio or FakeAudio(), events or CallEvents(), []
        pairing = {"access_token": "t", "node_id": "node"}
        who = mock.Mock(paired_node_id=lambda _: "node")
        vm = {"vm_id": "vm", "vm_auth_token": "a", "is_default": True}
        with tempfile.TemporaryDirectory() as home, \
                mock.patch.object(config, "pairing_state", lambda: (state, pairing)), \
                mock.patch.object(config, "pairing_owner", lambda _: "me"), \
                mock.patch.object(identity, "load_or_create", lambda: who), \
                mock.patch.object(muse_api, "fetch_vms_with_status", lambda *_: ([vm], 200)), \
                mock.patch.object(muse_api, "vm_session_id", lambda _: "vm"), \
                mock.patch.object(server_hosts, "noise_host", lambda _: "host"), \
                mock.patch.object(link_client, "LinkSession", muse):
            if chat is not None:
                (pathlib.Path(home) / "side_chat").write_text(chat, encoding="utf-8")
            thread = threading.Thread(target=lambda: result.append(companion_link.talk(home, 7, audio, events, wake)), daemon=True)
            thread.start()
            if during:
                self.assertTrue(events.ready.wait(10))
                during(audio)
            thread.join(10)
            self.assertFalse(thread.is_alive())
        return result[0], events.seen, audio

    CHAT = "00000000-1111-2222-3333-444444444444"

    def test_a_call_goes_to_the_side_chat_it_was_given(self):
        for chat, asked in ((self.CHAT, self.CHAT), (f" {self.CHAT}\n", self.CHAT), (None, None), ("", None), ("not an id!", None), ("a" * 65, None), ("é", None)):
            with self.subTest(chat=chat), self.assertLogs(level="DEBUG") as logs:
                logging.getLogger("companion").debug("-")
                muse = FakeMuse()
                end, seen, _ = self.talk(muse, chat=chat)
                self.assertEqual((end, seen), ("ended", ["ready"]))
                self.assertEqual([start.get("thread_id") for start in muse.starts], [asked])
                self.assertEqual("the call is in its side chat" in " ".join(logs.output), asked is not None)
                self.assertNotIn(self.CHAT, " ".join(logs.output))

    def test_a_side_chat_muse_turns_down_never_costs_the_call(self):
        for refuses in ("status", "ignored"):
            with self.subTest(refuses=refuses), self.assertLogs("companion", level="WARNING") as logs:
                muse = FakeMuse()
                muse.refuses = refuses
                end, seen, _ = self.talk(muse, chat=self.CHAT)
                self.assertEqual((end, seen), ("ended", ["ready"]))
                self.assertEqual([start.get("thread_id") for start in muse.starts], [self.CHAT, None])
                self.assertIn("using the main one", " ".join(logs.output))
                self.assertNotIn(self.CHAT, " ".join(logs.output))
        # A refusal of the main chat too is a refusal, once.
        muse = FakeMuse(status=403)
        self.assertEqual(self.talk(muse, chat=self.CHAT)[0], "refused")
        self.assertEqual(len(muse.starts), 2)

    def test_silent_wake_ends_and_keeps_the_connection_backlog(self):
        audio = FakeAudio()
        audio.clearCapture = mock.Mock()
        muse = FakeMuse(stays=True)
        self.assertEqual(self.talk(muse, audio, wake=True)[0], "ended")
        self.assertEqual(muse.ended, 1)
        audio.clearCapture.assert_not_called()

    def test_tap_discards_audio_before_pickup(self):
        audio = FakeAudio()
        audio.clearCapture = mock.Mock()
        asyncio.run(anext(companion_link.PhoneAudio(audio).__aiter__()))
        audio.clearCapture.assert_called_once()

    def test_muses_words_reach_the_screen_and_only_the_screen(self):
        muse = FakeMuse([
            {"type": "hatch.voice.turn_started", "submission_message_id": "m1", "item_id": "i1"},
            {"type": "response.created", "response": {"id": "r1"}},
            {"type": "response.output_audio_transcript.delta", "response_id": "r1", "delta": "Lunch is "},
            {"type": "response.output_audio_transcript.delta", "response_id": "r1", "delta": "at one."},
            {"type": "response.output_audio_transcript.done", "response_id": "r1", "transcript": "Lunch is at one."},
            {"type": "response.done", "response": {"id": "r1", "status": "completed"}},
            {"type": "hatch.voice.turn_settled", "response_message_id": "m1"},
        ])
        with self.assertLogs(level="DEBUG") as logs:
            end, seen, _ = self.talk(muse)
        self.assertNotIn("unch", " ".join(logs.output))
        self.assertEqual((end, seen), ("ended", ["ready", "thinking", "said:Lunch is ", "said:at one.", "said:\n", "done"]))

    def test_a_turn_is_thought_about_and_heard(self):
        voice = struct.pack("<960h", *([4000, -4000] * 480))
        muse = FakeMuse([
            {"type": "hatch.voice.turn_started", "submission_message_id": "m1", "item_id": "i1"},
            {"type": "response.created", "response": {"id": "r1"}},
            {"type": "response.output_audio.delta", "response_id": "r1", "delta": base64.b64encode(voice).decode()},
            {"type": "response.done", "response": {"id": "r1", "status": "completed"}},
            {"type": "hatch.voice.turn_settled", "response_message_id": "m1"},
        ])
        end, seen, audio = self.talk(muse)
        self.assertEqual((end, seen), ("ended", ["ready", "thinking", "done"]))
        self.assertEqual(audio.heard, voice)
        self.assertEqual(muse.ended, 1)
        self.assertFalse(muse.options["register_device"])
        self.assertFalse(muse.options["run_command"]("system.run", {})["ok"])
        self.assertFalse(muse.options["run_command"]("call.ring", {})["ok"])

    def test_barge_in_cancels_fences_late_audio_and_keeps_onset(self):
        def delta(provider, pcm):
            return {"type": "continuous_audio_video.delta", "response_id": provider,
                    "audio_delta": {"audio_frames": base64.b64encode(pcm).decode()}}

        old, onset, reply = (struct.pack("<h", n) * 960 for n in (1200, 1800, 2400))

        class CuttingIn(FakeAudio):
            cut = False
            flushed = False
            sent_onset = False

            def read(self):
                if self.heard and not self.cut:
                    self.cut = True
                    return b""
                if self.cut and not self.flushed:
                    raise AssertionError("speech before flush")
                frame = super().read()
                if self.cut and frame is not None and not self.sent_onset:
                    self.sent_onset = True
                    return onset
                return frame

            def flush(self):
                self.flushed = True
                return 0

            def queuedBytes(self):
                # Keep the rest of the long reply in the SDK queue.
                return self.queueBytes() if self.heard and not self.flushed else 0

            def outputLatency(self): return 0.3

        muse = FakeMuse([
            {"type": "response.created", "response": {"id": "r1"}},
            delta("old", old * 10),
            delta("old", old),
            {"type": "input_audio_buffer.speech_started", "item_id": "i2"},
            {"type": "hatch.voice.turn_started", "item_id": "i2", "submission_message_id": "m2"},
            delta("old", old),
            delta("new", reply),
        ])
        received = []
        muse.on_input = lambda pcm: received.append(pcm == onset) if muse.cancelled else None
        end, seen, audio = self.talk(muse, CuttingIn())
        self.assertEqual(end, "ended")
        self.assertEqual(muse.cancelled, ["r1"])
        self.assertTrue(received and received[0])
        self.assertTrue(audio.heard == old + reply)
        self.assertEqual(seen[:3], ["ready", "thinking", "done"])

    def test_cards_during_call(self):
        muse = FakeMuse(stays=True)

        def during(_):
            run = muse.options["run_command"]
            self.assertTrue(run("cards.show", {"component": "alarm", "at": "06:30"}, None)["ok"])
            self.assertTrue(run("cards.show", {"component": "movie", "title": "Past Lives", "timings": ["19:30"]}, None)["ok"])
            self.assertFalse(run("device.health", {})["ok"])
            self.assertFalse(run("cards.show", {"component": "alarm"})["ok"])
            self.assertTrue(run("cards.clear", {})["ok"])
            self.assertTrue(run("reminders.add", {"title": "Walk", "in_min": 20})["ok"])
            companion_link.hang_up(7)

        end, seen, _ = self.talk(muse, during=during)
        self.assertEqual((end, seen), ("ended", ["ready", "alarm", "movie", "clear", "reminder:Walk"]))
        self.assertIn("reminders.add", muse.options["device"].commands)

    def test_journal_in_a_call_only_when_allowed(self):
        class Journaling(CallEvents):
            allowed = True
            def journalAllowed(self): return self.allowed
            def addJournal(self, data): self.seen.append("journal"); return True

        for allowed in (True, False):
            muse, events = FakeMuse(stays=True), Journaling()
            events.allowed = allowed

            def during(_):
                run = muse.options["run_command"]
                self.assertEqual(run("journal.add", {"title": "Printer jammed"}, None)["ok"], allowed)
                companion_link.hang_up(7)

            end, seen, _ = self.talk(muse, during=during, events=events)
            self.assertEqual((end, "journal" in seen), ("ended", allowed))
            self.assertEqual("journal.add" in muse.options["device"].commands, allowed)

    def test_hanging_up_tells_muse(self):
        muse = FakeMuse(stays=True)
        end, _, _ = self.talk(muse, during=lambda _: companion_link.hang_up(7))
        self.assertEqual((end, muse.ended), ("ended", 1))

    def test_an_old_hang_up_leaves_a_new_call_alone(self):
        def during(_):
            companion_link.hang_up(6)
            time.sleep(0.3)
            self.assertEqual(muse.ended, 0)
            companion_link.hang_up(7)
        muse = FakeMuse(stays=True)
        self.talk(muse, during=during)
        self.assertEqual(muse.ended, 1)

    def test_audio_failure_while_connecting(self):
        audio = FakeAudio()

        class LostAudio(FakeMuse):
            async def wait_transport_ready(self, timeout):
                audio.open = False

        muse = LostAudio()
        self.assertEqual(self.talk(muse, audio)[0], "audio")
        self.assertEqual(muse.ended, 0)

    def test_a_dead_microphone_ends_the_call(self):
        muse = FakeMuse(stays=True)
        end, _, _ = self.talk(muse, during=lambda audio: setattr(audio, "open", False))
        self.assertEqual((end, muse.ended), ("audio", 1))

    def test_silence_hangs_up_by_itself(self):
        self.assertEqual(companion_link.QUIET_S, 10)
        muse = FakeMuse(stays=True)
        with mock.patch.object(companion_link, "QUIET_S", 0.4):
            end, _, _ = self.talk(muse)
        self.assertEqual((end, muse.ended), ("ended", 1))

    def test_talking_keeps_the_call(self):
        class Talking(FakeAudio):
            def read(self):
                frame = super().read()
                return frame and struct.pack("<960h", *([4000, -4000] * 480))

        def during(_):
            time.sleep(1.2)
            self.assertEqual(muse.ended, 0)
            companion_link.hang_up(7)
        muse = FakeMuse(stays=True)
        with mock.patch.object(companion_link, "QUIET_S", 0.4):
            self.talk(muse, Talking(), during=during)
        self.assertEqual(muse.ended, 1)

    def test_link_lost_during_voice_stream(self):
        async def dropped(stream):
            yield stream.line({"type": "hatch.voice.session", "call_id": stream.muse.call_id, "session_id": "s"})
            await asyncio.sleep(0.05)
            raise ConnectionError

        with mock.patch.object(FakeStream, "__aiter__", dropped):
            end, seen, _ = self.talk(FakeMuse())
        self.assertIn("ready", seen)
        self.assertEqual(end, "failed")
        self.assertIsNone(companion_link._call)

    def test_says_when_muse_refuses(self):
        self.assertEqual(self.talk(FakeMuse(status=403))[0], "refused")
        self.assertEqual(self.talk(FakeMuse(status=500))[0], "failed")

    def test_never_calls_once_unpaired_or_hung_up(self):
        self.assertEqual(self.talk(FakeMuse(), state=config.REJECTED)[0], "unpaired")
        audio, muse = FakeAudio(), FakeMuse()
        audio.open = False
        self.assertEqual(self.talk(muse, audio)[0], "ended")
        self.assertEqual(muse.ended, 0)


class ResilienceTest(unittest.TestCase):
    """The link under bad input and bad conditions: malformed frames, retries, repeats, oversize, a wrong clock."""

    def setUp(self):
        network.is_online = lambda *a, **k: True
        tls.client_context = lambda: None

    # Malformed frames

    def test_setup_survives_malformed_bluetooth_writes(self):
        radio, events = FakeRadio(), Events()
        valid = encode_chunks(b'{"action":"get_device_info"}', 20)
        self.assertGreater(len(valid), 1)
        garbage = [
            b"", b"\x00", b"\xff\xfe\xfd\xfc", b"[1, 2]", b'"text"', b"{", b'{"action": 5}', b'{"action": "nope"}',
            bytes([0xFE, 1, 2]) + b"x",                     # starts mid-message
            bytes([0xFE, 0, 0]) + b"x",                     # a total of zero
            bytes([0xFE, 3, 2]) + b"x",                     # an index past the total
            *encode_chunks(b'{"action":"get_device_info"}' + b" " * 9000, 163),   # over the 8 KiB limit
            valid[0], valid[0], valid[1],                   # a repeated first chunk starts again
            valid[0], valid[1], valid[1],                   # a repeated middle chunk drops the message
        ]
        with tempfile.TemporaryDirectory() as home:
            thread = threading.Thread(target=lambda: companion_link.pair(home, radio, events))
            thread.start()
            try:
                self.assertTrue(events.opened.wait(10))
                for packet in garbage:
                    radio.on_write(bytearray(packet))   # as Kotlin hands it over; nothing may escape
                for packet in valid:
                    radio.on_write(bytearray(packet))
                infos, assembler, deadline = 0, ChunkAssembler(), time.time() + 5
                while infos < 1 and time.time() < deadline:
                    while radio.sent:
                        reply = assembler.feed(radio.sent.pop(0))
                        if reply is not None and reply.startswith(b"{"):
                            infos += json.loads(reply).get("type") == "device_info"
                    time.sleep(0.02)
                self.assertGreaterEqual(infos, 1)
            finally:
                companion_link.cancel_pairing()
                thread.join(5)
        self.assertFalse(thread.is_alive())
        self.assertIsNone(companion_link._pairing)

    def test_setup_stops_sending_after_an_undelivered_packet(self):
        class Lossy(FakeRadio):
            def send(self, packet):
                self.sent.append(packet)
                return False

        radio, saved = Lossy(), companion_link._BleServer.radio
        companion_link._BleServer.radio = radio
        try:
            server = companion_link._BleServer("MuseGadget000000", lambda _: None, lambda: None)
            server.send_packets([b"a", b"b", b"c"])
            self.assertEqual(radio.sent, [b"a"])

            radio.open = mock.Mock(side_effect=RuntimeError("radio"))
            with self.assertRaises(RuntimeError):
                server.open()
            self.assertEqual(radio.closed, 1)
        finally:
            companion_link._BleServer.radio = saved
            companion_link._pairing = None

    def test_odd_microphone_frames(self):
        class Odd(FakeAudio):
            frames = [None, bytearray(3), None, b"", bytearray(1920), memoryview(bytes(2)), b""]

            def read(self):
                if not self.frames:
                    self.open = False
                    return None
                return self.frames.pop(0)

        interrupts = []

        async def interrupt():
            interrupts.append(1)

        async def collect(phone):
            out = []
            with self.assertRaises(companion_link._AudioStopped):
                async for frame in phone:
                    out.append(frame)
            return out

        audio = Odd()
        frames = asyncio.run(collect(companion_link.PhoneAudio(audio, interrupt=interrupt)))
        self.assertEqual(frames, [bytes(3), bytes(1920), bytes(2)])
        self.assertTrue(all(type(f) is bytes for f in frames))
        self.assertEqual(len(interrupts), 2)
        # A speaker that has gone away ends the call, whatever it was handed.
        with self.assertRaises(companion_link._AudioStopped):
            companion_link.PhoneAudio(audio).write(b"")

    # Reconnect backoff

    def run_link(self, outcomes, during=None, first_ends=None, **constants):
        """connect() over the SDK's real retry loop: each session ends with the next outcome, then stops.
        With first_ends (a threading.Event), the first session lasts until it is set.
        Returns how it ended and every retry delay the loop chose."""
        from musegadget import service as sdk_service
        pairing = {"access_token": "t", "api_url_v2": ""}
        vm = {"vm_id": "vm", "vm_auth_token": "a", "is_default": True}
        outcomes, delays, sessions, result = list(outcomes), [], [], []
        next_delay = sdk_service.Backoff.next_delay

        def record(backoff):
            delays.append(next_delay(backoff))
            return delays[-1]

        async def session(service, *_):
            sessions.append(time.monotonic())
            while first_ends is not None and len(sessions) == 1 and not first_ends.is_set():
                await asyncio.sleep(0.01)
            if not outcomes:
                await service._stop.wait()
                return sdk_service.Outcome.STOPPED, 0.0
            return outcomes.pop(0)

        async def refreshed(_service, pairing, force=False):
            return pairing

        events = mock.Mock()
        events.wanted.return_value = True
        events.journalAllowed.return_value = False
        patches = [
            mock.patch.object(sdk_service.Service, "_session", session),
            mock.patch.object(sdk_service.Service, "_maybe_refresh", refreshed),
            mock.patch.object(sdk_service.Service, "_warn_if_sdk_token_changed", lambda *_: None),
            mock.patch.object(sdk_service.Service, "_start_wake", lambda *_: None),
            mock.patch.object(sdk_service.Backoff, "next_delay", record),
            mock.patch.object(config, "pairing_state", lambda: (config.VALID, pairing)),
            mock.patch.object(config, "pairing_problem", lambda _: None),
            mock.patch.object(config, "pairing_is", lambda _: True),
            mock.patch.object(config, "pairing_owner", lambda _: "me"),
            mock.patch.object(config, "sdk_token", return_value=None),
            mock.patch.object(identity, "load_or_create"),
            mock.patch.object(muse_api, "fetch_vms_with_status", lambda *_: ([vm], 200)),
        ] + [mock.patch.object(sdk_service, name, value) for name, value in constants.items()]
        with tempfile.TemporaryDirectory() as home, contextlib.ExitStack() as stack:
            for patch in patches:
                stack.enter_context(patch)
            thread = threading.Thread(target=lambda: result.append(companion_link.connect(home, "Companion", events)),
                                      daemon=True)
            thread.start()
            if during:
                during(sessions)
            thread.join(10)
            self.assertFalse(thread.is_alive())
        self.assertIsNone(companion_link._connection)
        return result[0], delays, sessions

    @staticmethod
    def wait_until(condition, timeout=5):
        deadline = time.monotonic() + timeout
        while not condition():
            if time.monotonic() > deadline:
                raise AssertionError("timed out")
            time.sleep(0.01)

    @staticmethod
    def retrying():
        link = companion_link._connection
        return link is not None and link[1].waiting is not None

    @staticmethod
    def flush_link():
        """Returns once the link's loop has run every callback posted to it so far (they run in order)."""
        ran = threading.Event()
        companion_link._connection[0].call_soon_threadsafe(ran.set)
        if not ran.wait(20):
            raise AssertionError("timed out")

    @staticmethod
    @contextlib.contextmanager
    def link_held():
        """Keeps the link's loop busy, so the callbacks posted meanwhile all run back to back once it's let go,
        before any task they wake can resume: a burst as one moment, however the test thread is scheduled."""
        holding, release = threading.Event(), threading.Event()

        def hold():
            holding.set()
            release.wait(20)

        companion_link._connection[0].call_soon_threadsafe(hold)
        try:
            if not holding.wait(20):
                raise AssertionError("timed out")
            yield
        finally:
            release.set()

    def test_retries_back_off_and_cap(self):
        from musegadget.link_client import Outcome
        closed = (Outcome.CLOSED, 0.0)
        end, delays, sessions = self.run_link([closed] * 6, during=lambda s: (
            self.wait_until(lambda: len(s) == 7), companion_link.disconnect()),
            BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.08)
        self.assertEqual(end, "stopped")
        self.assertEqual(delays, [0.01, 0.02, 0.04, 0.08, 0.08, 0.08])
        gaps = [b - a for a, b in zip(sessions, sessions[1:])]
        for gap, delay in zip(gaps, delays):
            self.assertGreaterEqual(gap, delay * 0.9)   # each wait is really waited, never skipped

    def test_a_healthy_session_resets_the_backoff(self):
        from musegadget.link_client import Outcome
        closed, healthy, refused = (Outcome.CLOSED, 0.0), (Outcome.CLOSED, 31.0), (Outcome.FORBIDDEN, 0.0)
        end, delays, _ = self.run_link([closed, closed, healthy, closed, refused], during=lambda s: (
            self.wait_until(lambda: len(s) == 6), companion_link.disconnect()),
            BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.08, HEALTHY_RECONNECT_S=0.01, AUTH_BACKOFF_MIN_S=0.05)
        self.assertEqual(end, "stopped")
        # The healthy one reconnects at once without counting; a refusal raises the floor.
        self.assertEqual(delays, [0.01, 0.02, 0.01, 0.05])

    def test_network_return_wakes_one_wait_and_keeps_the_backoff(self):
        from musegadget.link_client import Outcome
        closed = (Outcome.CLOSED, 0.0)

        # Ordering, not wall-clock luck: each burst is pinned to the moment it is about. The time bounds only
        # need to stay under the 30 s delay, so a wait that was really waited still fails them.
        first_ends = threading.Event()

        def during(sessions):
            # A burst of callbacks before any wait arms nothing: the first session is still running.
            self.wait_until(lambda: len(sessions) == 1, timeout=20)
            for _ in range(5):
                companion_link.network_available()
            self.flush_link()
            self.assertFalse(self.retrying())
            first_ends.set()
            self.wait_until(self.retrying, timeout=20)
            started = time.monotonic()
            with self.link_held():   # a burst during one wait ends that wait only
                for _ in range(5):
                    companion_link.network_available()
            self.wait_until(lambda: len(sessions) == 2, timeout=20)
            self.assertLess(time.monotonic() - started, 20)
            self.wait_until(self.retrying, timeout=20)
            self.flush_link()
            time.sleep(0.3)
            self.assertEqual(len(sessions), 2)   # the next wait is still waited
            companion_link.disconnect()

        start = time.monotonic()
        end, delays, sessions = self.run_link([closed, closed], during=during, first_ends=first_ends,
                                              BACKOFF_BASE_S=30.0, BACKOFF_MAX_S=60.0)
        self.assertEqual(end, "stopped")
        self.assertEqual(delays, [30.0, 60.0])   # waking early never resets or skips a delay
        self.assertEqual(len(sessions), 2)
        self.assertLess(time.monotonic() - start, 25)

    def test_stop_during_a_wait_and_repeated_stops(self):
        from musegadget.link_client import Outcome

        def during(_):
            self.wait_until(self.retrying)
            for _ in range(3):
                companion_link.disconnect()
                companion_link.network_available()

        start = time.monotonic()
        end, delays, sessions = self.run_link([(Outcome.CLOSED, 0.0)], during=during, BACKOFF_BASE_S=30.0)
        self.assertEqual((end, delays, len(sessions)), ("stopped", [30.0], 1))
        self.assertLess(time.monotonic() - start, 5)
        # Signals once the link is gone are ignored.
        companion_link.disconnect()
        companion_link.network_available()

    def test_pairing_poll_skips_stable_files_and_stops_only_on_removal(self):
        from musegadget.service import Service

        ticks, reads = [], []
        real_state = config.pairing_state
        record = dict(access_token="a", refresh_token="b", node_id="test-abcdef")

        def read():
            state = real_state()
            reads.append((len(ticks), state[0]))
            return state

        async def run(service):
            await service._sleep(2)  # safety timeout if the watcher fails

        async def tick(seconds):
            ticks.append(seconds)
            directory = config.state_dir()
            pairing = directory / config.PAIRING_FILE
            rejected = directory / config.REJECTED_FILE
            match len(ticks):
                case 1:
                    pairing.write_text(json.dumps(record))
                case 3:
                    rejected.write_text(json.dumps({"pairing": config.pairing_fingerprint(record)}))
                case 5:
                    rejected.write_text("{")
                case 7:
                    rejected.unlink()
                case 8:
                    replacement = directory / "replacement"
                    replacement.write_bytes(b" " * pairing.stat().st_size)
                    stamp = pairing.stat().st_mtime_ns
                    os.utime(replacement, ns=(stamp, stamp))
                    replacement.replace(pairing)
                case 9:
                    pairing.write_text(json.dumps(record))
                case 10:
                    pairing.unlink()
                case n if n > 10:
                    raise AssertionError("missed removal")

        with tempfile.TemporaryDirectory() as home, \
                mock.patch.object(config, "DEFAULT_STATE_DIR", pathlib.Path(home) / "musegadget"), \
                mock.patch.object(Service, "run", run), mock.patch.object(asyncio, "sleep", tick), \
                mock.patch.object(config, "pairing_state", read), \
                mock.patch.object(identity, "load_or_create"), mock.patch.object(config, "sdk_token", return_value=None):
            self.assertEqual(companion_link.connect(home, "Companion", mock.Mock()), "unpaired")
        self.assertEqual(ticks, [2] * 10)
        self.assertEqual(reads, [
            (1, config.VALID), (3, config.REJECTED), (5, config.UNCLEAR), (6, config.UNCLEAR),
            (7, config.VALID), (8, config.INVALID), (9, config.VALID), (10, config.GONE),
        ])

    def test_pairing_stat_error_disables_fast_path(self):
        with mock.patch.object(pathlib.Path, "stat", side_effect=PermissionError):
            self.assertIsNone(companion_link._pairing_stamp(config))

    def test_unpairing_while_waiting_ends_the_link(self):
        from musegadget.service import Service
        gone = threading.Event()

        async def run(service):
            await service._sleep(30)

        with tempfile.TemporaryDirectory() as home, \
                mock.patch.object(Service, "run", run), \
                mock.patch.object(config, "pairing_state", lambda: (config.GONE if gone.is_set() else config.VALID, None)), \
                mock.patch.object(identity, "load_or_create"), mock.patch.object(config, "sdk_token", return_value=None):
            threading.Timer(0.2, gone.set).start()
            start = time.monotonic()
            self.assertEqual(companion_link.connect(home, "Companion", mock.Mock()), "unpaired")
            self.assertLess(time.monotonic() - start, 5)

    def test_wall_clock_jumps_never_shorten_or_stretch_a_wait(self):
        from musegadget.service import Service
        waited = []
        skew = iter(t for _ in range(1000) for t in (0.0, 86400.0 * 365, -86400.0 * 365))
        real = time.time

        async def run(service):
            for seconds in (0.15, 0.15):
                start = time.monotonic()
                await service._sleep(seconds)
                waited.append(time.monotonic() - start)

        with tempfile.TemporaryDirectory() as home, mock.patch.object(Service, "run", run), \
                mock.patch("time.time", lambda: real() + next(skew, 0.0)), \
                mock.patch.object(identity, "load_or_create"), mock.patch.object(config, "sdk_token", return_value=None):
            self.assertEqual(companion_link.connect(home, "Companion", mock.Mock()), "stopped")
        self.assertEqual(len(waited), 2)
        for seconds in waited:
            self.assertGreaterEqual(seconds, 0.14)
            self.assertLess(seconds, 2)

    # Duplicate and oversized payloads

    def test_repeated_commands_are_answered_alike(self):
        events = mock.Mock(spec=["showCard", "clearCard", "addReminder", "ring", "health", "journalAllowed"])
        events.addReminder.return_value = True
        events.ring.side_effect = [True, False, False]
        events.health.return_value = '{"battery_percent": 46, "charging": true}'
        events.journalAllowed.return_value = False
        phone = companion_link.PhoneStatus(events)
        card = {"component": "weather", "city": "Contai", "now_c": 23, "summary": "Clear"}
        for _ in range(3):
            self.assertTrue(phone.run("cards.show", dict(card))["ok"])
            self.assertTrue(phone.run("cards.clear", {})["ok"])
            self.assertTrue(phone.run("reminders.add", {"title": "Walk", "in_min": 20})["ok"])
            self.assertTrue(phone.run("device.health", {})["ok"])
        self.assertEqual(len({c.args[0] for c in events.showCard.call_args_list}), 1)
        self.assertEqual(events.showCard.call_count, 3)
        self.assertEqual(events.clearCard.call_count, 3)
        # Python keeps nothing between commands; each one is handed to Kotlin as it came.
        self.assertEqual(len({c.args[0] for c in events.addReminder.call_args_list}), 1)
        self.assertEqual(events.addReminder.call_count, 3)
        self.assertEqual([phone.run("call.ring", {})["payload"]["status"] for _ in range(3)],
                         ["ringing", "busy", "busy"])
        # The input is never changed in place, so a retried command sees what was first sent.
        params = {"component": "playback", "title": "T", "artist": "A", "length_s": 10, "position_s": 99, "playing": True}
        before = json.dumps(params)
        self.assertTrue(phone.run("cards.show", params)["ok"])
        self.assertEqual(json.dumps(params), before)
        self.assertEqual(json.loads(events.showCard.call_args.args[0])["position_s"], 10)

    def test_oversized_and_hostile_payloads_are_refused_quickly(self):
        events = mock.Mock(spec=["showCard", "clearCard", "addReminder", "ring", "journalAllowed", "addJournal"])
        events.journalAllowed.return_value = True
        phone = companion_link.PhoneStatus(events)
        huge = "a" * 1_000_000
        deep = "x"
        for _ in range(5000):
            deep = [deep]
        wide = {f"k{i}": "v" for i in range(100_000)}
        cases = [
            ("cards.show", {"text": huge}),
            ("cards.show", {"component": huge, "text": "ok"}),
            ("cards.show", {"text": "ok", "extra": deep}),
            ("cards.show", {"text": "ok", **wide}),
            ("cards.show", {"component": "today", "events": [{"title": "E"}] * 100_000}),
            ("cards.show", {"component": "weather", "city": "Contai", "now_c": 10 ** 400, "summary": "X"}),
            ("cards.show", {"component": "weather", "city": "Contai", "now_c": float("inf"), "summary": "X"}),
            ("cards.show", {"text": "ok", 7: "int key"}),
            ("cards.clear", {"x": huge}),
            ("call.ring", {"x": huge}),
            ("reminders.add", {"title": huge, "in_min": 5}),
            ("reminders.add", {"title": deep, "in_min": 5}),
            ("reminders.add", {"title": "Walk", "in_min": 10 ** 400}),
            ("journal.add", {"title": "Ok", "body": huge}),
            ("journal.add", {"title": deep}),
        ]
        for case, (command, params) in enumerate(cases):
            with self.subTest(case=case, command=command):
                start = time.monotonic()
                result = phone.run(command, params)
                self.assertFalse(result["ok"])
                self.assertLess(time.monotonic() - start, 1)
                self.assertTrue(len(json.dumps(result)) < 100 or fixed(result["error"]))   # an error never echoes the payload
        for method in ("showCard", "clearCard", "addReminder", "ring", "addJournal"):
            getattr(events, method).assert_not_called()

    def test_non_finite_numbers_never_reach_the_card(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        phone = companion_link.PhoneStatus(events)
        self.assertTrue(phone.run("cards.show", {"text": "Stretch", "x": float("nan"), "y": float("-inf")})["ok"])
        shown = events.showCard.call_args.args[0]
        self.assertEqual(json.loads(shown), {"component": "generic", "text": "Stretch"})
        for token in ("NaN", "Infinity"):
            self.assertNotIn(token, shown)

    # Clock skew

    def test_validation_never_reads_the_clock(self):
        import datetime

        class NoClock(datetime.date):
            @classmethod
            def today(cls):
                raise AssertionError("read the clock")

        def no_time(*_):
            raise AssertionError("read the clock")

        events = mock.Mock(spec=["showCard", "addReminder", "journalAllowed", "addJournal"])
        events.addReminder.return_value = events.addJournal.return_value = True
        events.journalAllowed.return_value = True
        phone = companion_link.PhoneStatus(events)
        with mock.patch.object(card_components, "datetime", types.SimpleNamespace(date=NoClock)), \
                mock.patch("time.time", no_time):
            # Whatever the phone's clock says, Kotlin decides what is past or too far ahead, in its own zone.
            for date in ("1970-01-01", "2026-12-27", "2099-12-31"):
                self.assertTrue(phone.run("reminders.add", {"title": "Walk", "at": "10:00", "date": date})["ok"])
                self.assertTrue(phone.run("cards.show", {"component": "alarm", "at": "05:00", "date": date})["ok"])
                self.assertTrue(phone.run("cards.show", {"component": "today", "date": date, "events": []})["ok"])
            self.assertTrue(phone.run("journal.add", {"title": "Bus was late"})["ok"])
            for date in ("2026-02-29", "2026-13-01", "20261227", "2026-W52-7", "2026-12-27T10:00"):
                self.assertFalse(phone.run("reminders.add", {"title": "Walk", "at": "10:00", "date": date})["ok"])
        sent = [json.loads(c.args[0])["date"] for c in events.addReminder.call_args_list]
        self.assertEqual(sent, ["1970-01-01", "2026-12-27", "2099-12-31"])



class ProtocolFuzzTest(unittest.TestCase):
    """Round 2: whatever the SDK's decoder can hand over, split, cut short, mistyped or followed by a dropped link."""

    STRINGS = ["", " ", "Contai", "Walk", "10:00", "24:00", "9:5", "2026-12-27", "2026-02-30", "\x00", "a\nb",
               " ", "\ud800", "‮evil", "🙂" * 41, "x" * 161, "y" * 1001, "token", "1234", "weather",
               "generic", "playback", "today", "Movie Night", "café"]
    NUMBERS = [0, -1, 1, 70, 71, -101, 86400, 86401, 2 ** 63, -(2 ** 63), 1e308, -0.0, 0.5,
               float("nan"), float("inf"), float("-inf"), True, False, None]
    KEYS = ["component", "title", "text", "city", "now_c", "summary", "high_c", "low_c", "hours", "events", "at", "c",
            "date", "repeats", "artist", "length_s", "position_s", "playing", "service", "detail", "steps", "when",
            "what", "done", "cinema", "timings", "format", "seats", "screen", "in_min", "body", "heading", "", "x"]
    COMMANDS = ["cards.show", "cards.clear", "reminders.add", "journal.add", "device.health", "call.ring", "",
                "CARDS.SHOW", " cards.show", "cards.show\x00", "system.run", "file.read", "device.guide", "x" * 5000]

    @classmethod
    def value(cls, rng, depth=0):
        roll = rng.random()
        if depth > 3 or roll < 0.45:
            return rng.choice(cls.STRINGS)
        if roll < 0.75:
            return rng.choice(cls.NUMBERS)
        if roll < 0.88:
            return [cls.value(rng, depth + 1) for _ in range(rng.choice([0, 1, 3, 6, 25]))]
        return cls.params(rng, depth + 1)

    @classmethod
    def params(cls, rng, depth=0):
        return {rng.choice(cls.KEYS): cls.value(rng, depth) for _ in range(rng.randrange(7))}

    @staticmethod
    def strict(text):
        def refuse(token):
            raise AssertionError(f"non-finite {token}")
        return json.loads(text, parse_constant=refuse)

    def events(self):
        events = mock.Mock(spec=["showCard", "clearCard", "addReminder", "ring", "health", "journalAllowed",
                                 "addJournal"])
        events.addReminder.return_value = events.addJournal.return_value = True
        events.ring.return_value = True
        events.health.return_value = '{"battery_percent": 46, "charging": true}'
        events.journalAllowed.return_value = True
        return events

    def check_result(self, result):
        self.assertIsInstance(result, dict)
        self.assertIs(type(result["ok"]), bool)
        self.strict(json.dumps(result))
        link_client.encode_message({"method": "link.result", "id": "i", **result})
        if not result["ok"]:
            self.assertEqual(set(result), {"ok", "error"})
            self.assertTrue(len(result["error"]) < 60 or fixed(result["error"]))   # never an echo of the payload

    def test_random_payloads_never_crash_and_only_clean_data_reaches_kotlin(self):
        import random
        rng, events = random.Random(20261227), self.events()
        phone = companion_link.PhoneStatus(events)
        accepted = 0
        for case in range(4000):
            command, params = rng.choice(self.COMMANDS), self.params(rng)
            if rng.random() < 0.3:
                params = dict(params, component=rng.choice(list(card_components.COMPONENTS) + ["film", "Boarding pass"]))
            if rng.random() < 0.05:
                params = {}
            # Only what the SDK's JSON decoder could produce: decode what was encoded.
            params = json.loads(json.dumps(params))
            before = json.dumps(params)
            with self.subTest(case=case, command=command[:20]):
                start = time.monotonic()
                result = phone.run(command, params)
                self.assertLess(time.monotonic() - start, 1)
                self.check_result(result)
                self.assertEqual(json.dumps(params), before)   # never changed in place
                accepted += result["ok"]
        self.assertGreater(accepted, 50)
        for call in events.showCard.call_args_list:
            card = self.strict(call.args[0])
            # What Kotlin is shown is already clean: normalizing it again changes nothing.
            self.assertEqual(card_components.normalize(card), card)
            for text in (v for v in card.values() if isinstance(v, str)):
                self.assertTrue(text.isprintable() and text.strip())
        for call in events.addReminder.call_args_list:
            self.assertTrue(phone_reminders.valid(self.strict(call.args[0])))
        for call in events.addJournal.call_args_list:
            self.assertLessEqual(set(self.strict(call.args[0])), {"title", "body"})

    def test_failing_or_odd_kotlin_answers_are_contained(self):
        boom = RuntimeError("secret-ish text from Kotlin")
        cases = [
            ("cards.show", {"text": "Stretch"}, "showCard", boom, False),
            ("cards.clear", {}, "clearCard", boom, False),
            ("reminders.add", {"title": "Walk", "in_min": 5}, "addReminder", boom, False),
            ("reminders.add", {"title": "Walk", "in_min": 5}, "addReminder", None, False),
            ("journal.add", {"title": "Bus"}, "addJournal", boom, False),
            ("journal.add", {"title": "Bus"}, "addJournal", False, False),
            ("journal.add", {"title": "Bus"}, "journalAllowed", boom, False),
            ("journal.add", {"title": "Bus"}, "journalAllowed", "true", False),   # only a real True counts
            ("journal.add", {"title": "Bus"}, "journalAllowed", 1, False),
        ]
        for command, params, method, answer, ok in cases:
            with self.subTest(command=command, method=method, answer=answer):
                events = self.events()
                target = getattr(events, method)
                if isinstance(answer, BaseException):
                    target.side_effect = answer
                else:
                    target.return_value = answer
                phone = companion_link.PhoneStatus(events)
                result = phone.run(command, params)
                self.check_result(result)
                self.assertEqual(result["ok"], ok)
                self.assertNotIn("secret", json.dumps(result))
                # The offered commands and guide never fail because of it either.
                self.assertIn("cards.show", phone.specs())
                self.assertIsInstance(companion_link.guide(events), str)

    def link_session(self, events, sent, failing_send=False):
        phone = companion_link.PhoneStatus(events)
        session = link_client.LinkSession(
            noise_host="host", vm_id="vm", vm_auth_token="a", run_command=phone.run,
            device=link_client.DeviceDescription("node", "Companion", "1", phone.specs(), guide=companion_link.GUIDE),
        )

        async def send(message):
            if failing_send:
                raise ConnectionError("link dropped")
            link_client.encode_message(message)
            sent.append(message)
        session.send = send
        return session

    def test_split_mistyped_and_oversized_frames_through_the_sdk_decoder(self):
        import random
        rng, events, sent = random.Random(7), self.events(), []
        weather = {"component": "weather", "city": "Contai", "now_c": 23, "summary": "Clear"}
        invokes = [
            {"method": "link.invoke", "id": "1", "command": "cards.show", "params": weather},
            {"method": "link.invoke", "id": "2", "command": "cards.show", "params": ["not", "a", "dict"]},
            {"method": "link.invoke", "id": "3", "command": "cards.show", "params": "text"},
            {"method": "link.invoke", "id": "4", "command": "cards.show"},
            {"method": "link.invoke", "id": "5", "command": ["cards.show"], "params": weather},
            {"method": "link.invoke", "id": "6", "command": None, "params": {}},
            {"method": "link.invoke", "id": "7", "command": 5, "params": {}},
            {"method": "link.invoke", "id": "8", "command": "device.health", "params": {}, "timeout_ms": "soon"},
            {"method": "link.invoke", "id": "9", "command": "device.health", "params": {}, "timeout_ms": [1]},
            {"method": "link.invoke", "id": "10", "command": "call.ring", "params": {"x": 1}},
            {"method": "link.invoke", "id": "11", "command": "reminders.add",
             "params": {"title": "Walk", "in_min": "20"}},
            {"method": "link.invoke", "id": "12", "command": "device.guide", "params": {}},
            {"method": "link.invoke", "id": "13", "command": "cards.show", "params": {"text": "x" * 200_000}},
            {"method": "link.invoke", "id": {"nested": True}, "command": "cards.clear", "params": {}},
            {"method": "link.invoke", "id": "", "command": "cards.clear", "params": {}},   # no id: no answer
            {"method": "link.invoke", "command": "cards.clear", "params": {}},
            {"method": "link.invoke", "id": "14", "command": "cards.show",
             "params": {"text": "Stretch", "extra": json.loads("[" * 900 + "]" * 900)}},
        ]
        stream = b""
        for message in invokes:
            stream += link_client.encode_message(message)
        for junk in (b"{", b"[1]", b'"text"', b"\xff\xfe", b"null", b"", b'{"method": "link.invoke"', b"[" * 5000):
            stream += struct.pack("<I", len(junk)) + junk
        # The last one claims more than the decoder takes; everything before it is still answered.
        stream += link_client.encode_message({"method": "link.invoke", "id": "15", "command": "cards.clear", "params": {}})
        stream += struct.pack("<I", link_client.MAX_INBOUND_MESSAGE + 1) + b"x" * 10

        async def run():
            session, decoder, framing = self.link_session(events, sent), link_client.MessageDecoder(), []
            position = 0
            while position < len(stream):
                size = rng.choice([1, 2, 3, 4, 5, 17, 4096])
                try:
                    for message in decoder.feed(stream[position:position + size]):
                        self.assertIsNone(session._handle(message))
                    decoder.check()
                except ValueError:
                    framing.append(position)
                    break
                position += size
            for _ in range(100):
                if not session._tasks:
                    break
                await asyncio.gather(*session._tasks, return_exceptions=True)
            return framing

        framing = asyncio.run(asyncio.wait_for(run(), 10))
        self.assertEqual(len(framing), 1)
        answers = {m["id"] if isinstance(m["id"], str) else "nested": m for m in sent}
        self.assertEqual(len(sent), len(answers))   # one answer per invoke, never two
        self.assertEqual(set(answers), {str(n) for n in range(1, 16)} | {"nested"})
        ok = {key for key, m in answers.items() if m["ok"]}
        # Missing or mistyped params arrive as {} (an empty card is refused); a timeout that isn't a number is ignored.
        self.assertEqual(ok, {"1", "8", "9", "12", "nested", "15"})
        for message in sent:
            self.assertEqual(message["method"], "link.result")
            if not message["ok"]:
                self.assertTrue(len(message["error"]) < 60 or fixed(message["error"]))
        events.showCard.assert_called_once()
        events.ring.assert_not_called()
        events.addReminder.assert_not_called()

    # Guide and command surface (pyguide)

    UNSUPPORTED = {"ok": False, "error": "unsupported command"}
    # Near misses of real commands: case, padding, invisible or lookalike characters, and the ones only standby offers.
    LOOKALIKES = ["Cards.Show", "CARDS.CLEAR", "cards.show ", " reminders.add", "cards.show​", "cards․show",
                  "cards．show", "сards.show", "reminders.add\x00", "journal.add\n", "cards.show﻿", "cards_show",
                  "cards", "cards.", ".show", "cards.show.extra", "reminders.list", "reminders.delete",
                  "journal.read", "cards.read", "device.guide.extra", "🙂", "\ud800", "", "x" * 100_000]

    def test_guide_names_only_offered_commands_and_always_fits(self):
        import re
        from musegadget import device_guide
        for allowed in (False, True, RuntimeError("bridge")):
            with self.subTest(allowed=repr(allowed)):
                events = self.events()
                if isinstance(allowed, BaseException):
                    events.journalAllowed.side_effect = allowed
                else:
                    events.journalAllowed.return_value = allowed
                phone = companion_link.PhoneStatus(events)
                guide = companion_link.guide(events)
                self.assertEqual(device_guide.check(guide), guide)
                self.assertTrue(all(c == "\n" or c.isprintable() for c in guide))
                # Every command the guide tells Muse to use is one this phone offers right now.
                named = set(re.findall(r"`([a-z]+\.[a-z]+)`", guide))
                self.assertTrue(named)
                self.assertLessEqual(named, set(phone.specs(node_id="x")))
                self.assertEqual("journal.add" in named, allowed is True)
                # Asking again gives the same text: nothing from one request leaks into the next.
                self.assertEqual(companion_link.guide(events), guide)
                # Offered commands have specs the SDK can send, and the guide's own name is left to the SDK.
                link_client.encode_message({"commands": phone.specs(node_id="x")})
                self.assertNotIn("device.guide", phone.specs(node_id="x"))

    def test_device_guide_is_answered_by_the_sdk_whatever_comes_with_it(self):
        events, sent = self.events(), []
        run = mock.Mock(side_effect=AssertionError("device.guide reached the phone"))
        extras = [{}, {"params": {}}, {"params": {"x": "y" * 100_000}}, {"params": ["a"]}, {"params": "text"},
                  {"params": None}, {"params": {"lang": "বাংলা", "🙂": [[[[]]]]}}, {"timeout_ms": "soon"},
                  {"timeout_ms": -1}, {"timeout_ms": 10 ** 30}, {"params": {"component": "weather"}, "extra": True}]
        near = ["Device.Guide", "device.guide ", "device.guide​", "device．guide", "device_guide"]

        async def go():
            session = self.link_session(events, sent)
            session._run_command = run
            for n, extra in enumerate(extras):
                self.assertIsNone(session._handle({"method": "link.invoke", "id": f"g{n}", "command": "device.guide", **extra}))
            # A near miss isn't the guide: it reaches the phone, which refuses it.
            run.side_effect = companion_link.PhoneStatus(events).run
            for n, command in enumerate(near):
                session._handle({"method": "link.invoke", "id": f"n{n}", "command": command, "params": {}})
            for _ in range(100):
                if not session._tasks:
                    break
                await asyncio.gather(*session._tasks, return_exceptions=True)

        asyncio.run(asyncio.wait_for(go(), 10))
        answers = {m["id"]: m for m in sent}
        self.assertEqual(len(answers), len(sent))
        for n in range(len(extras)):
            self.assertEqual(answers[f"g{n}"], {"method": "link.result", "id": f"g{n}", "ok": True,
                                                "payload": {"format": "markdown", "guide": companion_link.GUIDE}})
        for n in range(len(near)):
            self.assertEqual(answers[f"n{n}"], {"method": "link.result", "id": f"n{n}", **self.UNSUPPORTED})
        self.assertEqual(run.call_count, len(near))
        for method in ("showCard", "clearCard", "addReminder", "ring", "health", "addJournal"):
            getattr(events, method).assert_not_called()

    def test_unknown_and_lookalike_commands_are_refused_on_both_paths(self):
        events = self.events()
        standby = companion_link.PhoneStatus(events).run
        in_call = lambda command, params: companion_link._run(events, command, params)
        params = [{}, {"text": "Stretch"}, {"title": "Walk", "in_min": 5}, {"x": "y" * 100_000}]
        for command in self.LOOKALIKES:
            for run in (standby, in_call):
                for p in params:
                    with self.subTest(command=repr(command[:20]), path="call" if run is in_call else "standby"):
                        start = time.monotonic()
                        self.assertEqual(run(command, json.loads(json.dumps(p))), self.UNSUPPORTED)
                        self.assertLess(time.monotonic() - start, 1)
        # In a call there is no ringing, health or guide to ask for (the SDK registers no guide there).
        for command in ("call.ring", "device.health", "device.guide"):
            self.assertEqual(in_call(command, {}), self.UNSUPPORTED)
        for method in ("showCard", "clearCard", "addReminder", "ring", "health", "addJournal"):
            getattr(events, method).assert_not_called()

    def test_unicode_arguments_never_crash_either_path(self):
        import random
        pieces = ["İ", "ß", "ﬃ", "é", "́", "🙂", "👨‍👩‍👧", "\U0010ffff", "𒐫", "ǅ", "Σ", "ŉ", "ﷺ",
                  "বাংলা", "कॉन्टाई", "ＷＥＡＴＨＥＲ", "Weather", "TODAY ", " generic", "​", "﻿",
                  " ", " ", "\x7f", "\x85", "\ud83d", "🙂", "a" * 39, "x " * 80, "-" * 60, "," * 41]
        keys = ["component", "title", "text", "city", "now_c", "summary", "at", "date", "in_min", "body", "events",
                "steps", "hours", "timings", "detail", "heading", "name", "message"]
        rng, events = random.Random(1227), self.events()
        phone = companion_link.PhoneStatus(events)

        def text():
            return "".join(rng.choice(pieces) for _ in range(rng.choice([1, 2, 5, 20, 60])))

        def value(depth=0):
            roll = rng.random()
            if depth > 2 or roll < 0.6:
                return text()
            if roll < 0.75:
                return rng.choice([0, 23, 5, True, None, 1.5])
            if roll < 0.9:
                return [value(depth + 1) for _ in range(rng.choice([0, 1, 3]))]
            return {rng.choice(keys): value(depth + 1) for _ in range(rng.randrange(4))}

        commands = ["cards.show", "cards.clear", "reminders.add", "journal.add"]
        for case in range(3000):
            command = rng.choice(commands)
            params = {(text() if rng.random() < 0.2 else rng.choice(keys)): value() for _ in range(rng.randrange(6))}
            if rng.random() < 0.5:
                params["component"] = text() if rng.random() < 0.5 else rng.choice(list(card_components.COMPONENTS))
            params = json.loads(json.dumps(params))
            before = json.dumps(params)
            for path, run in (("standby", phone.run), ("call", lambda c, p: companion_link._run(events, c, p))):
                with self.subTest(case=case, path=path, command=command):
                    start = time.monotonic()
                    self.check_result(run(command, params))
                    self.assertLess(time.monotonic() - start, 1)
                    self.assertEqual(json.dumps(params), before)
        self.assertGreater(events.showCard.call_count, 0)
        for call in events.showCard.call_args_list:
            card = self.strict(call.args[0])
            self.assertEqual(card_components.normalize(card), card)
            for text_value in (v for v in card.values() if isinstance(v, str)):
                self.assertTrue(text_value.isprintable() and text_value.strip())
                self.assertFalse(any("\ud800" <= c <= "\udfff" for c in text_value))

    def test_worst_case_text_in_every_argument_is_checked_quickly(self):
        events = self.events()
        phone = companion_link.PhoneStatus(events)
        for slow in (("-----begin " * 91)[:1000], ("-----BEGIN a\n" * 77)[:1000], "sk-" * 333, "🙂" * 1000,
                     ("é" * 500), ("a" * 9 + " ") * 100):
            cases = [("cards.show", {"text": slow}), ("cards.show", {"component": slow, "text": "Hi"}),
                     ("cards.show", {"component": "note", "body": slow}),
                     ("cards.show", {"text": "Hi", **{f"k{i}": [slow] * 24 for i in range(31)}}),
                     ("journal.add", {"title": "Bus", "body": slow}), ("reminders.add", {"title": slow, "in_min": 5})]
            for command, params in cases:
                with self.subTest(command=command, slow=slow[:12]):
                    start = time.monotonic()
                    self.check_result(phone.run(command, params))
                    self.check_result(companion_link._run(events, command, params))
                    self.assertLess(time.monotonic() - start, 1)

    def test_a_dropped_link_while_commands_run_never_hangs(self):
        events, sent, release = self.events(), [], threading.Event()
        events.addReminder.side_effect = lambda _: release.wait(5) and True
        events.health.side_effect = RuntimeError("kotlin")
        before = threading.active_count()

        async def run():
            session, tasks = self.link_session(events, sent, failing_send=True), []
            for number, command, params in ((1, "reminders.add", {"title": "Walk", "in_min": 5}),
                                            (2, "device.health", {}), (3, "cards.show", {"text": "Stretch"})):
                session._handle({"method": "link.invoke", "id": str(number), "command": command, "params": params})
                tasks += session._tasks - set(tasks)
            await asyncio.sleep(0.1)
            release.set()   # the slow one finishes after the link went
            return await asyncio.wait_for(asyncio.gather(*tasks, return_exceptions=True), 5)

        start = time.monotonic()
        results = asyncio.run(run())
        self.assertLess(time.monotonic() - start, 5)
        # Each answer fails only on the dropped link, as a connection error, never as a crash in Python's code.
        self.assertEqual(len(results), 3)
        self.assertTrue(all(isinstance(r, ConnectionError) for r in results))
        self.assertEqual(sent, [])
        events.addReminder.assert_called_once()
        self.wait_threads(before)

    @staticmethod
    def wait_threads(count, timeout=5):
        deadline = time.monotonic() + timeout
        while threading.active_count() > count and time.monotonic() < deadline:
            time.sleep(0.01)

    # Health and ring (pyhealth)

    RING_REFUSED = {"ok": False, "error": "call.ring takes no parameters"}
    ODD_PARAMS = [{"x": 1}, {"": None}, {"answer": True}, {"loud": "🙂" * 10_000}, {"x" * 100_000: 1},
                  {"\ud800": "\ud800"}, {"‮": "a\x00b"}, {"বাংলা": "कॉन्टाई"}, {"status": "ringing"},
                  {"deep": [[[[[[[[[[[]]]]]]]]]]]}, {"n": float("nan")}, {"n": 2 ** 200},
                  {f"k{i}": "v" * 1000 for i in range(200)}]

    def settle(self, session):
        async def go():
            for _ in range(200):
                if not session._tasks:
                    return
                await asyncio.gather(*session._tasks, return_exceptions=True)
        return go()

    def test_ring_titles_and_bodies_never_reach_the_display(self):
        events, sent = self.events(), []
        events.ring.return_value = True
        unusual = "\0\r\n\t\u001b\u0085\u2028\u2029\u202e\u2069e\u0301👩🏽‍💻বাংলা"
        cases = [{"title": "x" * 200_000}, {"body": unusual * 10_000},
                 {"title": unusual, "body": "\ud800x\udfff"}, {"title": "", "body": ""}]

        async def go():
            session = self.link_session(events, sent)
            for n, params in enumerate(cases + [{}]):
                session._handle({"method": "link.invoke", "id": str(n), "command": "call.ring",
                                 "params": json.loads(json.dumps(params))})
            await self.settle(session)

        asyncio.run(asyncio.wait_for(go(), 10))
        self.assertEqual(len(sent), len(cases) + 1)
        answers = {m["id"]: {k: v for k, v in m.items() if k not in ("method", "id")} for m in sent}
        for n in range(len(cases)):
            self.assertEqual(answers[str(n)], self.RING_REFUSED)
        self.assertEqual(answers[str(len(cases))], {"ok": True, "payload": {"status": "ringing"}})
        events.ring.assert_called_once_with()

    def test_ring_with_any_arguments_is_refused_before_kotlin(self):
        events = self.events()
        phone = companion_link.PhoneStatus(events)
        for params in self.ODD_PARAMS:
            with self.subTest(params=repr(params)[:40]):
                start = time.monotonic()
                result = phone.run("call.ring", json.loads(json.dumps(params)))
                self.assertLess(time.monotonic() - start, 1)
                self.assertEqual(result, self.RING_REFUSED)
                self.check_result(result)
        events.ring.assert_not_called()

    def test_health_with_odd_arguments_never_crashes_or_echoes(self):
        # Whether extra arguments are refused is shivvy's call; this only pins that they are handled safely.
        events = self.events()
        phone = companion_link.PhoneStatus(events)
        for params in self.ODD_PARAMS:
            with self.subTest(params=repr(params)[:40]):
                start = time.monotonic()
                result = phone.run("device.health", json.loads(json.dumps(params)))
                self.assertLess(time.monotonic() - start, 1)
                self.check_result(result)
                if result["ok"]:
                    self.assertEqual(result["payload"], {"battery_percent": 46, "charging": True})

    def test_odd_health_and_ring_answers_from_kotlin_are_contained_by_the_link(self):
        secret = "mgst_secret-from-kotlin"
        cases = [
            ("device.health", "health", RuntimeError(secret)),
            ("device.health", "health", "not json " + secret),
            ("device.health", "health", ""),
            ("device.health", "health", '{"battery_percent": 46'),
            ("device.health", "health", "\ud800"),
            ("device.health", "health", '"' + "x" * 200_000 + '"'),
            ("device.health", "health", "[" * 100_000 + "]" * 100_000),
            ("device.health", "health", None),
            ("call.ring", "ring", RuntimeError(secret)),
            ("call.ring", "ring", None),
        ]
        import io
        import logging
        stream, logger = io.StringIO(), logging.getLogger("musegadget")
        handler, level = logging.StreamHandler(stream), logger.level
        logger.addHandler(handler)
        logger.setLevel(logging.INFO)
        try:
            for command, method, answer in cases:
                with self.subTest(command=command, answer=repr(answer)[:30]):
                    events, sent = self.events(), []
                    target = getattr(events, method)
                    if isinstance(answer, BaseException):
                        target.side_effect = answer
                    else:
                        target.return_value = answer

                    async def go():
                        session = self.link_session(events, sent)
                        session._handle({"method": "link.invoke", "id": "1", "command": command, "params": {}})
                        await self.settle(session)

                    start = time.monotonic()
                    asyncio.run(asyncio.wait_for(go(), 10))
                    self.assertLess(time.monotonic() - start, 5)
                    self.assertEqual(len(sent), 1)   # answered once, never dropped
                    self.check_result({k: v for k, v in sent[0].items() if k not in ("method", "id")})
                    self.assertNotIn(secret, json.dumps(sent[0]))
        finally:
            logger.removeHandler(handler)
            logger.setLevel(level)
        logged = stream.getvalue()
        self.assertIn("failed (RuntimeError)", logged)   # the log is live: class names only reach it
        self.assertNotIn(secret, logged)
        self.assertNotIn("not json", logged)

    def test_rapid_repeated_health_and_ring_through_the_link(self):
        events, sent = self.events(), []
        events.ring.side_effect = [True] + [False] * 299
        before = threading.active_count()

        async def go():
            session = self.link_session(events, sent)
            for n in range(300):
                command = "call.ring" if n % 2 else "device.health"
                params = {} if n % 3 else ({"x": n} if n % 2 else {})
                session._handle({"method": "link.invoke", "id": str(n), "command": command, "params": params})
            await self.settle(session)

        start = time.monotonic()
        asyncio.run(asyncio.wait_for(go(), 20))
        self.assertLess(time.monotonic() - start, 20)
        answers = {m["id"]: m for m in sent}
        self.assertEqual(len(sent), 300)
        self.assertEqual(set(answers), {str(n) for n in range(300)})
        rings = [n for n in range(300) if n % 2 and n % 3]
        refused = [n for n in range(300) if n % 2 and not n % 3]
        for n in refused:
            self.assertEqual({k: answers[str(n)][k] for k in ("ok", "error")}, self.RING_REFUSED)
        statuses = [answers[str(n)]["payload"]["status"] for n in rings]
        self.assertEqual(statuses.count("ringing"), 1)   # only Kotlin decides; later ones see busy
        self.assertEqual(events.ring.call_count, len(rings))
        for n in range(0, 300, 2):
            self.assertTrue(answers[str(n)]["ok"])
        self.wait_threads(before)

    def test_a_ring_blocked_in_kotlin_holds_only_its_slot_and_then_everything_is_answered(self):
        events, sent, release = self.events(), [], threading.Event()
        events.ring.side_effect = lambda: release.wait(5)

        async def go():
            session = self.link_session(events, sent)
            for n in range(link_client.MAX_CONCURRENT_INVOKES * 3):
                session._handle({"method": "link.invoke", "id": f"r{n}", "command": "call.ring", "params": {}})
            await asyncio.sleep(0.2)
            stuck = len(sent)
            release.set()
            await self.settle(session)
            return stuck

        start = time.monotonic()
        stuck = asyncio.run(asyncio.wait_for(go(), 15))
        self.assertLess(time.monotonic() - start, 10)
        self.assertEqual(stuck, 0)
        self.assertEqual(len(sent), link_client.MAX_CONCURRENT_INVOKES * 3)
        self.assertTrue(all(m["ok"] and m["payload"]["status"] == "ringing" for m in sent))

    # Ring and health payloads (pyringval)

    HEALTH_KEYS = ["charging", "battery_percent", "Charging", "battery_percent ", "charging\x00", "\ud800", "",
                   "বাংলা", "🙂" * 50, "x" * 10_000, "status", "payload"]
    HEALTH_VALUES = [True, False, None, 0, 46, 100, 101, -1, -0.0, 46.0, 0.5, "46", "true", "", [], {}, [46],
                     {"charging": True}, 2 ** 200, 1e308, "🙂" * 10_000, "\ud800"]

    def assert_health_answer(self, result):
        self.check_result(result)
        if result["ok"]:
            payload = result["payload"]
            self.assertEqual(set(result), {"ok", "payload"})
            self.assertIs(type(payload["charging"]), bool)
            self.assertLessEqual(set(payload), {"charging", "battery_percent"})
            if "battery_percent" in payload:
                self.assertIs(type(payload["battery_percent"]), int)
                self.assertTrue(0 <= payload["battery_percent"] <= 100)
            self.assertLess(len(json.dumps(result)), 80)   # nothing from Kotlin rides along
        else:
            self.assertEqual(result, {"ok": False, "error": "device health unavailable"})

    def test_random_health_answers_from_kotlin_are_exact_or_unavailable(self):
        import random
        rng, events = random.Random(20261227), self.events()
        phone = companion_link.PhoneStatus(events)
        accepted = 0
        for case in range(3000):
            status = {rng.choice(self.HEALTH_KEYS): rng.choice(self.HEALTH_VALUES) for _ in range(rng.randrange(4))}
            if rng.random() < 0.5:
                status["charging"] = rng.choice([True, False])
            if rng.random() < 0.3:
                status["battery_percent"] = rng.choice(self.HEALTH_VALUES)
            raw = json.dumps(status, ensure_ascii=rng.random() < 0.5)
            if rng.random() < 0.1:
                raw = raw[:rng.randrange(len(raw) + 1)]   # cut short
            events.health.return_value = raw
            with self.subTest(case=case):
                result = phone.run("device.health", {})
                self.assert_health_answer(result)
                accepted += result["ok"]
        self.assertGreater(accepted, 100)   # the generator really reaches the good path

    def test_health_json_edge_cases_from_kotlin(self):
        events = self.events()
        phone = companion_link.PhoneStatus(events)
        good = {"charging": True, "battery_percent": 46}
        refused = [
            '{"charging": true, "battery_percent": 1' + "0" * 5000 + "}",   # past Python's int digit limit
            '{"charging": true, "battery_percent": 1e400}',
            '{"charging": true, "battery_percent": -1e-400}',
            '{"charging": true, "battery_percent": 46, "battery_percent": 101}',   # the last duplicate wins
            '{"charging": true, "charging": "yes"}',
            "﻿" + json.dumps(good),
            json.dumps(good) + " trailing",
            json.dumps(good) + json.dumps(good),
            '{"charging": true, "battery_percent": Infinity}',
            '{"charging": true, "\\ud800": 1}',
            '{"charging": true, "battery_percent": ' + "[" * 50_000 + "]" * 50_000 + "}",
            '{"charging": true, "battery_percent": 46, "note": "' + "🙂" * 100_000 + '"}',
            b'{"charging": true}',   # bytes from the bridge read as "b'...'"
        ]
        for raw in refused:
            with self.subTest(raw=repr(raw)[:40]):
                events.health.return_value = raw
                result = phone.run("device.health", {})
                self.assert_health_answer(result)
                self.assertFalse(result["ok"])
        accepted = {
            '{"charging": false, "battery_percent": 101, "battery_percent": 46}': {"charging": False, "battery_percent": 46},
            '{"\\u0063harging": true}': {"charging": True},
            '  {"battery_percent": -0, "charging": true}\n': {"charging": True, "battery_percent": 0},
        }
        for raw, payload in accepted.items():
            with self.subTest(raw=raw):
                events.health.return_value = raw
                self.assertEqual(phone.run("device.health", {}), {"ok": True, "payload": payload})

    def test_health_answer_whose_text_cannot_be_read_is_unavailable(self):
        class Unreadable:
            def __str__(self):
                raise UnicodeError("mgst_secret")
        events = self.events()
        events.health.return_value = Unreadable()
        result = companion_link.PhoneStatus(events).run("device.health", {})
        self.assertEqual(result, {"ok": False, "error": "device health unavailable"})

    def test_random_ring_and_health_params_through_the_link(self):
        import random
        rng, events, sent = random.Random(31), self.events(), []
        events.ring.return_value = False   # always busy, so every ring Kotlin sees is counted
        cases = []
        for n in range(400):
            command = rng.choice(["call.ring", "device.health"])
            params = self.params(rng)
            if rng.random() < 0.2:
                params = {}
            if rng.random() < 0.1:
                params = {rng.choice(self.HEALTH_KEYS): rng.choice(self.HEALTH_VALUES + [self.params(rng)])}
            cases.append((command, params))

        async def go():
            session = self.link_session(events, sent)
            for n, (command, params) in enumerate(cases):
                session._handle({"method": "link.invoke", "id": str(n), "command": command,
                                 "params": json.loads(json.dumps(params))})
            await self.settle(session)

        asyncio.run(asyncio.wait_for(go(), 30))
        answers = {m["id"]: m for m in sent}
        self.assertEqual(len(sent), len(cases))
        rings = 0
        for n, (command, params) in enumerate(cases):
            result = {k: v for k, v in answers[str(n)].items() if k not in ("method", "id")}
            with self.subTest(n=n, command=command):
                if command == "device.health":
                    self.assert_health_answer(result)
                    self.assertTrue(result["ok"])
                elif params:
                    self.assertEqual(result, self.RING_REFUSED)
                else:
                    rings += 1
                    self.assertEqual(result, {"ok": True, "payload": {"status": "busy"}})
        self.assertGreater(rings, 0)
        self.assertEqual(events.ring.call_count, rings)

    def test_params_that_are_not_an_object_reach_us_as_empty(self):
        # The SDK replaces non-object params with {} before we see them, so a ring with [1] or "x" rings.
        # Pinned here so a change in that SDK behaviour is noticed; who may ring is shivvy's call.
        events, sent = self.events(), []
        odd = [None, [], [1], "x", "", 0, 1, True, 1.5, [{"answer": True}], "🙂" * 50_000]

        async def go():
            session = self.link_session(events, sent)
            for n, params in enumerate(odd):
                for command in ("call.ring", "device.health"):
                    session._handle({"method": "link.invoke", "id": f"{command}{n}", "command": command,
                                     "params": params})
            session._handle({"method": "link.invoke", "id": "bare", "command": "call.ring"})
            await self.settle(session)

        asyncio.run(asyncio.wait_for(go(), 10))
        self.assertEqual(len(sent), 2 * len(odd) + 1)
        for message in sent:
            result = {k: v for k, v in message.items() if k not in ("method", "id")}
            self.check_result(result)
            self.assertTrue(result["ok"])
            self.assertLess(len(json.dumps(message)), 120)
        self.assertEqual(events.ring.call_count, len(odd) + 1)
        self.assertEqual(events.ring.call_args_list, [mock.call()] * (len(odd) + 1))

    def test_ring_payloads_never_log_their_contents(self):
        import io
        import logging
        marker = "mgst_ring_marker"
        stream, logger = io.StringIO(), logging.getLogger("musegadget")
        handler, level = logging.StreamHandler(stream), logger.level
        logger.addHandler(handler)
        logger.setLevel(logging.DEBUG)
        events, sent = self.events(), []
        try:
            async def go():
                session = self.link_session(events, sent)
                for n, params in enumerate([{marker: 1}, {"x": marker}, {"deep": [[{marker: marker}]]},
                                            {"🙂" * 1000: marker * 100}]):
                    for command in ("call.ring", "device.health"):
                        session._handle({"method": "link.invoke", "id": f"{command}{n}", "command": command,
                                         "params": params})
                await self.settle(session)
            asyncio.run(asyncio.wait_for(go(), 10))
        finally:
            logger.removeHandler(handler)
            logger.setLevel(level)
        self.assertEqual(len(sent), 8)
        self.assertIn("invoke call.ring", stream.getvalue())   # the log is live
        self.assertNotIn(marker, stream.getvalue())
        self.assertNotIn(marker, json.dumps(sent))

    def test_random_and_cut_short_bluetooth_writes_never_escape_to_kotlin(self):
        import random
        network.is_online = lambda *a, **k: True
        tls.client_context = lambda: None
        rng, radio, events = random.Random(1), FakeRadio(), Events()
        messages = [b'{"action":"get_device_info"}', b'{"action":"wifi_scan"}', b'{"action":"provision_v2","ssid":5}',
                    b'{"action":null}', b"{}", b"[]", b'{"action":"x"}' + b" " * 9000]
        with tempfile.TemporaryDirectory() as home:
            thread = threading.Thread(target=lambda: companion_link.pair(home, radio, events), daemon=True)
            thread.start()
            try:
                self.assertTrue(events.opened.wait(10))
                start = time.monotonic()
                for _ in range(3000):
                    roll = rng.random()
                    if roll < 0.4:
                        packet = rng.randbytes(rng.choice([0, 1, 2, 3, 4, 20, 163, 600]))
                    elif roll < 0.7:   # a chunk header with any index and total
                        packet = bytes([0xFE, rng.randrange(256), rng.randrange(256)]) + rng.randbytes(rng.randrange(40))
                    else:
                        message = rng.choice(messages)
                        packet = rng.choice(encode_chunks(message, 163 if len(message) > 4000 else rng.choice([20, 163])))
                        if rng.random() < 0.3:
                            packet = packet[:rng.randrange(len(packet) + 1)]
                    radio.on_write(bytearray(packet))   # runs on Kotlin's GATT thread: nothing may raise
                self.assertLess(time.monotonic() - start, 5)
            finally:
                companion_link.cancel_pairing()
                thread.join(10)
        self.assertFalse(thread.is_alive())
        self.assertIsNone(companion_link._pairing)

    def test_call_link_dropping_mid_command_ends_the_call(self):
        muse, gate = FakeMuse(stays=True), threading.Event()

        class Slow(CallEvents):
            def addReminder(self, data):
                gate.wait(5)
                return super().addReminder(data)

        events = Slow()

        def during(_):
            run = muse.options["run_command"]
            worker = threading.Thread(target=lambda: run("reminders.add", {"title": "Walk", "in_min": 5}, None))
            worker.start()
            time.sleep(0.05)
            companion_link.hang_up(7)   # the call ends while Kotlin is still saving
            time.sleep(0.1)
            gate.set()
            worker.join(5)
            self.assertFalse(worker.is_alive())

        start = time.monotonic()
        end, seen, _ = TalkTest.talk(self, muse, during=during, events=events)
        self.assertLess(time.monotonic() - start, 8)
        self.assertEqual(end, "ended")
        self.assertIn("reminder:Walk", seen)
        self.assertIsNone(companion_link._call)

class ShutdownTest(unittest.TestCase):
    """Stopping never waits on a Kotlin callback or network read still running in the loop's executor."""

    def test_disconnect_while_a_command_blocks_in_kotlin(self):
        from musegadget.service import Service

        gate, ran = threading.Event(), threading.Event()

        async def run(service):
            loop = asyncio.get_running_loop()
            # As LinkSession runs Muse's commands: on the loop's default executor.
            loop.run_in_executor(None, lambda: (ran.set(), gate.wait(10)))
            await asyncio.to_thread(ran.wait, 5)
            companion_link.disconnect()
            await asyncio.wait_for(service._stop.wait(), 5)

        try:
            with tempfile.TemporaryDirectory() as home, mock.patch.object(Service, "run", run), \
                    mock.patch.object(identity, "load_or_create"), mock.patch.object(config, "sdk_token", return_value=None):
                start = time.monotonic()
                self.assertEqual(companion_link.connect(home, "Companion", mock.Mock()), "stopped")
                self.assertLess(time.monotonic() - start, 3)
        finally:
            gate.set()
        self.assertIsNone(companion_link._connection)

    def test_relink_reconnects_with_what_the_phone_now_offers(self):
        # Muse.relink(): disconnect(), then Kotlin's loop connects again. A disconnect between the two links is
        # dropped, and the next link reads the journal switch afresh.
        from musegadget.service import Service

        seen, allowed = [], [False]

        async def run(service):
            seen.append((service.guide, "journal.add" in service.executor.specs()))
            companion_link.disconnect()
            await asyncio.wait_for(service._stop.wait(), 5)

        events = mock.Mock(wanted=lambda: True, journalAllowed=lambda: allowed[0])
        with tempfile.TemporaryDirectory() as home, mock.patch.object(Service, "run", run), \
                mock.patch.object(identity, "load_or_create"), mock.patch.object(config, "sdk_token", return_value=None):
            self.assertEqual(companion_link.connect(home, "Companion", events), "stopped")
            companion_link.disconnect()   # late: the link is already gone
            allowed[0] = True
            self.assertEqual(companion_link.connect(home, "Companion", events), "stopped")
        self.assertEqual(seen, [(companion_link.GUIDE, False), (companion_link.GUIDE + phone_journal.GUIDE, True)])
        self.assertIsNone(companion_link._connection)

    def talk(self, muse, events, fetch=lambda *_: ([{"vm_id": "vm", "vm_auth_token": "a", "is_default": True}], 200)):
        pairing, result = {"access_token": "t", "node_id": "node"}, []
        with tempfile.TemporaryDirectory() as home, \
                mock.patch.object(config, "pairing_state", lambda: (config.VALID, pairing)), \
                mock.patch.object(config, "pairing_owner", lambda _: "me"), \
                mock.patch.object(identity, "load_or_create", lambda: mock.Mock(paired_node_id=lambda _: "node")), \
                mock.patch.object(muse_api, "fetch_vms_with_status", fetch), \
                mock.patch.object(muse_api, "vm_session_id", lambda _: "vm"), \
                mock.patch.object(server_hosts, "noise_host", lambda _: "host"), \
                mock.patch.object(link_client, "LinkSession", muse):
            thread = threading.Thread(target=lambda: result.append(
                companion_link.talk(home, 7, FakeAudio(), events)), daemon=True)
            thread.start()
            yield
            start = time.monotonic()
            thread.join(10)
            self.assertFalse(thread.is_alive())
            self.assertLess(time.monotonic() - start, 3)
        self.assertEqual(result, ["ended"])
        self.assertIsNone(companion_link._call)

    def test_hang_up_while_looking_up_the_muse(self):
        gate, looking = threading.Event(), threading.Event()

        def fetch(*_):
            looking.set()
            gate.wait(10)
            return [], 200

        try:
            steps = self.talk(FakeMuse(stays=True), CallEvents(), fetch)
            next(steps)
            self.assertTrue(looking.wait(5))
            companion_link.hang_up(7)
            next(steps, None)
        finally:
            gate.set()

    def test_hang_up_while_a_muse_command_blocks_in_kotlin(self):
        gate, saving = threading.Event(), threading.Event()

        class Slow(CallEvents):
            def addReminder(self, data):
                saving.set()
                gate.wait(10)
                return super().addReminder(data)

        class Commanding(FakeMuse):
            async def run(self, stop):
                run = self.options["run_command"]
                asyncio.get_running_loop().run_in_executor(None, run, "reminders.add", {"title": "Walk", "in_min": 5}, None)
                await stop.wait()

        events = Slow()
        try:
            steps = self.talk(Commanding(stays=True), events)
            next(steps)
            self.assertTrue(saving.wait(5))
            companion_link.hang_up(7)
            next(steps, None)
        finally:
            gate.set()
        # Kotlin's save still finishes, on its own thread.
        deadline = time.monotonic() + 5
        while "reminder:Walk" not in events.seen and time.monotonic() < deadline:
            time.sleep(0.01)
        self.assertIn("reminder:Walk", events.seen)


class PairRaceTest(unittest.TestCase):
    """Cancel, timeout and retry around pair(): each ends promptly, closes the radio and leaves the next one alone."""

    def setUp(self):
        network.is_online = lambda *a, **k: True
        tls.client_context = lambda: None

    def tearDown(self):
        companion_link.cancel_pairing()
        companion_link._pairing = None

    def pair(self, radio, events, home, **patches):
        from musegadget import pair as sdk
        result = []
        with mock.patch.dict(sdk.pair.__kwdefaults__, patches):
            thread = threading.Thread(target=lambda: result.append(companion_link.pair(home, radio, events)), daemon=True)
            thread.start()
            thread.join(10)
        self.assertFalse(thread.is_alive())
        self.assertIsNone(companion_link._pairing)
        self.assertIsNone(companion_link._BleServer.stopped)
        return result

    def test_a_cancel_as_setup_opens_closes_it(self):
        # Kotlin's onOpen cancels again when the owner cancelled while setup was opening.
        class Cancels(Events):
            def onOpen(self, name):
                super().onOpen(name)
                companion_link.cancel_pairing()

        radio, events = FakeRadio(), Cancels()
        with tempfile.TemporaryDirectory() as home:
            self.assertEqual(self.pair(radio, events, home), ["window_closed"])
        self.assertTrue(events.opened.is_set())
        self.assertEqual(radio.closed, 1)

    def test_the_setup_window_ending_closes_setup_and_a_retry_opens_again(self):
        radio, events = FakeRadio(), Events()
        with tempfile.TemporaryDirectory() as home:
            started = time.monotonic()
            self.assertEqual(self.pair(radio, events, home, timeout_s=0.3), ["window_closed"])
            self.assertLess(time.monotonic() - started, 5)
            self.assertEqual(radio.closed, 1)

            # A cancel that arrives just after it timed out isn't kept for the retry.
            companion_link.cancel_pairing()

            class Cancels(Events):
                def onOpen(self, name):
                    super().onOpen(name)
                    threading.Timer(0.2, companion_link.cancel_pairing).start()

            again = Cancels()
            self.assertEqual(self.pair(radio, again, home), ["window_closed"])
            self.assertTrue(again.opened.is_set())
            self.assertEqual(radio.closed, 2)

    def test_a_radio_that_fails_to_open_is_closed_and_a_retry_still_opens(self):
        class Breaks(FakeRadio):
            def open(self, *args):
                raise RuntimeError("radio")

        broken, events = Breaks(), Events()
        with tempfile.TemporaryDirectory() as home:
            with self.assertRaises(RuntimeError):
                companion_link.pair(home, broken, events)   # Kotlin hears an error, by class name only
            self.assertEqual(broken.closed, 1)
            self.assertFalse(events.opened.is_set())
            self.assertIsNone(companion_link._pairing)
            self.assertIsNone(companion_link._BleServer.stopped)

            radio = FakeRadio()
            self.assertEqual(self.pair(radio, events, home, timeout_s=0.2), ["window_closed"])
            self.assertTrue(events.opened.is_set())
            self.assertEqual(radio.closed, 1)

    def test_bluetooth_off_then_on_retries_cleanly(self):
        radio = FakeRadio("off")
        with tempfile.TemporaryDirectory() as home:
            self.assertEqual(self.pair(radio, Events(), home), ["bluetooth:off"])
            radio.problem = None
            events = Events()
            self.assertEqual(self.pair(radio, events, home, timeout_s=0.2), ["window_closed"])
        self.assertTrue(events.opened.is_set())
        self.assertEqual(radio.closed, 2)

    def test_a_cancel_racing_completion_still_reports_paired(self):
        from musegadget import pair as sdk

        class Completes:   # the Muse app finished setup just as the owner cancelled
            def __init__(self, *, on_complete, **_):
                self.on_complete = on_complete

            def start(self):
                self.on_complete()
                companion_link.cancel_pairing()

            def stop(self):
                pass

            def on_write(self, packet):
                pass

            def on_disconnect(self):
                pass

        radio = FakeRadio()
        with tempfile.TemporaryDirectory() as home, mock.patch.object(sdk, "SetupController", Completes):
            self.assertEqual(self.pair(radio, Events(), home), ["paired"])
        self.assertEqual(radio.closed, 1)

    def test_late_radio_callbacks_after_setup_ended_never_raise(self):
        class Keeps(FakeRadio):
            def open(self, name, on_write, on_disconnect):
                self.gone = on_disconnect
                return super().open(name, on_write, on_disconnect)

        radio, events = Keeps(), Events()
        with tempfile.TemporaryDirectory() as home:
            self.assertEqual(self.pair(radio, events, home, timeout_s=0.2), ["window_closed"])
            sent = len(radio.sent)
            # Kotlin's GATT thread can still deliver a write or a disconnect after close.
            for packet in encode_chunks(b'{"action":"get_device_info"}', 163):
                radio.on_write(bytearray(packet))
            radio.gone()
            time.sleep(0.2)
        self.assertEqual(len(radio.sent), sent)   # nobody answers once setup has ended
        self.assertIsNone(companion_link._pairing)

    def test_a_trust_store_error_leaves_the_next_setup_alone(self):
        def untrusted():
            raise tls.TrustStoreError("store")

        radio = FakeRadio()
        with tempfile.TemporaryDirectory() as home:
            tls.client_context = untrusted
            with self.assertRaises(tls.TrustStoreError):
                companion_link.pair(home, radio, Events())
            self.assertFalse(hasattr(radio, "name"))
            self.assertIsNone(companion_link._pairing)
            self.assertIsNone(companion_link._BleServer.stopped)
            tls.client_context = lambda: None
            events = Events()
            self.assertEqual(self.pair(radio, events, home, timeout_s=0.2), ["window_closed"])
        self.assertTrue(events.opened.is_set())

    def test_cancel_with_nothing_open_is_harmless(self):
        for _ in range(3):
            companion_link.cancel_pairing()
        self.assertIsNone(companion_link._pairing)

    def test_many_quick_cancels_and_retries_never_hang(self):
        radio = FakeRadio()
        with tempfile.TemporaryDirectory() as home:
            for attempt in range(5):
                class Cancels(Events):
                    def onOpen(self, name):
                        super().onOpen(name)
                        for _ in range(attempt + 1):
                            companion_link.cancel_pairing()

                self.assertEqual(self.pair(radio, Cancels(), home), ["window_closed"])
        self.assertEqual(radio.closed, 5)


class GuideBudgetTest(unittest.TestCase):
    """device.guide size across every toggle, unicode widths, and trimming right at the limits (pyguide2)."""

    # Everything Kotlin's journalAllowed() might hand back, or do, through the bridge.
    ANSWERS = [True, False, None, 1, 0, "true", "True", object(), RuntimeError("bridge"), AttributeError("gone")]

    def events(self, allowed):
        events = mock.Mock(spec=["showCard", "clearCard", "addReminder", "ring", "health", "journalAllowed",
                                 "addJournal"])
        if isinstance(allowed, BaseException):
            events.journalAllowed.side_effect = allowed
        else:
            events.journalAllowed.return_value = allowed
        return events

    def test_every_toggle_combination_gives_one_of_two_guides_that_fit_everywhere(self):
        from musegadget import device_guide, service
        off, on = companion_link.GUIDE, companion_link.GUIDE + phone_journal.GUIDE
        for allowed in self.ANSWERS:
            with self.subTest(allowed=repr(allowed)):
                events = self.events(allowed)
                guide = companion_link.guide(events)
                self.assertEqual(guide, on if allowed is True else off)
                # The budget is UTF-8 bytes, so measure it that way, not in characters.
                self.assertLessEqual(len(guide.encode("utf-8")), device_guide.MAX_BYTES)
                self.assertEqual(device_guide.check(guide), guide)
                # Both places the SDK checks it accept it: the service connect() builds, and the registration.
                service.Service(identity=mock.Mock(), executor=companion_link.PhoneStatus(events), guide=guide,
                                model_id="sh1vvy-companion", model_name="Companion")
                phone = companion_link.PhoneStatus(events)
                device = link_client.DeviceDescription("node", "Companion", "1", phone.specs(), guide=guide,
                                                       model_id="sh1vvy-companion", model_name="Companion")
                link_client.encode_message({"params": device.register_params()})
                # What Muse reads back is exactly what was registered, through the JSON the link sends.
                sent = link_client.encode_message({"payload": device_guide.payload(guide)})
                self.assertEqual(json.loads(sent[4:])["payload"]["guide"], guide)
                self.assertNotIn("\\ud8", sent[4:].decode("ascii").lower())

    def test_guide_toggle_surface_and_fragment_inventory(self):
        import ast
        # Any new GUIDE constant in app/src/main/python must be added to the toggle combination budget check.
        python_dir = ROOT / "app/src/main/python"
        guide_modules = set()
        for path in sorted(python_dir.glob("*.py")):
            tree = ast.parse(path.read_text(encoding="utf-8"), filename=str(path))
            for node in tree.body:
                targets = node.targets if isinstance(node, ast.Assign) else ([node.target] if isinstance(node, ast.AnnAssign) else [])
                if any(isinstance(t, ast.Name) and t.id == "GUIDE" for t in targets):
                    guide_modules.add(path.stem)
        self.assertEqual(guide_modules, {"companion_link", "phone_reminders", "phone_journal"})

        # Only journalAllowed is queried across the Kotlin/Python bridge when building the guide.
        for allowed in (False, True):
            with self.subTest(allowed=allowed):
                events = self.events(allowed)
                companion_link.guide(events)
                self.assertEqual([call[0] for call in events.mock_calls], ["journalAllowed"])
        # Missing attribute also falls back cleanly to the base guide.
        self.assertEqual(companion_link.guide(object()), companion_link.GUIDE)

        # Every known fragment is accounted for, and toggling journal adds exactly phone_journal.GUIDE bytes.
        off = companion_link.guide(self.events(False))
        on = companion_link.guide(self.events(True))
        self.assertIn(card_components.EXAMPLES, off)
        self.assertIn(phone_reminders.GUIDE, off)
        self.assertNotIn(phone_journal.GUIDE, off)
        self.assertIn(phone_journal.GUIDE, on)
        self.assertEqual(len(on.encode("utf-8")) - len(off.encode("utf-8")),
                         len(phone_journal.GUIDE.encode("utf-8")))

    def test_guide_headroom_wire_budget_and_utf8_ceiling(self):
        from musegadget import device_guide, service

        for allowed in (False, True):
            with self.subTest(journal_allowed=allowed):
                events = self.events(allowed)
                guide = companion_link.guide(events)
                utf8_bytes = len(guide.encode("utf-8"))
                self.assertGreater(utf8_bytes, 0)
                self.assertLess(utf8_bytes, device_guide.MAX_BYTES)

                # Full Service.describe() -> LinkSession device.guide path matches connect().
                svc = service.Service(
                    identity=mock.Mock(node_id="0" * 36),
                    executor=companion_link.PhoneStatus(events),
                    display_name="Companion",
                    model_id="sh1vvy-companion",
                    model_name="Companion",
                    guide=guide,
                )
                desc = svc.describe()
                reg_params = desc.register_params()
                self.assertIn(device_guide.COMMAND, reg_params["commands_v2"])
                self.assertEqual("journal.add" in reg_params["commands_v2"], allowed)
                reg_frame = link_client.encode_message(desc.register_message("0" * 36))
                self.assertLessEqual(len(reg_frame), link_client.MAX_CONTROL_MESSAGE_BYTES)

                sent = []
                session = link_client.LinkSession(
                    noise_host="host", vm_id="vm", vm_auth_token="a",
                    run_command=companion_link.PhoneStatus(events).run, device=desc,
                )

                async def send(message):
                    frame = link_client.encode_message(message)
                    self.assertLessEqual(len(frame), link_client.MAX_CONTROL_MESSAGE_BYTES)
                    sent.append(message)

                session.send = send

                async def ask_guide():
                    session._handle({"method": "link.invoke", "id": "g1", "command": "device.guide", "params": {}})
                    if session._tasks:
                        await asyncio.gather(*session._tasks)

                asyncio.run(asyncio.wait_for(ask_guide(), 5))
                self.assertEqual(sent, [{"method": "link.result", "id": "g1", "ok": True,
                                         "payload": device_guide.payload(guide)}])

        # Pin the exact UTF-8 byte ceiling (not character count) on the widest combination.
        widest = companion_link.guide(self.events(True))
        headroom = device_guide.MAX_BYTES - len(widest.encode("utf-8"))
        self.assertGreater(headroom, 0)
        at_limit = widest + ("a" * headroom)
        self.assertEqual(len(at_limit.encode("utf-8")), device_guide.MAX_BYTES)
        self.assertEqual(device_guide.check(at_limit), at_limit)
        link_client.DeviceDescription("node", "Companion", "1", companion_link.PhoneStatus(self.events(True)).specs(),
                                      model_id="sh1vvy-companion", model_name="Companion", guide=at_limit)

        over_ascii = at_limit + "a"
        # Replace two trailing ASCII bytes with a 3-byte UTF-8 char: len(chars) <= MAX_BYTES, bytes == MAX_BYTES + 1.
        over_utf8 = at_limit[:-2] + "’"
        self.assertLessEqual(len(over_utf8), device_guide.MAX_BYTES)
        self.assertEqual(len(over_utf8.encode("utf-8")), device_guide.MAX_BYTES + 1)
        for too_big in (over_ascii, over_utf8):
            with self.assertRaises(ValueError):
                device_guide.check(too_big)
            with self.assertRaises(ValueError):
                link_client.DeviceDescription("node", "Companion", "1",
                                              companion_link.PhoneStatus(self.events(True)).specs(),
                                              model_id="sh1vvy-companion", model_name="Companion", guide=too_big)

    def test_guide_pieces_join_cleanly_and_have_no_hidden_width(self):
        import unicodedata
        for guide in (companion_link.GUIDE, companion_link.GUIDE + phone_journal.GUIDE):
            with self.subTest(journal=guide != companion_link.GUIDE):
                guide.encode("utf-8")   # no lone surrogates
                self.assertTrue(guide.endswith("\n"))
                self.assertNotIn("\n\n\n", guide)
                for n, line in enumerate(guide.splitlines()):
                    self.assertEqual(line, line.rstrip(), n)
                    for c in line:
                        # Nothing zero-width, combining, double-width or unprintable that would make a
                        # line's bytes, characters and look disagree.
                        self.assertTrue(c.isprintable(), (n, hex(ord(c))))
                        self.assertNotIn(unicodedata.category(c), ("Mn", "Me", "Cf"), (n, hex(ord(c))))
                        self.assertNotIn(unicodedata.east_asian_width(c), ("W", "F"), (n, hex(ord(c))))
                        self.assertLessEqual(ord(c), 0xFFFF, n)

    def test_trimming_at_and_around_each_limit_never_overflows_or_breaks_text(self):
        # One-, two-, three- and four-byte characters, a decomposed accent, wide CJK, astral emoji, a flag
        # (two code points) and Bengali with its vowel sign, so code points, UTF-8 bytes and UTF-16 units differ.
        units = ["a", "é", "e\u0301", "漢", "🙂", "🇮🇳", "বা", "কন্টাই", "ﬃ", "- ", "a ", ", ", "-  "]
        for limit in (40, 80, 160):
            clean = card_components._text(limit)
            for unit in units:
                for size in sorted({limit - 2, limit - 1, limit, limit + 1, limit + 2, 2 * limit,
                                    card_components.MAX_RAW_TEXT}):
                    for pad in ("", " ", "  "):
                        raw = (pad + (unit * size)[:size].strip() + pad) or "a"
                        if len(raw) > card_components.MAX_RAW_TEXT or not raw.strip():
                            continue
                        with self.subTest(limit=limit, unit=unit, size=size, pad=len(pad)):
                            out = clean(raw)
                            self.assertIsInstance(out, str)
                            self.assertTrue(0 < len(out) <= limit, len(out))
                            self.assertTrue(out.isprintable())
                            self.assertEqual(json.loads(json.dumps(out)), out)
                            out.encode("utf-8")
                            if len(raw) <= limit:
                                self.assertEqual(out, raw)
                            elif len(raw.strip()) <= limit:
                                self.assertEqual(out, raw.strip())
                            else:
                                self.assertTrue(out.endswith("…"))
                                self.assertTrue(raw.strip().startswith(out[:-1]))

    def test_cards_at_the_limits_reach_kotlin_within_them_on_both_paths(self):
        limits = {"title": 40, "text": 160, "detail": 80}
        bodies = ["x" * 160, "x" * 161, "🙂" * 161, "e\u0301" * 90, "漢字 " * 60, "word " * 199 + "word"]
        cards = []
        for body in bodies:
            title = body[:41]
            cards += [{"component": "generic", "title": title, "text": body},
                      {"component": "delivery", "title": title, "detail": body[:81]},
                      {"component": "notice_board", "heading": title, "message": body}]
        events = self.events(True)
        standby = companion_link.PhoneStatus(events).run
        in_call = lambda command, params: companion_link._run(events, command, params)
        for card in cards:
            for run in (standby, in_call):
                events.showCard.reset_mock()
                with self.subTest(component=card["component"], size=len(card.get("text", card.get("message", ""))),
                                  path="call" if run is in_call else "standby"):
                    self.assertIn(run("cards.show", json.loads(json.dumps(card))),
                                  (CardFuzzTest.OK, CardFuzzTest.TIPPED))
                    shown = json.loads(events.showCard.call_args.args[0])
                    for key, value in shown.items():
                        if key in limits:
                            self.assertLessEqual(len(value), limits[key], key)
                            self.assertTrue(value.isprintable(), key)

    def test_reminder_and_journal_titles_are_refused_not_trimmed_past_their_limit(self):
        # These are the owner's words, so over-long ones are refused whole rather than cut.
        events = self.events(True)
        run = companion_link.PhoneStatus(events).run
        for unit in ("a", "é", "🙂", "漢"):
            with self.subTest(unit=unit):
                events.addReminder.return_value = events.addJournal.return_value = True
                self.assertTrue(run("reminders.add", {"title": unit * 80, "in_min": 5})["ok"])
                self.assertTrue(run("journal.add", {"title": unit * 80})["ok"])
                self.assertFalse(run("reminders.add", {"title": unit * 81, "in_min": 5})["ok"])
                self.assertFalse(run("journal.add", {"title": unit * 81})["ok"])
                self.assertTrue(run("journal.add", {"title": "t", "body": unit * 1000})["ok"])
                self.assertFalse(run("journal.add", {"title": "t", "body": unit * 1001})["ok"])



class ReconnectTest(unittest.TestCase):
    """The link and a call under a failing or flapping network: every retry is spaced, every stop is prompt, and
    nothing a failure carries reaches the log."""

    VM = {"vm_id": "vm", "vm_name": "vm", "vm_auth_token": "a", "is_default": True}

    def setUp(self):
        network.is_online = lambda *a, **k: True
        tls.client_context = lambda: None

    def link(self, fetch, during, connect=None, refresh=None, events=None, **constants):
        """connect() over the SDK's real retry loop and, with connect, its real LinkSession on a fake socket.
        Returns how it ended, every retry delay chosen, and when each VM lookup started."""
        from musegadget import service as sdk_service
        pairing = {"access_token": "t", "api_url_v2": ""}
        delays, lookups, result = [], [], []
        next_delay = sdk_service.Backoff.next_delay

        def record(backoff):
            delays.append(next_delay(backoff))
            return delays[-1]

        def lookup(*args):
            lookups.append(time.monotonic())
            return fetch(*args)

        async def refreshed(_service, pairing, force=False):
            return pairing if refresh is None else refresh(pairing, force)

        if events is None:
            events = mock.Mock()
            events.wanted.return_value = True
            events.journalAllowed.return_value = False
        patches = [
            mock.patch.object(sdk_service.Service, "_maybe_refresh", refreshed),
            mock.patch.object(sdk_service.Service, "_warn_if_sdk_token_changed", lambda *_: None),
            mock.patch.object(sdk_service.Service, "_start_wake", lambda *_: None),
            mock.patch.object(sdk_service.Backoff, "next_delay", record),
            mock.patch.object(config, "pairing_state", lambda: (config.VALID, pairing)),
            mock.patch.object(config, "pairing_problem", lambda _: None),
            mock.patch.object(config, "pairing_is", lambda _: True),
            mock.patch.object(config, "pairing_owner", lambda _: "me"),
            mock.patch.object(config, "sdk_token", return_value=None),
            mock.patch.object(identity, "load_or_create"),
            mock.patch.object(muse_api, "fetch_vms_with_status", lookup),
            mock.patch.object(companion_link, "_pairing_stamp", lambda _: ("stable",)),
        ] + [mock.patch.object(sdk_service, name, value) for name, value in constants.items()]
        if connect is not None:
            real = link_client.LinkSession
            patches.append(mock.patch.object(sdk_service, "LinkSession",
                                             lambda **options: real(connect=connect, **options)))
        with tempfile.TemporaryDirectory() as home, contextlib.ExitStack() as stack:
            for patch in patches:
                stack.enter_context(patch)
            stack.enter_context(mock.patch.object(config, "DEFAULT_STATE_DIR", pathlib.Path(home) / "musegadget"))
            thread = threading.Thread(target=lambda: result.append(
                self.outcome(lambda: companion_link.connect(home, "Companion", events))), daemon=True)
            thread.start()
            try:
                during(lookups)
            finally:
                thread.join(10)
            self.assertFalse(thread.is_alive())
        self.assertIsNone(companion_link._connection)
        return result[0], delays, lookups

    @staticmethod
    def outcome(run):
        try:
            return run()
        except Exception as exc:  # what Kotlin's runCatching would get
            return exc

    wait_until = staticmethod(ResilienceTest.wait_until)

    def stop_after(self, count):
        def during(lookups):
            self.wait_until(lambda: len(lookups) >= count or (lookups and companion_link._connection is None),
                            timeout=10)
            companion_link.disconnect()
        return during

    @staticmethod
    def spacing(lookups):
        return [b - a for a, b in zip(lookups, lookups[1:])]

    # Repeated connect failures

    def test_a_vm_lookup_failing_every_time_backs_off_to_the_cap(self):
        for failed in (([], None), ([], 500), ([], 200)):   # no answer, an error, no VM leased
            end, delays, lookups = self.link(lambda *_: failed, self.stop_after(7),
                                             BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.04)
            self.assertEqual(end, "stopped")
            self.assertEqual(delays[:6], [0.01, 0.02, 0.04, 0.04, 0.04, 0.04])
            for gap, delay in zip(self.spacing(lookups), delays):
                self.assertGreaterEqual(gap, delay * 0.9)

    def test_a_token_rejected_every_time_never_spins(self):
        # The refresh keeps succeeding but the API keeps saying 401: one quick retry, then the auth floor each time.
        start = time.monotonic()
        end, delays, lookups = self.link(lambda *_: ([], 401), self.stop_after(6),
                                         BACKOFF_BASE_S=0.01, AUTH_BACKOFF_MIN_S=0.1)
        self.assertEqual(end, "stopped")
        self.assertTrue(delays and all(delay >= 0.1 for delay in delays))
        self.assertLessEqual(len(lookups), len(delays) + 2)
        self.assertGreaterEqual(time.monotonic() - start, 0.1 * (len(lookups) - 2) * 0.9)

    def test_a_refresh_failing_every_time_waits_between_tries(self):
        start = time.monotonic()
        refreshes = []

        def during(_):
            self.wait_until(lambda: len(refreshes) >= 4, timeout=10)
            companion_link.disconnect()

        end, _, lookups = self.link(lambda *_: ([], 200), during,
                                    refresh=lambda *_: refreshes.append(time.monotonic()), TOKEN_RETRY_S=0.05)
        self.assertEqual((end, lookups), ("stopped", []))
        for gap in self.spacing(refreshes):
            self.assertGreaterEqual(gap, 0.045)
        self.assertLess(time.monotonic() - start, 5)

    def test_a_lookup_that_raises_ends_the_link_for_kotlin_to_retry(self):
        def broken(*_):
            raise RuntimeError("token=secret")

        end, _, lookups = self.link(broken, lambda _: None)
        self.assertIsInstance(end, RuntimeError)   # Kotlin's own backoff takes over (Keep.kt afterLink)
        self.assertEqual(len(lookups), 1)

    def test_a_socket_failing_to_open_every_time_backs_off_and_says_connecting(self):
        opened = []

        async def refused(url, headers):
            opened.append(time.monotonic())
            raise ConnectionRefusedError("Bearer secret")

        events = mock.Mock()
        events.wanted.return_value = True
        events.journalAllowed.return_value = False
        end, delays, lookups = self.link(lambda *_: ([self.VM], 200), self.stop_after(6), connect=refused,
                                         events=events, BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.04)
        self.assertEqual(end, "stopped")
        self.assertGreaterEqual(len(opened), 5)
        self.assertEqual(delays[:5], [0.01, 0.02, 0.04, 0.04, 0.04])
        links = [c.args[0] for c in events.onLink.call_args_list]
        self.assertNotIn("connected", links)
        self.assertGreaterEqual(links.count("connecting"), 5)

    def test_unreachable_and_refused_upgrades_back_off_with_their_floors(self):
        for error, floor in ((link_client._VmUnreachable(503), 0.0), (link_client._UpgradeRejected(403), 0.08)):
            async def upgrade(url, headers, error=error):
                raise error

            end, delays, _ = self.link(lambda *_: ([self.VM], 200), self.stop_after(5), connect=upgrade,
                                       BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.04, AUTH_BACKOFF_MIN_S=0.08)
            self.assertEqual(end, "stopped")
            self.assertTrue(delays and all(delay >= floor and delay >= 0.01 for delay in delays))

    def test_a_socket_dropping_mid_handshake_every_time_backs_off(self):
        from websockets.exceptions import ConnectionClosedError

        class Drops:
            async def send(self, frame): pass
            async def close(self): pass

            async def recv(self, *args, **kwargs):
                raise ConnectionClosedError(None, None)

            def __aiter__(self): return self
            async def __anext__(self): raise ConnectionClosedError(None, None)

        async def opens(url, headers):
            return Drops()

        end, delays, _ = self.link(lambda *_: ([self.VM], 200), self.stop_after(5), connect=opens,
                                   BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.04)
        self.assertEqual(end, "stopped")
        self.assertEqual(delays[:4], [0.01, 0.02, 0.04, 0.04])

    def test_kotlin_link_callbacks_that_fail_never_stop_the_retries(self):
        from musegadget import service as sdk_service
        sessions = []

        async def session(service, vm, pairing):
            sessions.append(time.monotonic())
            fake = mock.Mock(registered=asyncio.Event())
            fake.registered.set()

            async def ends(stop):
                await asyncio.sleep(0.01)
                return sdk_service.Outcome.CLOSED
            fake.run = ends
            try:
                return await service.serve(fake, vm, asyncio.Event()), 0.0
            except Exception:   # as the SDK's _session does
                return sdk_service.Outcome.CLOSED, 0.0

        events = mock.Mock()
        events.wanted.return_value = True
        events.journalAllowed.return_value = False
        events.onLink.side_effect = RuntimeError("from Kotlin")
        with mock.patch.object(sdk_service.Service, "_session", session):
            end, delays, _ = self.link(lambda *_: ([self.VM], 200), self.stop_after(4), events=events,
                                       BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.04)
        self.assertEqual(end, "stopped")
        self.assertGreaterEqual(len(sessions), 3)
        self.assertEqual(delays[:3], [0.01, 0.02, 0.04])

    # Rapid reconnect storms

    def test_signal_storms_from_many_threads_end_promptly(self):
        from musegadget.link_client import Outcome
        storming = threading.Event()

        def storm():
            while not storming.is_set():
                companion_link.network_available()
                time.sleep(0)

        def during(sessions):
            self.wait_until(lambda: len(sessions) >= 2, timeout=10)
            threads = [threading.Thread(target=storm, daemon=True) for _ in range(6)]
            for thread in threads:
                thread.start()
            try:
                time.sleep(0.3)
                start = time.monotonic()
                for _ in range(20):
                    threading.Thread(target=companion_link.disconnect, daemon=True).start()
                self.wait_until(lambda: companion_link._connection is None, timeout=5)
                self.assertLess(time.monotonic() - start, 5)
            finally:
                storming.set()
                for thread in threads:
                    thread.join(5)

        end, _, sessions = ResilienceTest.run_link(self, [(Outcome.CLOSED, 0.0)] * 1000, during=during,
                                                   BACKOFF_BASE_S=0.01, BACKOFF_MAX_S=0.02)
        self.assertEqual(end, "stopped")
        # Signals after the link is gone go nowhere.
        companion_link.network_available()
        companion_link.disconnect()

    def test_many_quick_links_each_stop_whenever_the_stop_lands(self):
        # Muse's loop: wanted goes false, then disconnect(). Wherever that lands in a starting link, it stops it.
        from musegadget.service import Service
        import random
        rng = random.Random(7)
        started = []

        async def run(service):
            started.append(True)
            await asyncio.sleep(rng.random() * 0.01)
            await service._sleep(30)

        with tempfile.TemporaryDirectory() as home, mock.patch.object(Service, "run", run), \
                mock.patch.object(identity, "load_or_create"), mock.patch.object(config, "sdk_token", return_value=None):
            for attempt in range(25):
                wanted = threading.Event()
                wanted.set()
                events = mock.Mock(wanted=wanted.is_set, journalAllowed=lambda: False)
                result = []
                thread = threading.Thread(target=lambda: result.append(
                    companion_link.connect(home, "Companion", events)), daemon=True)
                thread.start()
                time.sleep(rng.random() * 0.02)
                wanted.clear()
                companion_link.disconnect()
                thread.join(5)
                self.assertFalse(thread.is_alive(), attempt)
                self.assertEqual(result, ["stopped"])
                self.assertIsNone(companion_link._connection)

    # Drop during a call

    def call(self, connect, during=None):
        real = link_client.LinkSession
        pairing, result = {"access_token": "t", "node_id": "node"}, []
        with tempfile.TemporaryDirectory() as home, \
                mock.patch.object(config, "pairing_state", lambda: (config.VALID, pairing)), \
                mock.patch.object(config, "pairing_owner", lambda _: "me"), \
                mock.patch.object(config, "pairing_is", lambda _: True), \
                mock.patch.object(identity, "load_or_create", lambda: mock.Mock(paired_node_id=lambda _: "node")), \
                mock.patch.object(muse_api, "fetch_vms_with_status", lambda *_: ([self.VM], 200)), \
                mock.patch.object(link_client, "LinkSession", lambda **options: real(connect=connect, **options)):
            start = time.monotonic()
            thread = threading.Thread(target=lambda: result.append(
                companion_link.talk(home, 7, FakeAudio(), CallEvents())), daemon=True)
            thread.start()
            if during:
                during()
            thread.join(10)
            self.assertFalse(thread.is_alive())
        self.assertIsNone(companion_link._call)
        return result[0], time.monotonic() - start

    def test_a_call_whose_link_never_opens_fails_at_once(self):
        async def refused(url, headers):
            raise ConnectionRefusedError("Bearer secret")

        async def unreachable(url, headers):
            raise link_client._VmUnreachable(503)

        for connect in (refused, unreachable):
            end, took = self.call(connect)
            self.assertEqual(end, "failed")
            self.assertLess(took, 5)   # not the 35 s transport wait

    def test_hanging_up_while_the_call_link_is_still_opening(self):
        opening = threading.Event()

        async def stalls(url, headers):
            opening.set()
            await asyncio.Event().wait()

        def during():
            self.assertTrue(opening.wait(5))
            companion_link.hang_up(7)

        end, took = self.call(stalls, during)
        self.assertEqual(end, "ended")
        self.assertLess(took, 5)

    def test_a_call_link_dropping_mid_handshake_fails_at_once(self):
        from websockets.exceptions import ConnectionClosedError

        class Drops:
            async def send(self, frame): pass
            async def close(self): pass
            async def recv(self, *args, **kwargs): raise ConnectionClosedError(None, None)
            def __aiter__(self): return self
            async def __anext__(self): raise ConnectionClosedError(None, None)

        async def opens(url, headers):
            return Drops()

        end, took = self.call(opens)
        self.assertEqual(end, "failed")
        self.assertLess(took, 5)

    # Drop during pairing

    def test_the_muse_app_dropping_mid_setup_again_and_again_never_escapes(self):
        from musegadget import pair as sdk

        class Flaps(FakeRadio):
            def open(self, name, on_write, on_disconnect):
                self.gone = on_disconnect
                return super().open(name, on_write, on_disconnect)

        class Drops(Events):
            def onOpen(self, name):
                super().onOpen(name)
                for _ in range(20):   # connect, ask, drop, over and over
                    for packet in encode_chunks(b'{"action":"get_device_info"}', 163):
                        radio.on_write(bytearray(packet))
                    radio.gone()

        radio, events = Flaps(), Drops()
        result = []
        with tempfile.TemporaryDirectory() as home, mock.patch.dict(sdk.pair.__kwdefaults__, {"timeout_s": 0.5}):
            thread = threading.Thread(target=lambda: result.append(
                self.outcome(lambda: companion_link.pair(home, radio, events))), daemon=True)
            thread.start()
            thread.join(10)
        self.assertFalse(thread.is_alive())
        self.assertEqual(result, ["window_closed"])
        self.assertEqual(radio.closed, 1)
        self.assertIsNone(companion_link._pairing)

    def test_going_offline_mid_setup_still_ends_with_the_window(self):
        from musegadget import pair as sdk
        online = [True]
        network.is_online = lambda *a, **k: online[0]

        class Offline(Events):
            def onOpen(self, name):
                super().onOpen(name)
                online[0] = False

        radio = FakeRadio()
        with tempfile.TemporaryDirectory() as home, mock.patch.dict(sdk.pair.__kwdefaults__, {"timeout_s": 0.3}):
            self.assertEqual(companion_link.pair(home, radio, Offline()), "window_closed")
            # Retrying while still offline never opens setup.
            self.assertEqual(companion_link.pair(home, radio, Events()), "offline")
        self.assertEqual(radio.closed, 1)

    # Clock jumps

    def test_wall_clock_jumps_during_backoff_and_a_call(self):
        skew = iter(t for _ in range(100000) for t in (0.0, 86400.0 * 365, -86400.0 * 365))
        real = time.time
        with mock.patch("time.time", lambda: real() + next(skew, 0.0)):
            end, delays, lookups = self.link(lambda *_: ([], None), self.stop_after(5),
                                             BACKOFF_BASE_S=0.02, BACKOFF_MAX_S=0.04)
            self.assertEqual(end, "stopped")
            for gap, delay in zip(self.spacing(lookups), delays):
                self.assertGreaterEqual(gap, delay * 0.9)
                self.assertLess(gap, 2)
            # A call still ends by itself after the quiet time, not sooner or never.
            with mock.patch.object(companion_link, "QUIET_S", 0.4):
                end, seen, _ = TalkTest.talk(self, FakeMuse(stays=True))
        self.assertEqual(end, "ended")
        self.assertIn("ready", seen)

    # Logs

    def test_failures_while_reconnecting_never_log_their_text(self):
        import logging
        stream = io.StringIO()
        handler = logging.StreamHandler(stream)
        root = logging.getLogger()
        root.addHandler(handler)
        try:
            async def refused(url, headers):
                raise ConnectionRefusedError("Bearer secret-token said hello")

            self.link(lambda *_: ([self.VM], 200), self.stop_after(3), connect=refused, BACKOFF_BASE_S=0.01)
            self.call(refused)
        finally:
            root.removeHandler(handler)
        text = stream.getvalue()
        for secret in ("secret", "Bearer", "hello"):
            self.assertNotIn(secret, text)


class CallPathFuzzTest(unittest.TestCase):
    """Round 3 (pycallval): the call path, fed malformed commands, odd hang-ups and quick start/stop sequences."""

    OUTCOMES = {"ended", "audio", "failed", "unpaired", "refused"}
    SECRET = "mgst_callval_secret"

    def setUp(self):
        pairing = {"access_token": "t", "node_id": "node"}
        who = mock.Mock(paired_node_id=lambda _: "node")
        vm = {"vm_id": "vm", "vm_auth_token": "a", "is_default": True}
        self.muse = FakeMuse(stays=True)
        stack = contextlib.ExitStack()
        self.addCleanup(stack.close)
        self.home = stack.enter_context(tempfile.TemporaryDirectory())
        for target, name, value in [
            (config, "pairing_state", lambda: (config.VALID, pairing)),
            (config, "pairing_owner", lambda _: "me"),
            (identity, "load_or_create", lambda: who),
            (muse_api, "fetch_vms_with_status", lambda *_: ([vm], 200)),
            (muse_api, "vm_session_id", lambda _: "vm"),
            (server_hosts, "noise_host", lambda _: "host"),
            (link_client, "LinkSession", self.muse),
        ]:
            stack.enter_context(mock.patch.object(target, name, value))
        self.addCleanup(self.assertIsNone, companion_link._call)

    def start(self, number, audio=None, events=None, wake=False):
        # One fake Muse for every call: its stream stays open only until it has been told goodbye once.
        self.muse.ended = 0
        audio, events, result = audio or FakeAudio(), events or CallEvents(), []
        thread = threading.Thread(target=lambda: result.append(
            companion_link.talk(self.home, number, audio, events, wake)), daemon=True)
        thread.start()
        return thread, result, audio, events

    def finish(self, thread, result, within=8):
        thread.join(within)
        self.assertFalse(thread.is_alive(), "the call never returned")
        self.assertEqual(len(result), 1)
        self.assertIn(result[0], self.OUTCOMES)
        return result[0]

    def wait_current(self, number, timeout=5):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            with companion_link._guard:
                if companion_link._call is not None and companion_link._call[0] == number:
                    return
            time.sleep(0.005)
        self.fail(f"call {number} never became current")

    def test_hang_up_with_wrong_numbers_never_raises_or_ends_the_call(self):
        thread, result, _, events = self.start(7)
        self.assertTrue(events.ready.wait(10))
        for odd in (None, "7", " 7", b"7", -7, 6, 8, 0, 2 ** 70, -(2 ** 70), [7], (7,), {7: 7}, {7},
                    float("nan"), float("inf"), "", "🙂" * 10_000, "x" * 1_000_000, object()):
            with self.subTest(odd=repr(odd)[:20]):
                companion_link.hang_up(odd)
        time.sleep(0.3)
        self.assertTrue(thread.is_alive())
        self.assertEqual(self.muse.ended, 0)
        companion_link.hang_up(7)
        self.assertEqual(self.finish(thread, result), "ended")
        self.assertEqual(self.muse.ended, 1)

    def test_hang_ups_with_no_call_or_after_it_are_harmless(self):
        for number in (7, None, -1, "x" * 10_000):
            companion_link.hang_up(number)
        thread, result, _, events = self.start(7)
        self.assertTrue(events.ready.wait(10))
        companion_link.hang_up(7)
        self.finish(thread, result)
        for _ in range(100):
            companion_link.hang_up(7)
        self.assertEqual(self.muse.ended, 1)

    def test_a_hang_up_storm_from_many_threads_ends_the_call_once(self):
        thread, result, _, events = self.start(7)
        self.assertTrue(events.ready.wait(10))
        go = threading.Barrier(24)

        def storm(n):
            go.wait(5)
            for _ in range(50):
                companion_link.hang_up(7 if n % 2 else n)

        stormers = [threading.Thread(target=storm, args=(n,), daemon=True) for n in range(24)]
        for s in stormers:
            s.start()
        for s in stormers:
            s.join(10)
            self.assertFalse(s.is_alive())
        self.assertEqual(self.finish(thread, result), "ended")
        self.assertEqual(self.muse.ended, 1)

    def test_rapid_start_stop_sequences_always_end_promptly(self):
        # Like Kotlin: one call at a time (a single call worker), each stopped from another thread by closing
        # its audio and then hanging up, at any moment, even before Python has started the call.
        import random
        rng = random.Random(20261227)
        before = threading.active_count()
        start = time.monotonic()
        for number in range(1, 41):
            how = rng.choice(["close_then_hang_up", "hang_up_only", "close_only", "hang_up_first", "early"])
            delay = rng.choice([0, 0, 0.001, 0.01, 0.05, 0.15, 0.3])
            audio = FakeAudio()
            if how == "early":
                audio.open = False   # hung up while Python was starting
                companion_link.hang_up(number)
            thread, result, _, _ = self.start(number, audio)

            def stop():
                if how == "hang_up_only":
                    # Kotlin closes the audio before it hangs up, so only that order may arrive before
                    # Python has the call; a bare hang-up is fuzzed once the call is current.
                    self.wait_current(number)
                time.sleep(delay)
                if how in ("close_then_hang_up", "close_only"):
                    audio.open = False
                if how in ("close_then_hang_up", "hang_up_only", "hang_up_first"):
                    companion_link.hang_up(number)
                if how == "hang_up_first":
                    audio.open = False

            stopper = threading.Thread(target=stop, daemon=True)
            stopper.start()
            with self.subTest(number=number, how=how, delay=delay):
                t0 = time.monotonic()
                self.finish(thread, result)
                self.assertLess(time.monotonic() - t0, 5)
                stopper.join(5)
                if how == "hang_up_only":
                    self.assertEqual(result[0], "ended")
                if how != "early":
                    self.assertLessEqual(self.muse.ended, 1)
                with companion_link._guard:
                    self.assertIsNone(companion_link._call)
        self.assertLess(time.monotonic() - start, 60)
        ProtocolFuzzTest.wait_threads(before)
        self.assertLessEqual(threading.active_count(), before + 2)

    def test_a_late_hang_up_never_ends_the_next_call(self):
        for number in range(1, 11):
            thread, result, _, events = self.start(number)
            self.assertTrue(events.ready.wait(10))
            companion_link.hang_up(number - 1)   # the previous call's hang-up, arriving late
            self.wait_current(number)
            time.sleep(0.05)
            self.assertTrue(thread.is_alive())
            companion_link.hang_up(number)
            self.assertEqual(self.finish(thread, result), "ended")
            self.assertEqual(self.muse.ended, 1)

    def test_malformed_commands_in_a_call_are_refused_without_echo_or_hang(self):
        import random
        rng = random.Random(7)
        commands = ProtocolFuzzTest.COMMANDS + ProtocolFuzzTest.LOOKALIKES
        thread, result, _, events = self.start(7)
        self.assertTrue(events.ready.wait(10))
        run = self.muse.options["run_command"]
        checker = ProtocolFuzzTest()
        t0 = time.monotonic()
        for case in range(1500):
            command = rng.choice(commands)
            params = ProtocolFuzzTest.params(rng)
            if rng.random() < 0.1:
                params = {"x" * 100_000: "🙂" * 50_000}
            if rng.random() < 0.05:
                params = rng.choice([None, [], "x", 0, True, [params]])   # not an object at all
            timeout = rng.choice([None, 0, -1, 1, 2 ** 63, "5", 1.5, float("nan")])
            with self.subTest(case=case, command=repr(command)[:20]):
                answer = run(command, params, timeout)
                checker.check_result(answer)
                if command in ("call.ring", "device.health", "device.guide"):
                    self.assertFalse(answer["ok"])
                self.assertNotIn("🙂" * 50, json.dumps(answer, ensure_ascii=False))
        self.assertLess(time.monotonic() - t0, 30)
        self.assertTrue(thread.is_alive())   # the call goes on
        companion_link.hang_up(7)
        self.assertEqual(self.finish(thread, result), "ended")

    def test_in_call_commands_after_kotlin_moved_on_are_refused_quietly(self):
        # Kotlin's Talk refuses with check() once the call is no longer current; that refusal carries text.
        secret = self.SECRET

        class Gone(CallEvents):
            def showCard(self, data): raise RuntimeError(secret)
            def clearCard(self): raise RuntimeError(secret)
            def addReminder(self, data): raise RuntimeError(secret)
            def journalAllowed(self): return True
            def addJournal(self, data): raise RuntimeError(secret)

        stream, root = io.StringIO(), __import__("logging").getLogger()
        handler = __import__("logging").StreamHandler(stream)
        root.addHandler(handler)
        try:
            thread, result, _, events = self.start(7, events=Gone())
            self.assertTrue(events.ready.wait(10))
            run = self.muse.options["run_command"]
            for command, params in [("cards.show", {"component": "alarm", "at": "06:30"}), ("cards.clear", {}),
                                    ("reminders.add", {"title": "Walk", "in_min": 5}),
                                    ("journal.add", {"title": "Printer jammed"})]:
                with self.subTest(command=command):
                    answer = run(command, params, None)
                    self.assertFalse(answer["ok"])
                    self.assertNotIn(secret, json.dumps(answer))
            companion_link.hang_up(7)
            self.assertEqual(self.finish(thread, result), "ended")
        finally:
            root.removeHandler(handler)
        self.assertNotIn(secret, stream.getvalue())

    def test_failing_kotlin_call_signals_never_hang_the_call(self):
        secret = self.SECRET
        voice = struct.pack("<960h", *([4000, -4000] * 480))
        self.muse.script = [
            {"type": "hatch.voice.turn_started", "submission_message_id": "m1", "item_id": "i1"},
            {"type": "response.created", "response": {"id": "r1"}},
            {"type": "response.output_audio.delta", "response_id": "r1", "delta": base64.b64encode(voice).decode()},
            {"type": "response.done", "response": {"id": "r1", "status": "completed"}},
        ]

        class Failing(CallEvents):
            def onReady(self):
                self.ready.set()
                raise RuntimeError(secret)
            def onThinking(self, now): raise RuntimeError(secret)

        import logging
        stream, root = io.StringIO(), logging.getLogger()
        handler = logging.StreamHandler(stream)
        root.addHandler(handler)
        try:
            # Kotlin's change {} cannot throw today; if it ever did, onThinking failing inside the SDK's event
            # callback ends the call as failed. Pinned so it is noticed, and so it never hangs.
            for _ in range(3):
                thread, result, _, events = self.start(7, events=Failing())
                self.assertTrue(events.ready.wait(10))
                time.sleep(0.4)   # past the scripted turn
                companion_link.hang_up(7)
                self.assertEqual(self.finish(thread, result), "failed")
            # onReady runs in a task of its own: failing there leaves the call going until it is hung up.
            Failing.onThinking = CallEvents.onThinking
            for _ in range(3):
                thread, result, _, events = self.start(7, events=Failing())
                self.assertTrue(events.ready.wait(10))
                time.sleep(0.4)
                self.assertTrue(thread.is_alive())
                companion_link.hang_up(7)
                self.assertEqual(self.finish(thread, result), "ended")
                self.assertEqual(self.muse.ended, 1)
        finally:
            root.removeHandler(handler)
        self.assertNotIn(secret, stream.getvalue())

    def test_odd_audio_answers_from_kotlin_end_the_call_without_hanging(self):
        # CallAudio's numbers cross the bridge; a wrong one must fail the call, never wedge it.
        cases = {
            "queueBytes": [None, "x", float("nan"), []],
            "outputLatency": [None, "x", []],
            "inputLatency": [None, "x", []],
            "queuedBytes": [None, "x", float("nan")],
            "flush": [None, "x", float("nan")],
        }
        for method, values in cases.items():
            for value in values:
                with self.subTest(method=method, value=repr(value)):
                    audio = FakeAudio()
                    setattr(audio, method, lambda value=value: value)
                    thread, result, _, _ = self.start(7, audio)
                    time.sleep(0.2)
                    audio.open = False
                    companion_link.hang_up(7)
                    self.finish(thread, result)
        for method in ("read", "write", "isOpen", "clearCapture"):
            with self.subTest(method=method):
                audio = FakeAudio()

                def broken(*_):
                    raise RuntimeError(self.SECRET)
                setattr(audio, method, broken)
                thread, result, _, _ = self.start(7, audio)
                time.sleep(0.2)
                companion_link.hang_up(7)
                self.finish(thread, result)


def fixed(error):
    """Whether a refused card's answer is one of the few it can be, word for word: none can carry what was sent."""
    advice = {card_components._why({"component": name}) for name in card_components.COMPONENTS} | {card_components._why(None)}
    return error in {f"invalid card parameters: {a}" for a in advice}


class CardFuzzTest(unittest.TestCase):
    """cards.show / cards.clear fuzz (pycardval): mutated components, wrong shapes, oversized strings, rapid bursts."""

    OK = {"ok": True, "payload": {"accepted": True}}
    TIPPED = {"ok": True, "payload": {"accepted": True, "tip": card_components.TIP}}
    INVALID = {"ok": False, "error": "invalid card parameters"}
    UNAVAILABLE = {"ok": False, "error": "card unavailable"}
    WEIRD = [None, True, False, 0, -1, 1, 70, 71, -101, 86400, 86401, 2 ** 63, 2 ** 200, 0.0, 23.0, 1.5, -0.0,
             float("nan"), float("inf"), float("-inf"), "", " ", "\t", "Walk", "10:00", "24:00", "9:05", "2026-12-27",
             "2026-02-30", "27-12-2026", "a\nb", "a\x00b", "‮evil", "\ud800", "a​b", "token", "OTP", "12345",
             "x" * 41, "x" * 161, "x" * 1000, "x" * 1001, [], [None], ["Walk"], [{}], [{"title": "Walk"}] * 25,
             [{"title": "Walk"}] * 8, [{"at": "09:00", "c": 24}] * 8, ["19:30"] * 8, [{"when": "Now", "what": "Out"}] * 24,
             {}, {"title": "Walk"}, [[[[[[[["deep"]]]]]]]]]
    # Free text clips to these lengths; every other plain-text field clips to 40.
    LIMITS = {("delivery", "detail"): 80, ("generic", "text"): 160, ("answer", "note"): 80}
    ROWS = {"events": 16, "hours": 5, "steps": 3, "timings": 12, "rows": 24, "facts": 4}

    @staticmethod
    def strict(text):
        def refuse(token):
            raise AssertionError(f"non-finite {token}")
        return json.loads(text, parse_constant=refuse)

    @staticmethod
    def text_fields(name):
        required, optional, _ = card_components.COMPONENTS[name]
        return [k for k, check in {**required, **optional}.items()
                if getattr(check, "__qualname__", "").startswith("line.")]

    def assert_clean(self, card):
        """A card Kotlin is shown: known component, known keys, required ones there, every value in its limits."""
        name = card["component"]
        self.assertIn(name, card_components.COMPONENTS)
        required, optional, _ = card_components.COMPONENTS[name]
        self.assertLessEqual(set(required), set(card))
        self.assertLessEqual(set(card), {"component", *required, *optional})
        self.assertEqual(card_components.normalize(card), card)
        for key, most in self.ROWS.items():
            self.assertLessEqual(len(card.get(key, [])), most)
        for key in self.text_fields(name):
            if key in card:
                self.assertLessEqual(len(card[key]), self.LIMITS.get((name, key), 40))
                self.assertTrue(card[key].isprintable() and card[key].strip())

    def run_card(self, events, params):
        """dispatch the way the SDK hands it over: decoded JSON, never changed in place, answered quickly."""
        before = json.dumps(params)
        start = time.monotonic()
        result = card_components.dispatch(events, "cards.show", params)
        self.assertLess(time.monotonic() - start, 1)
        self.assertEqual(json.dumps(params), before)
        return self.plain(result)

    def plain(self, result):
        """The answer without its advice, which is fixed words about the form and never anything that was sent."""
        if not result["ok"] and result["error"].startswith("invalid card parameters: "):
            self.assertTrue(fixed(result["error"]), result["error"])
            return self.INVALID
        self.assertIn(result, (self.OK, self.TIPPED, self.INVALID, self.UNAVAILABLE))
        return self.OK if result == self.TIPPED else result

    def test_mutated_components_never_crash_and_only_clean_cards_are_shown(self):
        import random
        rng = random.Random(20261227)
        names = list(card_components.COMPONENTS)
        shown = refused = 0
        for case in range(3000):
            name = rng.choice(names)
            required, optional, example = card_components.COMPONENTS[name]
            params = dict(component=name, **json.loads(json.dumps(example)))
            for _ in range(rng.randrange(1, 4)):
                roll = rng.random()
                key = rng.choice([*required, *optional, "component", "extra", "text", "title"])
                if roll < 0.55:
                    params[key] = rng.choice(self.WEIRD)
                elif roll < 0.7:
                    params.pop(key, None)
                elif roll < 0.8:
                    params["component"] = rng.choice([name.upper(), f" {name} ", name.title(), name + "s",
                                                      name.replace("e", "е"), name + "\n", "Boarding pass"])
                else:
                    # Mangle one row of a list field, if there is one.
                    lists = [k for k, v in params.items() if isinstance(v, list) and v]
                    if lists:
                        rows = params[rng.choice(lists)]
                        index = rng.randrange(len(rows))
                        if isinstance(rows[index], dict) and rows[index]:
                            rows[index][rng.choice(list(rows[index]))] = rng.choice(self.WEIRD)
                        else:
                            rows[index] = rng.choice(self.WEIRD)
            try:
                params = json.loads(json.dumps(params))   # only what the SDK's decoder could produce
            except ValueError:
                continue
            events = mock.Mock(spec=["showCard", "clearCard"])
            with self.subTest(case=case, component=name):
                result = self.run_card(events, params)
                events.clearCard.assert_not_called()
                if result["ok"]:
                    shown += 1
                    events.showCard.assert_called_once()
                    self.assert_clean(self.strict(events.showCard.call_args.args[0]))
                else:
                    refused += 1
                    events.showCard.assert_not_called()
        # Both outcomes were really exercised.
        self.assertGreater(shown, 300)
        self.assertGreater(refused, 300)

    def test_wrong_shapes_are_refused_without_touching_the_display(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        weather = {"component": "weather", "city": "Contai", "now_c": 23, "summary": "Clear"}
        for params in (None, "", "Stretch", 0, 1.5, True, [], [{"text": "Stretch"}], ("text", "Stretch"),
                       b"Stretch", {"text"}, {1: "Stretch"}, {None: "Stretch"}, {("text",): "Stretch"},
                       {"text": "Stretch", 1: "x"}, {"text": {"text": "Stretch"}}, {"text": ["Stretch"]},
                       {"component": None, "text": "Stretch"}, {"component": 3, "text": "Stretch"},
                       {"component": "", "text": "Stretch"}, {"component": " ", "text": "Stretch"},
                       {"component": {"name": "generic"}, "text": "Stretch"},
                       {"component": "generic", "title": "Only a title"},
                       {"component": "today"}, {"component": "today", "events": {"title": "Walk"}},
                       {"component": "today", "events": "Walk"}, {"component": "today", "events": [None]},
                       {"component": "today", "events": [["Walk"]]}, {"component": "today", "events": [{}]},
                       {"component": "today", "events": [{"title": "Walk", "at": 1000}]},
                       dict(weather, City="Contai", city=None), dict(weather, hours={"at": "09:00", "c": 24}),
                       dict(weather, hours=[["09:00", 24]]), dict(weather, hours=[{"at": "09:00"}]),
                       dict(weather, hours=[{"at": "09:00", "c": 24, "rain": [1]}]) | {"hours": [{"c": 24}]},
                       {"component": "movie", "title": "Past Lives", "timings": [1930]},
                       {"component": "movie", "title": "Past Lives", "timings": [["19:30"]]},
                       {"component": "delivery", "title": "On the way", "steps": [None]},
                       {"component": "delivery", "title": "On the way", "steps": [{"when": "Now", "what": "Out",
                                                                                     "done": "yes"}]},
                       {"component": "playback", "title": "Daybreak", "artist": "June", "length_s": 180,
                        "position_s": 12, "playing": 1},
                       {"component": "playback", "title": "Daybreak", "artist": "June", "length_s": 0,
                        "position_s": 0, "playing": False},
                       {"component": "alarm", "at": "5:00"}, {"component": "alarm", "at": "05:00:00"},
                       {"component": "alarm", "at": " 05:00"}, {"component": "alarm", "at": "05:00", "date": 20261227},
                       {"component": "reminder", "title": "Walk", "at": ["16:00"]}):
            with self.subTest(params=repr(params)[:60]):
                self.assertEqual(self.plain(card_components.dispatch(events, "cards.show", params)), self.INVALID)
        self.assertFalse(events.mock_calls)

    def test_oversized_strings_in_every_text_field_clip_to_the_limit_or_are_refused(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        checked = 0
        for name, (required, optional, example) in card_components.COMPONENTS.items():
            base = dict(component=name, **example)
            for key in self.text_fields(name):
                limit = self.LIMITS.get((name, key), 40)
                for size in (limit, limit + 1, 999, 1000):
                    for value in ("a" * size, ("word " * size)[:size], " " * 10 + "a" * (size - 10)):
                        with self.subTest(component=name, key=key, size=size, shape=value[:6]):
                            events.reset_mock()
                            self.assertEqual(self.run_card(events, dict(base, **{key: value})), self.OK)
                            card = self.strict(events.showCard.call_args.args[0])
                            self.assert_clean(card)
                            if len(value.strip()) <= limit:
                                self.assertEqual(card[key], value.strip() if len(value) > limit else value)
                            else:
                                self.assertTrue(card[key].endswith("…"))
                                self.assertTrue(value.strip().startswith(card[key][:-1]))
                            checked += 1
                for value in ("a" * 1001, "a" * 10_000, " " * 1001, "a" * 1000 + "\n"):
                    with self.subTest(component=name, key=key, size=len(value)):
                        events.reset_mock()
                        self.assertEqual(self.run_card(events, dict(base, **{key: value})), self.INVALID)
                        events.showCard.assert_not_called()
        self.assertGreater(checked, 100)
        # Rows' text clips the same way, and an oversized row is refused with the whole card.
        nested = (("today", "events", {"title": None}), ("delivery", "steps", {"when": None, "what": "Out"}),
                  ("delivery", "steps", {"when": "Now", "what": None}))
        for name, field, row in nested:
            key = next(k for k, v in row.items() if v is None)
            for value, ok in (("a" * 41, True), ("a" * 1000, True), ("a" * 1001, False)):
                with self.subTest(component=name, key=key, size=len(value)):
                    events.reset_mock()
                    params = {"component": name, "title": "On the way", field: [dict(row, **{key: value})]}
                    if name == "today":
                        del params["title"]
                    self.assertEqual(self.run_card(events, params), self.OK if ok else self.INVALID)
                    if ok:
                        card = self.strict(events.showCard.call_args.args[0])
                        self.assertEqual(len(card[field][0][key]), 40)
                        self.assert_clean(card)
        # Lists keep their first rows up to the card's limit; past 24 raw rows the card is refused.
        lists = (("today", "events", {"title": "Walk"}), ("weather", "hours", {"at": "09:00", "c": 24}),
                 ("delivery", "steps", {"when": "Now", "what": "Out"}), ("movie", "timings", "19:30"))
        for name, field, row in lists:
            base = dict(component=name, **card_components.COMPONENTS[name][2])
            for count in (0, 1, self.ROWS[field], self.ROWS[field] + 1, 24, 25):
                with self.subTest(component=name, field=field, count=count):
                    events.reset_mock()
                    result = self.run_card(events, dict(base, **{field: [row] * count}))
                    self.assertEqual(result, self.OK if count <= 24 else self.INVALID)
                    if count <= 24:
                        card = self.strict(events.showCard.call_args.args[0])
                        self.assertEqual(card[field], [row] * min(count, self.ROWS[field]))
                        self.assert_clean(card)
        # A very long answer keeps its first rows; one far past any real answer is still refused.
        for count, shown in ((40, 24), (241, None)):
            events.reset_mock()
            result = self.run_card(events, {"component": "answer", "title": "Films", "rows": [{"text": "Dune"}] * count})
            self.assertEqual(result, self.OK if shown else self.INVALID)
            if shown:
                self.assertEqual(len(self.strict(events.showCard.call_args.args[0])["rows"]), shown)
        # Clock, date and number fields never clip: anything but the exact form is refused.
        for params in ({"component": "alarm", "at": "05:00" + " " * 995}, {"component": "alarm", "at": "0" * 1000},
                       {"component": "alarm", "at": "05:00", "date": "2026-12-27" * 100},
                       {"component": "weather", "city": "Contai", "now_c": int("9" * 999), "summary": "Clear"}):
            with self.subTest(params=repr(params)[:40]):
                self.assertEqual(self.run_card(events, params), self.INVALID)

    def test_cards_clear_takes_exactly_nothing(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        for params in (None, [], "", 0, False, {"": None}, {"component": "generic"}, {"x": 1}, {"all": True},
                       {"text": "Stretch"}, {None: None}, [{}]):
            with self.subTest(params=repr(params)):
                self.assertEqual(card_components.dispatch(events, "cards.clear", params), self.INVALID)
        self.assertFalse(events.mock_calls)
        for _ in range(3):   # clearing an empty display is fine, every time
            self.assertEqual(card_components.dispatch(events, "cards.clear", {}), self.OK)
        self.assertEqual(events.clearCard.call_count, 3)
        events.showCard.assert_not_called()

    def test_rapid_show_clear_sequences_reach_kotlin_exactly_and_in_order(self):
        import random
        rng, seen = random.Random(1227), []
        failing = {"on": False}

        def record(kind):
            def call(*args):
                seen.append((kind, *args))
                if failing["on"]:
                    raise RuntimeError("Kotlin said: Pick up the blue umbrella")
            return call
        events = mock.Mock(spec=["showCard", "clearCard"])
        events.showCard.side_effect, events.clearCard.side_effect = record("show"), record("clear")
        phone = companion_link.PhoneStatus(events)
        good = [dict(component=n, **e) for n, (_, _, e) in card_components.COMPONENTS.items()]
        good += [{"text": f"Step {i}"} for i in range(30)]
        bad = [{}, {"text": ""}, {"text": "x" * 1001}, {"component": "weather"}, {"text": "token here"}]
        expected, start = [], time.monotonic()
        for step in range(3000):
            failing["on"] = rng.random() < 0.05
            roll = rng.random()
            if roll < 0.45:
                params, command = rng.choice(good), "cards.show"
            elif roll < 0.6:
                params, command = rng.choice(bad), "cards.show"
            elif roll < 0.9:
                params, command = {}, "cards.clear"
            else:
                params, command = rng.choice([{"x": 1}, {"component": "generic"}, {"": None}]), "cards.clear"
            result = self.plain(phone.run(command, json.loads(json.dumps(params))))
            if command == "cards.show" and params in good:
                expected.append(("show", card_components.normalize(params)))
            elif command == "cards.clear" and params == {}:
                expected.append(("clear",))
            else:
                self.assertEqual(result, self.INVALID, (step, params))
                continue
            # A Kotlin failure answers "card unavailable", never its text, and the next card still goes through.
            self.assertIn(result, [self.UNAVAILABLE] if failing["on"] else [self.OK, self.TIPPED], step)
        self.assertLess(time.monotonic() - start, 10)
        self.assertEqual([(k, *(self.strict(a) for a in rest)) for k, *rest in seen], expected)

    def test_concurrent_show_clear_never_hang_and_keep_each_senders_order(self):
        # The SDK runs up to four invokes at once on worker threads. Nothing in dispatch is shared, so each thread's
        # own cards arrive in its order and nothing is lost or doubled (across threads the order is the SDK's).
        seen, lock = [], threading.Lock()

        def show(text):
            time.sleep(0.0005)
            with lock:
                seen.append(json.loads(text))
        events = mock.Mock(spec=["showCard", "clearCard"])
        events.showCard.side_effect = show
        events.clearCard.side_effect = lambda: seen.append(None)
        phone = companion_link.PhoneStatus(events)
        results = {}
        words = ["one", "two", "three", "four", "five", "six", "seven", "eight"]

        def sender(word):
            answers = results.setdefault(word, [])
            for i in range(150):
                answers.append(phone.run("cards.show", {"title": word, "text": f"{word} {i}"}))
                if i % 10 == 0:
                    answers.append(phone.run("cards.clear", {}))
                    answers.append(self.plain(phone.run("cards.show", {"title": word, "text": "x" * 1001})))
        threads = [threading.Thread(target=sender, args=(w,)) for w in words]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join(20)
            self.assertFalse(thread.is_alive())
        for word in words:
            self.assertEqual(results[word].count(self.OK) + results[word].count(self.TIPPED), 150 + 15)
            self.assertEqual(results[word].count(self.INVALID), 15)
            mine = [card["text"] for card in seen if card is not None and card["title"] == word]
            self.assertEqual(mine, [f"{word} {i}" for i in range(150)])
        self.assertEqual(seen.count(None), 15 * len(words))

    def test_a_burst_through_the_sdk_answers_every_invoke_once_and_logs_no_card_text(self):
        import logging
        events, sent = mock.Mock(spec=["showCard", "clearCard"]), []
        private = ["Pick up the blue umbrella", "Dinner with Asha", "Gate B", "Daybreak by June"]
        invokes = []
        for i in range(120):
            text = private[i % len(private)]
            command, params = [("cards.show", {"title": text, "text": text}), ("cards.clear", {}),
                               ("cards.show", {"text": text + " token"}), ("cards.show", {"text": (text + " ") * 30}),
                               ("cards.clear", {"title": text})][i % 5]
            invokes.append({"method": "link.invoke", "id": f"i{i}", "command": command, "params": params})
        stream = io.StringIO()
        handler = logging.StreamHandler(stream)
        root = logging.getLogger()
        saved = root.handlers[:], root.level
        root.handlers[:] = [handler]
        root.setLevel(logging.DEBUG)
        quiet = {name: logging.getLogger(name).level for name in ("musegadget", "websockets")}
        for name in quiet:
            logging.getLogger(name).setLevel(logging.NOTSET)

        async def run():
            session = ProtocolFuzzTest.link_session(self, events, sent)
            for message in invokes:
                self.assertIsNone(session._handle(message))
            for _ in range(200):
                if not session._tasks:
                    break
                await asyncio.gather(*session._tasks, return_exceptions=True)
        try:
            with contextlib.redirect_stderr(io.StringIO()) as err:
                asyncio.run(asyncio.wait_for(run(), 10))
        finally:
            root.handlers[:], level = saved
            root.setLevel(level)
            for name, was in quiet.items():
                logging.getLogger(name).setLevel(was)
        answers = {m["id"]: m for m in sent}
        self.assertEqual(len(sent), len(invokes))
        self.assertEqual(set(answers), {m["id"] for m in invokes})
        for i, message in enumerate(invokes):
            self.assertEqual(answers[message["id"]]["ok"], i % 5 in (0, 1, 3), i)
        self.assertEqual(events.showCard.call_count, 48)
        self.assertEqual(events.clearCard.call_count, 24)
        logged = stream.getvalue() + err.getvalue()
        self.assertIn("cards.show", logged)   # the log was really captured
        for text in private + ["token", "umbrella"]:
            self.assertNotIn(text, logged)

if __name__ == "__main__":
    unittest.main()
