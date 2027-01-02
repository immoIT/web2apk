package com.example.websitetopk

import android.net.Uri
import android.content.Intent
import android.provider.OpenableColumns
import android.widget.EditText
import android.text.InputType
import androidx.appcompat.app.AlertDialog
import android.content.res.ColorStateList
import android.media.audiofx.AudioEffect
import android.media.audiofx.LoudnessEnhancer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.ProgressBar
import android.widget.ScrollView
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.widget.FrameLayout
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import androidx.media3.ui.DefaultTimeBar
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.common.MediaItem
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.Future

@androidx.annotation.OptIn(UnstableApi::class)
class NativePlayerActivity : AppCompatActivity() {
    private companion object {const val REQUEST_SUBTITLE_FILE=7011}
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var loadingIndicator: ProgressBar
    private var playbackLoading=true
    private var renderedFirstFrame=false
    private var previouslyPresented=false
    private var playbackFailed=false
    private var sourceTransition=false
    private var closingOnEnd=false
    private lateinit var status: TextView
    private lateinit var root: FrameLayout
    private lateinit var subBtn: ImageButton
    private lateinit var volumeBtn: ImageButton
    private lateinit var zoomBtn: ImageButton
    private lateinit var subtitleOverlay: SubtitleView
    private lateinit var head: LinearLayout
    private lateinit var actions: LinearLayout
    private var volumeSlider: SeekBar? = null
    private var volumeValue: TextView? = null
    private var volumePercent = PlaybackLogic.NORMAL_VOLUME
    private var loudness: LoudnessEnhancer? = null
    private var loudnessSession = 0
    private var boosted = false
    private var volumeUpdating = false
    private var zoomPercent = 100
    private var fillScreen = false
    private var subtitleSizePercent = 100
    private var subtitleIndex: TimedCueIndex<Cue>? = null
    private var subtitleOffsetUs = 0L
    private var subtitleGeneration = 0
    private var subtitleLoad: Future<*>? = null
    private val subtitleExecutor = Executors.newSingleThreadExecutor()
    private lateinit var externalStore: ExternalSubtitleStore
    private var externalTracks=emptyList<JSONObject>()
    private val uploadedThisSession=linkedMapOf<String,JSONObject>()
    private val uploadedLocalToDrive=mutableMapOf<String,JSONObject>()
    private val uploadExecutor=Executors.newSingleThreadExecutor()
    private val uploadingTracks=mutableSetOf<String>()
    private var subtitleMenuOpen=false
    private val subtitleSyncPrefs by lazy {getSharedPreferences("bolt_subtitle_sync",MODE_PRIVATE)}
    private val externalMetaPrefs by lazy {getSharedPreferences("bolt_external_subtitle",MODE_PRIVATE)}
    private val externalMetaKey get()=ExternalSubtitleSource.digest(id.toByteArray(Charsets.UTF_8))
    private var lastCues: List<Cue> = emptyList()
    private val playbackHandler = Handler(Looper.getMainLooper())
    private var lastPositionSave = 0L
    private val playbackTick = object : Runnable {
        override fun run() {
            if (player == null || isFinishing || isDestroyed) return
            renderSubtitles()
            val now = SystemClock.elapsedRealtime()
            if (now - lastPositionSave >= 5_000L) {
                savePosition()
                lastPositionSave = now
            }
            playbackHandler.postDelayed(this, 100L)
        }
    }
    private var optionPanel: View? = null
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
    // Track selection is independent of the saved playback position. An empty ID means Off.
    private val subtitlePrefs by lazy { getSharedPreferences("bolt_subtitle_selection", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getStringExtra("id").orEmpty()
        title = intent.getStringExtra("title") ?: "Video"
        if (id.isBlank()) { finish(); return }
        externalStore=ExternalSubtitleStore(this,id)
        val savedExternalId=externalMetaPrefs.getString("$externalMetaKey.id",null)
        val savedExternalName=externalMetaPrefs.getString("$externalMetaKey.name",null)
        externalTracks=runCatching{org.json.JSONArray(externalMetaPrefs.getString("$externalMetaKey.tracks","[]")).objects()}
            .getOrDefault(emptyList()).filter{it.optString("id").startsWith("external:")}
        // Migrate the v1.7.8 locally imported track rather than losing it on upgrade.
        if(!savedExternalId.isNullOrBlank()&&!savedExternalName.isNullOrBlank()&&externalTracks.none{it.optString("id")==savedExternalId})
            externalTracks=externalTracks+externalJson(savedExternalId,savedExternalName)
        saveExternalTracks()
        val startBeginning = getSharedPreferences("bolt_ui", MODE_PRIVATE).getBoolean("start_beginning", false)
        resumeMs = PlaybackLogic.initialPosition(startBeginning, prefs.getLong(id, 0L), savedInstanceState?.getLong("resume_ms"))
        playWhenReady = savedInstanceState?.getBoolean("play_when_ready", true) ?: true
        volumePercent = savedInstanceState?.getInt("volume_pct", PlaybackLogic.NORMAL_VOLUME) ?: PlaybackLogic.NORMAL_VOLUME
        zoomPercent = savedInstanceState?.getInt("zoom_pct", 100) ?: 100
        fillScreen = savedInstanceState?.getBoolean("fill_screen", false) ?: false
        subtitleSizePercent = getSharedPreferences("bolt_ui", MODE_PRIVATE).getInt("subtitle_size_percent", 100)
            .let { if (it in PlaybackLogic.SUBTITLE_SIZES) it else 100 }
        getSharedPreferences("bolt_ui",MODE_PRIVATE).edit().putString("last_id",id).putString("last_title",title).apply()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        root=FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView=PlayerView(this).apply {
            useController=false
            setControllerShowTimeoutMs(3000)
            setControllerAutoShow(true)
            // A dedicated loader covers preparation before ExoPlayer reaches BUFFERING.
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            setShowNextButton(false); setShowPreviousButton(false)
            isFocusable=true
        }
        root.addView(playerView,FrameLayout.LayoutParams(-1,-1))
        playerView.addOnLayoutChangeListener { _,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom ->
            if(right-left!=oldRight-oldLeft||bottom-top!=oldBottom-oldTop) {
                applyZoom()
                applySubtitleSize()
            }
        }
        // External subtitles are rendered independently of the media timeline.
        // A missing or malformed subtitle file can never stop the video/audio player.
        playerView.subtitleView?.visibility = View.GONE
        subtitleOverlay = SubtitleView(this).apply {
            visibility = View.GONE
            isFocusable = false
            isClickable = false
            setUserDefaultStyle()
            setApplyEmbeddedFontSizes(false)
            setBottomPaddingFraction(.08f)
        }
        root.addView(subtitleOverlay, FrameLayout.LayoutParams(-1,-1))
        loadingIndicator=ProgressBar(this).apply {
            isIndeterminate=true
            indeterminateTintList=ColorStateList.valueOf(Color.WHITE)
            contentDescription="Loading video"
            isFocusable=false;isClickable=false
        }
        root.addView(loadingIndicator,FrameLayout.LayoutParams(dp(48),dp(48),Gravity.CENTER))
        applySubtitleSize()
        styleNativeControls(playerView)
        playerView.findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.apply {
            setPlayedColor(Color.rgb(13,110,253))
            setBufferedColor(Color.argb(140,255,255,255))
            setScrubberColor(Color.WHITE)
            setUnplayedColor(Color.argb(85,255,255,255))
        }
        head=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(12),dp(8),dp(10),dp(8))
        }
        status=TextView(this).apply {
            text=title;textSize=15f;setTextColor(Color.WHITE);maxLines=2
            ellipsize=TextUtils.TruncateAt.END;setPadding(dp(4),0,dp(6),0)
            setShadowLayer(dp(3).toFloat(),0f,1f,Color.BLACK)
        }
        head.addView(status,LinearLayout.LayoutParams(0,-2,1f))
        val close=icon("close","Close player"){finish()}
        val settingsControl=playerView.findViewById<View>(androidx.media3.ui.R.id.exo_settings)
        if(settingsControl!=null) {
            settingsControl.setOnClickListener { showPlayerSettings() }
            settingsControl.contentDescription="Player settings"
        } else head.addView(icon("settings","Player settings"){showPlayerSettings()},LinearLayout.LayoutParams(dp(44),dp(44)))
        head.addView(close,LinearLayout.LayoutParams(dp(44),dp(44)))
        root.addView(head,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply { setMargins(dp(10),dp(8),dp(10),0) })
        actions=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER
            setPadding(dp(5),dp(2),dp(5),dp(2))
        }
        fun action(kind:String,description:String,f:()->Unit):ImageButton=icon(kind,description,f).apply {
            actions.addView(this,LinearLayout.LayoutParams(dp(48),dp(48)).apply {setMargins(dp(8),dp(2),dp(8),dp(2))})
        }
        volumeBtn=action("audio","Volume control"){showVolume()}
        subBtn=action("subtitles","Subtitles"){chooseSubtitles()}
        zoomBtn=action("fit","Change video size"){cycleVideoSize()}
        applyZoom()
        refreshVolumeUi()
        action("retry","Retry playback"){savePosition();prepare(resumeMs,true)}
        root.addView(actions,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply {
            setMargins(dp(10),0,dp(10),dp(78))
        })
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            val shown=optionPanel==null && !playbackLoading && visibility==View.VISIBLE
            head.visibility=if(shown)View.VISIBLE else View.GONE
            actions.visibility=if(shown)View.VISIBLE else View.GONE
            subtitleOverlay.setBottomPaddingFraction(if(shown) .19f else .08f)
        })
        head.visibility=View.GONE;actions.visibility=View.GONE
        setContentView(root)
        playerView.requestFocus()
        playerView.hideController()
        externalTracks.firstOrNull{it.optString("id")==subtitlePrefs.getString(id,null)}
            ?.let{selectSubtitle(it,rememberSelection=false)}
        fetchOptions()
    }

    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun glass():GradientDrawable=GradientDrawable().apply {
        setColor(Color.argb(180,0,0,0));cornerRadius=dp(12).toFloat();setStroke(dp(1),Color.argb(95,255,255,255))
    }
    private fun solid(fill:Int,stroke:Int=Color.TRANSPARENT,radius:Int=12)=GradientDrawable().apply {
        setColor(fill);cornerRadius=dp(radius).toFloat();setStroke(dp(1),stroke)
    }
    private fun focusBackground():StateListDrawable=StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused),solid(Color.rgb(39,64,95),Color.rgb(83,171,255)))
        addState(intArrayOf(android.R.attr.state_pressed),solid(Color.rgb(44,59,78),Color.rgb(83,171,255)))
        addState(intArrayOf(),glass())
    }
    // Borderless controls with a circular touch, pointer and TV focus highlight.
    private fun controlBackground(): StateListDrawable = StateListDrawable().apply {
        fun circle(color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        addState(intArrayOf(android.R.attr.state_pressed), circle(Color.argb(175,255,255,255)))
        addState(intArrayOf(android.R.attr.state_focused), circle(Color.argb(110,90,165,255)))
        addState(intArrayOf(android.R.attr.state_hovered), circle(Color.argb(85,255,255,255)))
        addState(intArrayOf(), circle(Color.TRANSPARENT))
    }
    private fun styleNativeControls(view: View) {
        if (view is android.widget.ImageView && (view.isClickable || view.isFocusable)) {
            val l=view.paddingLeft; val t=view.paddingTop; val r=view.paddingRight; val b=view.paddingBottom
            view.background=controlBackground()
            view.backgroundTintList=null
            view.setPadding(l,t,r,b)
        }
        if(view is android.view.ViewGroup) for(i in 0 until view.childCount) styleNativeControls(view.getChildAt(i))
    }
    private fun icon(kind:String,description:String,click:()->Unit)=ImageButton(this).apply {
        setImageDrawable(PlayerIcon(kind,Color.WHITE));contentDescription=description;isFocusable=true
        background=controlBackground();backgroundTintList=null;setPadding(dp(10),dp(10),dp(10),dp(10))
        scaleType=android.widget.ImageView.ScaleType.CENTER_INSIDE
        setOnClickListener{click()}
    }
    private inner class PlayerIcon(private val kind:String,private val tint:Int):Drawable() {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=tint;style=Paint.Style.STROKE;strokeWidth=1.9f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
        override fun getIntrinsicWidth()=dp(24)
        override fun getIntrinsicHeight()=dp(24)
        override fun draw(canvas:Canvas) {
            canvas.save();canvas.translate(bounds.left.toFloat(),bounds.top.toFloat());canvas.scale(bounds.width()/24f,bounds.height()/24f)
            fun line(x:Float,y:Float,x2:Float,y2:Float){canvas.drawLine(x,y,x2,y2,paint)}
            fun path(vararg xy:Float){val p=Path();p.moveTo(xy[0],xy[1]);var i=2;while(i<xy.size){p.lineTo(xy[i],xy[i+1]);i+=2};canvas.drawPath(p,paint)}
            when(kind) {
                "close"->{line(6f,6f,18f,18f);line(18f,6f,6f,18f)}
                "back"->{path(15f,5f,8f,12f,15f,19f)}
                "audio"->{path(3f,9f,7f,9f,12f,5f,12f,19f,7f,15f,3f,15f,3f,9f);canvas.drawArc(RectF(10f,7f,20f,17f),-50f,100f,false,paint);canvas.drawArc(RectF(7f,3f,24f,21f),-47f,94f,false,paint)}
                "subtitles"->{canvas.drawRoundRect(RectF(2f,5f,22f,19f),2f,2f,paint);line(6f,11f,10f,11f);line(14f,11f,18f,11f);line(6f,15f,18f,15f)}
                "upload"->{path(5f,10f,12f,3f,19f,10f);line(12f,3f,12f,16f);path(4f,16f,4f,21f,20f,21f,20f,16f)}
                "link"->{canvas.drawRoundRect(RectF(3f,9f,12f,16f),3f,3f,paint);canvas.drawRoundRect(RectF(12f,9f,21f,16f),3f,3f,paint);line(9f,12.5f,15f,12.5f)}
                "minus"->{line(5f,12f,19f,12f)}
                "plus"->{line(5f,12f,19f,12f);line(12f,5f,12f,19f)}
                "textsize"->{path(3f,7f,3f,4f,17f,4f,17f,7f);line(10f,4f,10f,20f);line(6f,20f,14f,20f);path(15f,20f,19f,11f,23f,20f);line(16.5f,17f,21.5f,17f)}
                "cloud"->{canvas.drawArc(RectF(2f,6f,19f,20f),190f,180f,false,paint);canvas.drawArc(RectF(14f,10f,23f,20f),260f,180f,false,paint);line(5f,20f,19f,20f);path(8f,13f,12f,9f,16f,13f);line(12f,9f,12f,18f)}
                "fit"->{path(3f,9f,3f,3f,9f,3f);path(15f,3f,21f,3f,21f,9f);path(3f,15f,3f,21f,9f,21f);path(15f,21f,21f,21f,21f,15f);canvas.drawRect(7f,8f,17f,16f,paint)}
                "fill"->{canvas.drawRect(3f,4f,21f,20f,paint);path(7f,9f,7f,7f,9f,7f);path(15f,7f,17f,7f,17f,9f);path(7f,15f,7f,17f,9f,17f);path(15f,17f,17f,17f,17f,15f)}
                "zoom"->{canvas.drawCircle(10f,10f,6f,paint);line(14.5f,14.5f,21f,21f);line(7f,10f,13f,10f);line(10f,7f,10f,13f)}
                "retry"->{canvas.drawArc(RectF(4f,4f,20f,20f),-55f,300f,false,paint);path(15f,3f,20f,4f,20f,9f)}
                "settings"->{canvas.drawCircle(12f,12f,7f,paint);canvas.drawCircle(12f,12f,2.5f,paint);for(i in 0..7){val angle=i*Math.PI/4;val x=kotlin.math.cos(angle).toFloat();val y=kotlin.math.sin(angle).toFloat();line(12+8*x,12+8*y,12+10*x,12+10*y)}}
            }
            canvas.restore()
        }
        override fun setAlpha(alpha:Int){paint.alpha=alpha;invalidateSelf()}
        override fun setColorFilter(filter:android.graphics.ColorFilter?){paint.colorFilter=filter;invalidateSelf()}
        @Deprecated("Deprecated in Java") override fun getOpacity()=android.graphics.PixelFormat.TRANSLUCENT
    }
    private fun closeOptions() {
        val old=optionPanel ?: return
        root.removeView(old);optionPanel=null;subtitleMenuOpen=false
        volumeSlider=null;volumeValue=null
        playerView.requestFocus()
        if(!playbackLoading)playerView.showController()
    }
    private fun optionList(title:String,subtitle:String,labels:List<String>,selected:Int=-1,tools:((LinearLayout)->Unit)?=null,onChoose:(Int)->Unit) {
        optionPanel?.let {root.removeView(it)};optionPanel=null
        playerView.hideController()
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(12),dp(16),dp(14))
            background=solid(Color.rgb(18,23,31),Color.rgb(62,72,88),18);isClickable=true
        }
        val header=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        val names=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        names.addView(TextView(this).apply{text=title;textSize=21f;setTextColor(Color.WHITE);setTypeface(typeface,android.graphics.Typeface.BOLD)})
        names.addView(TextView(this).apply{text=subtitle;textSize=12f;setTextColor(Color.rgb(165,181,204))})
        header.addView(names,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(icon("close","Close options"){closeOptions()},LinearLayout.LayoutParams(dp(44),dp(44)))
        panel.addView(header)
        tools?.invoke(panel)
        val rows=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(12),0,0)}
        labels.forEachIndexed {index,value->
            val item=LinearLayout(this).apply{
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(13),dp(10),dp(13),dp(10));minimumHeight=dp(58)
                background=focusBackground();isFocusable=true;isClickable=true;contentDescription=value+if(index==selected)", selected" else ""
                setOnClickListener{closeOptions();onChoose(index)}
            }
            item.addView(TextView(this).apply {text=value;textSize=15f;setTextColor(Color.WHITE);maxLines=3},LinearLayout.LayoutParams(0,-2,1f))
            item.addView(TextView(this).apply {text=if(index==selected)"✓" else "›";textSize=22f;setTextColor(if(index==selected)Color.rgb(83,171,255) else Color.LTGRAY)})
            rows.addView(item,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8);if(tools==null)height=dp(58)})
        }
        val list=ScrollView(this).apply{addView(rows,FrameLayout.LayoutParams(-1,-2))}
        panel.addView(list,LinearLayout.LayoutParams(-1,0,1f))
        presentPlayerPanel(panel)
        rows.getChildAt(selected.coerceIn(0,maxOf(labels.lastIndex,0)))?.requestFocus()
    }
    private fun panelLayout(): FrameLayout.LayoutParams {
        val landscape=resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
        return (if(landscape) FrameLayout.LayoutParams(minOf(dp(420),(resources.displayMetrics.widthPixels*.48).toInt()),-1,Gravity.END)
            else FrameLayout.LayoutParams(-1,(resources.displayMetrics.heightPixels*.67).toInt(),Gravity.BOTTOM))
            .apply { setMargins(dp(8),dp(8),dp(8),dp(8)) }
    }
    private fun presentPlayerPanel(panel: View) {
        head.visibility=View.GONE;actions.visibility=View.GONE
        root.addView(panel,panelLayout());optionPanel=panel
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        optionPanel?.layoutParams = panelLayout()
        applyZoom()
        applySubtitleSize()
    }
    @Deprecated("Deprecated by Android API")
    override fun onBackPressed(){if(optionPanel!=null)closeOptions() else super.onBackPressed()}

    private fun setPlaybackLoading(show:Boolean,revealControls:Boolean=false) {
        if(playbackLoading==show)return
        playbackLoading=show
        loadingIndicator.visibility=if(show)View.VISIBLE else View.GONE
        playerView.useController=!show
        if(show){
            playerView.hideController();head.visibility=View.GONE;actions.visibility=View.GONE
            clearRenderedSubtitles()
        }else{
            if(revealControls&&optionPanel==null)playerView.showController() else playerView.hideController()
            renderSubtitles()
        }
    }
    private fun refreshPlaybackPresentation(p:ExoPlayer) {
        if(player!==p || isFinishing || isDestroyed || closingOnEnd || sourceTransition)return
        val phase=when(p.playbackState){
            Player.STATE_READY->PlaybackLogic.Phase.READY
            Player.STATE_BUFFERING->PlaybackLogic.Phase.BUFFERING
            Player.STATE_ENDED->PlaybackLogic.Phase.ENDED
            else->PlaybackLogic.Phase.PREPARING
        }
        val suppressed=p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE
        val presentation=PlaybackLogic.presentation(phase,p.playWhenReady,p.isPlaying,
            p.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO),renderedFirstFrame,
            previouslyPresented,playbackFailed,suppressed)
        if(presentation.close){
            // Only the player's completed timeline closes the activity; never close on pause or error.
            closingOnEnd=true
            resumeMs=0L;prefs.edit().remove(id).apply()
            loadingIndicator.visibility=View.GONE
            playerView.hideController();head.visibility=View.GONE;actions.visibility=View.GONE
            clearRenderedSubtitles()
            finish()
            return
        }
        if(phase==PlaybackLogic.Phase.READY && !presentation.loading && !playbackFailed)previouslyPresented=true
        setPlaybackLoading(presentation.loading,!p.playWhenReady||suppressed||playbackFailed)
    }
    private fun createPlayer(): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(20_000, 90_000, 2_000, 4_000)
            .build()
        val p=ExoPlayer.Builder(this).setLoadControl(loadControl)
            .setSeekBackIncrementMs(PlaybackLogic.SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(PlaybackLogic.SEEK_INCREMENT_MS)
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if(player!==p || closingOnEnd || playbackFailed)return
                status.text = when (playbackState) {
                    Player.STATE_BUFFERING -> "$title  •  Buffering"
                    Player.STATE_READY -> title
                    Player.STATE_ENDED -> "$title  •  Finished"
                    else -> title
                }
                if (playbackState == Player.STATE_READY) {
                    applyVolume()
                    renderSubtitles()
                }
                refreshPlaybackPresentation(p)
            }
            override fun onEvents(player:Player,events:Player.Events){
                refreshPlaybackPresentation(p)
            }
            override fun onRenderedFirstFrame(){
                if(player!==p || closingOnEnd)return
                renderedFirstFrame=true
                refreshPlaybackPresentation(p)
            }
            override fun onAudioSessionIdChanged(audioSessionId: Int) { if(player===p)applyVolume() }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int){
                if(player!==p || closingOnEnd)return
                renderSubtitles()
                if (reason == Player.DISCONTINUITY_REASON_SEEK) savePosition()
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if(player===p)applyZoom()
            }
            override fun onPlayerError(error: PlaybackException) {
                if(player!==p || isFinishing || isDestroyed || closingOnEnd)return
                playbackFailed=true
                status.text = "$title  •  Playback unavailable. Retry or select another audio track."
                refreshPlaybackPresentation(p)
                if(optionPanel==null)playerView.showController()
                android.util.Log.w("BoltNative", "Playback error ${error.errorCodeName}")
                if (audio != null) {
                    Toast.makeText(this@NativePlayerActivity, "External audio failed. Select original audio or Retry.", Toast.LENGTH_LONG).show()
                }
            }
        })
        return p
    }

    private fun prepare(position: Long, shouldPlay: Boolean) {
        if (isFinishing || closingOnEnd) return
        sourceTransition=true
        renderedFirstFrame=false;previouslyPresented=false;playbackFailed=false
        setPlaybackLoading(true)
        val p = player ?: createPlayer().also { player = it; playerView.player = it }
        try {
            // All built-in text tracks stay disabled; our independently parsed external cues are the only visible subtitles.
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            playerView.subtitleView?.visibility = View.GONE
            val http = DefaultHttpDataSource.Factory().setUserAgent("BoltServerAndroid/1.7.1")
                .setConnectTimeoutMs(15_000).setReadTimeoutMs(45_000)
            val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
            val videoItem = MediaItem.fromUri(BoltApi.stream(id))
            val videoSrc = factory.createMediaSource(videoItem)
            val sources = mutableListOf<MediaSource>()
            val ext = audio
            if (ext == null) sources.add(FilteringMediaSource(videoSrc, setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO)))
            else {
                sources.add(FilteringMediaSource(videoSrc, C.TRACK_TYPE_VIDEO))
                sources.add(FilteringMediaSource(factory.createMediaSource(MediaItem.fromUri(BoltApi.stream(ext.optString("id")))), C.TRACK_TYPE_AUDIO))
            }
            val source = if (sources.size == 1) sources[0] else MergingMediaSource(*sources.toTypedArray())
            p.setMediaSource(source, position.coerceAtLeast(0L))
            p.playWhenReady = shouldPlay
            p.prepare()
        } catch(error:RuntimeException) {
            playbackFailed=true
            status.text="$title  •  Playback unavailable. Retry or select another audio track."
            android.util.Log.w("BoltNative","Playback preparation error ${error.javaClass.simpleName}")
            runCatching{p.stop()}
        } finally {
            sourceTransition=false
        }
        refreshPlaybackPresentation(p)
        if(playbackFailed&&optionPanel==null)playerView.showController()
        refreshSubtitleUi()
        applyVolume()
        applyZoom()
        renderSubtitles()
    }

    private fun fetchOptions() {
        executor.execute {
            val a = runCatching { BoltApi.arr("/get_folder_audio/" + Uri.encode(id)).objects() }.getOrDefault(emptyList())
            val s = runCatching { BoltApi.arr("/get_subs/" + Uri.encode(id)).objects() }.getOrDefault(emptyList())
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    audioTracks = a; subtitles = mergeDriveTracks(s); loadedOptions = true
                    // Restore by stable Drive ID only after the current video's tracks arrive.
                    // Never substitute the first track when the preference is Off/unavailable.
                    val restored = PlaybackLogic.restoredSubtitleIndex(
                        subtitlePrefs.getString(id, null),
                        subtitles.map { it.optString("id") }
                    )
                    if (subtitleGeneration==0 && restored >= 0) selectSubtitle(subtitles[restored], rememberSelection = false)
                    if(subtitleMenuOpen)chooseSubtitles()
                }
            }
        }
    }

    private fun showPlayerSettings() {
        val currentAudio=audio?.let { audioLanguageLabel(it) } ?: "Original audio"
        val speed=player?.playbackParameters?.speed ?: 1f
        val options=arrayOf("Audio track  •  "+currentAudio,"Playback speed  •  "+speed+"×")
        optionList("Player settings","Playback options",options.toList()){index->
            if(index==0)chooseAudio() else choosePlaybackSpeed()
        }
    }
    private fun choosePlaybackSpeed() {
        val p=player ?: return
        val values=floatArrayOf(.25f,.5f,.75f,1f,1.25f,1.5f,1.75f,2f)
        optionList("Playback speed","Select speed",values.map { "${it}×" },values.indexOfFirst {it==p.playbackParameters.speed}){which->
            p.setPlaybackSpeed(values[which])
        }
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
        labels.addAll(audioTracks.map {audioLanguageLabel(it)})
        val chosen=if(audio!=null) 1+embedded.size+audioTracks.indexOf(audio) else {
            val trackOverride=player?.trackSelectionParameters?.overrides?.values?.firstOrNull { it.type==C.TRACK_TYPE_AUDIO }
            if(trackOverride==null) 0 else embedded.indexOfFirst { (g,i)->g.mediaTrackGroup==trackOverride.mediaTrackGroup && i in trackOverride.trackIndices }+1
        }
        optionList("Audio track","Original or external audio",labels,chosen){which->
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
        }
    }
    private fun externalJson(trackId:String,name:String)=JSONObject().put("id",trackId).put("name",name).put("source","external")
    private fun saveExternalTracks(){
        val array=org.json.JSONArray()
        externalTracks.forEach{array.put(it)}
        externalMetaPrefs.edit().putString("$externalMetaKey.tracks",array.toString())
            .remove("$externalMetaKey.id").remove("$externalMetaKey.name").apply()
    }
    private fun mergeDriveTracks(fresh:List<JSONObject>):List<JSONObject> =
        (fresh+uploadedThisSession.values).filter{it.optString("id").isNotBlank()}.distinctBy{it.optString("id")}
    private fun refreshDriveTracks(){
        executor.execute{
            val list=runCatching{BoltApi.arr("/get_subs/"+Uri.encode(id)).objects()}.getOrNull()
            runOnUiThread{
                if(!isFinishing&&!isDestroyed&&list!=null){
                    subtitles=mergeDriveTracks(list)
                    if(subtitleMenuOpen)chooseSubtitles()
                }
            }
        }
    }
    private fun chooseSubtitles() {
        val tracks=(subtitles+externalTracks).distinctBy{it.optString("id")}
        val labels=listOf("Off")+tracks.map{
            val name=it.optString("name")
            if(it.optString("source")=="external")"$name  •  "+if(it.optString("id") in uploadingTracks)"Uploading…" else "On device"
            else name
        }
        val selected=if(subtitle==null)0 else tracks.indexOfFirst{it.optString("id")==subtitle?.optString("id")}+1
        optionList("Subtitles",if(loadedOptions)"Select a track" else "Loading Drive tracks…",labels,selected,tools={panel->
            val tools=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
            val offset=TextView(this).apply{text="Sync: "+formatOffset();setTextColor(Color.LTGRAY);textSize=12f;gravity=Gravity.CENTER}
            fun add(kind:String,description:String,action:()->Unit){
                val control=icon(kind,description,action)
                if(android.os.Build.VERSION.SDK_INT>=26)control.tooltipText=description
                tools.addView(control,LinearLayout.LayoutParams(0,dp(44),1f))
            }
            add("upload","Upload subtitle into video Drive folder"){closeOptions();pickSubtitleFile()}
            add("link","Paste subtitle link"){closeOptions();pasteSubtitleLink()}
            add("minus","Advance subtitles by 5 seconds"){if(adjustSubtitleSync(-1))offset.text="Sync: "+formatOffset()}
            add("plus","Delay subtitles by 5 seconds"){if(adjustSubtitleSync(1))offset.text="Sync: "+formatOffset()}
            add("retry","Reset subtitle sync"){if(adjustSubtitleSync(0))offset.text="Sync: "+formatOffset()}
            add("textsize","Subtitle text size"){closeOptions();chooseSubtitleSize()}
            val pending=subtitle?.takeIf{it.optString("source")=="external"&&it.optString("id") !in uploadingTracks}
            if(pending!=null)add("cloud","Upload selected local subtitle to Drive"){uploadPendingSubtitle(pending)}
            panel.addView(tools,LinearLayout.LayoutParams(-1,-2))
            panel.addView(offset,LinearLayout.LayoutParams(-1,dp(24)))
        }){which->selectSubtitle(if(which==0)null else tracks[which-1])}
        subtitleMenuOpen=true
    }
    private fun formatOffset():String {
        val seconds=subtitleOffsetUs/1_000_000.0
        return if(subtitleOffsetUs==0L)"0s" else String.format(java.util.Locale.US,"%+.1fs",seconds)
    }
    private fun syncKey(trackId:String)=ExternalSubtitleSource.digest((id+"\u0000"+trackId).toByteArray(Charsets.UTF_8))
    private fun adjustSubtitleSync(step:Int):Boolean{
        val trackId=subtitle?.optString("id").orEmpty()
        if(trackId.isBlank()){Toast.makeText(this,"Select subtitles first.",Toast.LENGTH_SHORT).show();return false}
        subtitleOffsetUs=if(step==0)0L else PlaybackLogic.offsetAfterStep(subtitleOffsetUs,step)
        subtitleSyncPrefs.edit().putLong(syncKey(trackId),subtitleOffsetUs).apply()
        clearRenderedSubtitles();renderSubtitles()
        return true
    }
    private fun uploadPendingSubtitle(track:JSONObject){
        val localId=track.optString("id")
        if(localId.isBlank()||!uploadingTracks.add(localId))return
        Toast.makeText(this,"Uploading subtitle to video folder…",Toast.LENGTH_SHORT).show()
        if(subtitleMenuOpen)chooseSubtitles()
        uploadExecutor.execute{
            val result=runCatching{
                val stored=externalStore.read(localId)
                require(stored!=null&&stored.id==localId){"Local subtitle unavailable; import again."}
                BoltApi.uploadSubtitle(id,stored.name,stored.bytes)
            }
            runOnUiThread{
                if(!isFinishing&&!isDestroyed){
                    uploadingTracks.remove(localId)
                    result.onSuccess{drive->
                        val driveId=drive.optString("id")
                        uploadedThisSession[driveId]=drive
                        uploadedLocalToDrive[localId]=drive
                        subtitles=mergeDriveTracks(subtitles)
                        externalTracks=externalTracks.filterNot{it.optString("id")==localId}
                        saveExternalTracks()
                        val savedKey=syncKey(localId)
                        subtitleSyncPrefs.edit().putLong(syncKey(driveId),subtitleSyncPrefs.getLong(savedKey,0L)).apply()
                        // Keep the parsed local cues active, but switch identity to the real Drive track
                        // so reopen and sync preferences refer to the uploaded file.
                        if(subtitlePrefs.getString(id,null)==localId)subtitlePrefs.edit().putString(id,driveId).apply()
                        if(subtitle?.optString("id")==localId){subtitle=drive;refreshSubtitleUi();renderSubtitles()}
                        Toast.makeText(this,"Subtitle uploaded to the video folder.",Toast.LENGTH_SHORT).show()
                        refreshDriveTracks()
                    }.onFailure{
                        Toast.makeText(this,"Drive upload not confirmed. Subtitle kept on device; select it and tap cloud upload to retry.",Toast.LENGTH_LONG).show()
                    }
                    if(subtitleMenuOpen)chooseSubtitles()
                }
            }
        }
    }
    private fun pickSubtitleFile(){
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{
            addCategory(Intent.CATEGORY_OPENABLE)
            type="*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try{startActivityForResult(intent,REQUEST_SUBTITLE_FILE)}
        catch(_:android.content.ActivityNotFoundException){Toast.makeText(this,"No file picker. Use Paste subtitle link instead.",Toast.LENGTH_LONG).show()}
    }
    @Deprecated("Android activity result callback")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=REQUEST_SUBTITLE_FILE||resultCode!=RESULT_OK)return
        val uri=data?.data?:return
        if(uri.scheme!="content"){Toast.makeText(this,"Select a subtitle document.",Toast.LENGTH_SHORT).show();return}
        importSubtitle {
            val name=runCatching{contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
                if(it.moveToFirst())it.getString(0) else null
            }}.getOrNull()?:"Subtitle.srt"
            val bytes=contentResolver.openInputStream(uri)?.use{ExternalSubtitleSource.read(it)}?:error("Cannot open subtitle file.")
            ExternalSubtitleSource.Download(name,bytes)
        }
    }
    private fun pasteSubtitleLink(){
        val input=EditText(this).apply{
            hint="https://example.com/subtitle.srt"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true);setTextIsSelectable(false);setPadding(dp(16),dp(8),dp(16),dp(8))
        }
        val dialog=AlertDialog.Builder(this).setTitle("Subtitle link")
            .setMessage("Paste a direct HTTPS subtitle link. The subtitle will be uploaded to the current video’s Drive folder.")
            .setView(input).setNegativeButton("Cancel",null).setPositiveButton("Load",null).create()
        dialog.setOnShowListener{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val url=input.text.toString().trim()
                if(runCatching{ExternalSubtitleSource.checkedUrl(url)}.isFailure){
                    input.error="Enter a direct HTTPS subtitle link";return@setOnClickListener
                }
                dialog.dismiss()
                importSubtitle {ExternalSubtitleSource.download(url)}
            }
        }
        dialog.show()
    }
    private fun importSubtitle(read:()->ExternalSubtitleSource.Download){
        subtitleLoad?.cancel(true)
        val generation=++subtitleGeneration
        Toast.makeText(this,"Loading subtitles…",Toast.LENGTH_SHORT).show()
        subtitleLoad=subtitleExecutor.submit{
            val result=runCatching{
                val source=read()
                val name=ExternalSubtitleSource.safeName(source.name)
                val parsed=SubtitleTrackParser.parse(name,source.bytes)
                // Parse before replacing the old track. Invalid files retain previous selection.
                if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Subtitle selection cancelled.")
                val stored=externalStore.write(name,source.bytes)
                stored to parsed
            }
            runOnUiThread{
                if(!isFinishing&&!isDestroyed&&generation==subtitleGeneration){
                    result.onSuccess{(stored,index)->
                        val confirmed=uploadedLocalToDrive[stored.id]
                        val added=confirmed?:externalJson(stored.id,stored.name)
                        if(confirmed==null){
                            externalTracks=(externalTracks.filterNot{it.optString("id")==stored.id}+added).takeLast(64)
                            saveExternalTracks()
                        }
                        val selectedId=added.optString("id")
                        subtitlePrefs.edit().putString(id,selectedId).apply()
                        subtitle=added;subtitleIndex=index
                        subtitleOffsetUs=subtitleSyncPrefs.getLong(syncKey(selectedId),0L).coerceIn(-PlaybackLogic.MAX_SUBTITLE_OFFSET_US,PlaybackLogic.MAX_SUBTITLE_OFFSET_US)
                        clearRenderedSubtitles();refreshSubtitleUi();renderSubtitles()
                        if(confirmed==null)uploadPendingSubtitle(added)
                        else Toast.makeText(this,"Subtitle already uploaded.",Toast.LENGTH_SHORT).show()
                        if(subtitleMenuOpen)chooseSubtitles()
                    }.onFailure{
                        Toast.makeText(this,"Could not load subtitle. Check format, direct HTTPS link or 8 MB limit. Previous track kept.",Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
    private fun chooseSubtitleSize() {
        val sizes=PlaybackLogic.SUBTITLE_SIZES
        val labels=sizes.map { if (it==100) "Auto  •  100%" else "$it%" }
        optionList("Subtitle text size","Auto adapts to this screen",labels,sizes.indexOf(subtitleSizePercent)){which->
            subtitleSizePercent=sizes[which]
            getSharedPreferences("bolt_ui", MODE_PRIVATE).edit().putInt("subtitle_size_percent",subtitleSizePercent).apply()
            applySubtitleSize()
        }
    }
    private fun applySubtitleSize() {
        if (!::subtitleOverlay.isInitialized) return
        val metrics=resources.displayMetrics
        val w=playerView.width.takeIf {it>0} ?: metrics.widthPixels
        val h=playerView.height.takeIf {it>0} ?: metrics.heightPixels
        subtitleOverlay.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
            PlaybackLogic.subtitleTextPixels(w,h,subtitleSizePercent))
    }
    private fun refreshSubtitleUi() {
        subBtn.setImageDrawable(PlayerIcon("subtitles",if(subtitle==null)Color.WHITE else Color.rgb(83,171,255)))
        subBtn.contentDescription=if(subtitle==null)"Subtitles off" else "Subtitles on"
    }

    private fun clearRenderedSubtitles() {
        if (::subtitleOverlay.isInitialized) {
            subtitleOverlay.setCues(emptyList())
            subtitleOverlay.visibility=View.GONE
        }
        lastCues = emptyList()
    }

    private fun renderSubtitles() {
        val p=player ?: return
        val index=subtitleIndex
        if (playbackLoading || index==null || p.currentTimeline.isEmpty || p.playbackState==Player.STATE_ENDED) {
            if (lastCues.isNotEmpty()) clearRenderedSubtitles()
            return
        }
        val cues=index.at(PlaybackLogic.subtitleClockUs(p.currentPosition,subtitleOffsetUs))
        if (cues != lastCues) {
            lastCues=cues
            subtitleOverlay.setCues(cues)
            subtitleOverlay.visibility=if(cues.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun selectSubtitle(next: JSONObject?, rememberSelection: Boolean = true) {
        val subId=next?.optString("id").orEmpty()
        if (next!=null && subId.isBlank()) {
            Toast.makeText(this,"Invalid subtitle track",Toast.LENGTH_SHORT).show()
            return
        }
        // Persist the user's intention immediately, even if loading has not completed
        // when the player is closed. Failed automatic loads retain the same preference.
        if (rememberSelection) subtitlePrefs.edit().putString(id, subId).apply()
        subtitleLoad?.cancel(true)
        val generation=++subtitleGeneration
        subtitle=null;subtitleIndex=null;subtitleOffsetUs=0L
        clearRenderedSubtitles();refreshSubtitleUi()
        if(next==null)return
        val name=next.optString("name")
        if(rememberSelection) Toast.makeText(this,"Loading subtitles…",Toast.LENGTH_SHORT).show()
        subtitleLoad=subtitleExecutor.submit {
            val result=runCatching {
                val isExternal=next.optString("source")=="external"
                val bytes=if(isExternal){
                    val saved=externalStore.read(subId)
                    require(saved!=null&&saved.id==subId){"Imported subtitle no longer available. Import again."}
                    saved.bytes
                }else BoltApi.subtitleBytes(subId)
                val parsed=SubtitleTrackParser.parse(name,bytes)
                val key=syncKey(subId)
                val offset=if(subtitleSyncPrefs.contains(key))subtitleSyncPrefs.getLong(key,0L)
                    else if(isExternal)0L else {
                        val seconds=runCatching{BoltApi.obj("/subtitle_sync/"+Uri.encode(id)).optDouble("offset",0.0)}.getOrDefault(0.0)
                        if(seconds.isFinite())(seconds.coerceIn(-3600.0,3600.0)*1_000_000.0).toLong() else 0L
                    }
                parsed to offset.coerceIn(-PlaybackLogic.MAX_SUBTITLE_OFFSET_US,PlaybackLogic.MAX_SUBTITLE_OFFSET_US)
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed && generation==subtitleGeneration) {
                    result.onSuccess { (index,offset)->
                        subtitle=uploadedLocalToDrive[subId]?:next;subtitleIndex=index;subtitleOffsetUs=offset
                        refreshSubtitleUi();renderSubtitles()
                        if(subtitleMenuOpen)chooseSubtitles()
                    }.onFailure {
                        android.util.Log.w("BoltNative","External subtitle could not be loaded")
                        Toast.makeText(this,"Subtitle unavailable. Video continues without subtitles.",Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun volumeTone(): Int = if(volumePercent>100) Color.rgb(255,166,63) else Color.rgb(83,204,151)
    private fun refreshVolumeUi() {
        if (::volumeBtn.isInitialized) {
            volumeBtn.setImageDrawable(PlayerIcon("audio", if(volumePercent==100)Color.WHITE else volumeTone()))
            volumeBtn.contentDescription="Volume "+volumePercent+" percent"
        }
        volumeValue?.apply {
            text=when {
                volumePercent>100 && boosted -> "$volumePercent%  •  Boosted"
                volumePercent>100 -> "$volumePercent%  •  Waiting for audio"
                volumePercent==100 -> "100%  •  Normal"
                else -> "$volumePercent%  •  Volume"
            }
            setTextColor(volumeTone())
        }
        volumeSlider?.let { slider ->
            volumeUpdating=true
            slider.progress=volumePercent
            slider.progressTintList=ColorStateList.valueOf(volumeTone())
            slider.thumbTintList=ColorStateList.valueOf(volumeTone())
            volumeUpdating=false
        }
    }
    private fun releaseBoost() {
        runCatching { loudness?.release() }
        loudness=null;loudnessSession=0;boosted=false
    }
    private fun applyVolume() {
        val p=player ?: run { refreshVolumeUi();return }
        p.volume=PlaybackLogic.playerVolume(volumePercent)
        if(volumePercent<=100){releaseBoost();refreshVolumeUi();return}
        val session=p.audioSessionId
        if(session<=0){releaseBoost();refreshVolumeUi();return}
        try {
            if(loudness==null || loudnessSession!=session) {
                releaseBoost()
                loudness=LoudnessEnhancer(session)
                loudnessSession=session
            }
            val effect=requireNotNull(loudness)
            effect.setTargetGain(PlaybackLogic.gainMillibels(volumePercent))
            check(effect.setEnabled(true)==AudioEffect.SUCCESS)
            boosted=true
        } catch(e:RuntimeException) {
            releaseBoost();volumePercent=100;p.volume=1f
            Toast.makeText(this,"Volume boost is unavailable on this device. Using normal volume.",Toast.LENGTH_LONG).show()
        }
        refreshVolumeUi()
    }
    private fun showVolume() {
        optionPanel?.let { root.removeView(it) }
        optionPanel=null;playerView.hideController()
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(14),dp(16),dp(16))
            background=solid(Color.rgb(18,23,31),Color.rgb(62,72,88),18);isClickable=true
        }
        val header=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        header.addView(TextView(this).apply {
            text="Volume";textSize=21f;setTextColor(Color.WHITE);setTypeface(typeface,android.graphics.Typeface.BOLD)
        },LinearLayout.LayoutParams(0,-2,1f))
        header.addView(icon("close","Close volume"){closeOptions()},LinearLayout.LayoutParams(dp(44),dp(44)))
        panel.addView(header)
        val valueLabel=TextView(this).apply {
            textSize=26f;gravity=Gravity.CENTER;setTypeface(typeface,android.graphics.Typeface.BOLD)
            setPadding(0,dp(28),0,dp(12))
        }
        volumeValue=valueLabel;panel.addView(valueLabel)
        val slider=SeekBar(this).apply {
            max=PlaybackLogic.MAX_VOLUME;progress=volumePercent;keyProgressIncrement=5
            progressBackgroundTintList=ColorStateList.valueOf(Color.rgb(64,73,88))
            isFocusable=true;contentDescription="Volume 0 to 300 percent"
            setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar:SeekBar?, value:Int, fromUser:Boolean) {
                    if(!volumeUpdating&&fromUser){volumePercent=value;applyVolume()}
                }
                override fun onStartTrackingTouch(seekBar:SeekBar?){}
                override fun onStopTrackingTouch(seekBar:SeekBar?){}
            })
        }
        volumeSlider=slider
        panel.addView(slider,LinearLayout.LayoutParams(-1,dp(56)))
        val ranges=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        for((labelText,weight) in listOf("0%" to 1f,"100% Normal" to 2f,"300% Boost" to 2f)){
            ranges.addView(TextView(this).apply {
                text=labelText;textSize=12f;setTextColor(if(labelText.contains("Boost"))Color.rgb(255,166,63) else Color.rgb(83,204,151))
                gravity=if(labelText=="0%")Gravity.START else if(labelText.contains("Boost"))Gravity.END else Gravity.CENTER
            },LinearLayout.LayoutParams(0,-2,weight))
        }
        panel.addView(ranges)
        panel.addView(TextView(this).apply {
            text="Above 100% uses device audio enhancement. Increase carefully."
            textSize=12f;setTextColor(Color.rgb(165,181,204));setPadding(0,dp(18),0,dp(12))
        })
        panel.addView(TextView(this).apply {
            text="Reset to 100%";textSize=15f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
            background=focusBackground();isFocusable=true;isClickable=true
            setOnClickListener {volumePercent=100;applyVolume()}
        },LinearLayout.LayoutParams(-1,dp(52)))
        presentPlayerPanel(panel);refreshVolumeUi();slider.requestFocus()
    }

    private fun applyZoom() {
        if(!::playerView.isInitialized)return
        val displayMode=PlaybackLogic.displayMode(fillScreen,zoomPercent)
        val size=player?.videoSize
        // Fill removes only player-generated top/bottom bars, never cropping horizontal pixels.
        // For narrower (pillarboxed) video retain Fit rather than stretching sideways.
        playerView.resizeMode=when(displayMode) {
            PlaybackLogic.DisplayMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            PlaybackLogic.DisplayMode.FILL -> if(size!=null && PlaybackLogic.shouldStretchVertically(
                size.width,size.height,size.pixelWidthHeightRatio,playerView.width,playerView.height))
                    AspectRatioFrameLayout.RESIZE_MODE_FILL else AspectRatioFrameLayout.RESIZE_MODE_FIT
            PlaybackLogic.DisplayMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        }
        // Enlarge the actual SurfaceView-containing frame centered within the viewport.
        // Keep the native hardware video surface and all controls/subtitle overlays unscaled.
        val factor=PlaybackLogic.zoomFactor(zoomPercent)
        playerView.findViewById<View>(androidx.media3.ui.R.id.exo_content_frame)?.let { content ->
            val lp=content.layoutParams as? FrameLayout.LayoutParams ?: return@let
            val width=if(zoomPercent==100||playerView.width<=0) -1 else (playerView.width*factor).toInt()
            val height=if(zoomPercent==100||playerView.height<=0) -1 else (playerView.height*factor).toInt()
            if(lp.width!=width||lp.height!=height||lp.gravity!=Gravity.CENTER) {
                lp.width=width;lp.height=height;lp.gravity=Gravity.CENTER
                content.layoutParams=lp
            }
        }
        if(::zoomBtn.isInitialized){
            val mode=PlaybackLogic.displayMode(fillScreen,zoomPercent)
            zoomBtn.setImageDrawable(PlayerIcon(mode.name.lowercase(),if(mode==PlaybackLogic.DisplayMode.FIT) Color.WHITE else Color.rgb(83,171,255)))
            zoomBtn.contentDescription="${mode.label}. Tap to change video size"
        }
    }
    private fun cycleVideoSize() {
        val next=PlaybackLogic.displayMode(fillScreen,zoomPercent).next()
        fillScreen=next!=PlaybackLogic.DisplayMode.FIT
        zoomPercent=if(next==PlaybackLogic.DisplayMode.ZOOM) 135 else 100
        applyZoom()
        Toast.makeText(this,next.label,Toast.LENGTH_SHORT).show()
    }

    private fun savePosition() {
        val p=player ?: return
        playWhenReady=p.playWhenReady
        if(closingOnEnd || p.playbackState==Player.STATE_ENDED){resumeMs=0L;prefs.edit().remove(id).apply();return}
        // Before a real timeline is known, retain the requested initial/resume position.
        if (!p.currentTimeline.isEmpty) {
            resumeMs=p.currentPosition.coerceAtLeast(0L)
            prefs.edit().putLong(id,resumeMs).apply()
        }
    }
    override fun onSaveInstanceState(outState:Bundle) {
        savePosition()
        outState.putLong("resume_ms",resumeMs);outState.putBoolean("play_when_ready",playWhenReady)
        outState.putInt("volume_pct",volumePercent);outState.putInt("zoom_pct",zoomPercent);outState.putBoolean("fill_screen",fillScreen)
        super.onSaveInstanceState(outState)
    }
    override fun onStart() {
        super.onStart()
        if (::id.isInitialized && !isFinishing) {
            prepare(resumeMs,playWhenReady)
            playbackHandler.removeCallbacks(playbackTick);playbackHandler.post(playbackTick)
        }
    }
    override fun onPause() { savePosition();super.onPause() }
    override fun onStop() {
        playbackHandler.removeCallbacks(playbackTick)
        savePosition();releaseBoost();clearRenderedSubtitles()
        if(::playerView.isInitialized)playerView.player=null
        val oldPlayer=player;player=null
        oldPlayer?.release()
        super.onStop()
    }
    override fun onDestroy() { playbackHandler.removeCallbacks(playbackTick);subtitleLoad?.cancel(true);subtitleExecutor.shutdownNow();uploadExecutor.shutdownNow();executor.shutdownNow();super.onDestroy() }
}

