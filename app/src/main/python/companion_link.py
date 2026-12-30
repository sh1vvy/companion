"""Runs Meta's Muse Gadget SDK inside the app: pairing, staying connected, and talking.

The SDK is used as it is. Android supplies what it expects from Linux: a Bluetooth radio (Kotlin's
MuseRadio, in place of BlueZ), a microphone and speaker (CallAudio), and a place to keep its files.
"""

import asyncio
import json
import logging
import os
import re
import sys
import threading
import types
from concurrent.futures import ThreadPoolExecutor
from functools import partial

import card_components
import phone_journal
import phone_reminders

log = logging.getLogger("companion")

_guard = threading.Lock()
_pairing = None      # the setup under way: its stop signal, set by cancel_pairing()
_connection = None   # (event loop, service)
_call = None         # (Kotlin's number for it, event loop, task)

# The gadget hangs up by itself once its owner has been silent this long after Muse finished (shivvy asked,
# 27 Dec): the SDK's idle timeout, which counts only from the last voice or reply, never during one.
QUIET_S = 10
LONGEST_S = 6 * 60 * 60

GUIDE = """# Dormouse

Portrait or landscape. DayClock can show weather and a rotating line. Dim from 22:30 to 05:00.
Default weather city: Contai unless the owner specifies another. Live music controls are local and opt-in.
Hold a card for Customize, including version and optional GitHub updates. Only the owner can install.

`device.health` returns its battery level and whether it is charging.
To call the owner on Dormouse, invoke `call.ring` once with {}. It returns ringing or busy.
Rings for up to 30 seconds, off screen only with Ring when I’m closed enabled. Only if the owner answers will the phone start a voice call.
Camera sharing is unavailable in this build. You cannot turn it on or see the phone’s surroundings. Only the owner may enable it from a foreground call, off by default and reset on leaving.
Use `cards.show` proactively whenever a glance helps, also while talking. Give the parts; Dormouse lays them out:
""" + card_components.EXAMPLES + """
answer: title is the answer itself in 2-5 words. Put lists in rows (text, and any of at or label, times, note, was;
pick the best one), figures in facts (label, value), never in a sentence. look: """ + ", ".join(card_components.LOOKS) + """.
One card holds the whole answer: a row for every place or thing you say. After moving or swapping plans, show the result again with `was` on each thing moved.
Single lines up to 40 chars (detail, note 80, text 160). Local HH:MM, dates YYYY-MM-DD (today if left out). Best first: long lists turn in pages.
Up to 24 rows, 16 events, 12 times, 5 hours, 4 facts, 3 steps. 4 digits in a row are refused: write 1,499.
Send only public facts (display-only snapshots). Never include secrets, booking codes, private details or transcripts.
A new card replaces the previous one and expires after 30 seconds (long lists later) or when a call ends. Acceptance doesn't guarantee visibility.
Use `cards.clear` with {} to dismiss it. No card, calendar, alarm, reminder or playback data is returned.
""" + phone_reminders.GUIDE + """There is no shell or file access.
"""

# What Muse may use both in standby and in a call. Ringing and health are standby only.
COMMANDS = {**card_components.SPECS, **phone_reminders.SPECS}


def commands(events):
    """COMMANDS, plus `journal.add` only while the owner allows it in Customize."""
    return {**COMMANDS, **phone_journal.SPECS} if phone_journal.allowed(events) else dict(COMMANDS)


def guide(events):
    return GUIDE + phone_journal.GUIDE if phone_journal.allowed(events) else GUIDE


def _run(events, command, params, timeout_ms=None):
    if command in phone_journal.SPECS:
        return phone_journal.dispatch(events, command, params, timeout_ms)
    if command in phone_reminders.SPECS:
        return phone_reminders.dispatch(events, command, params, timeout_ms)
    return card_components.dispatch(events, command, params, timeout_ms)


class _Workers(ThreadPoolExecutor):
    """The event loop's default executor, for the SDK's commands (Kotlin callbacks) and network reads. asyncio.run
    waits for that executor on its way out, so one blocked callback would keep a hung-up call or a stopped link from
    ever returning. Stopping never waits: queued work is dropped, and work under way finishes on its own thread,
    its answer going nowhere."""

    def __init__(self):
        super().__init__(thread_name_prefix="companion-worker")

    def shutdown(self, wait=True, *, cancel_futures=False):
        super().shutdown(wait=False, cancel_futures=True)


def _use_workers():
    asyncio.get_running_loop().set_default_executor(_Workers())


def _configure(files_dir):
    state = os.path.join(files_dir, "musegadget")
    os.makedirs(state, mode=0o700, exist_ok=True)
    os.environ["MUSEGADGET_STATE_DIR"] = state
    # Chaquopy keeps its certificate list here. The SDK checks the list before it connects to anything.
    bundle = os.path.join(files_dir, "chaquopy", "cacert.pem")
    if os.path.isfile(bundle):
        os.environ["SSL_CERT_FILE"] = bundle
    _quiet_logs()


class _ClassNamesOnly(logging.Formatter):
    """Tracebacks become their exception's class name. The SDK logs a few with `log.exception` (pairing setup), and
    exception text can carry tokens or what was said."""

    def formatException(self, ei):
        return f"({ei[0].__name__})" if ei and ei[0] else ""

    def formatStack(self, stack_info):
        return ""


def _quiet_logs():
    root = logging.getLogger()
    if not root.handlers:
        root.addHandler(logging.StreamHandler())
        root.setLevel(logging.INFO)
    for handler in root.handlers:
        if not isinstance(handler.formatter, _ClassNamesOnly):
            handler.setFormatter(_ClassNamesOnly("%(name)s: %(message)s"))
    # SDK connection errors can interpolate remote close reasons and exception text, and the
    # websockets debug log includes the Authorization header. Silence both, standby link included.
    for name in ("musegadget", "websockets"):
        logging.getLogger(name).setLevel(logging.CRITICAL + 1)
    # asyncio puts the failed task's repr, exception text included, in the message itself.
    background = logging.getLogger("asyncio")
    if not any(isinstance(f, _MessageOnlyClass) for f in background.filters):
        background.addFilter(_MessageOnlyClass())
    # Uncaught errors on other threads, and unraisable ones, skip logging and print their text to stderr.
    threading.excepthook = _thread_error
    sys.unraisablehook = _unraisable


class _MessageOnlyClass(logging.Filter):
    """Swaps a record's message for a fixed one. The formatter then adds only the exception's class name."""

    def filter(self, record):
        record.msg, record.args = "a background task failed", None
        return True


def _thread_error(args):
    if args.exc_type is not SystemExit:
        log.warning("a thread stopped (%s)", args.exc_type.__name__)


def _unraisable(unraisable):
    log.warning("an error was ignored (%s)", unraisable.exc_type.__name__)


class _BleServer:
    """The SDK's BleServer, on the phone's own radio."""

    radio = None
    stopped = None   # this setup's stop signal (pair)

    def __init__(self, local_name, on_write, on_disconnect):
        self._name = local_name
        self._on_write = on_write
        self._on_disconnect = on_disconnect
        self._stopped = self.stopped if self.stopped is not None else threading.Event()

    def open(self):
        from musegadget.ble_setup import BluetoothUnavailable
        if self._stopped.is_set():   # cancelled before setup opened: it never does
            raise _SetupCancelled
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


class _SetupCancelled(Exception):
    pass


def pair(files_dir, radio, events):
    """Opens setup until the Muse app pairs, ten minutes pass or cancel_pairing(). Returns how it ended."""
    global _pairing
    # From the start: a cancel during the network check or the SDK's own preparation still counts.
    stopped = threading.Event()
    with _guard:
        _pairing = stopped
    try:
        _configure(files_dir)
        from musegadget import network, pair as sdk
        # Offline, the Muse app would only be told there are no networks to choose, with no way forward.
        if not network.is_online():
            return "offline"
        _BleServer.radio, _BleServer.stopped = radio, stopped
        module = types.ModuleType("musegadget.ble_server")
        module.BleServer = _BleServer
        sys.modules["musegadget.ble_server"] = module
        try:
            result = sdk.pair(on_open=lambda window: events.onOpen(window.ble_name), force=True)
            return result.outcome.value
        except sdk.BluetoothUnavailable as exc:
            return f"bluetooth:{exc}"
        except _SetupCancelled:
            return "window_closed"
    finally:
        _BleServer.stopped = None
        with _guard:
            if _pairing is stopped:
                _pairing = None


def cancel_pairing():
    with _guard:
        stopped = _pairing
    if stopped is not None:
        stopped.set()


class PhoneStatus:
    """What Muse may ask of this phone. The SDK's own executor also offers a shell and file access; this
    deliberately doesn't."""

    SPECS = {**COMMANDS, "device.health": {
        "description": "The companion phone's battery level and whether it is charging.",
        "required": {}, "optional": {},
    }, "call.ring": {
        "description": "Ring Dormouse for up to 30 seconds. The owner must answer to start a call.",
        "required": {}, "optional": {},
    }}

    def __init__(self, events):
        self._events = events

    def specs(self, **_device):
        if phone_journal.allowed(self._events):
            return {**self.SPECS, **phone_journal.SPECS}
        return self.SPECS

    def run(self, command, params, timeout_ms=None):
        if command in COMMANDS or command in phone_journal.SPECS:
            return _run(self._events, command, params, timeout_ms)
        if command == "call.ring":
            if params != {}:
                return {"ok": False, "error": "call.ring takes no parameters"}
            status = "ringing" if self._events.ring() else "busy"
            return {"ok": True, "payload": {"status": status}}
        if command != "device.health":
            return {"ok": False, "error": "unsupported command"}
        unavailable = {"ok": False, "error": "device health unavailable"}
        try:
            status = json.loads(str(self._events.health()))
        except Exception:
            return unavailable
        if not isinstance(status, dict) or not isinstance(status.get("charging"), bool):
            return unavailable
        # JSONObject omits the percentage when Android has no usable level.
        if "battery_percent" in status:
            percent = status["battery_percent"]
            if type(percent) is not int or not 0 <= percent <= 100:
                return unavailable
        if status.keys() - {"charging", "battery_percent"}:
            return unavailable
        return {"ok": True, "payload": status}


def _pairing_stamp(config):
    """Only the standby watcher can skip reads. Owner checks always use the SDK."""
    directory = config.state_dir()

    def stamp(name):
        info = (directory / name).stat()
        return info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns, info.st_ctime_ns

    try:
        try:
            rejected = stamp(config.REJECTED_FILE)
        except FileNotFoundError:
            rejected = None
        return rejected, stamp(config.PAIRING_FILE)
    except OSError:
        return None  # Let the SDK distinguish missing from unreadable.


def connect(files_dir, display_name, events):
    """Stays connected to Muse until disconnect(), or until the pairing is gone."""
    _configure(files_dir)
    from musegadget import config, identity
    from musegadget.service import Service

    class Companion(Service):
        # Wake just the current SDK retry delay. A network callback during a
        # healthy session must neither disconnect it nor skip a future delay.
        waiting = None

        async def _sleep(self, seconds):
            if self._stop.is_set():
                return
            self.waiting = asyncio.Event()
            try:
                async with asyncio.timeout(seconds):
                    await self.waiting.wait()
            except TimeoutError:
                pass
            finally:
                self.waiting = None

        def network_available(self):
            if self.waiting is not None:
                self.waiting.set()

        def stop(self):
            super().stop()
            self.network_available()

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
        _use_workers()
        service = Companion(
            identity=identity.load_or_create(), executor=PhoneStatus(events), sdk_token=config.sdk_token(),
            display_name=display_name, model_id="sh1vvy-companion", model_name="Dormouse", guide=guide(events),
        )
        with _guard:
            _connection = (asyncio.get_running_loop(), service)
        if not events.wanted():   # stopped while Python was starting
            return "stopped"

        unpaired = False

        async def watch_pairing():
            nonlocal unpaired
            previous = None
            while True:
                await asyncio.sleep(2)
                current = _pairing_stamp(config)
                if current is not None and current == previous:
                    continue
                state = config.pairing_state()[0]
                if state == config.GONE:
                    unpaired = True
                    service.stop()
                    return
                previous = None if state == config.UNCLEAR else current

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


def _post(loop, callback):
    # asyncio.run closes the loop just before the worker clears its handle.
    try:
        loop.call_soon_threadsafe(callback)
    except RuntimeError:
        if not loop.is_closed():
            raise


def network_available():
    with _guard:
        if _connection is not None:
            loop, service = _connection
            _post(loop, service.network_available)


def disconnect():
    with _guard:
        if _connection is not None:
            loop, service = _connection
            _post(loop, service.stop)


class _AudioStopped(OSError):
    pass


class _NotPaired(Exception):
    pass


def listen_for_wake(native_dir, microphone):
    """Only the local detector sees standby frames. Stop at the first detection or cancellation."""
    from contextlib import closing
    from musegadget.wakeword import WakeWordDetector

    _quiet_logs()
    os.environ["MUSE_WAKEWORD_LIBRARY"] = os.path.join(native_dir, "libmuse_wakeword.so")
    # Two detectors, either may wake: Meta's default (0.22) on the sound as it is, and high (0.13) on the same sound a tenth
    # faster, which suits an unhurried real voice. Of 56 takes of one real voice, each after a quiet room, the pair
    # caught 49 and one detector on high 44. On synthetic talk the pair woke by mistake about 13% less often. Keep both choices explicit.
    with (WakeWordDetector(sensitivity="default") as plain, closing(plain.resampler()) as plain_rate,
          WakeWordDetector(sensitivity="high") as quick, closing(quick.resampler()) as quick_rate):
        while (frame := microphone.read()) is not None:
            heard = plain.feed(plain_rate.feed(bytes(frame)))
            # Both hear every frame, so neither falls behind.
            if quick.feed(quick_rate.feed(bytes(microphone.faster()))) or heard:
                return True
    return False


class PhoneAudio:
    """Kotlin's CallAudio as the SDK's VoiceCall expects it: the microphone to read and the speaker to
    write, both PCM16LE mono at 24 kHz in frames of up to 40 ms."""

    def __init__(self, audio, wake=False, interrupt=None):
        self._interrupt = interrupt
        self._wake = wake
        self._audio = audio
        self.queue_bytes = int(audio.queueBytes())
        self.output_latency = float(audio.outputLatency())
        self.input_latency = float(audio.inputLatency())

    @property
    def queued_bytes(self):
        return int(self._audio.queuedBytes())

    @property
    def backlog_bytes(self):
        return int(self._audio.capturedBytes())

    async def __aiter__(self):
        if not self._wake:
            self._audio.clearCapture()   # taps and answered calls start fresh at pickup
        while self._audio.isOpen():
            frame = self._audio.read()
            if frame is None:
                await asyncio.sleep(0.01)
            elif len(frame) == 0:
                # CallAudio has already stopped the track. Fence the SDK's queued
                # and in-flight reply before sending the preserved speech onset.
                await self._interrupt()
            else:
                yield bytes(frame)
        raise _AudioStopped("microphone stopped")

    def write(self, pcm):
        if not self._audio.write(pcm):
            raise _AudioStopped("speaker stopped")
        return self.queued_bytes

    def flush(self):
        return int(self._audio.flush())


class _Thinking:
    """Boils the call's events down to what the screen can't hear for itself: whether Muse is busy, and the
    words it's saying. The words go only to the screen. They're never logged or kept here."""

    def __init__(self, events):
        self._events = events
        self._working = self._responding = self._told = False

    def interrupted(self):
        self._working = self._responding = False
        if self._told:
            self._told = False
            self._events.onThinking(False)
        self._events.onHush()

    def __call__(self, event):
        from musegadget.voice_call import (
            SAMPLE_RATE, AudioChunk, PlaybackFlushed, ResponseDone, ResponseStarted, TranscriptDelta, TranscriptDone, Working,
        )
        if isinstance(event, AudioChunk):
            self._events.onVoice(len(event.pcm) / (SAMPLE_RATE * 2))   # only how long it is, to pace the words
            return
        if isinstance(event, PlaybackFlushed):
            self._events.onHush()   # what was thrown away won't be said
            return
        if isinstance(event, TranscriptDelta):
            self._events.onSpoken(event.text)
            return
        if isinstance(event, TranscriptDone):
            self._events.onSpoken("\n")   # its words have already come; this only ends the reply
            return
        if isinstance(event, Working):
            self._working = event.working
        elif isinstance(event, ResponseStarted):
            self._responding = True
        elif isinstance(event, ResponseDone):
            self._responding = False
        busy = self._working or self._responding
        if busy != self._told:
            self._told = busy
            self._events.onThinking(busy)


def _side_chat(files_dir):
    """The Muse chat calls go to, when the owner has given them one of their own: its ID, in the app's private
    `side_chat` file. None is the main chat."""
    try:
        with open(os.path.join(files_dir, "side_chat"), encoding="ascii") as file:
            chat = file.read(100).strip()
    except (OSError, ValueError):
        return None
    if re.fullmatch(r"[A-Za-z0-9-]{1,64}", chat):
        return chat
    if chat:
        log.warning("the side chat's ID isn't one")
    return None


async def _talk(audio, events, wake=False, chat=None):
    """One call, on a connection of its own to the Muse this phone is paired with."""
    from musegadget import __version__, config, identity, muse_api, server_hosts
    from musegadget.link_client import DeviceDescription, LinkSession
    from musegadget.service import select_vm
    from musegadget.voice_call import TRANSPORT_READY_TIMEOUT_S

    def check_wanted():
        # A device can die before the first frame. Kotlin separately ignores
        # results from calls already hung up or interrupted by audio focus.
        if not audio.isOpen():
            raise _AudioStopped

    state, pairing = config.pairing_state()
    if state not in (config.VALID, config.INVALID):   # as the SDK's own voice-call decides it
        raise _NotPaired
    node_id = identity.load_or_create().paired_node_id(pairing) if pairing else None
    if node_id is None or not pairing.get("access_token"):
        raise _NotPaired
    vms, status = await asyncio.wait_for(asyncio.to_thread(
        muse_api.fetch_vms_with_status, pairing["access_token"], muse_api.api_root(pairing.get("api_url_v2", "")),
    ), muse_api.FETCH_TIMEOUT_S)
    check_wanted()
    vm = select_vm(vms, pairing.get("preferred_vm_id")) if status == 200 else None
    if vm is None:
        raise ConnectionError("no Muse to call")
    owner = config.pairing_owner(pairing)
    session = LinkSession(
        noise_host=server_hosts.noise_host(pairing.get("noise_host")),
        vm_id=muse_api.vm_session_id(vm), vm_auth_token=vm["vm_auth_token"], app_id="hatch-web",
        register_device=False, device=DeviceDescription(node_id, "Dormouse voice", __version__, commands(events)),
        run_command=partial(_run, events),
        # Unpairing, or pairing with someone else, ends the call.
        owner_guard=lambda: config.pairing_is(owner),
    )
    stop = asyncio.Event()
    connection = asyncio.create_task(session.run(stop))
    try:
        await session.wait_transport_ready(TRANSPORT_READY_TIMEOUT_S)
        check_wanted()
        while True:
            try:
                return await _converse(session, node_id, audio, events, wake, chat)
            except _ChatRefused:
                # Better a call in the main chat than none. What was said meanwhile is still queued.
                if connection.done():
                    raise ConnectionError("the connection closed") from None
                check_wanted()
                chat = None
    finally:
        stop.set()
        try:
            await asyncio.wait_for(connection, 3)
        except Exception as exc:
            log.info("call connection closed (%s)", type(exc).__name__)


class _ChatRefused(Exception):
    """Muse wouldn't start a call in the side chat. The log already says what kind of refusal it was."""


async def _converse(session, node_id, audio, events, wake, chat):
    """The call itself, in the side chat [chat] or the main one, on a connection that's up."""
    from musegadget.streaming import HTTPStatusError
    from musegadget.voice_call import VoiceCall

    greeting = None
    try:
        thinking = _Thinking(events)
        # Kotlin gates speaker bleed. SDK half duplex would discard the onset
        # even after a flush, for both device latencies plus its settle time.
        call = VoiceCall(session, device_id=node_id, thread_id=chat, half_duplex=False, idle_timeout=QUIET_S, overall_timeout=LONGEST_S,
                         # No preroll. Count only frames captured after detection.
                         speech_timeout=5.0 if wake else None, speech_after_bytes=0,
                         on_event=thinking)

        async def announce():
            await call.ready.wait()
            if chat:
                # The SDK checked that Muse named the same one.
                log.info("the call is in its side chat")
            events.onReady()

        async def interrupt():
            thinking.interrupted()
            await call.barge_in()

        greeting = asyncio.create_task(announce())
        phone = PhoneAudio(audio, wake, interrupt)
        try:
            return await call.run(phone, phone, realtime_input=True)
        except Exception as exc:
            if chat and not call.reason and not call.ready.is_set() and not isinstance(exc, (_AudioStopped, TimeoutError, asyncio.TimeoutError)):
                if isinstance(exc, HTTPStatusError):
                    log.warning("the side chat wasn't accepted (HTTP %s); using the main one", exc.status)
                else:
                    log.warning("the side chat wasn't accepted (%s); using the main one", type(exc).__name__)
                raise _ChatRefused from None
            if not call.reason:
                raise
            # It was already over; only the goodbye went unanswered.
            log.warning("the call's end wasn't confirmed (%s)", type(exc).__name__)
            return call.reason
    finally:
        if greeting is not None:
            greeting.cancel()


def talk(files_dir, number, audio, events, wake=False):
    """Talks with Muse until either side ends it. Returns how it ended: ended, unpaired, refused, audio or
    failed. Never logs what was said, or error text, which can carry credentials."""
    global _call
    _configure(files_dir)
    from musegadget.streaming import HTTPStatusError

    async def main():
        global _call
        _use_workers()
        with _guard:
            _call = (number, asyncio.get_running_loop(), asyncio.current_task())
        if not audio.isOpen():   # ended while Python was starting
            return "hung_up"
        return await _talk(audio, events, wake, _side_chat(files_dir))

    try:
        asyncio.run(main())
        return "ended"
    except asyncio.CancelledError:
        log.info("call ended: hung_up")
        return "ended"
    except _NotPaired:
        return "unpaired"
    except _AudioStopped:
        return "audio"
    except HTTPStatusError as exc:
        log.warning("call refused: HTTP %s", exc.status)
        return "refused" if exc.status in (403, 404) else "failed"
    except Exception as exc:
        log.warning("call failed (%s)", type(exc).__name__)
        return "failed"
    finally:
        with _guard:
            _call = None


def hang_up(number):
    """Ends that call, and never a newer one."""
    with _guard:
        if _call is not None and _call[0] == number:
            _, loop, task = _call
            _post(loop, task.cancel)
