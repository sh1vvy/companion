"""Runs Meta's Muse Gadget SDK inside the app: pairing, then staying connected.

The SDK is used as it is. Android supplies two things it expects from Linux: a Bluetooth radio (Kotlin's
MuseRadio, in place of BlueZ) and a place to keep its files.
"""

import asyncio
import json
import logging
import os
import sys
import threading
import types

log = logging.getLogger("companion")

_guard = threading.Lock()
_pairing = None      # the open BleServer
_connection = None   # (event loop, service)

GUIDE = """# Companion

An old Android phone kept on a desk or bedside as a calm, always-on companion. It shows a small face, the
time and one line of text. Its owner sleeps from 10:30pm to 5am, when it stays dim.

`device.health` returns its battery level and whether it is charging. It has no other commands: no shell,
no files and no screen control.
"""


def _configure(files_dir):
    state = os.path.join(files_dir, "musegadget")
    os.makedirs(state, mode=0o700, exist_ok=True)
    os.environ["MUSEGADGET_STATE_DIR"] = state
    # Chaquopy keeps its certificate list here. The SDK checks the list before it connects to anything.
    bundle = os.path.join(files_dir, "chaquopy", "cacert.pem")
    if os.path.isfile(bundle):
        os.environ["SSL_CERT_FILE"] = bundle
    logging.basicConfig(level=logging.INFO, format="%(name)s: %(message)s")


class _BleServer:
    """The SDK's BleServer, on the phone's own radio."""

    radio = None

    def __init__(self, local_name, on_write, on_disconnect):
        self._name = local_name
        self._on_write = on_write
        self._on_disconnect = on_disconnect
        self._stopped = threading.Event()

    def open(self):
        global _pairing
        from musegadget.ble_setup import BluetoothUnavailable
        with _guard:
            _pairing = self
        try:
            problem = self.radio.open(self._name, lambda packet: self._on_write(bytes(packet)), self._on_disconnect)
        except BaseException:
            self.radio.close()
            raise
        if problem:
            self.radio.close()
            raise BluetoothUnavailable(str(problem))

    def run(self):
        try:
            self._stopped.wait()
        finally:
            self.radio.close()

    def stop(self):
        self._stopped.set()

    def mtu(self):
        return self.radio.mtu()

    def send_packets(self, packets):
        for packet in packets:
            if not self.radio.send(packet):
                log.warning("a setup packet wasn't delivered")
                return

    def disconnect(self, delay):
        threading.Timer(delay, self.radio.disconnect).start()


def pair(files_dir, radio, events):
    """Opens setup until the Muse app pairs, ten minutes pass or cancel_pairing(). Returns how it ended."""
    global _pairing
    _configure(files_dir)
    from musegadget import network, pair as sdk
    # Offline, the Muse app would only be told there are no networks to choose, with no way forward.
    if not network.is_online():
        return "offline"
    _BleServer.radio = radio
    module = types.ModuleType("musegadget.ble_server")
    module.BleServer = _BleServer
    sys.modules["musegadget.ble_server"] = module
    try:
        result = sdk.pair(on_open=lambda window: events.onOpen(window.ble_name), force=True)
        return result.outcome.value
    except sdk.BluetoothUnavailable as exc:
        return f"bluetooth:{exc}"
    finally:
        with _guard:
            _pairing = None


def cancel_pairing():
    with _guard:
        server = _pairing
    if server is not None:
        server.stop()


class PhoneStatus:
    """What Muse may ask of this phone. The SDK's own executor also offers a shell and file access; this
    deliberately doesn't."""

    SPECS = {"device.health": {
        "description": "The companion phone's battery level and whether it is charging.",
        "required": {}, "optional": {},
    }}

    def __init__(self, events):
        self._events = events

    def specs(self, **_device):
        return self.SPECS

    def run(self, command, params, timeout_ms=None):
        if command != "device.health":
            return {"ok": False, "error": f"unsupported command: {command}"}
        return {"ok": True, "payload": json.loads(str(self._events.health()))}


def connect(files_dir, display_name, events):
    """Stays connected to Muse until disconnect(), or until the pairing is gone."""
    _configure(files_dir)
    from musegadget import config, identity
    from musegadget.service import Service

    class Companion(Service):
        async def serve(self, session, vm, stop):
            async def announce():
                await session.registered.wait()
                events.onLink("connected")
            greeting = asyncio.create_task(announce())
            try:
                return await super().serve(session, vm, stop)
            finally:
                greeting.cancel()
                events.onLink("connecting")

    async def main():
        global _connection
        service = Companion(
            identity=identity.load_or_create(), executor=PhoneStatus(events), sdk_token=config.sdk_token(),
            display_name=display_name, model_id="sh1vvy-companion", model_name="Companion", guide=GUIDE,
        )
        with _guard:
            _connection = (asyncio.get_running_loop(), service)
        if not events.wanted():   # stopped while Python was starting
            return "stopped"

        unpaired = False

        async def watch_pairing():
            nonlocal unpaired
            while True:
                await asyncio.sleep(2)
                if config.pairing_state()[0] == config.GONE:
                    unpaired = True
                    service.stop()
                    return

        watcher = asyncio.create_task(watch_pairing())
        try:
            await service.run()
        finally:
            watcher.cancel()
        return "unpaired" if unpaired else "stopped"

    global _connection
    try:
        return asyncio.run(main())
    finally:
        with _guard:
            _connection = None


def disconnect():
    with _guard:
        if _connection is not None:
            loop, service = _connection
            loop.call_soon_threadsafe(service.stop)
