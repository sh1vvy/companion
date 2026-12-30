package com.sh1vvy.companion.standby

import android.Manifest
import android.animation.ValueAnimator
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DoubleState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sh1vvy.companion.R
import androidx.compose.runtime.saveable.rememberSaveable
import com.sh1vvy.companion.cards.TodayCard
import com.sh1vvy.companion.cards.agenda
import com.sh1vvy.companion.cards.briefFor
import com.sh1vvy.companion.cards.briefWords
import com.sh1vvy.companion.cards.scheduled
import com.sh1vvy.companion.cards.todayCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sh1vvy.companion.cards.ALARM_CARD_WITHIN
import com.sh1vvy.companion.cards.WordScreen
import com.sh1vvy.companion.cards.museFor
import com.sh1vvy.companion.cards.Cards
import com.sh1vvy.companion.cards.cardsChanged
import com.sh1vvy.companion.cards.withPush
import com.sh1vvy.companion.cards.CardKind
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.KeepCardsFresh
import com.sh1vvy.companion.cards.CardStage
import com.sh1vvy.companion.cards.Customize
import com.sh1vvy.companion.cards.PlaybackCard
import com.sh1vvy.companion.cards.LOCAL_PLAYBACK
import com.sh1vvy.companion.cards.rememberPlayback
import com.sh1vvy.companion.cards.showDuringTalk
import com.sh1vvy.companion.cards.PrefsStore
import com.sh1vvy.companion.cards.Shelf
import com.sh1vvy.companion.cards.Swipe
import com.sh1vvy.companion.cards.WeatherCard
import com.sh1vvy.companion.cards.cardSwipes
import com.sh1vvy.companion.cards.deckOf
import com.sh1vvy.companion.cards.rememberDeck
import com.sh1vvy.companion.cards.spokenTime
import com.sh1vvy.companion.cards.withPhoneAlarm
import com.sh1vvy.companion.cards.CardAction
import com.sh1vvy.companion.cards.JournalCard
import com.sh1vvy.companion.cards.JOURNAL_CARD
import com.sh1vvy.companion.cards.JournalWrite
import com.sh1vvy.companion.cards.eveningPromptDue
import com.sh1vvy.companion.cards.withEvening
import com.sh1vvy.companion.cards.fullOn
import com.sh1vvy.companion.cards.writeJournal
import androidx.activity.compose.BackHandler
import com.sh1vvy.companion.ExpressiveSheet
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.produceState
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import java.time.Duration
import com.sh1vvy.companion.face.eyesMoveSoon
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.Link
import com.sh1vvy.companion.muse.Muse
import com.sh1vvy.companion.muse.active
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.sh1vvy.companion.clocks.ClockMoment
import com.sh1vvy.companion.clocks.ClockStandby
import com.sh1vvy.companion.clocks.CloudMood
import com.sh1vvy.companion.clocks.RotationWords
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.sh1vvy.companion.clocks.LocalClockFont
import androidx.compose.runtime.CompositionLocalProvider

@Composable
fun StandbyScreen(muse: Muse, onConnect: () -> Unit) {
    val context = LocalContext.current
    val moment by rememberMoment(context)
    val link by muse.link.collectAsStateWithLifecycle()
    val connect by rememberUpdatedState(onConnect)

    val call by muse.call.collectAsStateWithLifecycle()
    // Seen only while started: with the screen off or the app behind something, a ring is the notification's.
    var started by remember { mutableStateOf(false) }
    LifecycleStartEffect(muse) {
        started = true
        muse.standbyVisible(true)
        onStopOrDispose {
            started = false
            muse.standbyVisible(false)
        }
    }
    val wakeWord by muse.wakeWord.collectAsStateWithLifecycle()
    val room = muse.room.collectAsStateWithLifecycle()   // read only by the label that shows it
    LifecycleResumeEffect(muse) {
        muse.standbyResumed(true)
        onPauseOrDispose { muse.standbyResumed(false) }
    }
    val ring = call as? Call.Ringing
    val inCall = call.active
    val engaged = inCall || ring != null

    // Cards: what's on the shelf, plus the phone's own alarm, filtered by what shivvy chose to see.
    val store = remember { PrefsStore(context) }
    val prefs by store.prefs.collectAsStateWithLifecycle()
    val shelf = Shelf.Main
    KeepCardsFresh(shelf, prefs.weatherCity)
    val shelved by shelf.cards.collectAsStateWithLifecycle()
    val push by Cards.pushed.collectAsStateWithLifecycle()
    val now = moment.now
    var lastDayAndZone by remember { mutableStateOf(now.toLocalDate() to now.zone) }
    LaunchedEffect(now.toLocalDate(), now.zone) {
        val current = now.toLocalDate() to now.zone
        if (current != lastDayAndZone) {
            lastDayAndZone = current
            cardsChanged()
        }
    }
    val night = isNight(now.toLocalTime(), prefs)
    val h24 = prefs.clock24 ?: DateFormat.is24HourFormat(context)
    val tomorrow = now.plusDays(1).toLocalDate()
    val preview = night && now.toLocalTime() >= prefs.bedtime && prefs.privateBriefs && CardKind.Today in prefs.shown
    val previewMinute = if (preview) now.toEpochSecond() / 60 else -1L
    val upcoming by produceState<TodayCard?>(null, previewMinute, now.zone) {
        value = if (previewMinute < 0) null else withContext(Dispatchers.IO) {
            context.agenda(now.plusDays(1))?.let { todayCard(tomorrow, it, now.zone) }
        }
    }
    val config = LocalConfiguration.current
    val briefWords = remember(context, config) { context.briefWords() }
    val brief = remember(shelved, moment, prefs, upcoming, h24, briefWords) {
        briefFor(now, prefs, shelved + listOfNotNull(upcoming.takeIf { preview }), moment.nextAlarm, h24, briefWords)
    }
    val playback = rememberPlayback(prefs)
    val song = playback.card
    val musicActive = song?.playing == true
    val places = remember(shelved, moment, prefs, push, song, brief) {
        deckOf(withPush(withEvening(withPhoneAlarm(shelved, moment.nextAlarm, moment.now), prefs, moment.now) + listOfNotNull(song), push?.card), prefs) + listOfNotNull(brief)
    }
    val dayHome = !night && call == Call.None && glanceFor(moment.copy(nextAlarm = null)) == Glance.Date
    val deck = rememberDeck(shelf, places, prefs, engaged, push, ring != null, inlineUpdates = dayHome)
    // Only on entering a conversation or starting playback. Voice turns and song updates leave dismissal alone.
    val talking = call is Call.On
    var offered by remember(talking) { mutableStateOf(false) }
    LaunchedEffect(talking, song?.playing) {
        val playing = song?.playing == true
        if (showDuringTalk(playing, talking, deck.showing, deck.customizing, offered)) deck.show(song)
        if (talking && playing) offered = true
    }
    var presented by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(now.toEpochSecond() / 60, prefs.windDown, prefs.bedtime) {
        if (brief != null && scheduled(now.toLocalTime(), prefs) && presented != brief.id) {
            presented = brief.id
            if (call == Call.None && !deck.open && !deck.customizing && push == null) deck.show(brief)
        }
    }
    BackHandler(deck.customizing || deck.writing || deck.showing != null) {
        if (deck.writing) deck.stopWriting(clear = false) else if (deck.customizing) deck.closeCustomize() else deck.close()
    }
    // The evening question, if chosen: the journal comes forward once, at 10 pm, only onto a quiet standby.
    val eveningMinute = if (eveningPromptDue(moment.now, prefs, askedOn = null, engaged)) moment.now.toEpochSecond() / 60 else -1L
    LaunchedEffect(eveningMinute) {
        if (eveningMinute < 0 || deck.showing != null || deck.customizing || deck.writing) return@LaunchedEffect
        val asked = context.getSharedPreferences(EVENING_FILE, Context.MODE_PRIVATE)
        val askedOn = (asked.all[EVENING_ASKED] as? String)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        if (!eveningPromptDue(moment.now, prefs, askedOn, engaged)) return@LaunchedEffect
        val page = places.firstOrNull { it.id == JOURNAL_CARD } ?: return@LaunchedEffect
        asked.edit { putString(EVENING_ASKED, moment.now.toLocalDate().toString()) }
        deck.show(page)
    }
    // A failure is read in passing. A missed call stays until someone touches the screen, or it was never seen.
    LaunchedEffect(call) {
        if (call is Call.Failed) {
            delay(FAILURE_MS)
            muse.forgetCall()
        } else if (call == Call.Missed) {
            delay(MISSED_MS)
            muse.forgetCall()
        }
    }

    // Each touch wakes it for a little while; touching again starts the wait over. A call keeps it awake.
    var touches by remember { mutableIntStateOf(0) }
    var touch by remember { mutableStateOf(Offset.Zero) }
    var awake by remember { mutableStateOf(false) }
    LaunchedEffect(touches, engaged) {
        if (touches == 0 && !engaged && !awake) return@LaunchedEffect
        awake = true
        if (engaged) return@LaunchedEffect
        delay(AWAKE_MS)
        awake = false
    }

    // Left alone for a while, the clock dims: it's the brightest thing here, and the first that would burn in.
    var alone by remember { mutableStateOf(false) }
    LaunchedEffect(touches) {
        alone = false
        delay(ALONE_MS)
        alone = true
    }
    val dayInk = animateFloatAsState(if (alone) 0.6f else 0.82f, tween(4_000), label = "dayInk")

    // A sensor can lift the eyes, never arm the second tap at night or reset the idle timer.
    val nearby = rememberApproach(prefs.proximity, prefs.motion, !engaged && !deck.customizing && deck.showing == null)
    val looking = nearby && !awake
    val care = rememberDisplayCare(touches, prefs.idleDim, prefs.microDim)
    val moving = remember { ValueAnimator.areAnimatorsEnabled() }
    val wake = animateFloatAsState(
        if (awake) 1f else if (looking) 0.65f else 0f,
        // Quick and a little springy to wake, slow to settle.
        when {
            awake -> spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow)
            looking -> tween(650)
            else -> tween(2_600, easing = FastOutSlowInEasing)
        },
        label = "wake",
    )
    val sleep = animateFloatAsState(if (night) 1f else 0f, tween(4_000, easing = FastOutSlowInEasing), label = "sleep")
    val seconds = rememberFaceClock(
        pace = when {
            !moving -> Pace.Still
            awake || looking -> Pace.Awake
            night -> Pace.Asleep
            else -> Pace.Resting
        },
    )
    val drift = rememberDrift(moment.now, seconds, moving)
    val zoom = rememberZoom(moment.now, seconds, moving)

    val ringing = moodAsState(ring != null)
    val talk = animateFloatAsState(if (engaged) 1f else 0f, tween(900), label = "talk")
    val listening = moodAsState(call == Call.On.Listening)
    val thinking = moodAsState(call == Call.On.Thinking)
    val speaking = moodAsState(call == Call.On.Speaking)
    val voice = rememberVoice(inCall && moving, muse::voice)
    // Lit only while it's shivvy's turn to talk; it sinks away when they're done or the call ends.
    val hearing = rememberListening(
        muse, call, moving, deck::giveWay,
        dim = { lerp(1f, NIGHT_GLOW, sleep.value) * lerp(0.8f, 1f, ((dayInk.value - 0.6f) / 0.22f).coerceIn(0f, 1f)) },
        night = { sleep.value },
    )

    if (prefs.roomLight) MatchTheRoom(night, awake, ringing = ring != null)

    // The chime and buzz, while it rings and the app is in front. Behind, RingNotice sounds them instead.
    val ringer = remember { Ringer(context) }
    val alert = prefs.ringAlert
    DisposableEffect(ring, alert, started) {
        if (ring != null && started) ringer.start(alert, night)
        onDispose { ringer.stop() }
    }
    // Rings and chime count from the same moment.
    // Read without observing, or the whole screen would recompose on every frame.
    val ringAt = remember(ring) { androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { seconds.doubleValue } }
    // How long someone has been there.
    var metAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(call is Call.On) { if (call is Call.On) metAt = SystemClock.elapsedRealtime() }
    val talkedS by produceState(0L, call is Call.On, metAt) {
        while (call is Call.On) {
            value = (SystemClock.elapsedRealtime() - metAt) / 1_000
            delay(1_000 - (SystemClock.elapsedRealtime() - metAt) % 1_000)
        }
    }
    val ringShown = animateFloatAsState(if (ring != null) 1f else 0f, tween(if (ring != null) 320 else 420), label = "ringShown")

    val haptics = LocalHapticFeedback.current
    val someoneThere = call is Call.On
    // Only signal edges, never individual speech turns or an already connected call on resume.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(muse, owner, haptics) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previous = muse.call.value
            muse.call.collect { next ->
                callFeedback(previous, next)?.let(haptics::performHapticFeedback)
                previous = next
            }
        }
    }

    // How to end a call is said once as it starts, and again to a tap that missed the face.
    var justMet by remember { mutableStateOf(false) }
    LaunchedEffect(someoneThere) {
        justMet = someoneThere
        delay(HINT_MS)
        justMet = false
    }
    var misses by remember { mutableIntStateOf(0) }
    var missed by remember { mutableStateOf(false) }
    LaunchedEffect(misses, inCall) {
        missed = inCall && misses > 0
        delay(HINT_MS)
        missed = false
        misses = 0
    }

    val activity = LocalActivity.current
    // Keep the original invitation through permission UI. Ignore results after recreation.
    var pending by remember { mutableStateOf<Call?>(null) }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        // Android stops asking after a second no. From then on only its settings can change it.
        val canAsk = activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true
        val request = pending ?: return@rememberLauncherForActivityResult
        pending = null
        val invitation = request as? Call.Ringing
        if (allowed) muse.talk(invitation)
        else muse.failCall(if (canAsk) Call.Why.NoMicrophone else Call.Why.MicrophoneBlocked, invitation)
    }
    val askWake = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) muse.enableWakeWord(true)
        else muse.failCall(if (activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true)
            Call.Why.NoMicrophone else Call.Why.MicrophoneBlocked)
    }
    // Ringing while closed needs notifications. Full-screen alerts make it light the screen; without them it's
    // a banner with sound, so it's only offered, in Android's own settings.
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) {
            store.update { it.copy(ringAway = true) }
            offerFullScreen(context)
        }
    }
    val allowRingAway = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        else {
            store.update { it.copy(ringAway = true) }
            offerFullScreen(context)
        }
    }
    val cooldown = remember { GestureCooldown() }
    var wasInCall by remember { mutableStateOf(inCall) }
    LaunchedEffect(inCall) {
        if (inCall != wasInCall) {
            wasInCall = inCall
            cooldown.mark(SystemClock.uptimeMillis())
        }
    }
    val tapped by rememberUpdatedState { onFace: Boolean, wasAwake: Boolean ->
        if (deck.customizing || deck.writing) return@rememberUpdatedState
        // Beside the face, a tap turns the page of a long list.
        if (!onFace && ring == null && deck.turn()) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            return@rememberUpdatedState
        }
        val now = SystemClock.uptimeMillis()
        val again = cooldown.cooling(now)
        val tap = tapMeans(inCall, link != Link.Unpaired, onFace, night, wasAwake, again, ringing = ring != null)
        if (tap != Tap.Wake) cooldown.mark(now)
        if (!again && tap != Tap.HangUp) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        when (tap) {
            Tap.HangUp -> muse.hangUp()
            Tap.Talk ->
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) muse.talk(ring)
                else {
                    pending = call
                    askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                }
            Tap.Wake -> if (inCall && !onFace) misses++
        }
    }
    val held by rememberUpdatedState { onFace: Boolean ->
        val now = SystemClock.uptimeMillis()
        val again = cooldown.cooling(now)
        when (holdMeans(inCall, onFace, deck.showing != null, places.isEmpty(), ringing = ring != null,
            overlayOpen = deck.customizing || deck.writing, again = again)) {
            Hold.Decline -> if (ring != null) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                cooldown.mark(now)
                muse.decline(ring)
            }
            Hold.Customize -> {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                deck.openCustomize()
            }
            Hold.Connect -> {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                connect()
            }
            Hold.HangUp -> {
                cooldown.mark(now)
                muse.hangUp()
            }
            Hold.Miss -> misses++
            Hold.None -> Unit
        }
    }
    val bounds = remember { TouchBounds() }
    // Asked for at each touch, not when it was laid out: the face drifts.
    fun isFace(at: Offset): Boolean {
        val screen = bounds.screen?.takeIf { it.isAttached } ?: return false
        val face = (if (bounds.clockUp) bounds.cloud else bounds.face)?.takeIf { it.isAttached } ?: return false
        return screen.localBoundingBoxOf(face).contains(at)
    }

    val still = { lerp(lerp(dayInk.value, minOf(dayInk.value, 0.64f), sleep.value), 1f, (wake.value * (1f - 0.5f * sleep.value)).coerceIn(0f, 1f)) }
    val tapLabel = stringResource(when (tapMeans(inCall, link != Link.Unpaired, true, night, awake, again = false)) {
        Tap.Wake -> R.string.wake
        Tap.Talk -> R.string.talk
        Tap.HangUp -> R.string.hang_up
    })
    val connectLabel = stringResource(if (ring != null) R.string.decline else if (deck.showing != null) R.string.cards_customize else R.string.connect)
    val customizeLabel = stringResource(R.string.customize)
    val nextLabel = stringResource(R.string.card_next)
    val previousLabel = stringResource(R.string.card_previous)
    val standbyLabel = stringResource(R.string.card_close)
    // A song's clock ticks only while one is up and playing.
    val ticking = deck.showing != null && (deck.last as? PlaybackCard)?.playing == true
    val local = deck.last?.id == LOCAL_PLAYBACK
    fun playbackClock() = if (local) SystemClock.elapsedRealtime() else System.currentTimeMillis()
    val nowMs by produceState(playbackClock(), ticking, local) {
        value = playbackClock()
        while (ticking) {
            delay(1_000 - value % 1_000)
            value = playbackClock()
        }
    }
    val alarmSoon = moment.nextAlarm?.takeIf { prefs.showAlarm && it.isAfter(moment.now) && Duration.between(moment.now, it) <= ALARM_CARD_WITHIN }
    // The alarm has its own line now, or was hidden in Customize: the line under the clock leaves it out.
    val glance = glanceFor(moment.copy(nextAlarm = null))
    // Replace the words immediately. A short fade up keeps even rapid speech turns to one line.
    val camera = if (talking && !deck.customizing && !deck.writing) {
        muse.callCamera()?.let { current -> androidx.compose.runtime.key(current) { cameraSwitch(current) } }
    } else null
    val message = camera?.hint?.let { stringResource(it) } ?: callText(call, justMet, missed)
    val prompting = awake && link == Link.Unpaired
    val firstThing = brief?.takeIf { night && glance == Glance.Date && !prompting }?.line?.let {
        val day = stringResource(if (brief.day == now.toLocalDate()) R.string.today else R.string.tomorrow)
        "$day · $it"
    }
    val weather = (shelved.firstOrNull { it is WeatherCard } as? WeatherCard)
        ?.takeIf { CardKind.Weather in prefs.shown && glance == Glance.Date && message == null && !prompting }
    val cardInk = { lerp(CARD_INK, CARD_NIGHT_INK, sleep.value) }
    val emphasis = remember(message) { Animatable(if (message == null) 1f else 0.65f) }
    LaunchedEffect(emphasis) {
        if (emphasis.value < 1f) emphasis.animateTo(1f, tween(180))
    }
    val standbyPose = {
        val t = seconds.doubleValue
        poseAt(t, wake.value.coerceIn(0f, 1.15f), sleep.value, touch.x, touch.y)
            .talking(t, listening.value, thinking.value, speaking.value, voice.value, ringing.value)
    }
    val allowCustomize = rememberUpdatedState(!engaged)
    val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // A gallery clock face, if one is chosen: only sideways, on a quiet day standby with nothing open. Everything
    // else (night, calls, rings, cards, pairing, portrait) keeps the Hearth layout, which stays underneath for
    // touch and TalkBack either way.
    val homeLineNow = if (dayHome && !prompting) homeLine(places, moment.now, h24, musicActive && CardKind.Playback in prefs.shown,
        stringResource(R.string.audio_active)) else null
    val window = LocalWindowInfo.current.containerSize
    val clockFace = prefs.clockFace?.takeIf {
        window.width > window.height && dayHome && !prompting && ring == null &&
            !deck.open && !deck.customizing && !deck.writing
    }
    bounds.clockUp = clockFace != null
    val clockShown = animateFloatAsState(if (clockFace != null) 1f else 0f, tween(600), label = "clockFace")
    val shownFace = clockFace ?: prefs.clockFace
    CompositionLocalProvider(LocalClockFont provides prefs.clockFont) { Box {
    StandbyLayout(
        keepLine = engaged,
        time = clockText(moment.now, h24),
        line = message
            ?: if (prompting) stringResource(R.string.hold_to_connect) else firstThing ?: lineText(glance, moment.now, h24),
        faceLabel = stringResource(
            when {
                ring != null -> R.string.face_ringing
                call == Call.On.Listening -> R.string.face_listening
                call == Call.On.Thinking -> R.string.face_thinking
                call == Call.On.Speaking -> R.string.face_speaking
                awake || looking -> R.string.face_awake
                night -> R.string.face_asleep
                else -> R.string.face_resting
            },
        ),
        lightAngle = lightAngleAt(moment.now.toLocalTime()),
        pose = standbyPose,
        drift = drift,
        zoom = zoom,
        digitOffset = if (prefs.shiftClock && !night) digitShift(moment.now.toEpochSecond() / 60) else Offset.Zero,
        displayInk = { lerp(care.value, 1f, sleep.value) },
        // A call can last hours, and is about the face: the clock steps back, but the line stays readable.
        ink = { lerp(still(), CALL_INK, talk.value) },
        lineInk = { emphasis.value * lerp(still(), CALL_LINE_INK, talk.value) },
        onFace = { bounds.face = it },
        listening = hearing,
        wakeWord = if (link != Link.Unpaired && !engaged) wakeWord else null,
        room = { room.value },
        onWakeWord = { on ->
            if (!on || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                muse.enableWakeWord(on)
            else askWake.launch(Manifest.permission.RECORD_AUDIO)
        },
        home = if (dayHome && !prompting) {
            HomeDial(
                weather?.let { "${it.place}  ${it.nowC}°" },
                homeLine(places, moment.now, h24, musicActive && CardKind.Playback in prefs.shown,
                    stringResource(R.string.audio_active)),
            )
        } else null,
        weather = weather?.takeIf { firstThing == null }?.let { "${it.nowC}°" },
        alarm = alarmSoon?.takeIf { !engaged && firstThing == null }?.let { spokenTime(it.withZoneSameInstant(moment.now.zone).toLocalTime(), h24) },
        call = if (inCall) CallStrip(if (call is Call.On) elapsedText(talkedS) else null, camera) {
            cooldown.mark(SystemClock.uptimeMillis())
            muse.hangUp()
        } else null,
        cards = deck.last?.let { card ->
            CardStage(compact = { deck.compact.value }, nudge = { deck.slide.value }, muse = museFor(card, moment.now, !sideways)) {
                WordScreen(
                    card, moment.now, nowMs, h24, clockText(moment.now, h24),
                    reveal = { deck.compact.value }, ink = cardInk, active = deck.showing == card.id,
                    slide = { if (deck.showing != null) deck.slide.value else 0f }, drop = { deck.drop.value },
                    onAction = { action ->
                        if (deck.showing != card.id || deck.customizing || deck.writing) return@WordScreen
                        deck.touched()
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        if (card is JournalCard && action == CardAction.Write) deck.write(card.evening)
                        else if (card is PlaybackCard && card.id == LOCAL_PLAYBACK) playback.act(card, action)
                        else shelf.act(card, action)
                    },
                    onClose = { if (deck.showing == card.id && !deck.customizing && !deck.writing) deck.close() },
                    page = if (deck.showing == card.id) deck.page else 0, onPages = { if (deck.showing == card.id) deck.pages = it },
                )
            }
        },
        modifier = Modifier
            .graphicsLayer { alpha = (1f - ringShown.value) * (1f - clockShown.value) }
            .onGloballyPositioned { bounds.screen = it }
            .cardSwipes(deck) { allowCustomize.value }
            .pointerInput(ring, deck.customizing, deck.writing) {
                if (deck.customizing || deck.writing) return@pointerInput
                var wasAwake = false
                detectTapGestures(onLongPress = { held(isFace(it)) }, onTap = { tapped(isFace(it), wasAwake) }, onPress = { at ->
                    wasAwake = awake
                    touch = if (size.width > 0 && size.height > 0) Offset(
                        (at.x / size.width * 2 - 1).coerceIn(-1f, 1f),
                        (at.y / size.height * 2 - 1).coerceIn(-1f, 1f),
                    ) else Offset.Zero
                    touches++
                    deck.touched()
                    if (call == Call.Missed) muse.forgetCall()
                })
            }
            .then(if (ring != null || deck.customizing || deck.writing) Modifier.clearAndSetSemantics {} else Modifier),
        faceActions = Modifier.semantics {
            role = Role.Button
            onClick(tapLabel) {
                val wasAwake = awake
                touch = Offset.Zero
                touches++
                deck.touched()
                if (call == Call.Missed) muse.forgetCall()
                tapped(true, wasAwake)
                true
            }
            onLongClick(if (inCall) tapLabel else connectLabel) { held(ring == null); true }
            if (!engaged) customActions = listOfNotNull(
                CustomAccessibilityAction(customizeLabel) { deck.openCustomize(); true },
                if (places.isEmpty()) null else CustomAccessibilityAction(nextLabel) { deck.released(Swipe.Forward); true },
                if (places.isEmpty()) null else CustomAccessibilityAction(previousLabel) { deck.released(Swipe.Back); true },
                if (deck.showing != null) CustomAccessibilityAction(standbyLabel) { deck.close(); true } else null,
            )
        },
    )
    if (shownFace != null && clockShown.value > 0f) {
        val locale = currentLocale()
        val dayFormat = remember(locale) { DateTimeFormatter.ofPattern("EEE", locale) }
        val dateFormat = remember(locale) { DateTimeFormatter.ofPattern("d MMM", locale) }
        val event = homeLineNow?.takeIf { it.icon == Glyph.Calendar }?.text
        ClockStandby(
            shownFace,
            ClockMoment(
                moment.now.toLocalTime(), h24, moment.now.format(dayFormat), moment.now.format(dateFormat),
                temp = weather?.let { "${it.nowC}°" }, sky = weather?.summary?.lowercase(locale),
                next = event, alarm = moment.nextAlarm?.takeIf { prefs.showAlarm && it.isAfter(moment.now) }
                    ?.let { spokenTime(it.withZoneSameInstant(moment.now.zone).toLocalTime(), h24) },
            ),
            drift = drift,
            zoom = zoom,
            ink = { still() * clockShown.value * (1f - ringShown.value) * lerp(care.value, 1f, sleep.value) },
            words = homeLineNow?.let { line ->
                RotationWords(
                    stringResource(when (line.icon) {
                        Glyph.Calendar -> R.string.clock_next
                        Glyph.Music -> R.string.clock_playing
                        else -> R.string.clock_heads_up
                    }),
                    line.headline, line.detail,
                )
            },
            mood = if (awake || looking) CloudMood.Up else null,
            shift = if (prefs.shiftClock) digitShift(moment.now.toEpochSecond() / 60) else Offset.Zero,
            onAvatar = { bounds.cloud = it },
        )
    }
    fun answerRing(debounce: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (ring != null && muse.call.value === ring && now < ring.until && (!debounce || !cooldown.cooling(now))) {
            cooldown.mark(now)
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) muse.talk(ring)
            else {
                pending = ring
                askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
    // Answer pressed in the notification: answered here, where the microphone may open, as if tapped.
    val answering by muse.answering.collectAsStateWithLifecycle()
    LaunchedEffect(answering, ring) {
        if (answering != null && answering === ring) {
            muse.answeringHandled()
            answerRing(debounce = false)
        }
    }
    val ringVisible by remember { derivedStateOf { ringShown.value > 0f } }
    if (ring != null || ringVisible) {
        RingingLayout(
            name = stringResource(R.string.ring_name),
            faceLabel = stringResource(R.string.face_ringing),
            lightAngle = lightAngleAt(moment.now.toLocalTime()),
            // Woken properly, even at night: it's calling.
            pose = {
                val t = seconds.doubleValue
                poseAt(t, 1f, sleep.value * (1f - RING_WAKES), 0f, 0f)
                    .talking(t, 0f, 0f, 0f, 0f, ringing = 1f)
            },
            since = { seconds.doubleValue - ringAt },
            onAnswer = { answerRing(debounce = true) },
            onDecline = {
                val now = SystemClock.uptimeMillis()
                if (ring != null && muse.call.value === ring && now < ring.until && !cooldown.cooling(now)) {
                    cooldown.mark(now)
                    haptics.performHapticFeedback(HapticFeedbackType.Reject)
                    muse.decline(ring)
                }
            },
            night = night,
            onTouch = { touches++ },
            modifier = Modifier.graphicsLayer {
                alpha = ringShown.value
                val s = lerp(1.04f, 1f, ringShown.value)
                scaleX = s; scaleY = s
            },
        )
    }
    ExpressiveSheet(
        deck.customizing,
        modifier = if (deck.customizing) Modifier else Modifier.clearAndSetSemantics {},
    ) {
        Customize(
            prefs, h24,
            onChange = { change ->
                if (!deck.customizing) return@Customize
                deck.touched()
                store.customize(change, allowRingAway) { muse.relink() }
            },
            onDone = deck::closeCustomize, onTouch = deck::touched,
            musicAccess = playback.granted, onMusicSettings = { if (deck.customizing) playback.settings() },
        )
    }
    ExpressiveSheet(
        deck.writing,
        modifier = if (deck.writing) Modifier else Modifier.clearAndSetSemantics {},
    ) {
        val full = shelved.any { it is JournalCard && it.fullOn(now.toLocalDate()) }
        JournalWrite(
            moment.now.toLocalDate(), deck.draftTitle, deck.draftBody, deck.writingEvening,
            onTitle = deck::editTitle, onBody = deck::editBody, full = full,
            onSave = {
                if (deck.saveDraft(full) { title, body -> context.writeJournal(title, body) }) {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
            },
            onCancel = deck::cancelWriting, onTouch = deck::touched,
        )
    }
    } }
}

/** Opens Android's switch for full-screen alerts if it's off (Android 14 and later ask for it separately). */
private fun offerFullScreen(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    if (context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) return
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", context.packageName, null)),
        )
    }
}

/** A stale button must not spend the next invitation's tap window or confirm an expired answer. */
internal fun Call.canRespondTo(ring: Call.Ringing, now: Long, turnedAt: Long): Boolean =
    this === ring && now < ring.until && now - turnedAt >= DOUBLE_TAP_MS

internal fun callFeedback(previous: Call, next: Call): HapticFeedbackType? = when {
    // At once when it hears its name, so it never has to be said twice, and not again as the call connects.
    next == Call.Heard && previous != Call.Heard -> HapticFeedbackType.Confirm
    next is Call.On && previous !is Call.On && previous != Call.Heard -> HapticFeedbackType.Confirm
    next is Call.Failed && previous != next -> HapticFeedbackType.Reject
    next == Call.None && previous.active -> HapticFeedbackType.GestureEnd
    else -> null
}

@Composable
private fun moodAsState(on: Boolean): State<Float> = animateFloatAsState(if (on) 1f else 0f, tween(380), label = "mood")

/** The voice being heard, smoothed so the face moves like something soft: quick to rise, slower to fall. */
@Composable
private fun rememberVoice(on: Boolean, voice: () -> Float): State<Float> {
    val level = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(on) {
        if (!on) { level.floatValue = 0f; return@LaunchedEffect }
        var last = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val to = voice()
            val settle = if (to > level.floatValue) 0.045f else 0.13f
            level.floatValue += (to - level.floatValue) * (1f - exp(-(frame - last) / 1e9f / settle))
            last = frame
        }
    }
    return level
}

/**
 * The conversation's frames: every vsync while something moves, and a few a second with Remove animations on.
 * Returns null once the mound has sunk away and nothing said is left, so it costs nothing then.
 */
@Composable
private fun rememberListening(muse: Muse, call: Call, moving: Boolean, giveWay: () -> Unit, dim: () -> Float, night: () -> Float): Listening? {
    if (!call.active) return null
    val on = call == Call.On.Listening || call == Call.Starting || call == Call.Heard
    val field = remember { Listening() }
    val replying = call == Call.On.Speaking
    val voice = muse::voice
    // What both of them say, straight into the field: nothing else sees or keeps it.
    val clear by rememberUpdatedState(giveWay)
    DisposableEffect(muse, field) {
        // Their words take the place of whatever card is up, whether they cut in or Muse had finished.
        field.onBegin = { clear() }
        val cut: () -> Unit = { field.hush(); clear() }
        val hear: (List<String>, Boolean) -> Unit = field::hear
        val sounding: (Float) -> Unit = field::sounding
        val say: (String?) -> Unit = { text -> if (text == null) field.hush() else field.say(text) }
        muse.onCut = cut
        muse.onHeard = hear
        muse.onSpoken = say
        muse.onVoice = sounding
        onDispose {
            if (muse.onCut === cut) muse.onCut = null
            if (muse.onHeard === hear) muse.onHeard = null
            if (muse.onSpoken === say) muse.onSpoken = null
            if (muse.onVoice === sounding) muse.onVoice = null
        }
    }
    var shown by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    val level by rememberUpdatedState(voice)
    val dimNow by rememberUpdatedState(dim)
    val nightNow by rememberUpdatedState(night)
    LaunchedEffect(field, on, replying, moving, owner) {
        field.on = on
        field.replying = replying
        field.moving = moving
        if (!on && !field.busy) { shown = false; return@LaunchedEffect }
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (field.on || field.busy) {
                shown = true
                if (!moving) delay(STILL_FRAME_MS) else if (field.settled) delay(SLOW_FRAME_MS)
                val frame = withFrameNanos { it }
                // Slow frames still count in full, so nothing said lingers longer than it should.
                var step = (frame - last) / 1e9f
                last = frame
                field.voice = if (on) level() else 0f
                field.dim = dimNow()
                field.night = nightNow()
                while (step > 0f) { field.advance(step); step -= 0.1f }
                field.clock.longValue = frame
            }
            shown = false
        }
    }
    return if (shown) field else null
}

/** The one line, while there's a call to talk about. */
@Composable
private fun callText(call: Call, justMet: Boolean, missed: Boolean): String? = when (call) {
    Call.None -> null
    is Call.Ringing -> R.string.call_ringing
    Call.Missed -> R.string.call_missed
    Call.Starting -> if (missed) R.string.call_how_to_end else R.string.call_starting
    Call.Heard -> if (missed) R.string.call_how_to_end else R.string.call_listening
    is Call.On if missed -> R.string.call_how_to_end
    Call.On.Listening -> if (justMet) R.string.call_listening_first else R.string.call_listening
    Call.On.Thinking -> R.string.call_thinking
    Call.On.Speaking -> R.string.call_speaking
    is Call.Failed -> when (call.why) {
        Call.Why.NoMicrophone -> R.string.call_no_microphone
        Call.Why.MicrophoneBlocked -> R.string.call_microphone_blocked
        Call.Why.Audio -> R.string.call_audio
        Call.Why.Refused -> R.string.call_refused
        Call.Why.Unreachable -> R.string.call_unreachable
        Call.Why.Dropped -> R.string.call_dropped
    }
}?.let { stringResource(it) }

/**
 * Seconds for the face to move by. This screen is on all day, so breathing gets about 12 frames a
 * second and only blinks, glances and waking get every frame. Stops while the app is out of sight.
 */
@Composable
internal fun rememberFaceClock(pace: Pace): DoubleState {
    val seconds = remember { mutableDoubleStateOf(0.0) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(pace, owner) {
        if (pace == Pace.Still) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (true) {
                // Count time spent dispatching this frame against its budget. Always draw on vsync.
                val wait = frameDelayMs(pace, seconds.doubleValue, System.nanoTime() - last)
                if (wait > 0) delay(wait)
                val frame = withFrameNanos { it }
                seconds.doubleValue += (frame - last) / 1e9
                last = frame
            }
        }
    }
    return seconds
}

internal fun frameDelayMs(pace: Pace, seconds: Double, elapsedNs: Long): Long {
    if (pace == Pace.Awake || (pace == Pace.Resting && eyesMoveSoon(seconds))) return 0
    return (SLOW_FRAME_MS - elapsedNs.coerceAtLeast(0) / 1_000_000).coerceAtLeast(0)
}

internal enum class Pace { Still, Asleep, Resting, Awake }

/** Reads once synchronously for frame 1 and avoids a duplicate read when collection starts right after. */
@Composable
internal fun rememberMoment(context: Context = LocalContext.current): State<Moment> {
    val initial = remember(context) {
        val readAt = SystemClock.elapsedRealtime()
        context.readMoment() to readAt
    }
    val stream = remember(context, initial) {
        context.moments(skipInitial = reuseOnce(initial.first, initial.second))
    }
    return stream.collectAsStateWithLifecycle(initial.first)
}

/** Glides to each minute's position too slowly to notice, on the face's own frames so it costs none extra. */
@Composable
internal fun rememberDrift(now: ZonedDateTime, seconds: DoubleState, moving: Boolean): () -> Offset {
    val minute = now.toEpochSecond() / 60
    return rememberGlide(minute, remember(minute) { driftAt(minute).let { (x, y) -> Offset(x, y) } }, seconds, moving)
}

/** [zoomAt], at the same unnoticeable pace as the drift. */
@Composable
internal fun rememberZoom(now: ZonedDateTime, seconds: DoubleState, moving: Boolean): () -> Float {
    val minute = now.toEpochSecond() / 60
    val at = rememberGlide(minute, remember(minute) { Offset(zoomAt(minute), 0f) }, seconds, moving)
    return { at().x }
}

@Composable
private fun rememberGlide(minute: Long, target: Offset, seconds: DoubleState, moving: Boolean): () -> Offset {
    var glide by remember { mutableStateOf(Glide(target, target, 0.0)) }
    LaunchedEffect(minute, moving) {
        val here = if (moving) glide.at(seconds.doubleValue) else target
        val start = seconds.doubleValue
        glide = Glide(here, target, start)
        // Once settled, the translation layer can stop observing every breath.
        if (here != target) {
            snapshotFlow { seconds.doubleValue }.first { it - start >= DRIFT_S }
            glide = Glide(target, target, start)
        }
    }
    return { if (glide.from == glide.to) glide.to else glide.at(seconds.doubleValue) }
}

internal data class Glide(val from: Offset, val to: Offset, val since: Double) {
    fun at(seconds: Double): Offset =
        lerp(from, to, FastOutSlowInEasing.transform(((seconds - since) / DRIFT_S).coerceIn(0.0, 1.0).toFloat()))
}

@Composable
private fun rememberApproach(proximity: Boolean, motion: Boolean, standby: Boolean): Boolean {
    if (!standby || (!proximity && !motion)) return false
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var nearby by remember(proximity, motion) { mutableStateOf(false) }
    LaunchedEffect(owner, proximity, motion) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                context.approaches(proximity, motion).collect {
                    nearby = true
                    delay(5_000)
                    nearby = false
                }
            } finally {
                nearby = false
            }
        }
    }
    return nearby
}

/** Sleep between transitions. A long call still gets the face and clock protection. */
@Composable
private fun rememberDisplayCare(touches: Int, idleDim: Boolean, microDim: Boolean): State<Float> {
    val since = remember(touches) { SystemClock.elapsedRealtime() }
    val owner = LocalLifecycleOwner.current
    var target by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(owner, since, idleDim, microDim) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val idle = SystemClock.elapsedRealtime() - since
                target = displayInk(idle, idleDim, microDim)
                val wait = nextDisplayCareDelayMs(idle, idleDim, microDim) ?: break
                delay(wait)
            }
        }
    }
    return animateFloatAsState(target, tween(4_000), label = "displayCare")
}

/** Follows the light in the room, for this app only. Without a light sensor the phone's setting stays. */
@Composable
private fun MatchTheRoom(night: Boolean, awake: Boolean, ringing: Boolean = false) {
    val window = LocalActivity.current?.window ?: return
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lux by produceState<Float?>(null, owner, context) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                context.roomLight().collect { value = it }
            } finally {
                value = null
            }
        }
    }
    val level = remember { Animatable(-1f) }
    // Bright enough to notice from across the room while Muse calls, still gentle in the dark.
    val target = lux?.let { brightnessFor(it, night, awake).let { b -> if (ringing) maxOf(b, ringBrightness(night)) else b } } ?: return
    DisposableEffect(window) {
        val previous = window.attributes.screenBrightness
        onDispose { window.attributes = window.attributes.apply { screenBrightness = previous } }
    }
    // Ignore flicker, so a passing shadow doesn't make the screen pulse.
    var settled by remember { mutableStateOf(target) }
    if (abs(target - settled) > maxOf(0.008f, settled * 0.15f)) settled = target
    LaunchedEffect(settled) {
        level.matchBrightness(settled, awake) { brightness ->
            window.attributes = window.attributes.apply { screenBrightness = brightness }
        }
    }
}

internal suspend fun Animatable<Float, AnimationVector1D>.matchBrightness(
    target: Float, awake: Boolean, applyLevel: (Float) -> Unit,
) {
    // First reading and unchanged targets need one window update, without a frame loop.
    if (value < 0f) snapTo(target)
    if (value != target) animateTo(target, tween(if (awake) 350 else 1_800)) { applyLevel(value) }
    applyLevel(target)
}

@Composable
internal fun clockText(at: ZonedDateTime, h24: Boolean): String {
    val locale = currentLocale()
    val formatter = remember(h24, locale) { DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h:mm", locale) }
    return at.format(formatter)
}

@Composable
internal fun lineText(glance: Glance, now: ZonedDateTime, h24: Boolean): String = when (glance) {
    is Glance.LowBattery -> stringResource(R.string.battery_low, glance.percent)
    is Glance.Alarm -> {
        val locale = currentLocale()
        val formatter = remember(h24, locale) { DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h:mm a", locale) }
        stringResource(R.string.alarm_at, glance.at.withZoneSameInstant(now.zone).format(formatter))
    }
    Glance.Date -> {
        val locale = currentLocale()
        val formatter = remember(locale) {
            DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
        }
        now.format(formatter)
    }
}

private class TouchBounds {
    var screen: LayoutCoordinates? = null
    var face: LayoutCoordinates? = null
    /** The cloud on a gallery clock face, while one is up. */
    var cloud: LayoutCoordinates? = null
    var clockUp = false
}

@Composable
private fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** "4:05", then "1:02:07" past an hour. */
internal fun elapsedText(s: Long): String =
    if (s < 3_600) String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", s / 3_600, s / 60 % 60, s % 60)

internal fun ringBrightness(night: Boolean): Float = if (night) 0.22f else 0.55f

private const val AWAKE_MS = 8_000L
/** A missed call is never left up all day. */
private const val MISSED_MS = 12 * 60 * 60_000L
/** How far the ringing face lifts out of night, 0 to 1. */
private const val RING_WAKES = 0.75f
private const val FAILURE_MS = 7_000L
private const val HINT_MS = 6_000L
private const val CALL_INK = 0.6f
private const val CALL_LINE_INK = 0.85f
private const val ALONE_MS = 10 * 60_000L
/** The listening field at night, against the day. */
private const val NIGHT_GLOW = 0.35f
private const val STILL_FRAME_MS = 250L
/** Cards are lit for a moment, a little under full; at night they keep to the woken face's low light. */
private const val CARD_INK = 0.92f
internal const val CARD_NIGHT_INK = 0.6f

/** Slightly under 1/12 s, to land on that frame instead of the one after it. */
private const val SLOW_FRAME_MS = 73L
internal const val DRIFT_S = 6.0

private const val EVENING_FILE = "journal_prompt"
private const val EVENING_ASKED = "asked_on"
