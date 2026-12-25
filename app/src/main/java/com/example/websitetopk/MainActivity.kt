package com.example.websitetopk

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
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
    private val bg = Color.rgb(12, 18, 30)
    private val surface = Color.rgb(23, 32, 47)
    private val accent = Color.rgb(64, 153, 255)
    private val muted = Color.rgb(166, 181, 201)
    private val white = Color.rgb(236, 242, 250)
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var header: TextView
    private val executor = Executors.newFixedThreadPool(3)
    private val folders = mutableListOf<DriveNode>()
    private var rootNodes = emptyList<DriveNode>()
    private var section = "Library"
    private var loaded = false
    private var loading = false
    private var includeLocked = false
    private var filter = ""
    private var socket: Socket? = null
    private var ram = ""
    private val tasks = linkedMapOf<String, JSONObject>()
    private var started = false
    private var pendingDialog: String? = null
    private val asked = mutableSetOf<String>()
    private val isTv: Boolean get() =
        (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(7)) }
        header = label("Bolt Server", 28, white, true)
        status = label("Connecting to server…", 14, muted)
        top.addView(header); top.addView(status)
        root.addView(top)
        val nav = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val navRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(4), dp(12), dp(5)) }
        for (tab in listOf("Library", "Tasks", "Direct", "Torrent", "YouTube", "Settings")) navRow.addView(button(tab) { navigate(tab) })
        nav.addView(navRow); root.addView(nav, LinearLayout.LayoutParams(-1, -2))
        scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(if (isTv) 28 else 16), dp(10), dp(if (isTv) 28 else 16), dp(22))
        }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        window.statusBarColor = bg; window.navigationBarColor = bg
        connectSocket()
        render()
        refreshLibrary()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun round(color: Int, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(12).toFloat()
        if (stroke != null) setStroke(dp(2), stroke)
    }
    private fun selectable(): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), round(Color.rgb(30, 91, 151), accent))
        addState(intArrayOf(android.R.attr.state_focused), round(Color.rgb(30, 55, 83), accent))
        addState(intArrayOf(), round(surface))
    }
    private fun label(value: String, size: Int = 16, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(3), dp(4), dp(3), dp(4))
        }
    private fun button(value: String, click: () -> Unit): Button = Button(this).apply {
        text = value; isAllCaps = false; textSize = if (isTv) 17f else 14f
        setTextColor(white); background = selectable(); minHeight = dp(48)
        minWidth = dp(90); isFocusable = true
        setPadding(dp(15), dp(6), dp(15), dp(6))
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
        setOnClickListener { click() }
    }
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = round(surface)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) }
    }
    private fun row(parent: LinearLayout, vararg children: View) {
        val horizontal = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        children.forEach { r.addView(it) }; horizontal.addView(r); parent.addView(horizontal)
    }
    private fun input(hintValue: String, initial: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText = EditText(this).apply {
        setText(initial); hint = hintValue; inputType = type; setSingleLine(true); textSize = 16f
        setTextColor(white); setHintTextColor(muted); setPadding(dp(12), dp(9), dp(12), dp(9))
        background = round(surface, Color.rgb(64, 77, 94)); minHeight = dp(48)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) }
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
    private fun navigate(name: String) {
        section = name; scroll.scrollTo(0, 0); render()
        if (name == "Library" && !loaded && !loading) refreshLibrary()
        if (name == "Tasks") socket?.emit("request_active_downloads")
        if (name == "Settings") fetchSettings()
    }
    private fun setStatus(message: String) { status.text = if (ram.isBlank()) message else "$message  •  RAM $ram" }
    private fun connectSocket() {
        runCatching {
            val s = IO.socket(Uri.parse(BoltApi.base).toString())
            socket = s
            s.on(Socket.EVENT_CONNECT) {
                runOnUiThread {
                    if (!isDestroyed) { setStatus("Server online"); s.emit("request_active_downloads") }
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
                    tasks[d.optString("download_id")]?.put("paused", true)
                    if (section == "Tasks") render()
                }
            }
            s.on("download_complete") { args ->
                val d = args.firstOrNull() as? JSONObject ?: return@on
                runOnUiThread {
                    val taskId = d.optString("download_id")
                    tasks.remove(taskId); asked.remove(taskId); toast("Task complete")
                    if (section == "Tasks") render()
                    if (section == "Library") refreshLibrary()
                }
            }
            s.on("download_error") { args ->
                val d = args.firstOrNull() as? JSONObject ?: return@on
                runOnUiThread {
                    val taskId = d.optString("download_id")
                    tasks.remove(taskId); asked.remove(taskId)
                    toast(d.optString("error", "Task failed").take(180))
                    if (section == "Tasks") render()
                }
            }
            s.on("library_update") {
                runOnUiThread { if (!isDestroyed && section == "Library" && !loading) refreshLibrary() else loaded = false }
            }
            s.connect()
        }.onFailure { setStatus("Connection unavailable — refresh to retry") }
    }

    private fun refreshLibrary() {
        if (loading) return
        loading = true; if (section == "Library") render()
        work({
            val result = BoltApi.obj("/list_files?sort=default&locked=" + (!includeLocked))
            (result.optJSONArray("files") ?: JSONArray()).objects().map(DriveNode::parse)
        }, { nodes ->
            rootNodes = nodes; loaded = true; loading = false
            val ids = folders.map { it.id }; folders.clear()
            for (id in ids) {
                val source = folders.lastOrNull()?.children ?: rootNodes
                val next = source.firstOrNull { it.id == id && it.folder } ?: break
                folders.add(next)
            }
            setStatus("Library synced")
            if (section == "Library") render()
        }, { err ->
            loading = false
            setStatus("Server offline or library unavailable")
            if (section == "Library") render()
            toast(err.message?.take(160) ?: "Unable to load library")
        })
        if (socket?.connected() != true) socket?.connect()
    }
    private fun render() {
        if (!::content.isInitialized) return
        content.removeAllViews()
        when (section) {
            "Library" -> renderLibrary()
            "Tasks" -> renderTasks()
            "Direct" -> renderTransferForm(false)
            "Torrent" -> renderTransferForm(true)
            "YouTube" -> renderYouTube()
            "Settings" -> renderSettings()
        }
    }
    private fun renderLibrary() {
        content.addView(label(if (folders.isEmpty()) "Drive Library" else folders.last().name, 22, white, true))
        row(content,
            button("Refresh") { refreshLibrary() },
            button("Search") { search() },
            button(if (includeLocked) "Hide locked" else "Show locked") { includeLocked = !includeLocked; refreshLibrary() })
        if (folders.isNotEmpty()) row(content, button("Back to folder") { folders.removeAt(folders.lastIndex); filter = ""; render() }, button("Folder options") { fileOptions(folders.last()) })
        if (loading) content.addView(label("Loading library…", color = muted))
        val nodes = folders.lastOrNull()?.children ?: rootNodes
        val visible = nodes.filter { filter.isBlank() || it.name.contains(filter, ignoreCase = true) }
        if (!loading && visible.isEmpty()) content.addView(label(if (!loaded) "Server is offline or starting. Tap Refresh once it is online." else "No matching files.", color = muted))
        for (n in visible) {
            val c = card()
            val main = label(n.name, if (isTv) 19 else 17, white, true).apply {
                isFocusable = true; isClickable = true; background = selectable()
                setOnClickListener { openNode(n) }
            }
            c.addView(main)
            c.addView(label(if (n.folder) "${n.children.size} items" else displayBytes(n.size), 14, muted))
            row(c, button(if (n.folder) "Open" else if (n.playable) "Play" else "Download") { openNode(n) }, button("Options") { fileOptions(n) })
            content.addView(c)
        }
    }
    private fun search() {
        val field = input("Search this folder", filter)
        AlertDialog.Builder(this).setTitle("Search library").setView(field)
            .setPositiveButton("Search") { _, _ -> filter = field.text.toString().trim(); render() }
            .setNeutralButton("Clear") { _, _ -> filter = ""; render() }
            .setNegativeButton("Cancel", null).show()
    }
    private fun openNode(n: DriveNode) {
        if (n.folder) { folders.add(n); filter = ""; scroll.scrollTo(0, 0); render() }
        else if (n.playable) startActivity(Intent(this, NativePlayerActivity::class.java).putExtra("id", n.id).putExtra("title", n.name))
        else saveFile(n)
    }
    private fun saveFile(n: DriveNode) {
        if (n.folder) return
        AlertDialog.Builder(this).setTitle("Download to device?").setMessage(n.name)
            .setPositiveButton("Download") { _, _ ->
                runCatching {
                    val fileName = n.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val req = DownloadManager.Request(Uri.parse(BoltApi.download(n.id)))
                        .setTitle(n.name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                    toast("Device download queued")
                }.onFailure { toast("Unable to save file: " + (it.message ?: "")) }
            }.setNegativeButton("Cancel", null).show()
    }
    private fun fileOptions(n: DriveNode) {
        val choices = mutableListOf<Pair<String, () -> Unit>>()
        if (n.folder) {
            choices.add("Open folder" to { openNode(n) })
            choices.add("Toggle folder lock" to { confirm("Change folder lock?", n.name) {
                action("/toggle_lock", BoltApi.json("folder_id" to n.id)) { refreshLibrary() }
            } })
            choices.add("Start auto extraction" to { confirm("Start auto extraction?", n.name) {
                action("/auto_extract_folder/start", BoltApi.json("root_folder_id" to n.id, "root_folder_name" to n.name, "convert_hq" to false)) { navigate("Tasks") }
            } })
            choices.add("Stop auto extraction" to { confirm("Stop auto extraction?", n.name) {
                action("/auto_extract_folder/stop", BoltApi.json("root_folder_id" to n.id)) { toast("Stop requested") }
            } })
        } else {
            if (n.playable) choices.add("Play" to { openNode(n) })
            choices.add("Download to device" to { saveFile(n) })
            if (n.playable) {
                choices.add("Extract audio" to { action("/extract_audio_manual", BoltApi.json("file_id" to n.id, "filename" to n.name, "convert_hq" to false)) { navigate("Tasks") } })
                choices.add("Extract subtitles" to { action("/extract_subs_manual", BoltApi.json("file_id" to n.id, "filename" to n.name)) { navigate("Tasks") } })
                choices.add("Upload subtitle URL" to { uploadSubtitle(n) })
            }
        }
        choices.add("Delete from Drive" to { confirm("Delete permanently from library?", n.name) {
            action("/delete_file", BoltApi.json("file_id" to n.id)) { toast("Deleted"); refreshLibrary() }
        } })
        AlertDialog.Builder(this).setTitle(n.name).setItems(choices.map { it.first }.toTypedArray()) { _, index -> choices[index].second() }
            .setNegativeButton("Close", null).show()
    }
    private fun uploadSubtitle(n: DriveNode) {
        val field = input("https://…", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        AlertDialog.Builder(this).setTitle("Subtitle URL").setView(field).setPositiveButton("Upload") { _, _ ->
            val url = field.text.toString().trim()
            if (!webUrl(url)) toast("Enter a valid HTTPS or HTTP URL")
            else action("/upload_sub_url", BoltApi.json("video_file_id" to n.id, "url" to url)) { toast("Subtitle uploaded") }
        }.setNegativeButton("Cancel", null).show()
    }
    private fun confirm(title: String, desc: String, onYes: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(desc).setPositiveButton("Confirm") { _, _ -> onYes() }
            .setNegativeButton("Cancel", null).show()
    }
    private fun action(endpoint: String, payload: JSONObject, success: (JSONObject) -> Unit) =
        work({ BoltApi.obj(endpoint, payload) }, success)
    private fun emit(event: String, data: JSONObject): Boolean {
        val s = socket
        if (s == null || !s.connected()) { toast("Server is not connected. Retry when online."); return false }
        s.emit(event, data); return true
    }
    private fun webUrl(url: String): Boolean = url.startsWith("https://", true) || url.startsWith("http://", true)
    private fun renderTransferForm(torrent: Boolean) {
        content.addView(label(if (torrent) "Torrent download" else "Direct download", 22, white, true))
        val link = input(if (torrent) "Magnet or .torrent URL" else "Direct file URL", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        content.addView(link)
        val extract = CheckBox(this).apply { text = "Extract ZIP after download"; setTextColor(white); isChecked = false }
        if (!torrent) content.addView(extract)
        content.addView(button("Start download") {
            val url = link.text.toString().trim()
            val valid = if (torrent) url.startsWith("magnet:", true) || webUrl(url) && url.lowercase().endsWith(".torrent") else webUrl(url)
            if (!valid) { toast("Enter a valid URL"); return@button }
            if (emit("start_download", BoltApi.json("url" to url, "mode" to if (torrent) "torrent" else "direct", "filename_mode" to "auto", "extract_zip" to (!torrent && extract.isChecked)))) navigate("Tasks")
        })
        content.addView(label("Only download content you have permission to access.", 13, muted))
    }
    private fun renderYouTube() {
        content.addView(label("YouTube download", 22, white, true))
        val field = input("Video URL", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        content.addView(field)
        content.addView(button("Fetch formats") {
            val url = field.text.toString().trim()
            if (!webUrl(url)) { toast("Enter a valid URL"); return@button }
            toast("Fetching video information…")
            action("/youtube/fetch_info", BoltApi.json("url" to url)) { result ->
                val formats = (result.optJSONArray("formats") ?: JSONArray()).objects()
                if (formats.isEmpty()) { toast("No formats available"); return@action }
                AlertDialog.Builder(this).setTitle(result.optString("title", "Choose resolution"))
                    .setItems(formats.map { it.optString("res") + "  " + it.optString("size") }.toTypedArray()) { _, i ->
                        action("/youtube/download_and_upload", BoltApi.json("url" to url, "resolution" to formats[i].optString("res"))) { navigate("Tasks") }
                    }.setNegativeButton("Cancel", null).show()
            }
        })
        content.addView(label("Use only for videos you are authorized to download.", 13, muted))
    }

    private fun receiveTask(data: JSONObject) {
        val id = data.optString("download_id")
        if (id.isBlank()) return
        if (!data.has("paused") && tasks[id]?.optBoolean("paused") == true && data.optString("speed") == "Paused") data.put("paused", true)
        tasks[id] = data
        if (section == "Tasks") render()
        if (section == "Tasks" && started && data.optString("phase").startsWith("select_") && id !in asked && pendingDialog == null) showSelection(data)
    }
    private fun renderTasks() {
        content.addView(label("Active tasks", 22, white, true))
        row(content, button("Refresh tasks") { if (socket?.connected() != true) socket?.connect(); socket?.emit("request_active_downloads") })
        if (tasks.isEmpty()) content.addView(label("No active tasks.", color = muted))
        for ((id, data) in tasks) {
            val c = card()
            c.addView(label(data.optString("filename", "Task"), 18, white, true))
            val phase = data.optString("phase", "working")
            c.addView(label("${data.optString("mode", "")}  •  $phase  •  ${data.optString("speed")}  •  ETA ${data.optString("eta")}", 14, muted))
            val p = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progress = data.optDouble("percentage", 0.0).toInt().coerceIn(0, 100) }
            c.addView(p, LinearLayout.LayoutParams(-1, dp(16)))
            if (phase.startsWith("select_")) row(c, button("Choose files / tracks") { showSelection(data) })
            else row(c,
                button("Pause") { emit("pause_download", BoltApi.json("download_id" to id)) },
                button("Resume") { emit("resume_download", BoltApi.json("download_id" to id)); data.put("paused", false) })
            row(c, button("Cancel task") { confirm("Cancel this task?", data.optString("filename")) { if (emit("cancel_download", BoltApi.json("download_id" to id))) { tasks.remove(id); render() } } })
            content.addView(c)
        }
    }
    private fun showSelection(data: JSONObject) {
        val id = data.optString("download_id")
        if (pendingDialog != null) return
        pendingDialog = id; asked.add(id)
        val phase = data.optString("phase")
        if (phase == "select_direct") {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
            val name = input("Filename", data.optString("filename"))
            val extract = CheckBox(this).apply { text = "Extract ZIP"; isChecked = data.optBoolean("default_extract_zip") }
            c.addView(name); c.addView(extract)
            val d = AlertDialog.Builder(this).setTitle("Confirm direct download").setView(c)
                .setPositiveButton("Download") { _, _ ->
                    if (!emit("confirm_direct_download", BoltApi.json("download_id" to id, "custom_filename" to name.text.toString(), "extract_zip" to extract.isChecked))) asked.remove(id)
                }.setNegativeButton("Later") { _, _ -> asked.remove(id) }.create()
            d.setOnDismissListener { pendingDialog = null }; d.show(); return
        }
        val (key, event) = when (phase) {
            "select_torrent" -> "torrent_files" to "confirm_torrent_download"
            "select_audio" -> "audio_tracks" to "confirm_audio_extraction"
            "select_subs" -> "subtitles" to "confirm_sub_extraction"
            else -> { pendingDialog = null; return }
        }
        val items = (data.optJSONArray(key) ?: JSONArray()).objects()
        if (items.isEmpty()) { pendingDialog = null; toast("No selectable items returned"); return }
        val labels = items.map { it.optString("filename", it.optString("name", it.optString("path", it.optString("lang", "Track ${it.optInt("index")}")))) }
        val checked = BooleanArray(items.size) { true }
        val d = AlertDialog.Builder(this).setTitle("Choose items")
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, i, value -> checked[i] = value }
            .setPositiveButton("Confirm") { _, _ ->
                val ids = JSONArray()
                items.forEachIndexed { i, v -> if (checked[i]) ids.put(v.optInt("index", i)) }
                if (ids.length() == 0) { toast("Nothing selected"); asked.remove(id) }
                else if (!emit(event, BoltApi.json("download_id" to id, "selected_indices" to ids))) asked.remove(id)
            }.setNegativeButton("Later") { _, _ -> asked.remove(id) }.create()
        d.setOnDismissListener { pendingDialog = null }; d.show()
    }

    private var settings: JSONObject? = null
    private fun fetchSettings() {
        work({ BoltApi.obj("/stream_settings").optJSONObject("settings") ?: JSONObject() }, { settings = it; if (section == "Settings") render() })
    }
    private fun renderSettings() {
        content.addView(label("Server streaming settings", 22, white, true))
        content.addView(label(BoltApi.base, 14, muted))
        content.addView(button("Refresh settings") { fetchSettings() })
        val data = settings
        if (data == null) { content.addView(label("Load server settings to edit.", color = muted)); return }
        val keys = listOf("chunk_size_kb", "max_range_mb", "prefetch_queue_size", "read_timeout")
        val fields = keys.associateWith { key ->
            content.addView(label(key.replace('_', ' '), 15))
            input(key, data.optString(key), InputType.TYPE_CLASS_NUMBER).also { content.addView(it) }
        }
        row(content, button("Save") {
            val payload = JSONObject()
            for ((key, field) in fields) {
                val value = field.text.toString().toIntOrNull()
                if (value == null || value < 0) { toast("Invalid value"); return@button }
                payload.put(key, value)
            }
            confirm("Save server streaming settings?", "These values apply to new streams for all users.") {
                action("/stream_settings", payload) { settings = it.optJSONObject("settings"); render(); toast("Settings saved") }
            }
        }, button("Reset defaults") {
            confirm("Reset server streaming settings?", "This affects all new streams.") {
                action("/stream_settings", BoltApi.json("reset" to true)) { settings = it.optJSONObject("settings"); render() }
            }
        })
    }

    @Deprecated("Deprecated by Android API")
    override fun onBackPressed() {
        if (section != "Library") { navigate("Library"); return }
        if (folders.isNotEmpty()) { folders.removeAt(folders.lastIndex); filter = ""; render(); return }
        super.onBackPressed()
    }
    override fun onStart() { super.onStart(); started = true }
    override fun onStop() { started = false; super.onStop() }
    override fun onDestroy() {
        socket?.off(); socket?.disconnect(); executor.shutdownNow()
        super.onDestroy()
    }
}
