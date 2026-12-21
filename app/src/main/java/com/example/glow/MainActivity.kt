package com.example.glow

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SweepGradient
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

class CircleView(ctx: Context, private val rainbow: Boolean) : View(ctx) {
    var fillColor: Int = Color.GRAY
        set(v) { field = v; invalidate() }
    var chosen: Boolean = false
        set(v) { field = v; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        ring.strokeWidth = r * 0.09f
        if (rainbow) {
            fill.shader = SweepGradient(
                cx, cy,
                intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
                null
            )
        } else {
            fill.shader = null
            fill.color = fillColor
        }
        c.drawCircle(cx, cy, r * 0.70f, fill)
        if (chosen) c.drawCircle(cx, cy, r * 0.86f, ring)
    }
}

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private var before: Map<String, String> = emptyMap()
    private lateinit var out: TextView
    private lateinit var tableEt: EditText
    private lateinit var keyEt: EditText
    private lateinit var valsEt: EditText
    private lateinit var colorsEt: EditText
    private lateinit var delayEt: EditText
    private lateinit var freqEt: EditText
    private lateinit var grid: LinearLayout
    private lateinit var playBtn: Button
    private lateinit var adv: LinearLayout
    private lateinit var bgCb: CheckBox
    private val circles = ArrayList<CircleView>()
    private val h = Handler(Looper.getMainLooper())
    private var sel = -1
    private var running = false
    private var idx = 0
    @Volatile private var playing = false
    @Volatile private var ampPct = 3

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("glow", MODE_PRIVATE)
        window.statusBarColor = Color.BLACK
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(36), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.BLACK); addView(root) })

        root.addView(label("GlowLab", 24f))
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(grid)

        playBtn = btn("▶ تشغيل") { togglePlay() }.apply {
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setTextColor(Color.WHITE)
            textSize = 18f
        }
        root.addView(
            playBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(16) }
        )

        out = TextView(this).apply {
            setTextColor(Color.LTGRAY)
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, dp(12))
        }
        root.addView(out)

        root.addView(btn("إعدادات متقدمة") {
            adv.visibility = if (adv.visibility == View.GONE) View.VISIBLE else View.GONE
        })
        adv = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        root.addView(adv)

        adv.addView(label("الإعدادات", 18f))
        tableEt = edit("الجدول: system أو secure أو global", "table", "system")
        keyEt = edit("اسم المفتاح", "key", "")
        valsEt = edit("قيم الألوان بالترتيب مفصولة بفاصلة", "vals", "1,2,3,4,5,6,7,8")
        colorsEt = edit(
            "ألوان الدوائر (hex) بنفس الترتيب", "colors",
            "FF0000,FF7A00,FFE000,00FF00,00E5FF,0000FF,A020F0,FF4FA0"
        )
        delayEt = edit("سرعة Smooth بالميلي ثانية", "delay", "800").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        listOf(tableEt, keyEt, valsEt, colorsEt, delayEt).forEach { adv.addView(it) }
        adv.addView(btn("حفظ وتطبيق") { save(); buildCircles(); show("انحفظت الإعدادات") })
        bgCb = CheckBox(this).apply {
            text = "ابقِ الإعداد شغال بعد الخروج من التطبيق"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("bg", false)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("bg", v).apply() }
        }
        adv.addView(bgCb)
        adv.addView(btn("استرجاع الإعداد الأصلي") { stopRun(); restoreOriginal() })
        adv.addView(btn("منح صلاحية تعديل إعدادات النظام") {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        })

        adv.addView(label("اكتشاف المفتاح", 18f))
        adv.addView(btn("لقطة قبل") {
            before = dump()
            show("تم حفظ ${before.size} إعداد. غيّر اللون من إعدادات Back light effects ورجع.")
        })
        adv.addView(btn("لقطة بعد + اعرض الفروقات") { diff() })
        adv.addView(btn("نسخ النتيجة") {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("glow", out.text))
        })

        adv.addView(label("تجربة الصوت", 18f))
        freqEt = edit("التردد بالهرتز", "freq", "40").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        adv.addView(freqEt)
        adv.addView(SeekBar(this).apply {
            max = 100; progress = ampPct
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { ampPct = p }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        adv.addView(btn("شغّل النغمة") { startTone() })
        adv.addView(btn("أوقف النغمة") { playing = false })

        buildCircles()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun colorsList() = colorsEt.text.toString().split(",").map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }
    private fun valuesList() = valsEt.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
    private fun parseColor(s: String): Int = try { Color.parseColor("#$s") } catch (e: Exception) { Color.GRAY }

    private fun save() {
        prefs.edit()
            .putString("table", tableEt.text.toString())
            .putString("key", keyEt.text.toString())
            .putString("vals", valsEt.text.toString())
            .putString("colors", colorsEt.text.toString())
            .putString("delay", delayEt.text.toString())
            .apply()
    }

    private fun buildCircles() {
        stopRun()
        grid.removeAllViews()
        circles.clear()
        val cols = colorsList()
        val total = cols.size + 1
        if (sel >= total) sel = -1
        var row: LinearLayout? = null
        for (i in 0 until total) {
            if (i % 3 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row)
            }
            val cv = CircleView(this, i == cols.size)
            if (i < cols.size) cv.fillColor = parseColor(cols[i])
            cv.chosen = (i == sel)
            cv.setOnClickListener { select(i) }
            circles.add(cv)
            row!!.addView(cv, LinearLayout.LayoutParams(0, dp(96), 1f))
        }
    }

    private fun select(i: Int) {
        stopRun()
        sel = i
        circles.forEachIndexed { j, c -> c.chosen = (j == i) }
    }

    private fun togglePlay() {
        if (running) { stopRun(); return }
        if (sel < 0) { show("اختر لون أولاً"); return }
        if (keyEt.text.toString().trim().isEmpty()) { show("حدد اسم المفتاح من الإعدادات المتقدمة"); return }
        val cols = colorsList()
        if (sel == cols.size) {
            running = true
            playBtn.text = "■ إيقاف"
            idx = 0
            h.post(tick)
        } else {
            val v = valuesList().getOrNull(sel)
            if (v == null) { show("ما اكو قيمة لهذا اللون بالإعدادات"); return }
            putSetting(v)
        }
    }

    private fun stopRun() {
        running = false
        h.removeCallbacks(tick)
        if (::playBtn.isInitialized) playBtn.text = "▶ تشغيل"
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val vals = valuesList()
            if (vals.isEmpty()) { stopRun(); return }
            if (!putSetting(vals[idx % vals.size])) { stopRun(); return }
            idx++
            h.postDelayed(this, delayEt.text.toString().toLongOrNull() ?: 800L)
        }
    }

    private fun writeRaw(t: String, k: String, v: String) {
        when (t) {
            "system" -> Settings.System.putString(contentResolver, k, v)
            "secure" -> Settings.Secure.putString(contentResolver, k, v)
            "global" -> Settings.Global.putString(contentResolver, k, v)
            else -> throw IllegalArgumentException("الجدول غلط")
        }
    }

    private fun readSetting(t: String, k: String): String? = when (t) {
        "system" -> Settings.System.getString(contentResolver, k)
        "secure" -> Settings.Secure.getString(contentResolver, k)
        "global" -> Settings.Global.getString(contentResolver, k)
        else -> null
    }

    private fun origKey() = "orig_" + tableEt.text.toString().trim() + "_" + keyEt.text.toString().trim()

    private fun rememberOriginal() {
        if (prefs.contains(origKey())) return
        val cur = readSetting(tableEt.text.toString().trim(), keyEt.text.toString().trim())
        prefs.edit().putString(origKey(), cur ?: "__null__").apply()
    }

    private fun restoreOriginal() {
        val ok = origKey()
        val v = prefs.getString(ok, null) ?: return
        if (v == "__null__") {
            prefs.edit().remove(ok).apply()
            show("الإعداد ما كان له قيمة أصلية")
            return
        }
        try {
            writeRaw(tableEt.text.toString().trim(), keyEt.text.toString().trim(), v)
            prefs.edit().remove(ok).apply()
            show("رجّعت القيمة الأصلية: $v")
        } catch (e: Exception) {
            show("فشل الاسترجاع: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    override fun onStop() {
        super.onStop()
        playing = false
        if (!bgCb.isChecked) {
            stopRun()
            restoreOriginal()
        }
    }

    private fun putSetting(v: String): Boolean {
        val t = tableEt.text.toString().trim()
        val k = keyEt.text.toString().trim()
        return try {
            rememberOriginal()
            writeRaw(t, k, v)
            show("كتبت $k = $v")
            true
        } catch (e: Exception) {
            show("فشل: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun dump(): Map<String, String> {
        val m = HashMap<String, String>()
        for (t in listOf("system", "secure", "global")) {
            try {
                contentResolver.query(Uri.parse("content://settings/$t"), arrayOf("name", "value"), null, null, null)?.use { c ->
                    while (c.moveToNext()) m["$t/${c.getString(0)}"] = c.getString(1) ?: ""
                }
            } catch (e: Exception) {
                m["ERR/$t"] = e.javaClass.simpleName + ": " + e.message
            }
        }
        return m
    }

    private fun diff() {
        val after = dump()
        val sb = StringBuilder()
        for ((k, v) in after) {
            if (before[k] != v) sb.append("$k : ${before[k]} -> $v\n")
        }
        for (k in before.keys) if (k !in after) sb.append("$k : removed\n")
        show(if (sb.isEmpty()) "ما اكو فروقات. تأكد انك غيرت الإعداد بين اللقطتين." else sb.toString().take(6000))
    }

    private fun startTone() {
        if (playing) return
        playing = true
        val f = freqEt.text.toString().toDoubleOrNull() ?: 40.0
        val rate = 44100
        Thread {
            val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            val buf = ShortArray(2048)
            var ph = 0.0
            while (playing) {
                val amp = ampPct / 100.0 * Short.MAX_VALUE
                for (i in buf.indices) {
                    buf[i] = (sin(ph) * amp).toInt().toShort()
                    ph += 2 * PI * f / rate
                    if (ph > 2 * PI) ph -= 2 * PI
                }
                track.write(buf, 0, buf.size)
            }
            track.stop(); track.release()
        }.start()
    }

    private fun show(s: String) { runOnUiThread { out.text = s } }

    private fun label(s: String, size: Float) = TextView(this).apply {
        text = s; textSize = size; setTextColor(Color.WHITE); setPadding(0, dp(16), 0, dp(8))
    }

    private fun btn(s: String, f: () -> Unit) = Button(this).apply { text = s; setOnClickListener { f() } }

    private fun edit(hint: String, key: String, def: String) = EditText(this).apply {
        this.hint = hint
        setText(prefs.getString(key, def))
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
    }
}
