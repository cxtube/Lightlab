package com.example.glow

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : Activity() {

    private var before: Map<String, String> = emptyMap()
    private lateinit var out: TextView
    private lateinit var tableEt: EditText
    private lateinit var keyEt: EditText
    private lateinit var valsEt: EditText
    private lateinit var delayEt: EditText
    private lateinit var freqEt: EditText
    private val h = Handler(Looper.getMainLooper())
    private var cycling = false
    private var idx = 0
    @Volatile private var playing = false
    @Volatile private var ampPct = 3

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 32) }
        val sv = ScrollView(this).apply { addView(root) }
        setContentView(sv)

        root.addView(label("1) اكتشاف الإعداد (بدون كمبيوتر)"))
        root.addView(btn("لقطة قبل") { before = dump(); show("تم حفظ ${before.size} إعداد. هسه غيّر اللون/الوضع من إعدادات Back light effects ورجع.") })
        root.addView(btn("لقطة بعد + اعرض الفروقات") { diff() })
        root.addView(btn("نسخ النتيجة") {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("glow", out.text))
        })

        root.addView(label("2) كتابة قيم وتدويرها (وضع Smooth)"))
        tableEt = edit("الجدول: system أو secure أو global", "system")
        keyEt = edit("اسم المفتاح (من الفروقات)", "")
        valsEt = edit("القيم مفصولة بفاصلة مثل 1,2,3,4,5,6,7,8", "1,2,3,4,5,6,7,8")
        delayEt = edit("الفاصل بالميلي ثانية", "1000").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        listOf(tableEt, keyEt, valsEt, delayEt).forEach { root.addView(it) }
        root.addView(btn("منح صلاحية تعديل إعدادات النظام") {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        })
        root.addView(btn("جرب أول قيمة فقط") { put(valsEt.text.toString().split(",").first().trim()) })
        root.addView(btn("ابدأ التدوير") {
            if (!cycling) { cycling = true; idx = 0; h.post(tick) }
        })
        root.addView(btn("أوقف التدوير") { cycling = false })

        root.addView(label("3) تجربة الصوت (للتأثيرات الإيقاعية)"))
        freqEt = edit("التردد بالهرتز", "40").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        root.addView(freqEt)
        root.addView(TextView(this).apply { text = "قوة الصوت %" })
        root.addView(SeekBar(this).apply {
            max = 100; progress = ampPct
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { ampPct = p }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        root.addView(btn("شغّل النغمة") { startTone() })
        root.addView(btn("أوقف النغمة") { playing = false })

        out = TextView(this).apply { setTextIsSelectable(true); setPadding(0, 32, 0, 0) }
        root.addView(out)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!cycling) return
            val vals = valsEt.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (vals.isEmpty()) { cycling = false; return }
            put(vals[idx % vals.size])
            idx++
            h.postDelayed(this, delayEt.text.toString().toLongOrNull() ?: 1000L)
        }
    }

    private fun put(v: String) {
        val k = keyEt.text.toString().trim()
        try {
            when (tableEt.text.toString().trim()) {
                "system" -> Settings.System.putString(contentResolver, k, v)
                "secure" -> Settings.Secure.putString(contentResolver, k, v)
                "global" -> Settings.Global.putString(contentResolver, k, v)
                else -> show("الجدول غلط")
            }
            show("كتبت $k = $v")
        } catch (e: Exception) {
            cycling = false
            show("فشل: ${e.javaClass.simpleName}: ${e.message}")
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
        show(if (sb.isEmpty()) "ما اكو فروقات (أو القراءة ممنوعة). تأكد انك غيرت الإعداد بين اللقطتين." else sb.toString().take(6000))
    }

    private fun startTone() {
        if (playing) return
        playing = true
        val f = freqEt.text.toString().toDoubleOrNull() ?: 40.0
        val rate = 44100
        Thread {
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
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
                .setBufferSizeInBytes(min * 2)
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
    private fun label(s: String) = TextView(this).apply { text = s; textSize = 18f; setPadding(0, 40, 0, 8) }
    private fun btn(s: String, f: () -> Unit) = Button(this).apply { text = s; setOnClickListener { f() } }
    private fun edit(hint: String, def: String) = EditText(this).apply { this.hint = hint; setText(def) }
}
