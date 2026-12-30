package com.my.interview.input

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

private const val TAG = "HeadsetKeys"

// The system sends this whenever a volume changes. It is not in the public SDK, but it is stable and unprotected.
private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
private const val EXTRA_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
private const val EXTRA_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
private const val EXTRA_PREV_STREAM_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"

enum class KeyDecision {
    /** Not a key this app uses (volume, for example). The system handles it. */
    PASS_ON,

    /** One of our keys, but a repeat or a key-up. Swallowed without doing anything. */
    SWALLOW,

    /** Start a photo. */
    TRIGGER,
}

/** Decides what a headset key press means. Pure, so it can be tested without a headset. */
class HeadsetKeyFilter(
    private val now: () -> Long,
    private val minGapMs: Long = 300,
) {
    private var lastTrigger = Long.MIN_VALUE / 2

    fun decide(keyCode: Int, action: Int, repeatCount: Int): KeyDecision {
        if (keyCode !in TRIGGER_KEYS) return KeyDecision.PASS_ON
        if (action != KeyEvent.ACTION_DOWN || repeatCount != 0) return KeyDecision.SWALLOW
        return if (allowPress()) KeyDecision.TRIGGER else KeyDecision.SWALLOW
    }

    /** True if enough time has passed since the last photo trigger. Used by keys and by volume presses alike. */
    fun allowPress(): Boolean {
        val time = now()
        // Some headsets send the same press twice within a few milliseconds.
        if (time - lastTrigger < minGapMs) return false
        lastTrigger = time
        return true
    }

    companion object {
        val TRIGGER_KEYS = setOf(
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_HEADSETHOOK,
        )
    }
}

/**
 * Tells a headset volume press from other volume changes.
 *
 * A headset's volume buttons do not reach the app as key presses: the headset changes the phone's music volume
 * directly. So a changed music volume is the signal. The volume is kept at [center] so a press always changes it
 * (at the very top or bottom a press would change nothing and could not be seen).
 */
class VolumeButtonFilter(val center: Int) {
    private var ignoreUntil = Long.MIN_VALUE / 2

    /** Call right before the app sets the volume itself, so that change is not mistaken for a press. */
    fun markOwnChange(now: Long, windowMs: Long = 400) {
        ignoreUntil = now + windowMs
    }

    /** [value] is the new volume, [previous] the one before. [phoneKeyRecent] = a button on the phone itself was just pressed. */
    fun isHeadsetPress(value: Int, previous: Int, now: Long, phoneKeyRecent: Boolean): Boolean {
        if (now < ignoreUntil) return false
        if (value < 0 || value == previous || value == center) return false
        return !phoneKeyRecent
    }
}

/** Remembers when a volume button on the phone itself was pressed, so it is not taken for a headset press. */
object PhoneVolumeKeys {
    @Volatile
    private var last = Long.MIN_VALUE / 2

    fun mark(now: Long = SystemClock.elapsedRealtime()) {
        last = now
    }

    fun recent(now: Long, windowMs: Long = 1_000): Boolean = now - last < windowMs
}

/**
 * Makes a Bluetooth headset button take a photo.
 *
 * Android sends headset buttons to the app that most recently played sound (that is why another music app
 * would otherwise keep getting them). So while the Exam screen is open this holds a media session in the
 * "playing" state and plays an endless silent sound. It does not ask for audio focus, so other apps are not paused.
 */
class HeadsetKeys(
    private val context: Context,
    private val onTrigger: () -> Unit,
) {
    private var session: MediaSession? = null
    private var silence: AudioTrack? = null
    private val filter = HeadsetKeyFilter(now = { SystemClock.elapsedRealtime() })
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var volumeFilter: VolumeButtonFilter? = null
    private var volumeReceiver: BroadcastReceiver? = null
    private var originalVolume = -1

    fun start() {
        if (session != null) return
        val s = MediaSession(context, "ExamCompareHeadset")
        s.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val event = IntentCompat.getParcelableExtra(mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    ?: return false
                return when (filter.decide(event.keyCode, event.action, event.repeatCount)) {
                    KeyDecision.PASS_ON -> false
                    KeyDecision.SWALLOW -> true
                    KeyDecision.TRIGGER -> {
                        Log.d(TAG, "headset key ${KeyEvent.keyCodeToString(event.keyCode)} -> photo")
                        onTrigger()
                        true
                    }
                }
            }
        })
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Exam Compare")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Headset button takes a photo")
                .build(),
        )
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                .build(),
        )
        s.isActive = true
        session = s
        silence = startSilence()
        startVolumeWatch()
    }

    /**
     * Headset volume up and down: the headset changes the phone's music volume directly, so a volume change that
     * the app did not cause (and that did not come from the phone's own buttons) starts a photo. The volume is then
     * put back to the middle, and put back to what it was when the Exam screen is left.
     */
    private fun startVolumeWatch() {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max < 3) return
        val center = max / 2
        val vf = VolumeButtonFilter(center)
        volumeFilter = vf
        originalVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        setVolume(center)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getIntExtra(EXTRA_STREAM_TYPE, -1) != AudioManager.STREAM_MUSIC) return
                val now = SystemClock.elapsedRealtime()
                val value = intent.getIntExtra(EXTRA_STREAM_VALUE, -1)
                val previous = intent.getIntExtra(EXTRA_PREV_STREAM_VALUE, -1)
                if (!vf.isHeadsetPress(value, previous, now, PhoneVolumeKeys.recent(now))) return
                Log.d(TAG, "headset volume $previous -> $value")
                if (filter.allowPress()) {
                    Log.d(TAG, "headset volume button -> photo")
                    onTrigger()
                }
                setVolume(center)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(VOLUME_CHANGED_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        volumeReceiver = receiver
    }

    private fun setVolume(level: Int) {
        volumeFilter?.markOwnChange(SystemClock.elapsedRealtime())
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
        } catch (e: SecurityException) {
            Log.w(TAG, "could not change the volume", e)
        }
    }

    /** A one-second silent buffer played in a loop. It only exists to make this app the latest audio player. */
    private fun startSilence(): AudioTrack? = try {
        val sampleRate = 8_000
        val bytes = sampleRate * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes)
            .build()
        track.write(ByteArray(bytes), 0, bytes)
        track.setLoopPoints(0, sampleRate, -1)
        track.play()
        track
    } catch (e: Exception) {
        Log.w(TAG, "silent audio could not start; another music app may keep the headset buttons", e)
        null
    }

    fun stop() {
        volumeReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        volumeReceiver = null
        if (originalVolume >= 0) {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0) }
            originalVolume = -1
        }
        volumeFilter = null
        silence?.let {
            runCatching { it.stop() }
            it.release()
        }
        silence = null
        session?.let {
            it.isActive = false
            it.release()
        }
        session = null
    }
}
