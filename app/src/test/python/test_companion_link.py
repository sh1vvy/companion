"""Run from the project folder: uv run --python 3.11 --with cryptography --with websockets app/src/test/python/test_companion_link.py"""

import json
import pathlib
import sys
import tempfile
import threading
import time
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[4]
sys.path[:0] = [str(ROOT / "app/src/main/python"), str(ROOT / "vendor/muse-gadget-sdk/src")]

import companion_link  # noqa: E402
from musegadget import network, tls  # noqa: E402
from musegadget.ble_framing import ChunkAssembler, encode_chunks  # noqa: E402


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

    def test_muse_can_only_ask_about_the_phone(self):
        phone = companion_link.PhoneStatus(Events())
        self.assertEqual(set(phone.specs(node_id="x")), {"device.health"})
        self.assertEqual(phone.run("device.health", {})["payload"]["battery_percent"], 46)
        for command in ("system.run", "file.read", "file.write"):
            self.assertFalse(phone.run(command, {"command": "id"})["ok"])


if __name__ == "__main__":
    unittest.main()
