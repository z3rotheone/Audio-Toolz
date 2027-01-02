@file:OptIn(UnstableApi::class, ExperimentalApi::class)

package com.z3rotheone.avt.video

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import com.z3rotheone.avt.dsp.MusicSource
import com.z3rotheone.avt.media.PreviewPlayer
import kotlin.math.abs

/**
 * Plays the edit on screen: the clips one after another at their own speed and volume, with
 * the attached song alongside. Positions are seconds of the finished video.
 */
class VideoPreview(context: Context, private val onChange: () -> Unit, private val onProblem: (String) -> Unit) {
    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus= */ true
        )
        .setHandleAudioBecomingNoisy(true)
        // Without this a paused player only looks up once a second when it is near the end of a clip,
        // and the picture there shows up to two seconds late.
        .experimentalSetDynamicSchedulingEnabled(true)
        .build()
    private val sources = DefaultMediaSourceFactory(context)
    private val music = PreviewPlayer(context, ownFocus = false) {}

    private var project = Project()
    /** While a clip's edge is being dragged: that clip, playing from its uncut source. */
    private var peeking: Clip? = null

    /** The screen area is ready to draw on. Decoders started before that can stay black. */
    private var screen = false
    private var waiting = false
    private var blind = false // started without one
    private var released = false
    private val main = Handler(Looper.getMainLooper())

    /**
     * Past the last frame of a clip there is nothing left to show, and the player may jump ahead to
     * the first frame of the next one. So it is sent to the last frame instead, [ms] into clip
     * number [clip], and this remembers how many milliseconds further on it was meant to be.
     */
    private class Tail(val clip: Int, val ms: Long, val beyond: Long)

    private var tail: Tail? = null

    /** What the person asked for, whether or not the first frame is ready yet. */
    val isPlaying: Boolean get() = player.playWhenReady && player.playbackState != Player.STATE_ENDED

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = tune()

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && peeking == null) startMusic() else music.pause()
                onChange()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) player.playWhenReady = false
                onChange()
            }

            override fun onSurfaceSizeChanged(width: Int, height: Int) {
                screen = width > 0 && height > 0
                if (!screen) return
                // Moving a running decoder onto the screen is shaky on some phones; starting
                // again with the screen in place always works.
                if (blind) load(project, position) else prepareIfWaiting()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = onChange()

            override fun onPlayerError(error: PlaybackException) {
                player.playWhenReady = false
                onProblem("The preview can't show one of these clips. Saving may still work.")
            }
        })
    }

    /** Loads a changed list of clips, landing on [at]. */
    fun load(p: Project, at: Double) {
        project = p
        peeking = null
        player.setScrubbingModeEnabled(false)
        if (p.clips.isEmpty()) {
            player.stop()
            player.clearMediaItems()
            return
        }
        val i = p.indexAt(at)
        player.setMediaSources(p.clips.map(::source), i, aim(i, at))
        waiting = true
        // A project that opens on a photo may never need the video area, so don't wait for ever.
        if (screen) prepareIfWaiting() else main.postDelayed(::prepareIfWaiting, 1_000)
        tune()
    }

    private fun prepareIfWaiting() {
        if (!waiting) return
        waiting = false
        blind = !screen
        player.prepare()
    }

    /** Takes in changes that don't need the clips loaded again: speed, volume, captions. */
    fun update(p: Project) {
        project = p
        tune()
    }

    private fun source(c: Clip): MediaSource {
        // A photo has nothing to play, so silence keeps time while the screen shows it.
        if (c.photo) return SilenceMediaSource((c.seconds * 1_000_000).toLong())
        val item = MediaItem.Builder().setUri(c.uri).setClippingConfiguration(VideoExporter.clipping(c)).build()
        return sources.createMediaSource(item)
    }

    private fun tune() {
        if (peeking != null) return
        val c = project.clips.getOrNull(player.currentMediaItemIndex) ?: return
        if (player.playbackParameters.speed != c.speed) player.setPlaybackSpeed(c.speed)
        player.volume = project.gainOf(c).coerceIn(0f, 1f)
    }

    val position: Double
        get() {
            val i = player.currentMediaItemIndex
            val c = project.clips.getOrNull(i) ?: return 0.0
            val at = player.currentPosition
            val more = tail?.takeIf { !player.playWhenReady && it.clip == i && abs(it.ms - at) <= 1 }?.beyond ?: 0
            return project.starts[i] + ((at + more) / 1000.0 / c.speed).coerceIn(0.0, c.seconds)
        }

    private fun local(i: Int, sec: Double): Long {
        val c = project.clips[i]
        return ((sec - project.starts[i]).coerceIn(0.0, c.seconds) * c.speed * 1000).toLong()
    }

    /** Where in clip [i] to send the player for [sec], so that there is always one of its frames to show. */
    private fun aim(i: Int, sec: Double): Long {
        val c = project.clips[i]
        val at = local(i, sec)
        // Halfway between the last frame and the one before, as frames don't always come right on time.
        val last = ((c.end - c.start - 1.5 / c.fps.coerceIn(8f, 60f)) * 1000).toLong().coerceAtLeast(0)
        if (c.photo || at <= last) {
            tail = null
            return at
        }
        tail = Tail(i, last, at - last)
        return last
    }

    fun play() {
        if (project.clips.isEmpty()) return
        if (player.playbackState == Player.STATE_ENDED || position > project.seconds - 0.05) seek(0.0)
        player.setScrubbingModeEnabled(false)
        player.play()
    }

    fun pause() = player.pause()

    fun seek(sec: Double) {
        if (project.clips.isEmpty() || peeking != null) return
        val i = project.indexAt(sec)
        player.seekTo(i, aim(i, sec))
        if (player.isPlaying) startMusic()
    }

    /** Faster, rougher seeking while a finger is on the timeline. */
    fun scrub(on: Boolean) {
        if (!released) player.setScrubbingModeEnabled(on)
    }

    /** Shows [sec] of the clip's uncut source, so you can see what a trim will keep. */
    fun peek(c: Clip, sec: Double) {
        if (c.photo) return
        if (peeking?.id != c.id) {
            peeking = c
            tail = null
            player.pause()
            player.setMediaItem(MediaItem.fromUri(c.uri))
            player.prepare()
            player.setScrubbingModeEnabled(true)
        }
        player.seekTo((sec * 1000).toLong())
    }

    // ---- The attached song ----

    private var loaded: Song? = null
    private var loadedSeconds = 0.0

    private fun startMusic() {
        val s = project.song
        if (s == null || s.volume <= 0f) {
            music.pause()
            return
        }
        val total = project.seconds
        if (s != loaded || total != loadedSeconds) {
            loaded = s
            loadedSeconds = total
            val track = s.track()
            music.load { MusicSource(track, (total * s.pcm.sampleRate).toLong()) }
        }
        music.seek((position * s.pcm.sampleRate).toLong())
        music.play()
    }

    /** Called often while playing: nudges the song back if the two have drifted apart. */
    fun keepTogether() {
        val s = project.song ?: return
        if (s != loaded || project.seconds != loadedSeconds) {
            if (player.isPlaying) startMusic()
            return
        }
        if (!player.isPlaying || !music.isPlaying) return
        val at = position
        if (abs(music.position.toDouble() / s.pcm.sampleRate - at) > 0.15) {
            music.seek((at * s.pcm.sampleRate).toLong())
        }
    }

    fun attach(view: TextureView) = player.setVideoTextureView(view)
    fun detach(view: TextureView) = player.clearVideoTextureView(view)

    fun release() {
        waiting = false
        released = true
        music.unload()
        player.release()
    }
}
