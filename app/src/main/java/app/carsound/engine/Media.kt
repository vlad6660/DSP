package app.carsound

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState

/** Встроенный плеер в шторке и на кнопках руля/магнитолы: медиасессия Android + уведомление с ⏮ ⏯ ⏭. */
object MediaCtl {
    private var ses: MediaSession? = null
    fun session(ctx: Context): MediaSession {
        ses?.let { return it }
        val s = MediaSession(ctx.applicationContext, "CarSound")
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { Engine.player?.let { if (!it.playing) it.resume() } }
            // в журнал: кто ставит плеер на паузу, если не кнопка в приложении (медиакнопка, руль, сама магнитола или другое приложение)
            override fun onPause() { Engine.player?.let { if (it.playing) { Engine.note("Плеер: пауза по команде системы (медиакнопка, руль, магнитола или другое приложение)"); it.pause() } } }
            override fun onStop() { Engine.player?.let { if (it.playing) Engine.note("Плеер: стоп по команде системы") }; Engine.player?.stop() }
            override fun onSkipToNext() { Engine.player?.next() }
            override fun onSkipToPrevious() { Engine.player?.prev() }
            override fun onSeekTo(pos: Long) { Engine.player?.seek(pos) }
        })
        s.isActive = true; ses = s; return s
    }
    /** Есть что показать: плеер играет или стоит на паузе с треком. */
    fun active(): Boolean = Engine.player?.let { it.playing || it.posMs > 0 } == true
    fun update(ctx: Context) {
        val pl = Engine.player ?: return
        val s = session(ctx)
        val t = pl.current()
        // название, исполнитель, альбом и обложка — в шторку и на экран магнитолы (она показывает медиасессию активного плеера)
        val art = cover(ctx, t)
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t?.title ?: "DSP")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, t?.sub?.takeIf { it.isNotBlank() } ?: "DSP").putString(MediaMetadata.METADATA_KEY_ALBUM, t?.album ?: "")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, pl.durMs).apply { if (art != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art) }.build())
        s.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO)
            .setState(if (pl.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, pl.posMs, if (pl.playing) 1f else 0f).build())
    }
    /** Обложка текущего трека: уже загружена — сразу; нет — загрузится в фоне, и шторка обновится ещё раз. */
    private fun cover(ctx: Context, t: Track?): android.graphics.Bitmap? {
        if (t?.uri == null) return null
        return Art.get(ctx, t, 320) { b -> if (b != null && Engine.player?.current() === t) Engine.player?.onMedia?.invoke() } }
    private fun act(ctx: Context, a: String, code: Int) = PendingIntent.getService(ctx, code, Intent(ctx, EngineService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    /** Уведомление в стиле медиаплеера (то же, что держит службу). */
    fun notification(ctx: Context, base: Notification.Builder): Notification.Builder {
        val pl = Engine.player ?: return base
        update(ctx)
        val t = pl.current()
        cover(ctx, t)?.let { base.setLargeIcon(it) }
        return base.setContentTitle(t?.title ?: "DSP").setContentText(t?.sub?.takeIf { it.isNotBlank() } ?: L.t("DSP · свой движок"))
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, android.R.drawable.ic_media_previous), L.t("Назад"), act(ctx, "mprev", 21)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, if (pl.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play), L.t(if (pl.playing) "Пауза" else "Играть"), act(ctx, "mpp", 22)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, android.R.drawable.ic_media_next), L.t("Вперёд"), act(ctx, "mnext", 23)).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session(ctx).sessionToken).setShowActionsInCompactView(0, 1, 2))
            .setOngoing(pl.playing)
    }
}
