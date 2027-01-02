package com.example.websitetopk

import android.app.DownloadManager
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.DialogInterface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import androidx.appcompat.app.AppCompatDelegate
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.util.UnstableApi
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

@androidx.annotation.OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {
    private val themePrefs by lazy { getSharedPreferences("bolt_ui", MODE_PRIVATE) }
    private data class UiTheme(val name: String, val primary: String, val light: String, val lightSurface: String, val dark: String, val darkSurface: String, val prefersDark: Boolean)
    private val themes = listOf(
        UiTheme("Default", "#0d6efd", "#ffffff", "#f8f9fa", "#212529", "#2b3035", false),
        UiTheme("Cerulean", "#2fa4e7", "#ffffff", "#eaf6fd", "#172b3b", "#243b4c", false),
        UiTheme("Cosmo", "#2780e3", "#ffffff", "#f4f5f7", "#202832", "#303945", false),
        UiTheme("Cyborg", "#2a9fd6", "#ffffff", "#f2f7fa", "#060606", "#1a1a1a", true),
        UiTheme("Darkly", "#375a7f", "#ffffff", "#eef3f7", "#222222", "#303030", true),
        UiTheme("Flatly", "#2c3e50", "#ffffff", "#edf2f4", "#192a36", "#273e4f", false),
        UiTheme("Journal", "#a52b3d", "#ffffff", "#f8f4ef", "#272129", "#382d38", false),
        UiTheme("Litera", "#4582ec", "#ffffff", "#f5f7fb", "#202632", "#303a49", false),
        UiTheme("Lumen", "#158cba", "#ffffff", "#f0f7fa", "#202f37", "#30434d", false),
        UiTheme("Lux", "#1a1a1a", "#ffffff", "#f7f7f7", "#101010", "#222222", false),
        UiTheme("Materia", "#2196f3", "#ffffff", "#f4f6f8", "#20242a", "#30363e", false),
        UiTheme("Minty", "#28876e", "#ffffff", "#eff9f5", "#17362d", "#24493e", false),
        UiTheme("Morph", "#3783c4", "#d9e3f1", "#e6eef8", "#202b3d", "#303f54", false),
        UiTheme("Pulse", "#593196", "#ffffff", "#f6f1fa", "#22182f", "#332445", false),
        UiTheme("Quartz", "#7639a4", "#f3e6ff", "#fbf4ff", "#24152f", "#372044", false),
        UiTheme("Sandstone", "#645d4f", "#fcfaf5", "#f1ede4", "#2d2a24", "#403b32", false),
        UiTheme("Simplex", "#d9230f", "#ffffff", "#f6f5f4", "#27211f", "#3a2e29", false),
        UiTheme("Sketchy", "#353535", "#fffef8", "#f5f2e7", "#232323", "#333333", false),
        UiTheme("Slate", "#607a93", "#ffffff", "#eff3f6", "#272b30", "#3a4149", true),
        UiTheme("Solar", "#b58900", "#fdf6e3", "#eee8d5", "#002b36", "#073642", true),
        UiTheme("Spacelab", "#446e9b", "#ffffff", "#eef3f8", "#222e3a", "#324456", false),
        UiTheme("Superhero", "#df691a", "#ffffff", "#f0f3f7", "#2b3e50", "#4e5d6c", true),
        UiTheme("United", "#b83c09", "#ffffff", "#fff4ef", "#2c1e19", "#442d26", false),
        UiTheme("Vapor", "#6f42c1", "#f5ecff", "#eee0ff", "#190831", "#2c174c", true),
        UiTheme("Yeti", "#008cba", "#ffffff", "#edf7fa", "#182a33", "#2a3e49", false),
        UiTheme("Zephyr", "#3459e6", "#ffffff", "#f0f4ff", "#20283a", "#343e54", false)
    )
    private var darkMode = false
    private var selectedTheme = themes.first()
    private fun color(hex: String) = Color.parseColor(hex)
    private val bg get() = color(if (darkMode) selectedTheme.dark else selectedTheme.light)
    private val surface get() = color(if (darkMode) selectedTheme.darkSurface else selectedTheme.lightSurface)
    private val lineColor get() = androidx.core.graphics.ColorUtils.blendARGB(surface, white, if (darkMode) .16f else .13f)
    private val accent get() = color(selectedTheme.primary).let { primary ->
        if (darkMode && selectedTheme.name != "Default" && androidx.core.graphics.ColorUtils.calculateContrast(primary,bg) < 3.0)
            androidx.core.graphics.ColorUtils.blendARGB(primary,Color.WHITE,.42f) else primary
    }
    private fun readableOn(base: Int) = if (androidx.core.graphics.ColorUtils.calculateLuminance(base) > .40) Color.rgb(25,30,35) else Color.WHITE
    private val info = Color.rgb(13,202,240)
    private val success = Color.rgb(25,135,84)
    private val danger = Color.rgb(220,53,69)
    private val muted get() = if (darkMode) Color.rgb(173,181,189) else Color.rgb(108,117,125)
    private val white get() = if (darkMode) Color.rgb(222,226,230) else Color.rgb(33,37,41)
    private val expandedFolders = mutableSetOf<String>()
    private var libraryPage = 0
    private var sortOrder = "uploaded"
    private var taskContainer: LinearLayout? = null
    private var libraryContainer: LinearLayout? = null
    private var sidebarContainer: LinearLayout? = null
    private lateinit var appHost: FrameLayout
    private lateinit var baseScreen: View
    private lateinit var widgetContext: Context
    private var activePanel: View? = null
    private var onPanelClosed: (() -> Unit)? = null
    private var newerVersion: String? = null
    private var updateUrl: String? = null
    private var updateDigest: String? = null
    private var updateSize = 0L
    private val updater by lazy { NativeUpdate(this) }
    private val updateHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var updateBar: ProgressBar? = null
    private var updateLabel: TextView? = null
    private var updateButtonView: Button? = null
    private var updateVerifying = false
    private var awaitingInstallPermission = false
    private val updatePoll = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                pollAppUpdate()
                updateHandler.postDelayed(this, 400L)
            }
        }
    }
    private var updateStatus = "Check for new versions"
    private var checkingUpdate = false
    private val installedVersion get() = packageManager.getPackageInfo(packageName,0).versionName ?: "1.6.0"
    private val wide get() = isTv || resources.configuration.screenWidthDp >= 768
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var header: TextView
    private val executor = Executors.newFixedThreadPool(3)
    private var rootNodes = emptyList<DriveNode>()
    private var section = "Dashboard"
    private var previousSection = "Dashboard"
    private var previousScroll = 0
    private lateinit var settingsToggle: Button
    private var loaded = false
    private var loading = false
    private var includeLocked = false
    private var filter = ""
    private var autoExpandSearch = false
    private var socket: Socket? = null
    private var ram = ""
    private var serverStatus = "Connecting to server"
    private val tasks = linkedMapOf<String, JSONObject>()
    private val pendingPauseAcks=mutableMapOf<String,Int>()
    private var started = false
    private var pendingDialog: String? = null
    private val asked = mutableSetOf<String>()
    private data class TaskViews(val phase: String, val title: TextView, val detail: TextView, val size: TextView, val progress: ProgressBar, val pauseResume: Button?)
    private val taskViews = mutableMapOf<String, TaskViews>()
    private val isTv: Boolean get() =
        (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION

    override fun onCreate(savedInstanceState: Bundle?) {
        selectedTheme = themes.firstOrNull { it.name == themePrefs.getString("theme_name", "Default") } ?: themes.first()
        darkMode = themePrefs.getBoolean("dark", selectedTheme.prefersDark)
        delegate.localNightMode = if (darkMode) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        super.onCreate(savedInstanceState)
        section = savedInstanceState?.getString("section") ?: "Dashboard"
        previousSection = savedInstanceState?.getString("previous_section") ?: "Dashboard"
        previousScroll = savedInstanceState?.getInt("previous_scroll") ?: 0
        buildScreen()
        connectSocket()
        refreshLibrary()
        checkAppUpdate(false)
    }

    // Rebuild only the view tree. The Activity, socket, executor, cached library,
    // active task map, pagination, filters, settings and update state stay alive.
    private fun buildScreen() {
        widgetContext=android.view.ContextThemeWrapper(this,
            if(darkMode) R.style.Theme_Bolt_Dark else R.style.Theme_Bolt_Light)
        sidebarContainer=null
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = round(bg, lineColor, 0)
            elevation = dp(2).toFloat()
        }
        if (!wide) top.addView(iconButton("☰", "Open menu") { showMenu() })
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.web2apk_icon); scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        }
        top.addView(logo)
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4),0,0,0) }
        header = label("BOLT", 19, accent, true).apply { setPadding(0,0,0,0) }
        val sub = label("DOWNLOADER", 9, muted, true).apply { letterSpacing = 0.14f; setPadding(0,0,0,0) }
        brand.addView(header); brand.addView(sub)
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(iconButton(if (darkMode) "☀" else "☾", "Toggle light and dark theme") {
            applyAppearance(selectedTheme,!darkMode)
        }.apply { tag="theme-toggle" })
        settingsToggle=iconButton("⚙","Settings"){toggleSettings()}
        top.addView(settingsToggle)
        status = label("●", 17, muted, true).apply {
            setPadding(dp(7), dp(3), dp(7), dp(3))
        }
        setStatus(serverStatus)
        top.addView(status)
        root.addView(top, LinearLayout.LayoutParams(-1, dp(58)))
        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (wide) {
            val sideScroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(surface) }
            sidebarContainer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(11), dp(16), dp(11), dp(16))
            }
            sideScroll.addView(sidebarContainer, FrameLayout.LayoutParams(-1, -2))
            body.addView(sideScroll, LinearLayout.LayoutParams(dp(if (isTv) 232 else 210), -1))
            body.addView(View(this).apply { setBackgroundColor(lineColor) }, LinearLayout.LayoutParams(dp(1), -1))
            fillSidebar(sidebarContainer!!)
        }
        scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(if (wide) 22 else 12), dp(10), dp(if (wide) 22 else 12), dp(20))
        }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        body.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        baseScreen=root
        appHost=FrameLayout(this)
        appHost.addView(root,FrameLayout.LayoutParams(-1,-1))
        setContentView(appHost)
        ViewCompat.requestApplyInsets(root)
        window.statusBarColor = bg; window.navigationBarColor = bg
        val barMask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            (if(android.os.Build.VERSION.SDK_INT>=26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        val flags=window.decorView.systemUiVisibility and barMask.inv()
        window.decorView.systemUiVisibility=if(darkMode) flags else flags or barMask
        render()
    }

    private data class FieldDraft(val text:String,val start:Int,val end:Int)
    private fun visitViews(view:View,visit:(View)->Unit) {
        visit(view)
        if(view is ViewGroup) for(i in 0 until view.childCount) visitViews(view.getChildAt(i),visit)
    }
    private fun applyAppearance(theme:UiTheme,dark:Boolean) {
        dismissPanel()
        if(theme==selectedTheme && dark==darkMode)return
        val scrollAt=scroll.scrollY
        val focusTag=currentFocus?.tag
        val fieldDrafts=mutableMapOf<String,FieldDraft>()
        val checkDrafts=mutableMapOf<String,Boolean>()
        visitViews(content) { view ->
            val key=view.tag as? String
            if (key!=null) when(view) {
                is EditText -> fieldDrafts[key]=FieldDraft(view.text.toString(),view.selectionStart,view.selectionEnd)
                is CompoundButton -> checkDrafts[key]=view.isChecked
                else -> Unit
            }
        }
        selectedTheme=theme;darkMode=dark
        themePrefs.edit().putString("theme_name",theme.name).putBoolean("dark",dark).apply()
        // Do not change AppCompat night mode or recreate the Activity here.
        buildScreen()
        visitViews(content) { view ->
            val key=view.tag as? String
            if(key!=null) when(view) {
                is EditText -> fieldDrafts[key]?.let { draft ->
                    view.setText(draft.text)
                    if(draft.start>=0 && draft.end>=0) view.setSelection(
                        draft.start.coerceIn(0,view.length()),draft.end.coerceIn(0,view.length()))
                }
                is CheckBox -> checkDrafts[key]?.let { view.isChecked=it }
                else -> Unit
            }
        }
        val rebuiltScroll=scroll
        rebuiltScroll.post {
            if(scroll===rebuiltScroll && !isDestroyed) {
                if(focusTag!=null) baseScreen.findViewWithTag<View>(focusTag)?.requestFocus()
                rebuiltScroll.scrollTo(0,scrollAt)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("section", section)
        outState.putString("previous_section",previousSection)
        outState.putInt("previous_scroll",previousScroll)
        super.onSaveInstanceState(outState)
    }

    private val menuEntries = listOf(
        "Dashboard" to "Dashboard",
        "Direct" to "Direct Downloader",
        "Drive" to "Drive Link Generator",
        "YouTube" to "YouTube Downloader",
        "Torrent" to "Torrent Downloader",
        "Library" to "Library",
        "Tasks" to "Active Tasks"
    )
    private fun fillSidebar(sidebar: LinearLayout) {
        sidebar.removeAllViews()
        for ((i, entry) in menuEntries.withIndex()) {
            if (i == 5) sidebar.addView(label("SHORTCUTS", 12, muted, true).apply {
                setPadding(dp(5), dp(18), 0, dp(5))
            })
            val name = entry.first
            val glyph = when(name) {
                "Dashboard" -> "◉"; "Direct" -> "↗"; "Drive" -> "G";
                "YouTube" -> "▶"; "Torrent" -> "∩"; "Library" -> "▣"; else -> "≡"
            }
            val b = button(glyph + "  " + entry.second) {
                dismissPanel(); navigate(name)
            }.apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                textSize = 15f
                background = selectable(if (section == name) accent else bg, true)
                setTextColor(if (section == name) readableOn(accent) else white)
                layoutParams = LinearLayout.LayoutParams(-1, dp(48)).apply {
                    setMargins(0, dp(4), 0, dp(4))
                }
            }
            sidebar.addView(b)
        }
        val lastId=themePrefs.getString("last_id",null)
        val lastTitle=themePrefs.getString("last_title",null)
        if(lastId!=null && lastTitle!=null) {
            val playLast = {
                dismissPanel()
                startActivity(Intent(this@MainActivity,NativePlayerActivity::class.java).putExtra("id",lastId).putExtra("title",lastTitle))
            }
            val last=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(12),dp(8),dp(8),dp(8));background=selectable(surface,true)
                isFocusable=true;isClickable=true;contentDescription="Last played $lastTitle"
                setOnClickListener { playLast() }
            }
            val names=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            names.addView(label("LAST PLAYED",10,muted,true))
            names.addView(label(lastTitle,13,white).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END})
            last.addView(names,LinearLayout.LayoutParams(0,-2,1f))
            last.addView(iconButton("▶","Play last video",accent) { playLast() })
            sidebar.addView(last,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
        }
    }

    private fun showMenu() {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); setPadding(dp(15),dp(12),dp(15),dp(16)) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(label("Menu", 22, white, true), LinearLayout.LayoutParams(0,-2,1f))
        bar.addView(iconButton("×","Close menu") { dismissPanel() })
        wrap.addView(bar)
        val sc = ScrollView(this).apply { isFillViewport = true }
        val items = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fillSidebar(items)
        sc.addView(items, FrameLayout.LayoutParams(-1,-2))
        wrap.addView(sc, LinearLayout.LayoutParams(-1,0,1f))
        presentPanel(wrap)
    }

    private fun presentPanel(panel: View, closed: (() -> Unit)? = null) {
        dismissPanel()
        val focusBefore=currentFocus
        val shell=FrameLayout(this).apply {
            setBackgroundColor(bg)
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars=insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                insets
            }
        }
        shell.addView(panel,FrameLayout.LayoutParams(-1,-1))
        baseScreen.visibility=View.GONE
        appHost.addView(shell,FrameLayout.LayoutParams(-1,-1))
        activePanel=shell
        onPanelClosed={ closed?.invoke();focusBefore?.requestFocus() }
        ViewCompat.requestApplyInsets(shell)
        shell.post { shell.findViewWithTag<View>("initial-focus")?.requestFocus() ?: shell.focusSearch(View.FOCUS_DOWN)?.requestFocus() }
    }
    private fun dismissPanel() {
        val panel=activePanel ?: return
        activePanel=null
        appHost.removeView(panel)
        baseScreen.visibility=View.VISIBLE
        val callback=onPanelClosed;onPanelClosed=null;callback?.invoke()
    }
    private fun screen(title: String, subtitle: String = "", close: () -> Unit = {dismissPanel()}): LinearLayout {
        val wrap=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setBackgroundColor(bg);setPadding(dp(16),dp(12),dp(16),dp(14))
        }
        val head=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        head.addView(iconButton("‹","Back") {close()}.apply {tag="initial-focus"})
        val names=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        names.addView(label(title,21,white,true))
        if(subtitle.isNotBlank()) names.addView(label(subtitle,12,muted).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END})
        head.addView(names,LinearLayout.LayoutParams(0,-2,1f))
        wrap.addView(head)
        wrap.addView(View(this).apply {setBackgroundColor(lineColor)},LinearLayout.LayoutParams(-1,dp(1)).apply {bottomMargin=dp(10)})
        return wrap
    }
    private fun screenBody(wrap: LinearLayout): LinearLayout {
        val list=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        val sc=ScrollView(this).apply {isFillViewport=true;addView(list,FrameLayout.LayoutParams(-1,-2))}
        wrap.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
        return list
    }
    private fun screenActions(wrap: LinearLayout, negative: String, positive: String, onPositive: () -> Unit) {
        val footer=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(0,dp(8),0,0)}
        footer.addView(button(negative){dismissPanel()}.apply {setTextColor(white);background=selectable(surface,true)},LinearLayout.LayoutParams(0,dp(48),1f).apply {rightMargin=dp(6)})
        footer.addView(button(positive,onPositive),LinearLayout.LayoutParams(0,dp(48),1f).apply {leftMargin=dp(6)})
        wrap.addView(footer)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun round(color: Int, stroke: Int? = null, radius: Int = 9): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun selectable(base: Int = surface, outline: Boolean = false): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), round(if (outline) surface else base, accent))
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            setColor(base); cornerRadius = dp(9).toFloat(); setStroke(dp(3), accent)
        })
        addState(intArrayOf(), round(base, if(outline) lineColor else null))
    }
    private fun label(value: String, size: Int = 16, color: Int = white, bold: Boolean = false) =
        TextView(widgetContext).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(3), dp(4), dp(3), dp(4))
        }
    private fun button(value: String, click: () -> Unit): Button = Button(widgetContext).apply {
        text = value; isAllCaps = false; textSize = if (isTv) 16f else 14f
        setTextColor(readableOn(accent)); background = selectable(accent); backgroundTintList = null
        minimumHeight = dp(42); minHeight = dp(42); minWidth = dp(48); isFocusable = true
        setPadding(dp(13), dp(5), dp(13), dp(5))
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), dp(3), dp(4), dp(3)) }
        setOnClickListener { click() }
    }
    private fun iconButton(value: String, description: String, color: Int = white, click: () -> Unit): Button =
        button(value, click).apply {
            contentDescription = description; setTextColor(color); textSize = 19f
            background = selectable(bg, true); minWidth = dp(42); minHeight = dp(42)
            minimumWidth = dp(42); minimumHeight = dp(42)
            setPadding(dp(7), 0, dp(7), 0)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { setMargins(dp(2),dp(2),dp(2),dp(2)) }
        }
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = round(if (darkMode) surface else bg, lineColor, 16)
        setPadding(dp(12), dp(10), dp(12), dp(10)); elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(7), 0, dp(7)) }
    }
    private fun sectionHeader(parent: LinearLayout, glyph: String, title: String, color: Int = accent): LinearLayout {
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0,dp(3),0,dp(7))
        }
        heading.addView(label(glyph, 18, color, true))
        heading.addView(label(title, 17, white, true), LinearLayout.LayoutParams(0,-2,1f))
        parent.addView(heading)
        parent.addView(View(this).apply { setBackgroundColor(lineColor) }, LinearLayout.LayoutParams(-1,dp(1)))
        return heading
    }
    private fun row(parent: LinearLayout, vararg children: View) {
        val horizontal = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        children.forEach { r.addView(it) }; horizontal.addView(r); parent.addView(horizontal)
    }
    private fun input(hintValue: String, initial: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText = EditText(widgetContext).apply {
        tag="input:"+hintValue
        setText(initial); hint = hintValue; inputType = type; setSingleLine(true); textSize = 15f
        setTextColor(white); setHintTextColor(muted); setPadding(dp(10), dp(8), dp(10), dp(8))
        background = round(bg, lineColor, 6); minHeight = dp(44)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) }
    }
    private fun pasteTo(field: EditText) {
        val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        if (clip != null && clip.itemCount > 0) field.setText(clip.getItemAt(0).coerceToText(this))
        else toast("Clipboard is empty")
    }
    private fun copy(value: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Bolt link",value))
        toast("Copied")
    }
    private fun inputRow(parent: LinearLayout, field: EditText, actionText: String, actionColor: Int, action: () -> Unit) {
        val r=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(12),0,dp(5)) }
        r.addView(field, LinearLayout.LayoutParams(0,dp(46),1f))
        r.addView(iconButton("▤","Paste from clipboard") { pasteTo(field) })
        r.addView(button(actionText,action).apply { background=selectable(actionColor); minWidth=dp(45) })
        parent.addView(r)
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun <T> work(job: () -> T, done: (T) -> Unit, failure: ((Throwable) -> Unit)? = null) {
        executor.execute {
            val r = runCatching(job)
            runOnUiThread {
                if (!isDestroyed && !isFinishing) r.fold(done) { e ->
                    (failure ?: { err: Throwable -> toast(err.message?.take(160) ?: "Server unavailable") })(e)
                }
            }
        }
    }
    private fun toggleSettings(){
        if(section=="Settings"){
            val target=previousSection.takeUnless{it=="Settings"}?:"Dashboard"
            val offset=previousScroll
            navigate(target)
            scroll.post{scroll.scrollTo(0,offset)}
        }else{
            previousSection=section;previousScroll=scroll.scrollY
            navigate("Settings")
        }
    }
    private fun syncSettingsToggle(){
        if(!::settingsToggle.isInitialized)return
        val open=section=="Settings"
        settingsToggle.contentDescription=if(open)"Close settings" else "Open settings"
        settingsToggle.setTextColor(if(open)readableOn(accent) else white)
        settingsToggle.background=if(open)selectable(accent) else selectable(bg,true)
        settingsToggle.isSelected=open
    }
    private fun navigate(name: String) {
        section = name; scroll.scrollTo(0, 0); render()
        sidebarContainer?.let { fillSidebar(it) }
        if ((name == "Library" || name == "Dashboard") && !loaded && !loading) refreshLibrary()
        if (name == "Tasks" || name == "Dashboard") socket?.emit("request_active_downloads")
        if (name == "Settings") fetchSettings()
    }
    private fun setStatus(message: String) {
        serverStatus=message
        status.text = "●"
        status.setTextColor(if(message.contains("online",true) || message.contains("synced",true)) success else if(message.contains("offline",true) || message.contains("disconnected",true) || message.contains("unavailable",true)) danger else muted)
        status.contentDescription = if (ram.isBlank()) message else "$message  •  RAM $ram"
        status.setOnClickListener { toast(status.contentDescription.toString()) }
    }
    private fun connectSocket() {
        runCatching {
            val s = IO.socket(Uri.parse(BoltApi.base).toString())
            socket = s
            s.on(Socket.EVENT_CONNECT) {
                runOnUiThread {
                    if (!isDestroyed) {
                        pendingPauseAcks.clear()
                        tasks.values.forEach { it.put("paused",false) }
                        refreshTaskUi()
                        setStatus("Server online"); s.emit("request_active_downloads")
                    }
                }
            }
            s.on(Socket.EVENT_DISCONNECT) { runOnUiThread { if (!isDestroyed) setStatus("Server disconnected") } }
            s.on(Socket.EVENT_CONNECT_ERROR) { runOnUiThread { if (!isDestroyed) setStatus("Server offline or starting") } }
            s.on("server_stats") { args ->
                val value = (args.firstOrNull() as? JSONObject)?.optString("ram").orEmpty()
                runOnUiThread { if (!isDestroyed && value.isNotBlank()) { ram = "$value%"; setStatus(if (s.connected()) "Server online" else "Server offline") } }
            }
            s.on("download_progress") { args ->
                val data = args.firstOrNull() as? JSONObject ?: return@on
                runOnUiThread { if (!isDestroyed) receiveTask(data) }
            }
            s.on("download_paused") { args ->
                val d = args.firstOrNull() as? JSONObject ?: return@on
                runOnUiThread {
                    val id=d.optString("download_id")
                    val pending=pendingPauseAcks[id] ?: 0
                    val localAck=pending>0 && !d.optBoolean("silent")
                    if(localAck) {
                        if(pending==1) pendingPauseAcks.remove(id) else pendingPauseAcks[id]=pending-1
                    }
                    // A delayed acknowledgement must not undo a newer local Resume.
                    if(NativeUiLogic.applyPauseAck(localAck,tasks[id]?.optBoolean("paused")==true))
                        setTaskPaused(id,true)
                }
            }
            s.on("download_resumed") { args ->
                val d = args.firstOrNull() as? JSONObject ?: return@on
                runOnUiThread { setTaskPaused(d.optString("download_id"), false) }
            }
            s.on("download_complete") { args ->
                val d = args.firstOrNull() as? JSONObject ?: return@on
                runOnUiThread {
                    val taskId = d.optString("download_id")
                    tasks.remove(taskId); asked.remove(taskId); pendingPauseAcks.remove(taskId)
                    val warning=d.optString("warning").trim().take(240)
                    if(warning.isBlank()){
                        val hasAutoJobs=(d.optJSONArray("auto_extraction_jobs")?.length() ?: 0)>0
                        toast(if(hasAutoJobs)"Download complete — automatic extraction queued" else "Task complete")
                    }else Toast.makeText(this@MainActivity,warning,Toast.LENGTH_LONG).show()
                    refreshTaskUi()
                    if (section == "Library" || section == "Dashboard") refreshLibrary()
                }
            }
            s.on("download_error") { args ->
                val d = args.firstOrNull() as? JSONObject ?: return@on
                runOnUiThread {
                    val taskId = d.optString("download_id")
                    tasks.remove(taskId); asked.remove(taskId); pendingPauseAcks.remove(taskId)
                    toast(d.optString("error", "Task failed").take(180))
                    refreshTaskUi()
                }
            }
            s.on("library_update") {
                runOnUiThread { if (!isDestroyed && (section == "Library" || section == "Dashboard") && !loading) refreshLibrary() else loaded = false }
            }
            s.connect()
        }.onFailure { setStatus("Connection unavailable — refresh to retry") }
    }

    private fun refreshLibrary() {
        if (loading) return
        loading = true
        refreshLibraryUi()
        val showLocked = includeLocked
        val order = sortOrder
        work({
            val result = BoltApi.obj("/list_files?sort=" + order + "&locked=" + (!showLocked))
            (result.optJSONArray("files") ?: JSONArray()).objects().map(DriveNode::parse)
        }, { nodes ->
            rootNodes = nodes; loaded = true; loading = false
            setStatus("Library synced")
            refreshLibraryUi()
            if (showLocked != includeLocked || order != sortOrder) refreshLibrary()
        }, { err ->
            loading = false
            setStatus("Server offline or library unavailable")
            refreshLibraryUi()
            toast(err.message?.take(160) ?: "Unable to load library")
        })
        if (socket?.connected() != true) socket?.connect()
    }

    private fun render() {
        if (!::content.isInitialized) return
        syncSettingsToggle()
        content.removeAllViews()
        taskContainer = null; libraryContainer = null; youtubeResultView=null;taskViews.clear()
        updateBar=null; updateLabel=null; updateButtonView=null
        val title = menuEntries.firstOrNull { it.first == section }?.second ?: section
        val crumb = label("Home / " + title, 14, muted).apply { setPadding(dp(2),dp(3),dp(2),dp(11)) }
        content.addView(crumb)
        content.addView(View(this).apply { setBackgroundColor(lineColor) }, LinearLayout.LayoutParams(-1,dp(1)))
        when (section) {
            "Dashboard" -> renderDashboard()
            "Library" -> { libraryContainer = card(); content.addView(libraryContainer!!); refreshLibraryUi() }
            "Tasks" -> { taskContainer = card(); content.addView(taskContainer!!); refreshTaskUi() }
            "Direct" -> renderTransferForm(false)
            "Drive" -> renderDriveForm(content)
            "Torrent" -> renderTransferForm(true)
            "YouTube" -> renderYouTube()
            "Settings" -> renderSettings()
        }
    }

    private fun renderDashboard() {
        val tools = LinearLayout(this).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        val left = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val right = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        if (wide) {
            tools.addView(left, LinearLayout.LayoutParams(0,-2,1f).apply { rightMargin=dp(6) })
            tools.addView(right, LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=dp(6) })
        } else {
            tools.addView(left,LinearLayout.LayoutParams(-1,-2))
            tools.addView(right,LinearLayout.LayoutParams(-1,-2))
        }
        renderTransferForm(false,left)
        renderDriveForm(right)
        content.addView(tools)
        (newerVersion ?: updater.pendingVersion())?.let { version ->
            val update=card()
            sectionHeader(update,"↑","Update available")
            update.addView(label("Bolt Downloader "+version,15,white,true))
            addUpdateControls(update, false)
            content.addView(update)
        }
        taskContainer = card(); content.addView(taskContainer!!); refreshTaskUi()
        libraryContainer = card(); content.addView(libraryContainer!!); refreshLibraryUi()
        if (!wide) content.addView(label("Bolt Downloader Mobile",12,muted).apply { gravity=Gravity.CENTER; setPadding(0,dp(23),0,dp(12)) })
    }

    private fun refreshLibraryUi() {
        val target = libraryContainer ?: return
        val scrollAt = scroll.scrollY
        val previousFocus = currentFocus?.tag
        target.removeAllViews()
        val h = sectionHeader(target,"▣","Library")
        h.addView(iconButton(if (includeLocked) "○" else "▣",if (includeLocked) "Hide locked folders" else "Unlock hidden folders",danger) {
            if (includeLocked) { includeLocked=false; libraryPage=0; refreshLibrary() }
            else unlockFolders()
        })
        h.addView(iconButton("↕","Change library sort",muted) {
            sortOrder = if (sortOrder=="default") "uploaded" else "default"; libraryPage=0; refreshLibrary()
        })
        h.addView(iconButton("⌕","Search library",muted) { search() })
        h.addView(iconButton("↻","Refresh library",accent) { refreshLibrary() })
        if (loading) {
            val p=ProgressBar(widgetContext).apply { isIndeterminate=true }
            target.addView(p,LinearLayout.LayoutParams(dp(30),dp(30)).apply { gravity=Gravity.CENTER; topMargin=dp(10) })
        }
        val visible=rootNodes.filter { matches(it) }
        val pageCount=maxOf(1,(visible.size+4)/5)
        libraryPage=libraryPage.coerceIn(0,pageCount-1)
        if (!loading && visible.isEmpty()) target.addView(label(if(!loaded) "Server offline or starting. Tap Refresh when online." else "No matching files.",14,muted).apply { gravity=Gravity.CENTER; setPadding(dp(8),dp(20),dp(8),dp(20)) })
        visible.drop(libraryPage*5).take(5).forEach { renderNode(target,it,0) }
        if(pageCount>1) {
            val nav=LinearLayout(this).apply { gravity=Gravity.CENTER; orientation=LinearLayout.HORIZONTAL }
            val prev=iconButton("‹","Previous library page",accent) { if(libraryPage>0){libraryPage--;refreshLibraryUi()} }.apply { isEnabled=libraryPage>0 }
            val next=iconButton("›","Next library page",accent) { if(libraryPage+1<pageCount){libraryPage++;refreshLibraryUi()} }.apply { isEnabled=libraryPage+1<pageCount }
            nav.addView(prev); nav.addView(label((libraryPage+1).toString()+" / "+pageCount,14,muted,true)); nav.addView(next); target.addView(nav)
        }
        val currentScroll=scroll
        currentScroll.post { if(scroll===currentScroll && libraryContainer===target) {
            currentScroll.scrollTo(0,scrollAt)
            if(previousFocus!=null) target.findViewWithTag<View>(previousFocus)?.requestFocus()
        } }
    }
    private fun matches(node: DriveNode): Boolean = filter.isBlank() || node.name.contains(filter,true) || node.children.any { matches(it) }
    private fun unlockFolders() {
        val a=(2..9).random(); val b=(1..9).random()
        val field=input("Answer",type=InputType.TYPE_CLASS_NUMBER)
        val wrap=screen("Security Check","Solve this to reveal hidden folders")
        val body=screenBody(wrap);body.addView(label(a.toString()+" + "+b+" = ?",22,white,true));body.addView(field)
        screenActions(wrap,"Cancel","Unlock"){
            if(field.text.toString().toIntOrNull()==a+b){dismissPanel();includeLocked=true;libraryPage=0;refreshLibrary()}else toast("Incorrect answer")
        }
        presentPanel(wrap)
    }
    private fun renderNode(parent: LinearLayout,n: DriveNode,depth: Int,ancestors: List<String> = emptyList()) {
        val card=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; background=round(surface,lineColor,8)
            setPadding(dp(6),dp(3),dp(6),dp(3))
            layoutParams=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(5); leftMargin=dp(if(depth>0) 9 else 0) }
        }
        val r=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; orientation=LinearLayout.HORIZONTAL }
        val display=if(n.folder) "▰" else if(n.playable) "▶" else "▤"
        r.addView(label(display,22,if(n.folder) Color.rgb(255,193,7) else accent,true))
        val name=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; isFocusable=true; isClickable=true; background=selectable(surface,true)
            tag="node-"+n.id; setOnClickListener { openNode(n,ancestors) }
            setPadding(dp(4),dp(5),dp(4),dp(5))
        }
        name.addView(label(n.name,if (isTv) 16 else 14,white,true).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.END })
        name.addView(label(if(n.folder) n.children.size.toString()+" items" else displayBytes(n.size),12,muted))
        r.addView(name,LinearLayout.LayoutParams(0,-2,1f))
        if(!n.folder && n.playable) r.addView(iconButton("▶","Play file",accent) { openNode(n) })
        r.addView(iconButton("⋮",if(n.folder) "Folder options" else "File options",muted) { fileOptions(n) })
        card.addView(r)
        if(n.folder && (n.id in expandedFolders || autoExpandSearch)) {
            n.children.filter { matches(it) }.forEach { renderNode(card,it,depth+1,ancestors+n.id) }
        }
        parent.addView(card)
    }
    private fun search() {
        val field = input("Search this folder", filter)
        val wrap=screen("Search library","Find files and folders")
        val body=screenBody(wrap);body.addView(field)
        body.addView(button("Clear search"){dismissPanel();filter="";autoExpandSearch=false;expandedFolders.clear();libraryPage=0;refreshLibraryUi()})
        screenActions(wrap,"Cancel","Search"){
            dismissPanel();filter=field.text.toString().trim();autoExpandSearch=filter.isNotBlank()
            expandedFolders.clear();libraryPage=0;refreshLibraryUi()
        }
        presentPanel(wrap)
    }
    private fun openNode(n: DriveNode, ancestors: List<String> = emptyList()) {
        if (n.folder) {
            val path=NativeUiLogic.nextFolderPath(expandedFolders,ancestors,n.id,autoExpandSearch)
            autoExpandSearch=false
            expandedFolders.clear();expandedFolders.addAll(path)
            refreshLibraryUi()
        } else if(n.playable) {
            themePrefs.edit().putString("last_id",n.id).putString("last_title",n.name).apply()
            startActivity(Intent(this,NativePlayerActivity::class.java).putExtra("id",n.id).putExtra("title",n.name))
        } else saveFile(n)
    }
    private fun saveFile(n: DriveNode) {
        if (n.folder) return
        val wrap=screen("Download to device",n.name)
        val body=screenBody(wrap);body.addView(label("Save a local copy in Downloads.",16,muted))
        screenActions(wrap,"Cancel","Download"){
            dismissPanel()
                runCatching {
                    val fileName = n.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val req = DownloadManager.Request(Uri.parse(BoltApi.download(n.id)))
                        .setTitle(n.name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                    toast("Device download queued")
                }.onFailure { toast("Unable to save file: " + (it.message ?: "")) }
        }
        presentPanel(wrap)
    }
    private fun siblingNodes(nodes:List<DriveNode>,id:String):List<DriveNode>?{
        if(nodes.any{it.id==id})return nodes
        for(folder in nodes.filter{it.folder})siblingNodes(folder.children,id)?.let{return it}
        return null
    }
    private fun findVobSubPair(node:DriveNode):List<DriveNode>{
        if(node.extension !in setOf("idx","sub"))return emptyList()
        val siblings=siblingNodes(rootNodes,node.id)?.filter{!it.folder}?:return emptyList()
        val selected=siblings.indexOfFirst{it.id==node.id}
        val pair=NativeUiLogic.vobSubPairIndices(siblings.map{it.name},selected)?:return emptyList()
        return listOf(siblings[pair.first],siblings[pair.second])
    }
    private fun saveVobSubPair(pair:List<DriveNode>){
        require(pair.size==2)
        val stem=ExternalSubtitleSource.safeName(pair[0].name).substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._() -]"),"_").trim(' ','.').take(100).ifBlank{"VobSub"}
        // Unique matching basename prevents mixing files from earlier downloads.
        val target=stem+"-"+java.util.UUID.randomUUID().toString().take(8)
        val wrap=screen("Download VobSub",pair[0].name.substringBeforeLast('.'))
        val body=screenBody(wrap)
        body.addView(label("Both matching files will be saved together in Downloads.",15,muted))
        pair.forEach{body.addView(label(it.name+"  •  "+displayBytes(it.size),14,white))}
        screenActions(wrap,"Cancel","Download"){
            dismissPanel()
            val manager=getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val queued=mutableListOf<Long>()
            runCatching{
                pair.forEach{n->
                    val filename=target+"."+n.extension
                    val req=DownloadManager.Request(Uri.parse(BoltApi.download(n.id)))
                        .setTitle(filename).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,filename)
                    queued.add(manager.enqueue(req))
                }
                toast("IDX and SUB downloads queued")
            }.onFailure{
                if(queued.isNotEmpty())runCatching{manager.remove(*queued.toLongArray())}
                toast("Unable to queue both VobSub files.")
            }
        }
        presentPanel(wrap)
    }
    private fun fileOptions(n: DriveNode) {
        val choices = mutableListOf<Pair<String, () -> Unit>>()
        if (n.folder) {
            choices.add("Toggle folder lock" to { confirm("Change folder lock?", n.name) {
                action("/toggle_lock", BoltApi.json("folder_id" to n.id)) { refreshLibrary() }
            } })
            choices.add("Start auto extraction" to { confirm("Start auto extraction?", n.name) {
                action("/auto_extract_folder/start", BoltApi.json("root_folder_id" to n.id, "root_folder_name" to n.name, "convert_hq" to themePrefs.getBoolean("convert_audio",false))) { navigate("Tasks") }
            } })
            choices.add("Stop auto extraction" to { confirm("Stop auto extraction?", n.name) {
                action("/auto_extract_folder/stop", BoltApi.json("root_folder_id" to n.id)) { toast("Stop requested") }
            } })
        } else {
            if (n.playable) choices.add("Play" to { openNode(n) })
            choices.add("Download to device" to { saveFile(n) })
            val vobPair=findVobSubPair(n)
            if(vobPair.isNotEmpty())choices.add("Download VobSub pair" to {saveVobSubPair(vobPair)})
            if (n.playable) {
                choices.add("Extract audio" to { action("/extract_audio_manual", BoltApi.json("file_id" to n.id, "filename" to n.name, "convert_hq" to themePrefs.getBoolean("convert_audio",false))) { navigate("Tasks") } })
                choices.add("Extract subtitles" to { action("/extract_subs_manual", BoltApi.json("file_id" to n.id, "filename" to n.name)) { navigate("Tasks") } })
                choices.add("Upload subtitle URL" to { uploadSubtitle(n) })
            }
        }
        choices.add("Delete from Drive" to { confirm("Delete permanently from library?", n.name) {
            action("/delete_file", BoltApi.json("file_id" to n.id)) { toast("Deleted"); refreshLibrary() }
        } })
        val wrap=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(14),dp(18),dp(14));background=round(bg,lineColor,20)
        }
        val top=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL }
        val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        labels.addView(label(if(n.folder) "FOLDER ACTIONS" else "FILE ACTIONS",11,accent,true))
        labels.addView(label(n.name,18,white,true).apply { maxLines=2;ellipsize=TextUtils.TruncateAt.END })
        top.addView(labels,LinearLayout.LayoutParams(0,-2,1f))
        top.addView(iconButton("×","Close actions") { dismissPanel() })
        wrap.addView(top)
        wrap.addView(View(this).apply {setBackgroundColor(lineColor)},LinearLayout.LayoutParams(-1,dp(1)).apply {bottomMargin=dp(9)})
        val list=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        val symbols=mapOf("Toggle folder lock" to "▣","Start auto extraction" to "▶","Stop auto extraction" to "■","Play" to "▶","Download to device" to "↓","Download VobSub pair" to "↓","Extract audio" to "♫","Extract subtitles" to "CC","Upload subtitle URL" to "↑","Delete from Drive" to "×")
        val descriptions=mapOf("Toggle folder lock" to "Show or hide this folder","Start auto extraction" to "Extract audio and subtitles automatically","Stop auto extraction" to "End background extraction","Play" to "Open in native player","Download to device" to "Save a local copy","Download VobSub pair" to "Save matching IDX and SUB files","Extract audio" to "Create external audio tracks","Extract subtitles" to "Create subtitle files","Upload subtitle URL" to "Import a subtitle","Delete from Drive" to "Permanently remove this item")
        for((name,run) in choices) {
            val tone=when(name) {"Delete from Drive","Stop auto extraction"->danger;"Start auto extraction","Play"->success;else->accent}
            val item=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(10),dp(8),dp(10),dp(8));background=selectable(surface,true)
                isFocusable=true;isClickable=true;contentDescription=name
                setOnClickListener {dismissPanel();run()}
            }
            item.addView(label(symbols[name] ?: "›",18,tone,true).apply {
                gravity=Gravity.CENTER;background=round(androidx.core.graphics.ColorUtils.blendARGB(surface,tone,.14f),null,12)
            },LinearLayout.LayoutParams(dp(45),dp(45)))
            val body=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(9),0,dp(6),0)}
            body.addView(label(name,15,if(name=="Delete from Drive") danger else white,true))
            body.addView(label(descriptions[name].orEmpty(),12,muted))
            item.addView(body,LinearLayout.LayoutParams(0,-2,1f))
            item.addView(label("›",22,muted))
            list.addView(item,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(7)})
        }
        val sc=ScrollView(this).apply {addView(list,FrameLayout.LayoutParams(-1,-2))}
        wrap.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
        presentPanel(wrap)
    }
    private fun chooseTheme() {
        val wrap=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(15),dp(12),dp(15),dp(12));background=round(bg,lineColor,18)}
        val heading=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        heading.addView(label("Choose a theme",20,white,true),LinearLayout.LayoutParams(0,-2,1f))
        heading.addView(iconButton("×","Close themes") {dismissPanel()})
        wrap.addView(heading)
        val list=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        for(theme in themes) {
            val picked=theme.name==selectedTheme.name
            val item=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(10),dp(9),dp(10),dp(9))
                background=selectable(surface,true);isFocusable=true;isClickable=true;contentDescription=theme.name+if(picked) ", selected" else ""
                setOnClickListener {
                    applyAppearance(theme,theme.prefersDark)
                }
            }
            val sample=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;background=round(color(theme.light),lineColor,6);setPadding(dp(3),dp(3),dp(3),dp(3))}
            sample.addView(View(this).apply {background=round(color(theme.primary),null,4)},LinearLayout.LayoutParams(dp(20),dp(24)))
            sample.addView(View(this).apply {background=round(color(theme.darkSurface),null,4)},LinearLayout.LayoutParams(dp(20),dp(24)).apply {leftMargin=dp(3)})
            item.addView(sample)
            item.addView(label(theme.name,16,white,true).apply {setPadding(dp(12),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
            item.addView(label(if(picked) "Selected" else "›",12,if(picked) accent else muted,true))
            list.addView(item,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(6)})
        }
        val sc=ScrollView(this).apply {addView(list,FrameLayout.LayoutParams(-1,-2))}
        wrap.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
        presentPanel(wrap)
    }
    private fun uploadSubtitle(n: DriveNode) {
        val field = input("https://…", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val wrap=screen("Upload subtitle",n.name);val body=screenBody(wrap);body.addView(field)
        screenActions(wrap,"Cancel","Upload"){
            val url=field.text.toString().trim()
            if(!webUrl(url))toast("Enter a valid HTTPS or HTTP URL")
            else{dismissPanel();action("/upload_sub_url",BoltApi.json("video_file_id" to n.id,"url" to url)){toast("Subtitle uploaded")}}
        }
        presentPanel(wrap)
    }
    private fun confirm(title: String, desc: String, onYes: () -> Unit) {
        val wrap=screen(title,"Confirm this action");val body=screenBody(wrap)
        val prompt=card();prompt.addView(label(desc,16,white,true));body.addView(prompt)
        screenActions(wrap,"Cancel","Confirm"){dismissPanel();onYes()}
        presentPanel(wrap)
    }
    private fun action(endpoint: String, payload: JSONObject, success: (JSONObject) -> Unit) =
        work({ BoltApi.obj(endpoint, payload) }, success)
    private fun emit(event: String, data: JSONObject): Boolean {
        val s = socket
        if (s == null || !s.connected()) { toast("Server is not connected. Retry when online."); return false }
        s.emit(event, data); return true
    }
    private fun webUrl(url: String): Boolean = url.startsWith("https://", true) || url.startsWith("http://", true)
    private fun autoExtractionOption(title:String, checked:Boolean=false) =
        CheckBox(widgetContext).apply {
            text=title;setTextColor(white);isChecked=checked
            buttonTintList=android.content.res.ColorStateList.valueOf(accent)
        }
    private fun renderTransferForm(torrent: Boolean, parent: LinearLayout = content) {
        val panel=card()
        sectionHeader(panel,if(torrent) "∩" else "↗", if(torrent) "Torrent Downloader" else "Direct URL Downloader", if(torrent) info else accent)
        val link = input(if (torrent) "Paste Magnet Link" else "http://example.com/video.mp4", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val autoAudio=autoExtractionOption("Auto extract audio")
        val autoSubtitles=autoExtractionOption("Auto extract subtitles")
        inputRow(panel,link,"↓",if(torrent)info else accent) {
            val url = link.text.toString().trim()
            val valid = if (torrent) url.startsWith("magnet:", true) || webUrl(url) && Uri.parse(url).path.orEmpty().lowercase().endsWith(".torrent") else webUrl(url)
            if (!valid) { toast("Enter a valid URL"); return@inputRow }
            val payload=BoltApi.json("url" to url, "mode" to if (torrent) "torrent" else "direct", "filename_mode" to "auto", "extract_zip" to false)
            if(!torrent) NativeUiLogic.autoExtractionFlags(autoAudio.isChecked,autoSubtitles.isChecked)
                .forEach{(key,value)->payload.put(key,value)}
            if (emit("start_download", payload)) {
                if(section!="Dashboard") navigate("Tasks") else toast("Task requested — select options in Active Tasks")
            }
        }
        if(!torrent) {
            panel.addView(autoAudio);panel.addView(autoSubtitles)
        }
        parent.addView(panel)
    }
    private var generatedDriveLink=""
    private fun renderDriveForm(parent: LinearLayout) {
        val panel=card()
        sectionHeader(panel,"G","Google Drive Link Generator",success)
        val link=input("Paste Drive Share URL",type=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val result=label(generatedDriveLink,13,muted).apply { visibility=if(generatedDriveLink.isBlank()) View.GONE else View.VISIBLE;setTextIsSelectable(true) }
        val copyBtn=button("Copy") { if(result.text.isNotBlank()) copy(result.text.toString()) }.apply {
            visibility=if(generatedDriveLink.isBlank()) View.GONE else View.VISIBLE;setTextColor(accent);background=selectable(bg,true)
        }
        inputRow(panel,link,"↻",success) {
            val u=runCatching{ Uri.parse(link.text.toString().trim()) }.getOrNull()
            val id = if(u?.host.equals("drive.google.com",true)) {
                val seg=u?.pathSegments.orEmpty()
                val d=seg.indexOf("d")
                if(d>=0 && d+1<seg.size) seg[d+1] else u?.getQueryParameter("id")
            } else null
            if(id.isNullOrBlank() || !id.matches(Regex("[A-Za-z0-9_-]+"))) {
                toast("Invalid Google Drive Link");generatedDriveLink="";result.text="";result.visibility=View.GONE;copyBtn.visibility=View.GONE
            } else {
                generatedDriveLink="https://drive.google.com/uc?export=download&id="+Uri.encode(id)
                result.text=generatedDriveLink
                result.visibility=View.VISIBLE;copyBtn.visibility=View.VISIBLE
            }
        }
        panel.addView(result);panel.addView(copyBtn)
        parent.addView(panel)
    }
    private var youtubeResult:JSONObject?=null
    private var youtubeResultUrl=""
    private var youtubeLoading=false
    private var youtubeError:String?=null
    private var youtubeGeneration=0
    private var youtubeResultView:LinearLayout?=null
    private fun renderYouTube() {
        val panel=card()
        sectionHeader(panel,"▶","YouTube Downloader",danger)
        val field = input("Paste YouTube URL", youtubeResultUrl, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val result = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        youtubeResultView=result
        inputRow(panel,field,"⌕",danger) {
            val url = field.text.toString().trim()
            if (!webUrl(url)) { toast("Enter a valid URL"); return@inputRow }
            val generation=++youtubeGeneration
            youtubeResultUrl=url;youtubeResult=null;youtubeError=null;youtubeLoading=true
            renderYouTubeResult()
            work({ BoltApi.obj("/youtube/fetch_info",BoltApi.json("url" to url)) }, { data ->
                if(generation==youtubeGeneration) {
                    youtubeResult=data;youtubeLoading=false
                    renderYouTubeResult()
                }
            }, { err ->
                if(generation==youtubeGeneration) {
                    youtubeError=err.message?:"Fetch failed";youtubeLoading=false
                    renderYouTubeResult()
                }
            })
        }
        panel.addView(result)
        panel.addView(label("Use only for videos you are authorized to download.",12,muted))
        content.addView(panel)
        renderYouTubeResult()
    }
    private fun renderYouTubeResult() {
        val result=youtubeResultView ?: return
        result.removeAllViews()
        if(youtubeLoading){result.addView(label("Fetching video formats…",14,muted));return}
        youtubeError?.let {result.addView(label(it,14,danger));return}
        val data=youtubeResult ?: return
        val url=youtubeResultUrl
        val formats=(data.optJSONArray("formats") ?: JSONArray()).objects()
        result.addView(label(data.optString("title","Video"),16,white,true))
        result.addView(label("Duration: "+data.optString("duration","—"),13,muted))
        result.addView(label("AVAILABLE FORMATS",12,muted,true))
        for(f in formats) {
            val b=button(f.optString("res")+"   "+f.optString("size")+"    ↓") {
                confirm("Download this format?",f.optString("res")) {
                    action("/youtube/download_and_upload", BoltApi.json("url" to url, "resolution" to f.optString("res"))) { navigate("Tasks") }
                }
            }.apply { setTextColor(white);background=selectable(bg,true);layoutParams=LinearLayout.LayoutParams(-1,dp(44)).apply{bottomMargin=dp(4)} }
            result.addView(b)
        }
        if(formats.isEmpty())result.addView(label("No formats available",14,muted))
    }

    private fun receiveTask(data: JSONObject) {
        val id=data.optString("download_id")
        if(id.isBlank()) return
        val previous=tasks[id]
        val phaseChanged=previous?.optString("phase")!=data.optString("phase")
        val explicitPaused=if(data.has("paused") && !data.isNull("paused")) data.optBoolean("paused") else null
        data.put("paused",NativeUiLogic.pausedOnProgress(previous?.optBoolean("paused")==true,explicitPaused,phaseChanged))
        if(!data.has("mode")) previous?.optString("mode")?.takeIf{it.isNotBlank()}?.let{data.put("mode",it)}
        if(!NativeUiLogic.hasFileSize(data.opt("total_size")) &&
            (!phaseChanged || data.optString("mode")=="direct")) {
            previous?.opt("total_size")?.takeIf{NativeUiLogic.hasFileSize(it)}?.let{data.put("total_size",it)}
        }
        if(phaseChanged)asked.remove(id)
        tasks[id]=data
        val parts=taskViews[id]
        val phase=data.optString("phase","working")
        if(parts!=null && parts.phase==phase) updateTaskParts(parts,data)
        else refreshTaskUi()
        if(section in listOf("Tasks","Dashboard","Torrent","Direct") && started && phase.startsWith("select_") && id !in asked && pendingDialog==null && activePanel==null) showSelection(data)
    }
    private fun setTaskPaused(id: String, paused: Boolean) {
        val current=tasks[id] ?: return
        current.put("paused",paused)
        val parts=taskViews[id]
        if(parts!=null && parts.phase==current.optString("phase","working")) updateTaskParts(parts,current)
        else refreshTaskUi()
    }
    private fun updateTaskParts(parts:TaskViews,data:JSONObject) {
        parts.title.text=data.optString("filename","Task")
        val paused=data.optBoolean("paused")
        val phase=data.optString("phase")
        val mode=data.optString("mode")
        parts.detail.text=listOf(mode,if(paused) "Paused" else phase,
            if(paused) "" else data.optString("speed"),if(paused) "" else "ETA "+data.optString("eta"))
            .filter{it.isNotBlank()}.joinToString("  •  ")
        val size=NativeUiLogic.taskFileSize(mode,phase,data.opt("total_size"),data.opt("downloaded"))
        parts.size.text=size.orEmpty()
        parts.size.visibility=if(size==null) View.GONE else View.VISIBLE
        parts.progress.progress=data.optDouble("percentage",0.0).toInt().coerceIn(0,100)
        parts.pauseResume?.apply {
            text=if(paused) "▶" else "Ⅱ"
            contentDescription=if(paused) "Resume task" else "Pause task"
            setTextColor(if(paused) success else accent)
        }
    }
    private fun refreshTaskUi() {
        val target=taskContainer ?: return
        val oldScroll=scroll.scrollY
        val oldFocus=currentFocus?.tag
        target.removeAllViews();taskViews.clear()
        val h=sectionHeader(target,"≡","Active Tasks")
        h.addView(label(tasks.size.toString(),13,Color.WHITE,true).apply {
            background=round(accent,null,18);gravity=Gravity.CENTER;setPadding(dp(10),dp(3),dp(10),dp(3))
        })
        if(tasks.isEmpty()){
            val empty=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER
                background=round(surface,lineColor,9);setPadding(dp(8),dp(15),dp(8),dp(15))
                layoutParams=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) }
            }
            empty.addView(label("▣",36,muted).apply { gravity=Gravity.CENTER },
                LinearLayout.LayoutParams(-1,-2))
            empty.addView(label("No active tasks running",14,muted).apply {
                gravity=Gravity.CENTER;textAlignment=View.TEXT_ALIGNMENT_CENTER
            },LinearLayout.LayoutParams(-1,-2))
            target.addView(empty)
        }
        for((id,data) in tasks) {
            val c=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL;background=round(surface,lineColor,8)
                setPadding(dp(10),dp(8),dp(8),dp(8))
                layoutParams=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) }
            }
            val name=label("",15,white,true);val detail=label("",12,muted)
            val size=label("",12,muted)
            val phase=data.optString("phase","working")
            c.addView(name);c.addView(detail);c.addView(size)
            val p=ProgressBar(widgetContext,null,android.R.attr.progressBarStyleHorizontal).apply {
                max=100;progressTintList=android.content.res.ColorStateList.valueOf(accent)
                progressBackgroundTintList=android.content.res.ColorStateList.valueOf(lineColor)
            }
            c.addView(p,LinearLayout.LayoutParams(-1,dp(15)))
            val pauseResume=if(phase.startsWith("select_")) null else iconButton("Ⅱ","Pause task",accent) {
                val current=tasks[id] ?: return@iconButton
                val paused=current.optBoolean("paused")
                if(emit(if(paused) "resume_download" else "pause_download",BoltApi.json("download_id" to id))) {
                    if(!paused) pendingPauseAcks[id]=(pendingPauseAcks[id] ?: 0)+1
                    setTaskPaused(id,!paused)
                }
            }.apply {tag="pause-resume-"+id}
            val parts=TaskViews(phase,name,detail,size,p,pauseResume);taskViews[id]=parts;updateTaskParts(parts,data)
            if(phase.startsWith("select_")) row(c,button("Choose items") { showSelection(data) }.apply {tag="select-"+id})
            else row(c,pauseResume!!,
                iconButton("×","Cancel task",danger) { confirm("Cancel this task?",data.optString("filename")) { if(emit("cancel_download",BoltApi.json("download_id" to id))){tasks.remove(id);refreshTaskUi()} } }.apply{tag="cancel-"+id})
            if(phase.startsWith("select_")) row(c,iconButton("×","Cancel task",danger) { confirm("Cancel task?",data.optString("filename")) { if(emit("cancel_download",BoltApi.json("download_id" to id))){tasks.remove(id);refreshTaskUi()} } })
            target.addView(c)
        }
        val currentScroll=scroll
        currentScroll.post { if(scroll===currentScroll && taskContainer===target) {
            currentScroll.scrollTo(0,oldScroll)
            if(oldFocus!=null) target.findViewWithTag<View>(oldFocus)?.requestFocus()
        } }
    }
    private fun showSelection(data: JSONObject) {
        val id=data.optString("download_id")
        if(pendingDialog!=null || activePanel!=null) return
        pendingDialog=id;asked.add(id)
        var submitted=false
        val close={pendingDialog=null;Unit}
        val phase=data.optString("phase")
        if(phase=="select_direct") {
            val wrap=screen("Confirm download",data.optString("filename"))
            val body=screenBody(wrap)
            val c=card()
            c.addView(label("DOWNLOAD DETAILS",12,accent,true))
            val name=input("Filename",data.optString("filename"))
            val extract=autoExtractionOption("Extract ZIP",data.optBoolean("default_extract_zip"))
            val autoAudio=autoExtractionOption("Auto extract audio",data.optBoolean("default_auto_extract_audio"))
            val autoSubtitles=autoExtractionOption("Auto extract subtitles",data.optBoolean("default_auto_extract_subtitles"))
            fun updateAutoOptions() {
                autoAudio.isEnabled=!extract.isChecked
                autoSubtitles.isEnabled=!extract.isChecked
            }
            updateAutoOptions()
            extract.setOnCheckedChangeListener { _,_ -> updateAutoOptions() }
            c.addView(name);c.addView(extract);c.addView(autoAudio);c.addView(autoSubtitles);body.addView(c)
            screenActions(wrap,"Later","Download") {
                val payload=BoltApi.json("download_id" to id,"custom_filename" to name.text.toString(),"extract_zip" to extract.isChecked)
                NativeUiLogic.autoExtractionFlags(autoAudio.isChecked,autoSubtitles.isChecked,extract.isChecked)
                    .forEach{(key,value)->payload.put(key,value)}
                submitted=emit("confirm_direct_download",payload)
                if(submitted)dismissPanel()
            }
            presentPanel(wrap,close);return
        }
        val (key,event,title)=when(phase) {
            "select_torrent" -> Triple("torrent_files","confirm_torrent_download","Torrent files")
            "select_audio" -> Triple("audio_tracks","confirm_audio_extraction","Audio tracks")
            "select_subs" -> Triple("subtitles","confirm_sub_extraction","Subtitle tracks")
            else->{pendingDialog=null;asked.remove(id);return}
        }
        val items=(data.optJSONArray(key)?:JSONArray()).objects()
        if(items.isEmpty()){pendingDialog=null;asked.remove(id);toast("No selectable items returned");return}
        val labels=items.map {if(phase=="select_audio") audioLanguageLabel(it) else it.optString("filename",it.optString("name",it.optString("path",it.optString("lang","Track "+it.optInt("index")))))}
        val audioSource=data.optString("source_filename").ifBlank {data.optString("filename").ifBlank {"Source video"}}
        val checked=BooleanArray(items.size){true}
        val vobOptions=items.map{track->
            if(phase!="select_subs")emptyList() else {
                val formats=track.optJSONArray("formats")?:JSONArray()
                NativeUiLogic.vobSubFormats(track.optString("codec"),(0 until formats.length()).map{formats.optString(it)})
            }
        }
        val chosenFormats=vobOptions.map{it.firstOrNull().orEmpty()}.toMutableList()
        val wrap=screen(title,if(phase=="select_audio")audioSource else data.optString("filename"))
        val summary=label("",14,accent,true)
        val bar=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        bar.addView(summary,LinearLayout.LayoutParams(0,-2,1f))
        val checks=mutableListOf<CheckBox>()
        fun refreshSummary(){summary.text="${checked.count{it}} / ${items.size} selected"}
        bar.addView(button("All"){checks.forEach {it.isChecked=true}}.apply {setTextColor(accent);background=selectable(surface,true)})
        bar.addView(button("None"){checks.forEach {it.isChecked=false}}.apply {setTextColor(accent);background=selectable(surface,true)})
        wrap.addView(bar);refreshSummary()
        val list=screenBody(wrap)
        items.forEachIndexed {i,v->
            val item=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                background=selectable(surface,true);setPadding(dp(10),dp(10),dp(8),dp(10))
                isFocusable=true;isClickable=true;contentDescription=labels[i]
            }
            val glyph=if(phase=="select_audio") "♫" else if(phase=="select_subs") "CC" else "▤"
            item.addView(label(glyph,18,accent,true).apply {
                gravity=Gravity.CENTER;background=round(androidx.core.graphics.ColorUtils.blendARGB(surface,accent,.14f),null,10)
            },LinearLayout.LayoutParams(dp(44),dp(44)))
            val names=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(9),0,dp(5),0)}
            names.addView(label(if(phase=="select_audio")audioSource else labels[i],15,white,true).apply {
                setTextIsSelectable(false);maxLines=2;ellipsize=TextUtils.TruncateAt.END
            })
            val bytes=v.optLong("size",v.optLong("length",v.optLong("size_bytes",0L)))
            val detail=if(bytes>0) displayBytes(bytes) else v.optString("codec",v.optString("language","Item "+(i+1)))
            if(phase=="select_audio") {
                val badges=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                val lang=labels[i]
                val tone=when(lang.substringBefore(' ').uppercase(java.util.Locale.ROOT)) {
                    "ENG"->Color.rgb(13,110,253)
                    "HIN"->Color.rgb(230,126,34)
                    "TAM","TEL"->Color.rgb(25,135,84)
                    "MAL","KAN"->Color.rgb(111,66,193)
                    "UNKNOWN"->muted
                    else->accent
                }
                badges.addView(label(lang,11,readableOn(tone),true).apply{
                    gravity=Gravity.CENTER;setPadding(dp(9),dp(3),dp(9),dp(3));background=round(tone,null,7)
                })
                val channelCount=v.optInt("channels",0)
                badges.addView(label(detail.uppercase(java.util.Locale.ROOT)+(if(channelCount>0) "  •  "+channelCount+"ch" else ""),12,muted).apply {
                    setPadding(dp(8),0,0,0);maxLines=1;ellipsize=TextUtils.TruncateAt.END
                },LinearLayout.LayoutParams(0,-2,1f))
                names.addView(badges,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
                item.contentDescription=audioSource+", "+lang+", "+detail
            } else {
                names.addView(label(detail,12,muted))
                val outputs=vobOptions[i]
                if(outputs.isNotEmpty()){
                    val format=button(NativeUiLogic.vobSubFormatLabel(chosenFormats[i])){}.apply{
                        isEnabled=outputs.size>1;setTextColor(accent)
                        contentDescription="Output: "+NativeUiLogic.vobSubFormatLabel(chosenFormats[i])
                        setOnClickListener{
                            if(outputs.size>1){
                                chosenFormats[i]=outputs[(outputs.indexOf(chosenFormats[i])+1)%outputs.size]
                                text=NativeUiLogic.vobSubFormatLabel(chosenFormats[i])
                                contentDescription="Output: "+text
                            }
                        }
                    }
                    names.addView(format,LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(4)})
                    if(outputs.contains("srt_ocr"))names.addView(label("OCR may contain recognition errors; original images retained.",11,muted))
                }
            }
            item.addView(names,LinearLayout.LayoutParams(0,-2,1f))
            val box=CheckBox(widgetContext).apply {
                isChecked=true;buttonTintList=android.content.res.ColorStateList.valueOf(accent)
                setOnCheckedChangeListener {_,value->checked[i]=value;refreshSummary()}
            }
            checks.add(box);item.addView(box)
            item.setOnClickListener{box.isChecked=!box.isChecked}
            list.addView(item,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
        }
        screenActions(wrap,"Later",if(phase=="select_torrent")"Download selected" else "Extract selected") {
            val ids=JSONArray()
            items.forEachIndexed {i,v->if(checked[i])ids.put(v.optInt("index",i))}
            if(ids.length()==0){toast("Choose at least one item");return@screenActions}
            val payload=BoltApi.json("download_id" to id,"selected_indices" to ids)
            if(phase=="select_subs"){
                val formats=JSONObject()
                items.forEachIndexed {i,v->if(checked[i]&&chosenFormats[i].isNotEmpty())formats.put(v.optInt("index",i).toString(),chosenFormats[i])}
                if(formats.length()>0)payload.put("subtitle_formats",formats)
            }
            submitted=emit(event,payload)
            if(submitted)dismissPanel()
        }
        presentPanel(wrap,close)
    }

    private var settings: JSONObject? = null
    private fun fetchSettings() {
        work({ BoltApi.obj("/stream_settings").optJSONObject("settings") ?: JSONObject() }, { settings = it; if (section == "Settings") render() })
    }
    private fun versionParts(value:String)=value.removePrefix("bolt-downloader-native-v").split(".").map{it.toIntOrNull()?:0}
    private fun newer(a:String,b:String):Boolean {
        val x=versionParts(a);val y=versionParts(b)
        for(i in 0 until maxOf(x.size,y.size)){
            val d=x.getOrElse(i){0}.compareTo(y.getOrElse(i){0})
            if(d!=0)return d>0
        }
        return false
    }
    private fun checkAppUpdate(manual:Boolean) {
        if(checkingUpdate)return
        checkingUpdate=true;updateStatus="Checking for updates…"
        if(manual && section=="Settings")render()
        work({
            val endpoint=java.net.URL("https://api.github.com/repos/immoIT/web2apk/releases?per_page=30")
            val conn=endpoint.openConnection() as java.net.HttpURLConnection
            conn.connectTimeout=10000;conn.readTimeout=10000
            conn.setRequestProperty("Accept","application/vnd.github+json")
            conn.setRequestProperty("User-Agent","BoltDownloaderAndroid/"+installedVersion)
            try {
                if(conn.responseCode!=200)error("Update service HTTP "+conn.responseCode)
                val releases=JSONArray(conn.inputStream.bufferedReader().use{it.readText()}).objects()
                var best:NativeUpdate.Release?=null
                releases.filter{!it.optBoolean("draft")}.forEach{release->
                    val tag=release.optString("tag_name")
                    if(tag.matches(Regex("bolt-downloader-native-v[0-9]+[.][0-9]+[.][0-9]+"))) {
                        val version=tag.removePrefix("bolt-downloader-native-v")
                        val asset=(release.optJSONArray("assets")?:JSONArray()).objects().firstOrNull{it.optString("name")=="Bolt-Downloader-native-tv-release.apk"}
                        val url=asset?.optString("browser_download_url").orEmpty()
                        if(url.startsWith("https://github.com/immoIT/web2apk/releases/download/"+tag+"/") && newer(version,installedVersion) && (best==null||newer(version,best!!.version)))best=NativeUpdate.Release(version,url,asset?.optLong("size") ?: 0L,asset?.optString("digest").orEmpty())
                    }
                }
                best
            }finally{conn.disconnect()}
        },{result->
            checkingUpdate=false;newerVersion=result?.version;updateUrl=result?.url
            updateSize=result?.size ?: 0L;updateDigest=result?.digest
            updateStatus=if(result==null)"You are up to date" else "Version "+result.version+" available"
            if(section=="Settings" || (section=="Dashboard"&&result!=null&&currentFocus !is EditText))render()
            if(manual&&result==null)toast("You are up to date")
        },{err->
            checkingUpdate=false;updateStatus="Unable to check. Try again."
            if(section=="Settings")render()
            if(manual)toast(err.message?:"Update check failed")
        })
    }

    private fun addUpdateControls(card: LinearLayout, settingsCard: Boolean) {
        updateLabel=label(if(settingsCard) "Installed version "+installedVersion+"  •  "+updateStatus else updateStatus,12,muted)
        card.addView(updateLabel!!)
        updateButtonView=button("Update") { openAppUpdate() }.apply {
            layoutParams=LinearLayout.LayoutParams(-1,dp(48)).apply{bottomMargin=dp(4)}
        }
        card.addView(updateButtonView!!)
        updateBar=ProgressBar(widgetContext,null,android.R.attr.progressBarStyleHorizontal).apply {
            max=100; progressTintList=android.content.res.ColorStateList.valueOf(accent)
            indeterminateTintList=android.content.res.ColorStateList.valueOf(accent)
            progressBackgroundTintList=android.content.res.ColorStateList.valueOf(lineColor)
            minimumHeight=dp(3)
            visibility=View.GONE
        }
        card.addView(updateBar!!,LinearLayout.LayoutParams(-1,dp(4)).apply{topMargin=dp(2);bottomMargin=dp(6)})
        pollAppUpdate()
    }
    private fun pollAppUpdate() {
        val snapshot=updater.snapshot()
        val active=snapshot != null
        updateBar?.apply {
            visibility=if(active)View.VISIBLE else View.GONE
            if(snapshot!=null) {
                isIndeterminate=snapshot.percent<0
                if(snapshot.percent>=0)progress=snapshot.percent
            }
        }
        updateLabel?.text=when {
            updateVerifying -> "Verifying APK…"
            snapshot!=null -> snapshot.message
            section=="Settings" -> "Installed version "+installedVersion+"  •  "+updateStatus
            else -> updateStatus
        }
        updateButtonView?.apply {
            text=when {
                updateVerifying -> "Verifying…"
                snapshot?.ready==true -> "Install update"
                snapshot?.failed==true -> "Retry update"
                active -> "Downloading…"
                newerVersion!=null -> "Update to "+newerVersion
                else -> "Check for updates"
            }
            isEnabled=!checkingUpdate && !updateVerifying && (!active || snapshot?.ready==true || snapshot?.failed==true)
        }
        if(snapshot?.ready==true && !updateVerifying && updater.takeAutoInstall()) verifyAndInstallUpdate()
    }
    private fun openAppUpdate() {
        val snapshot=updater.snapshot()
        if(snapshot?.ready==true){verifyAndInstallUpdate();return}
        if(snapshot!=null && !snapshot.failed)return
        val url=updateUrl
        val version=newerVersion
        if(url==null || version==null){checkAppUpdate(true);return}
        runCatching { updater.start(NativeUpdate.Release(version,url,updateSize,updateDigest.orEmpty())) }
            .onFailure { updateStatus=it.message ?: "Unable to start download";toast(updateStatus) }
        pollAppUpdate()
    }
    private fun verifyAndInstallUpdate() {
        if(updateVerifying)return
        updateVerifying=true
        work({updater.verifiedFile()}, {file->
            updateVerifying=false
            if(android.os.Build.VERSION.SDK_INT>=26 && !packageManager.canRequestPackageInstalls()) {
                awaitingInstallPermission=true
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+packageName))) }
                    .onFailure { awaitingInstallPermission=false;toast("Allow installation from Bolt Downloader in Android settings.") }
            } else launchInstaller(file)
            pollAppUpdate()
        }, {err->
            updateVerifying=false
            updater.markFailed(err.message ?: "APK verification failed")
            toast(err.message ?: "APK verification failed")
            pollAppUpdate()
        })
    }
    private fun launchInstaller(file:java.io.File) {
        runCatching {
            val uri=androidx.core.content.FileProvider.getUriForFile(this,packageName+".updates",file)
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure{toast("Android installer unavailable: "+(it.message ?: ""))}
    }

    private fun settingHeader(parent:LinearLayout,glyph:String,title:String,description:String?=null):TextView? {
        val bar=sectionHeader(parent,glyph,title)
        bar.setPadding(0,dp(2),0,dp(10))
        if(description==null)return null
        val help=label(description,13,muted).apply{
            visibility=View.GONE
            background=round(surface,lineColor,8)
            setPadding(dp(12),dp(10),dp(12),dp(10))
            layoutParams=LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8);bottomMargin=dp(4)}
        }
        val infoButton=iconButton("ⓘ","Show information about "+title,accent){
            help.visibility=if(help.visibility==View.VISIBLE)View.GONE else View.VISIBLE
        }
        bar.addView(infoButton)
        return help
    }
    private fun renderSettings() {
        val updateCard=card()
        settingHeader(updateCard,"↑","App Update")
        addUpdateControls(updateCard, true)
        content.addView(updateCard)
        val appearance=card()
        settingHeader(appearance,"◉","Appearance")
        appearance.addView(button("Theme  •  "+selectedTheme.name+"    ›") { chooseTheme() }.apply {
            tag="theme-picker"
            setTextColor(white);background=selectable(surface,true);gravity=Gravity.CENTER_VERTICAL or Gravity.START
            layoutParams=LinearLayout.LayoutParams(-1,dp(52)).apply {topMargin=dp(8);bottomMargin=dp(4)}
        })
        content.addView(appearance)
        val extraction=card()
        val extractionHelp=settingHeader(extraction,"⇩","Extraction Settings","Convert incompatible audio formats during extraction.")
        val extract=Switch(widgetContext).apply {
            text="Convert AC3/DTS/TrueHD to M4A";setTextColor(white);isChecked=themePrefs.getBoolean("convert_audio",false)
            setOnCheckedChangeListener { _,checked -> themePrefs.edit().putBoolean("convert_audio",checked).apply() }
        }
        extract.minHeight=dp(52)
        extraction.addView(extract,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
        extractionHelp?.let{extraction.addView(it)}
        content.addView(extraction)
        val playback=card()
        val playbackHelp=settingHeader(playback,"▶","Playback Settings","When disabled, videos resume from the last closed position.")
        val start=Switch(widgetContext).apply {
            text="Always Start Videos From Beginning";setTextColor(white);isChecked=themePrefs.getBoolean("start_beginning",false)
            setOnCheckedChangeListener { _,checked -> themePrefs.edit().putBoolean("start_beginning",checked).apply() }
        }
        start.minHeight=dp(52)
        playback.addView(start,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
        playbackHelp?.let{playback.addView(it)}
        content.addView(playback)
        val panel=card()
        settingHeader(panel,"≋","Streaming Settings")
        val data=settings
        if(data==null){panel.addView(button("Load settings"){fetchSettings()});content.addView(panel);return}
        val keys=listOf("chunk_size_kb","max_range_mb","prefetch_queue_size","connect_timeout","read_timeout","max_retries","retry_chunks","metadata_cache_ttl","metadata_cache_max")
        val labels=listOf("Chunk Size (KB)","Max Range (MB)","Prefetch Queue","Connect Timeout (s)","Read Timeout (s)","Max Retries","Chunks per Retry","Metadata Cache TTL (s)","Metadata Cache Max")
        val fields=linkedMapOf<String,EditText>()
        val presets=listOf(
            "Low" to intArrayOf(256,16,16,10,10,6,4,300,100),
            "Balanced" to intArrayOf(512,32,32,10,10,5,4,300,200),
            "Fast" to intArrayOf(1024,48,32,10,15,5,4,600,300),
            "Extreme" to intArrayOf(2048,64,64,60,120,20,20,3600,1000)
        )
        val buttons=presets.map { (name,values) ->
            button(name) { keys.forEachIndexed { i,key -> fields[key]?.setText(values[i].toString()) } }
                .apply { setTextColor(accent);background=selectable(bg,true);textSize=12f }
        }
        row(panel,*buttons.toTypedArray())
        var index=0
        while(index<keys.size){
            val pair=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            repeat(2){
                if(index<keys.size){
                    val key=keys[index]
                    val c=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(3),0,dp(3),dp(3))}
                    c.addView(label(labels[index],12,muted,true))
                    val f=input(key,data.optString(key),InputType.TYPE_CLASS_NUMBER)
                    fields[key]=f;c.addView(f)
                    pair.addView(c,LinearLayout.LayoutParams(0,-2,1f))
                    index++
                }
            }
            panel.addView(pair)
        }
        row(panel,button("Save") {
            val payload=JSONObject()
            for((key,field) in fields){
                val value=field.text.toString().toIntOrNull()
                if(value==null||value<0){toast("Invalid value");return@button}
                payload.put(key,value)
            }
            confirm("Save server streaming settings?","These values apply to new streams for all users."){
                action("/stream_settings",payload){settings=it.optJSONObject("settings");render();toast("Settings saved")}
            }
        },button("Reset") {
            confirm("Reset streaming settings?","This affects all new streams."){
                action("/stream_settings",BoltApi.json("reset" to true)){settings=it.optJSONObject("settings");render()}
            }
        }.apply{setTextColor(white);background=selectable(bg,true)})
        content.addView(panel)
    }

    @Deprecated("Deprecated by Android API")
    override fun onBackPressed() {
        if(activePanel!=null){dismissPanel();return}
        if(section=="Settings"){toggleSettings();return}
        if (section != "Dashboard") { navigate("Dashboard"); return }
        if (expandedFolders.isNotEmpty()) { expandedFolders.remove(expandedFolders.last()); refreshLibraryUi(); return }
        super.onBackPressed()
    }
    override fun onStart() { super.onStart(); started = true }
    override fun onResume() {
        super.onResume()
        updateHandler.removeCallbacks(updatePoll);updateHandler.post(updatePoll)
        if(awaitingInstallPermission) {
            awaitingInstallPermission=false
            if(android.os.Build.VERSION.SDK_INT<26 || packageManager.canRequestPackageInstalls())verifyAndInstallUpdate()
        }
    }
    override fun onPause() { updateHandler.removeCallbacks(updatePoll);super.onPause() }
    override fun onStop() { started = false; super.onStop() }
    override fun onDestroy() {
        socket?.off(); socket?.disconnect(); executor.shutdownNow()
        super.onDestroy()
    }
}

