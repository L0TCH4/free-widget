package com.example.freewidget

import android.Manifest
import android.annotation.SuppressLint
import android.location.LocationManager
import android.os.Build
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*

class EditorActivity : Activity() {
    private var id = 0
    private var tab = 0 // 0=時刻 1=日付 2=天気 3=背景
    private lateinit var preview: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var tabs: RadioGroup

    private fun value(k: String) = get(this, id, k)
    private fun put(vararg kv: Pair<String, Int>) {
        val e = prefs(this).edit()
        kv.forEach { e.putInt("$id.${it.first}", it.second) }
        e.apply()
        draw()
    }
    private fun draw() {
        val v = render(this, id)
        if (preview.childCount == 0) preview.addView(v.apply(applicationContext, preview))
        else v.reapply(applicationContext, preview.getChildAt(0))
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this)

    // 指の下にある文字を探す
    private fun hit(x: Float, y: Float): Int? = (0..2).reversed().firstOrNull { i ->
        val t = preview.findViewById<TextView>(IDS[i][value("g$i")])
        val l = t.layout
        if (l == null || value("v$i") == 0) false else {
            val left = (0 until l.lineCount).minOf { l.getLineLeft(it) }
            val right = (0 until l.lineCount).maxOf { l.getLineRight(it) }
            val m = dp(12)
            x >= t.paddingLeft + left - m && x <= t.paddingLeft + right + m && y >= t.paddingTop - m && y <= t.paddingTop + l.height + m
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val root = column().apply { fitsSystemWindows = true; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val (w, h) = size(this, id)
        preview = FrameLayout(this).apply { setBackgroundColor(Color.GRAY) }
        var lastX = 0f; var lastY = 0f; var startX = 0; var startY = 0; var moving = false
        preview.setOnTouchListener { view, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                val found = hit(e.x, e.y)
                moving = found != null
                if (found != null) {
                    tabs.check(100 + found)
                    lastX = e.x; lastY = e.y; startX = value("x$found"); startY = value("y$found")
                }
            } else if (e.action == MotionEvent.ACTION_MOVE && moving) {
                var x = (startX + ((e.x - lastX) * 100 / view.width).toInt()).coerceIn(0, 100)
                val y = (startY + ((e.y - lastY) * 100 / view.height).toInt()).coerceIn(0, 100)
                if (x in 48..52) x = 50
                put("x$tab" to x, "y$tab" to y)
            }
            true
        }
        root.addView(preview, LinearLayout.LayoutParams(dp(w), dp(h)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        tabs = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        listOf("時刻", "日付", "天気", "背景").forEachIndexed { i, n ->
            tabs.addView(RadioButton(this).apply { text = n; this.id = 100 + i }, RadioGroup.LayoutParams(0, dp(48), 1f))
        }
        tabs.setOnCheckedChangeListener { _, c -> tab = c - 100; build() }
        root.addView(tabs)
        panel = column()
        root.addView(ScrollView(this).apply { addView(panel) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = if (id == 0) "初期デザインとして保存" else "ウィジェットに反映"
            setOnClickListener { save() }
        })
        setContentView(root)
        draw()
        tabs.check(100)
        if (prefs(this).getBoolean("here", false) && allowed(this)) locate()
    }

    private fun label(t: String) = TextView(this).apply { text = t; setPadding(0, dp(10), 0, 0); panel.addView(this) }
    private fun button(box: LinearLayout, t: String, f: () -> Unit) = box.addView(
        Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } },
        LinearLayout.LayoutParams(if (box.orientation == LinearLayout.HORIZONTAL) 0 else -1, -2, 1f))

    private fun slider(name: String, key: String, max: Int) {
        val title = label("$name: ${value(key)}")
        panel.addView(SeekBar(this).apply {
            this.max = max
            progress = value(key)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                    if (user) { put(key to p); title.text = "$name: $p" }
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
    }

    private fun swatches(name: String, key: String) {
        label(name)
        val box = row()
        fun swatch(color: Int, t: String, f: () -> Unit) = box.addView(TextView(this).apply {
            text = t; gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(color); setStroke(dp(2), Color.GRAY); cornerRadius = dp(22).toFloat() }
            setOnClickListener { f() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) })
        listOf("#FFFFFF", "#000000", "#1E3A5F", "#E07A5F", "#2A9D8F", "#F2CC8F", "#6D597A", "#D62828")
            .map { Color.parseColor(it) }.forEach { swatch(it, "") { put(key to it) } }
        swatch(Color.TRANSPARENT, "＋") {
            val input = EditText(this).apply { hint = "#RRGGBB" }
            AlertDialog.Builder(this).setTitle(name).setView(input).setPositiveButton("決定") { _, _ ->
                runCatching { Color.parseColor(input.text.toString().trim()) }
                    .onSuccess { put(key to it) }
                    .onFailure { toast("#RRGGBB の形式で入力してください") }
            }.show()
        }
        panel.addView(HorizontalScrollView(this).apply { addView(box) })
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    private fun setFormat(f: String) {
        prefs(this).edit().putString("$id.fmt", f).apply()
        draw()
    }

    private fun field(value: String) = EditText(this).apply { setText(value); panel.addView(this) }

    private fun refresh() {
        Thread {
            val ok = fetchWeather(applicationContext)
            runOnUiThread {
                draw()
                if (ok) updateAll(this)
                toast(if (ok) "天気を更新しました" else "取得できません。地名・位置情報・通信を確認してください")
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun locate() {
        if (!allowed(this)) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            return
        }
        val m = getSystemService(LocationManager::class.java)
        val providers = m.getProviders(true)
        val p = listOf("fused", "network", "gps").firstOrNull { it in providers }
        if (Build.VERSION.SDK_INT >= 30 && p != null) {
            runCatching {
                m.getCurrentLocation(p, null, mainExecutor) { l ->
                    if (l != null) saveLocation(this, l)
                    refresh()
                }
            }.onFailure { refresh() }
        } else refresh()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (code == 1) { if (allowed(this)) locate() else toast("位置情報が許可されていません") }
    }

    private fun build() {
        panel.removeAllViews()
        if (tab == 3) {
            label("分割")
            val box = row()
            listOf("なし", "左右", "上下").forEachIndexed { i, n -> button(box, n) { put("split" to i) } }
            panel.addView(box)
            slider("分割位置 %", "ratio", 100)
            for (n in 1..2) {
                swatches("背景色$n", "bg$n")
                slider("不透明度$n（0で透明）", "a$n", 100)
            }
            slider("角の丸み", "radius", 60)
            return
        }
        panel.addView(Switch(this).apply {
            text = "この要素を表示"; minHeight = dp(48)
            isChecked = value("v$tab") == 1
            setOnCheckedChangeListener { _, on -> put("v$tab" to if (on) 1 else 0) }
        })
        label("位置の微調整（文字はプレビューで直接ドラッグできます）")
        val nudge = row()
        listOf("←" to (-1 to 0), "→" to (1 to 0), "↑" to (0 to -1), "↓" to (0 to 1)).forEach { (n, d) ->
            button(nudge, n) {
                put("x$tab" to (value("x$tab") + d.first).coerceIn(0, 100),
                    "y$tab" to (value("y$tab") + d.second).coerceIn(0, 100))
            }
        }
        panel.addView(nudge)
        label("揃え")
        val aligns = row()
        listOf("左揃え", "中央揃え", "右揃え").forEachIndexed { i, n ->
            button(aligns, n) { put("g$tab" to i, "x$tab" to listOf(5, 50, 95)[i]) }
        }
        panel.addView(aligns)
        slider("文字サイズ", "s$tab", 96)
        swatches("文字色", "c$tab")
        if (tab == 0) {
            label("時刻の形式（AM/PMは端末の言語）")
            val box = row()
            TIMES.forEachIndexed { i, f -> button(box, f) { put("tf" to i) } }
            panel.addView(box)
        } else {
            val key = if (tab == 1) "en" else "wen"
            panel.addView(Switch(this).apply {
                text = if (tab == 1) "日付を英語で表示" else "天気を英語で表示"; minHeight = dp(48)
                isChecked = value(key) == 1
                setOnCheckedChangeListener { _, on -> put(key to if (on) 1 else 0); build() }
            })
        }
        if (tab == 1) {
            val en = value("en") == 1
            label("日付の形式（タップで適用）")
            listOf("MMM dd yyyy", "EEE, MMM d", "EEEE\nMMMM d", "dd MMM yyyy", "yyyy/MM/dd", "M月d日(E)").forEach { f ->
                button(panel, formatDate(f, en)) { setFormat(f) }
            }
            val input = EditText(this).apply { setText(text(context, this@EditorActivity.id, "fmt").ifEmpty { "M月d日(E)" }) }
            panel.addView(input)
            button(panel, "自由入力の形式を適用") {
                // mmm dd yyyy のような小文字入力も受け付ける
                setFormat(input.text.toString().replace('m', 'M').replace('Y', 'y').replace('D', 'd'))
            }
        }
        if (tab == 2) {
            label("表示形式（{sky}=天気の文言 {temp}=気温 {city}=地名、改行可）")
            val format = field(text(this, id, "wfmt").ifEmpty { WFMT })
            label("天気ごとの文言（空欄は標準。{temp} {city} も使えます）")
            val skies = SKIES.mapIndexed { i, s ->
                val standard = if (value("wen") == 1) s.second else s.first
                label(standard)
                field(text(this, id, "sky$i")).apply { hint = standard }
            }
            button(panel, "文言と表示形式を適用") {
                val e = prefs(this).edit().putString("$id.wfmt", format.text.toString())
                skies.forEachIndexed { i, f -> e.putString("$id.sky$i", f.text.toString()) }
                e.apply()
                draw()
            }
            label("地点（全ウィジェット共通。天気データ: Open-Meteo.com）")
            val here = prefs(this).getBoolean("here", false)
            panel.addView(Switch(this).apply {
                text = "現在地を使う"; minHeight = dp(48); isChecked = here
                setOnCheckedChangeListener { _, on ->
                    prefs(context).edit().putBoolean("here", on).apply()
                    if (on) locate() else refresh()
                    build()
                }
            })
            if (here) {
                button(panel, "現在地を更新") { locate() }
                if (Build.VERSION.SDK_INT >= 29) button(panel, "自動更新でも現在地を使う（「常に許可」を選択）") {
                    if (allowed(this)) requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
                    else locate()
                }
            } else {
                val city = field(prefs(this).getString("city", "東京")!!)
                button(panel, "この地名で天気を取得") {
                    prefs(this).edit().putString("city", city.text.toString().trim()).apply()
                    refresh()
                }
            }
        }
    }

    private fun save() {
        if (id != 0) {
            // 値を固定し、ひな形の変更に影響されないようにする
            val e = prefs(this).edit().putString("$id.fmt", text(this, id, "fmt"))
            STRS.forEach { e.putString("$id.$it", text(this, id, it)) }
            DEFAULTS.keys.forEach { e.putInt("$id.$it", value(it)) }
            e.apply()
            update(this, id)
            scheduleMidnight(this)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        }
        updateAll(this)
        finish()
    }
}
