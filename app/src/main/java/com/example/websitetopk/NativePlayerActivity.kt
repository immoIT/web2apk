package com.example.websitetopk

import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import androidx.media3.ui.DefaultTimeBar
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.FilteringMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.util.concurrent.Executors

@androidx.annotation.OptIn(UnstableApi::class)
class NativePlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var subBtn: Button
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var id: String
    private var title = "Video"
    private var audioTracks = emptyList<JSONObject>()
    private var subtitles = emptyList<JSONObject>()
    private var audio: JSONObject? = null
    private var subtitle: JSONObject? = null
    private var resumeMs = 0L
    private var playWhenReady = true
    private var loadedOptions = false
    private val prefs by lazy { getSharedPreferences("bolt_resume", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getStringExtra("id").orEmpty()
        title = intent.getStringExtra("title") ?: "Video"
        if (id.isBlank()) { finish(); return }
        resumeMs = if (getSharedPreferences("bolt_ui",MODE_PRIVATE).getBoolean("start_beginning",false)) 0L else prefs.getLong(id,0L)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
        fun glass():GradientDrawable=GradientDrawable().apply {
            setColor(Color.argb(180,0,0,0));cornerRadius=dp(12).toFloat();setStroke(dp(1),Color.argb(95,255,255,255))
        }
        val root=FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView=PlayerView(this).apply {
            useController=true
            setControllerShowTimeoutMs(3000)
            setControllerAutoShow(true)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setShowNextButton(false); setShowPreviousButton(false)
            isFocusable=true
        }
        root.addView(playerView,FrameLayout.LayoutParams(-1,-1))
        playerView.findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.apply {
            setPlayedColor(Color.rgb(13,110,253))
            setBufferedColor(Color.argb(140,255,255,255))
            setScrubberColor(Color.WHITE)
            setUnplayedColor(Color.argb(85,255,255,255))
        }
        val head=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(12),dp(8),dp(10),dp(8));background=glass()
        }
        status=TextView(this).apply {
            text=title;textSize=15f;setTextColor(Color.WHITE);maxLines=2
            ellipsize=TextUtils.TruncateAt.END;setPadding(dp(4),0,dp(6),0)
        }
        head.addView(status,LinearLayout.LayoutParams(0,-2,1f))
        val close=Button(this).apply {
            text="×";contentDescription="Close player";setTextColor(Color.WHITE);textSize=20f
            background=glass();backgroundTintList=null;minHeight=dp(38);minWidth=dp(40);minimumWidth=dp(40);minimumHeight=dp(38)
            setOnClickListener { finish() }
        }
        val settingsControl=playerView.findViewById<View>(androidx.media3.ui.R.id.exo_settings)
        if(settingsControl!=null) {
            settingsControl.setOnClickListener { showPlayerSettings() }
            settingsControl.contentDescription="Player settings"
        } else {
            val gear=Button(this).apply {
                text="⚙";contentDescription="Player settings";setTextColor(Color.WHITE);textSize=18f
                background=glass();backgroundTintList=null;minimumWidth=dp(40);minWidth=dp(40)
                setOnClickListener {showPlayerSettings()}
            }
            head.addView(gear,LinearLayout.LayoutParams(dp(42),dp(40)))
        }
        head.addView(close,LinearLayout.LayoutParams(dp(42),dp(40)))
        root.addView(head,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply { setMargins(dp(10),dp(8),dp(10),0) })
        val actions=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER
            background=glass();setPadding(dp(5),dp(2),dp(5),dp(2))
        }
        fun action(label:String,f:()->Unit):Button=Button(this).apply {
            text=label;isAllCaps=false;isFocusable=true;setTextColor(Color.WHITE)
            background=glass();backgroundTintList=null;minHeight=dp(34);minimumHeight=dp(34);minWidth=0;minimumWidth=0
            textSize=12f;setPadding(dp(6),0,dp(6),0)
            setOnClickListener{f()}
            actions.addView(this,LinearLayout.LayoutParams(0,dp(40),1f).apply {setMargins(dp(3),dp(2),dp(3),dp(2))})
        }
        subBtn=action("Subtitles"){chooseSubtitles()}
        action("Fit / Fill") {
            playerView.resizeMode=if(playerView.resizeMode==androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT)
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM else androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        action("Retry"){savePosition();prepare(resumeMs,true)}
        root.addView(actions,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {
            setMargins(dp(10),0,dp(10),dp(78))
        })
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            head.visibility=visibility; actions.visibility=visibility
        })
        setContentView(root)
        playerView.requestFocus()
        playerView.showController()
        fetchOptions()
    }

    private fun createPlayer(): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(20_000, 90_000, 2_000, 4_000)
            .build()
        return ExoPlayer.Builder(this).setLoadControl(loadControl).build().apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    status.text = when (playbackState) {
                        Player.STATE_BUFFERING -> "$title  •  Buffering"
                        Player.STATE_READY -> title
                        Player.STATE_ENDED -> "$title  •  Finished"
                        else -> title
                    }
                    if (playbackState == Player.STATE_ENDED) prefs.edit().remove(id).apply()
                }
                override fun onPlayerError(error: PlaybackException) {
                    status.text = "$title  •  Playback unavailable. Retry or select another audio track."
                    android.util.Log.w("BoltNative", "Playback error ${error.errorCodeName}")
                    if (audio != null) {
                        Toast.makeText(this@NativePlayerActivity, "External audio failed. Select original audio or Retry.", Toast.LENGTH_LONG).show()
                    }
                }
            })
        }
    }

    private fun prepare(position: Long, shouldPlay: Boolean) {
        if (isFinishing) return
        val p = player ?: createPlayer().also { player = it; playerView.player = it }
        val http = DefaultHttpDataSource.Factory().setUserAgent("BoltServerAndroid/1.3")
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(45_000)
        val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
        val videoItem = MediaItem.fromUri(BoltApi.stream(id))
        val videoSrc = factory.createMediaSource(videoItem)
        val sources = mutableListOf<MediaSource>()
        val ext = audio
        if (ext == null) sources.add(videoSrc)
        else {
            sources.add(FilteringMediaSource(videoSrc, C.TRACK_TYPE_VIDEO))
            sources.add(FilteringMediaSource(factory.createMediaSource(MediaItem.fromUri(BoltApi.stream(ext.optString("id")))), C.TRACK_TYPE_AUDIO))
        }
        subtitle?.let { sub ->
            val name = sub.optString("name").lowercase()
            val mime = when {
                name.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
                name.endsWith(".ass") || name.endsWith(".ssa") -> MimeTypes.TEXT_SSA
                else -> MimeTypes.TEXT_VTT
            }
            val config = MediaItem.SubtitleConfiguration.Builder(Uri.parse(BoltApi.stream(sub.optString("id"))))
                .setMimeType(mime).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            sources.add(SingleSampleMediaSource.Factory(DefaultDataSource.Factory(this, http)).createMediaSource(config, C.TIME_UNSET))
        }
        val source = if (sources.size == 1) sources[0] else MergingMediaSource(*sources.toTypedArray())
        p.setMediaSource(source, position.coerceAtLeast(0L))
        p.prepare()
        p.playWhenReady = shouldPlay
        subBtn.text = if (subtitle == null) "SUBS · Off" else "SUBS · On"
    }

    private fun fetchOptions() {
        executor.execute {
            val a = runCatching { BoltApi.arr("/get_folder_audio/" + Uri.encode(id)).objects() }.getOrDefault(emptyList())
            val s = runCatching { BoltApi.arr("/get_subs/" + Uri.encode(id)).objects() }.getOrDefault(emptyList())
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    audioTracks = a; subtitles = s; loadedOptions = true
                }
            }
        }
    }

    private fun showPlayerSettings() {
        val currentAudio=audio?.optString("name") ?: "Original audio"
        val speed=player?.playbackParameters?.speed ?: 1f
        val options=arrayOf("Audio track  •  "+currentAudio,"Playback speed  •  "+speed+"×")
        AlertDialog.Builder(this).setTitle("Player settings").setItems(options){_,index->
            if(index==0) chooseAudio() else choosePlaybackSpeed()
        }.setNegativeButton("Close",null).show()
    }
    private fun choosePlaybackSpeed() {
        val p=player ?: return
        val values=floatArrayOf(.25f,.5f,.75f,1f,1.25f,1.5f,1.75f,2f)
        AlertDialog.Builder(this).setTitle("Playback speed").setSingleChoiceItems(values.map { "${it}×" }.toTypedArray(),
            values.indexOfFirst { it == p.playbackParameters.speed }){dialog,which->
            p.setPlaybackSpeed(values[which]);dialog.dismiss()
        }.setNegativeButton("Cancel",null).show()
    }
    private fun chooseAudio() {
        if (!loadedOptions) { Toast.makeText(this, "Loading audio tracks…", Toast.LENGTH_SHORT).show(); return }
        val embedded=if(audio==null) player?.currentTracks?.groups.orEmpty().filter { it.type==C.TRACK_TYPE_AUDIO }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { index -> group to index }
        } else emptyList()
        val labels=mutableListOf("Original audio (automatic)")
        labels.addAll(embedded.mapIndexed { i,(group,index) ->
            val format=group.getTrackFormat(index)
            format.label ?: format.language?.takeUnless {it=="und"} ?: "Embedded audio "+(i+1)
        })
        labels.addAll(audioTracks.map {it.optString("name")})
        val chosen=if(audio!=null) 1+embedded.size+audioTracks.indexOf(audio) else {
            val trackOverride=player?.trackSelectionParameters?.overrides?.values?.firstOrNull { it.type==C.TRACK_TYPE_AUDIO }
            if(trackOverride==null) 0 else embedded.indexOfFirst { (g,i)->g.mediaTrackGroup==trackOverride.mediaTrackGroup && i in trackOverride.trackIndices }+1
        }
        AlertDialog.Builder(this).setTitle("Audio track").setSingleChoiceItems(labels.toTypedArray(),chosen){dialog,which->
            val p=player
            if(which in 1..embedded.size && p!=null) {
                val (group,index)=embedded[which-1]
                p.trackSelectionParameters=p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .addOverride(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup,index)).build()
            } else {
                val next=if(which==0) null else audioTracks[which-embedded.size-1]
                if(p!=null) p.trackSelectionParameters=p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
                if(next!=audio) {savePosition();audio=next;prepare(resumeMs,playWhenReady)}
            }
            dialog.dismiss()
        }.setNegativeButton("Cancel",null).show()
    }
    private fun chooseSubtitles() {
        if (!loadedOptions) { Toast.makeText(this, "Loading subtitles…", Toast.LENGTH_SHORT).show(); return }
        val labels = listOf("Off") + subtitles.map { it.optString("name") }
        AlertDialog.Builder(this).setTitle("Subtitles").setSingleChoiceItems(labels.toTypedArray(),
            if (subtitle == null) 0 else subtitles.indexOf(subtitle) + 1) { dialog, which ->
            savePosition(); subtitle = if (which == 0) null else subtitles[which - 1]
            prepare(resumeMs, playWhenReady); dialog.dismiss()
        }.setNegativeButton("Cancel", null).show()
    }
    private fun savePosition() {
        player?.let {
            resumeMs = it.currentPosition.coerceAtLeast(0L)
            playWhenReady = it.playWhenReady
            if (it.playbackState != Player.STATE_ENDED && resumeMs > 0L) prefs.edit().putLong(id, resumeMs).apply()
        }
    }
    override fun onStart() { super.onStart(); if (::id.isInitialized) prepare(resumeMs, playWhenReady) }
    override fun onStop() { savePosition(); playerView.player = null; player?.release(); player = null; super.onStop() }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
}
