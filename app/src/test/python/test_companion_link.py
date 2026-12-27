"""Run from the project folder: uv run --python 3.11 --with cryptography --with websockets app/src/test/python/test_companion_link.py"""

import asyncio
import base64
import json
import pathlib
import struct
import sys
import tempfile
import threading
import time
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

    def test_cards(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        phone = companion_link.PhoneStatus(events)
        for bad in (None, [], {}, {"text": 3}, {"text": " "}, {"text": "a\nb"}, {"text": "a" * 1001}):
            self.assertFalse(phone.run("cards.show", bad)["ok"])
        self.assertFalse(phone.run("cards.clear", {"text": "a"})["ok"])
        self.assertFalse(events.mock_calls)
        result = phone.run("cards.show", {"text": "stretch"})
        self.assertEqual(result, {"ok": True, "payload": {"accepted": True}})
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
            self.assertIn(json.dumps(params), companion_link.GUIDE)
            self.assertIn(card_components.CUES[name], companion_link.GUIDE)
            self.assertTrue(phone.run("cards.show", params)["ok"])
            self.assertEqual(json.loads(events.showCard.call_args.args[0]), params)
        for movie in (
            {"component": "movie", "title": "In the Mood for Love"},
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
            self.assertEqual(phone.run("cards.show", bad), {"ok": False, "error": "invalid card parameters"})
        self.assertFalse(events.mock_calls)

    def test_graceful_fallback_for_unknown_and_oversized_cards(self):
        events = mock.Mock(spec=["showCard", "clearCard"])
        phone = companion_link.PhoneStatus(events)

        # Unknown components with readable text fall back to generic.
        self.assertTrue(phone.run("cards.show", {
            "component": "flight", "title": "IndiGo 6E", "text": "Boarding at Gate 4", "gate": 4,
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "generic", "title": "IndiGo 6E", "text": "Boarding at Gate 4"})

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
            "component": "today", "events": [{"title": f"Event {i}", "extra": "x"} for i in range(5)],
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "today", "events": [{"title": f"Event {i}"} for i in range(3)]})

        self.assertTrue(phone.run("cards.show", {
            "component": "Movie", "title": "Past Lives", "cinema": None, "poster_url": "https://example.com",
            "timings": ["10:00", "13:00", "16:00", "19:00", "22:00"],
        })["ok"])
        self.assertEqual(json.loads(events.showCard.call_args.args[0]),
                         {"component": "movie", "title": "Past Lives",
                          "timings": ["10:00", "13:00", "16:00", "19:00"]})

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
            {"component": "note", "text": "Stretch", "extra": [{"label": "bad\nline"}]},
        ):
            with self.subTest(params=params):
                self.assertEqual(card_components.dispatch(events, "cards.show", params),
                                 {"ok": False, "error": "invalid card parameters"})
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
        self.assertEqual(len(trimmed["events"]), 3)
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


class FakeStream:
    def __init__(self, muse): self.muse = muse
    async def half_close(self): pass
    async def aclose(self): pass

    async def wait_response(self):
        if self.muse.status != 200:
            raise HTTPStatusError(self.muse.status, b"")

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

    async def __aiter__(self):
        yield self.line({"type": "hatch.voice.session", "call_id": self.muse.call_id, "session_id": "s"})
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
    @mock.patch("musegadget.wakeword.WakeWordDetector")
    def test_resamples_until_first_wake_then_releases(self, factory):
        detector = factory.return_value.__enter__.return_value
        resampler = detector.resampler.return_value
        detector.feed.side_effect = [False, True]
        microphone = mock.Mock()
        microphone.read.side_effect = [bytearray(1920), bytearray(1920)]
        self.assertTrue(companion_link.listen_for_wake("/native", microphone))
        factory.assert_called_once_with(sensitivity="default")
        self.assertEqual(resampler.feed.call_count, 2)
        detector.feed.assert_called_with(resampler.feed.return_value)
        resampler.close.assert_called_once()
        factory.return_value.__exit__.assert_called_once()

    @mock.patch.dict("os.environ")
    @mock.patch("musegadget.wakeword.WakeWordDetector")
    def test_cancellation_never_fires(self, factory):
        microphone = mock.Mock()
        microphone.read.return_value = None
        self.assertFalse(companion_link.listen_for_wake("/native", microphone))
        factory.return_value.__enter__.return_value.feed.assert_not_called()


class TalkTest(unittest.TestCase):
    def talk(self, muse, audio=None, during=None, state=config.VALID, wake=False, events=None):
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
            thread = threading.Thread(target=lambda: result.append(companion_link.talk(home, 7, audio, events, wake)), daemon=True)
            thread.start()
            if during:
                self.assertTrue(events.ready.wait(10))
                during(audio)
            thread.join(10)
            self.assertFalse(thread.is_alive())
        return result[0], events.seen, audio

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


if __name__ == "__main__":
    unittest.main()
