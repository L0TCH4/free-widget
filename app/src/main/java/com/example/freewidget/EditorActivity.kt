package com.example.freewidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.widget.*

class EditorActivity : Activity() {
    private var id = 0
    private var target = 0 // 0=時刻 1=日付 2=天気
    private lateinit var preview: FrameLayout
    private lateinit var panel: LinearLayout
    private val colors = listOf("#FFFFFF", "#000000", "#1E3A5F", "#E07A5F", "#2A9D8F",
        "#F2CC8F", "#6D597A", "#D62828").map { Color.parseColor(it) }

    private fun value(k: String) = get(this, id, k)
    private fun put(k: String, v: Int) {
        prefs(this).edit().putInt("$id.$k", v).apply()
        draw()
    }
    private fun draw() {
        preview.removeAllViews()
        preview.addView(render(this, id).apply(applicationContext, preview))
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val (w, h) = size(this, id)
        preview = FrameLayout(this).apply { setBackgroundColor(Color.GRAY) }
        preview.setOnTouchListener { view, e ->
            view.parent.requestDisallowInterceptTouchEvent(true)
            if (e.action == MotionEvent.ACTION_MOVE || e.action == MotionEvent.ACTION_UP) {
                prefs(this).edit()
                    .putInt("$id.x$target", (e.x * 100 / view.width).toInt().coerceIn(0, 95))
                    .putInt("$id.y$target", (e.y * 100 / view.height).toInt().coerceIn(0, 95))
                    .apply()
                draw()
            }
            true
        }
        root.addView(preview, LinearLayout.LayoutParams(dp(w), dp(h)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(panel)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(root) })
        build()
        draw()
    }

    private fun label(t: String) = panel.addView(TextView(this).apply { text = t; setPadding(0, dp(12), 0, 0) })
    private fun button(t: String, f: () -> Unit) =
        panel.addView(Button(this).apply { text = t; setOnClickListener { f() } })
    private fun slider(name: String, key: String, max: Int) {
        label(name)
        panel.addView(SeekBar(this).apply {
            this.max = max
            progress = value(key)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) put(key, p) }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
    }
    private fun colorButton(t: String, key: String) =
        button(t) { put(key, colors[(colors.indexOf(value(key)) + 1) % colors.size]) }

    private fun build() {
        panel.removeAllViews()
        val names = listOf("時刻", "日付", "天気")
        label("要素を選び、プレビューをドラッグして配置")
        panel.addView(RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            names.forEachIndexed { i, n ->
                addView(RadioButton(context).apply {
                    text = n; this.id = 100 + i; isChecked = i == target
                    setOnClickListener { target = i; build() }
                })
            }
        })
        button("${names[target]}の表示 / 非表示") { put("v$target", 1 - value("v$target")) }
        slider("文字サイズ", "s$target", 96)
        colorButton("文字色を切り替え", "c$target")
        button("背景の分割を切り替え（なし → 左右 → 上下）") { put("split", (value("split") + 1) % 3) }
        slider("分割位置", "ratio", 100)
        colorButton("背景色1を切り替え", "bg1")
        slider("背景1の不透明度（0で透過）", "a1", 100)
        colorButton("背景色2を切り替え", "bg2")
        slider("背景2の不透明度（0で透過）", "a2", 100)
        slider("角の丸み", "radius", 60)

        label("天気の地点（市区町村名。データ: Open-Meteo.com）")
        val city = EditText(this).apply { setText(prefs(context).getString("city", "東京")); isSingleLine = true }
        panel.addView(city)
        button("天気を取得") {
            prefs(this).edit().putString("city", city.text.toString().trim()).apply()
            Thread {
                val ok = fetchWeather(applicationContext)
                runOnUiThread {
                    draw()
                    Toast.makeText(this, if (ok) "天気を更新しました" else "取得できません。地名（ローマ字も可）と通信を確認してください", Toast.LENGTH_LONG).show()
                }
            }.start()
        }
        button(if (id == 0) "初期デザインとして保存" else "ウィジェットに反映") {
            val m = AppWidgetManager.getInstance(this)
            if (id != 0) {
                // 値を固定し、ひな形の変更に影響されないようにする
                val e = prefs(this).edit()
                DEFAULTS.keys.forEach { e.putInt("$id.$it", value(it)) }
                e.apply()
                update(this, id)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            }
            m.getAppWidgetIds(ComponentName(this, FreeWidget::class.java)).forEach { update(this, it) }
            finish()
        }
    }
}
