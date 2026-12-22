package com.magicmouse.usb

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.math.hypot

@SuppressLint("ClickableViewAccessibility")
class MainActivity : AppCompatActivity() {

    private val port = 9999
    private var targetIp: String = ""
    private var targetAddr: InetAddress? = null
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private var udpSocket: DatagramSocket? = null

    private var sensitivity = 1.5f
    private var scrollAcc = 0f

    private lateinit var tvStatus: TextView
    private lateinit var etIp: EditText
    private lateinit var panelPad: FrameLayout
    private lateinit var panelGame: LinearLayout
    private lateinit var clickBar: LinearLayout
    private lateinit var tabPad: Button
    private lateinit var tabGame: Button
    private lateinit var hotbarRow: LinearLayout
    private lateinit var extraRow: LinearLayout
    private lateinit var btnJump: Button

    private data class KeyAction(val label: String, val key: String, val toggle: Boolean = false)
    private data class GamePreset(
        val jumpLabel: String,
        val hotbar: List<KeyAction>,
        val extra: List<KeyAction>
    )

    private val presets = mapOf(
        "fps" to GamePreset(
            jumpLabel = "قفز (Space)",
            hotbar = listOf(
                KeyAction("1", "1"), KeyAction("2", "2"), KeyAction("3", "3"),
                KeyAction("R تعمير", "r"), KeyAction("Tab", "tab")
            ),
            extra = listOf(
                KeyAction("جري (Ctrl)", "ctrl", true),
                KeyAction("انحناء", "shift", true),
                KeyAction("تفاعل (E)", "e"),
                KeyAction("Esc", "esc")
            )
        ),
        "minecraft" to GamePreset(
            jumpLabel = "قفز (Space)",
            hotbar = listOf(
                KeyAction("1", "1"), KeyAction("2", "2"), KeyAction("3", "3"),
                KeyAction("4", "4"), KeyAction("5", "5")
            ),
            extra = listOf(
                KeyAction("جري (Ctrl)", "ctrl", true),
                KeyAction("زحف (Shift)", "shift", true),
                KeyAction("شنطة (E)", "e"),
                KeyAction("رمي (Q)", "q")
            )
        ),
        "gta" to GamePreset(
            jumpLabel = "فرامل يد (Space)",
            hotbar = listOf(
                KeyAction("F ركوب", "f"), KeyAction("R", "r"), KeyAction("C كاميرا", "c"),
                KeyAction("Tab", "tab"), KeyAction("Esc", "esc")
            ),
            extra = listOf(
                KeyAction("جري (Shift)", "shift", true),
                KeyAction("منظور (V)", "v"),
                KeyAction("تفاعل (E)", "e"),
                KeyAction("خريطة (M)", "m")
            )
        ),
        "indie" to GamePreset(
            jumpLabel = "قفز (Space)",
            hotbar = listOf(
                KeyAction("Z", "z"), KeyAction("X", "x"), KeyAction("C", "c"),
                KeyAction("Enter", "enter"), KeyAction("Esc", "esc")
            ),
            extra = listOf(
                KeyAction("Shift", "shift", true),
                KeyAction("Ctrl", "ctrl", true),
                KeyAction("Tab", "tab"),
                KeyAction("R", "r")
            )
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        etIp = findViewById(R.id.etIp)
        panelPad = findViewById(R.id.panelPad)
        panelGame = findViewById(R.id.panelGame)
        clickBar = findViewById(R.id.clickBar)
        tabPad = findViewById(R.id.tabPad)
        tabGame = findViewById(R.id.tabGame)
        hotbarRow = findViewById(R.id.hotbarRow)
        extraRow = findViewById(R.id.extraRow)
        btnJump = findViewById(R.id.btnJump)

        val prefs = getSharedPreferences("magic_mouse_usb", MODE_PRIVATE)
        val savedIp = prefs.getString("pc_ip", "") ?: ""
        if (savedIp.isNotEmpty()) {
            etIp.setText(savedIp)
            connectToIp(savedIp)
        }

        setupUi()
    }

    private fun setupUi() {
        findViewById<Button>(R.id.btnScan).setOnClickListener {
            autoDiscoverPc()
        }

        findViewById<Button>(R.id.btnConnect).setOnClickListener {
            val ip = etIp.text.toString().trim()
            if (ip.isEmpty()) {
                autoDiscoverPc()
            } else {
                connectToIp(ip)
            }
        }

        tabPad.setOnClickListener { switchTab(false) }
        tabGame.setOnClickListener { switchTab(true) }

        val tvSens = findViewById<TextView>(R.id.tvSens)
        findViewById<SeekBar>(R.id.seekSens).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                sensitivity = 0.5f + (progress / 10f)
                tvSens.text = String.format("%.1fx", sensitivity)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        setupTrackpad(panelPad)
        bindMouseButton(findViewById(R.id.btnLeftClick), "left")
        bindMouseButton(findViewById(R.id.btnRightClick), "right")
        bindMouseButton(findViewById(R.id.btnMidClick), "middle")

        setupCameraLook(findViewById(R.id.gameLookPad))
        bindHoldKey(findViewById(R.id.btnW), "w")
        bindHoldKey(findViewById(R.id.btnA), "a")
        bindHoldKey(findViewById(R.id.btnS), "s")
        bindHoldKey(findViewById(R.id.btnD), "d")
        bindHoldKey(btnJump, "space")
        bindMouseButton(findViewById(R.id.btnGameLeft), "left")
        bindMouseButton(findViewById(R.id.btnGameRight), "right")

        val presetButtons = mapOf(
            "fps" to findViewById<Button>(R.id.presetFps),
            "minecraft" to findViewById<Button>(R.id.presetMc),
            "gta" to findViewById<Button>(R.id.presetGta),
            "indie" to findViewById<Button>(R.id.presetIndie)
        )
        presetButtons.forEach { (name, btn) ->
            btn.setOnClickListener {
                presetButtons.forEach { (k, b) ->
                    val active = k == name
                    b.backgroundTintList = ColorStateList.valueOf(
                        Color.parseColor(if (active) "#166534" else "#1C2844")
                    )
                    b.setTextColor(Color.parseColor(if (active) "#FFFFFF" else "#CBD5E1"))
                }
                applyPreset(name)
                btn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
        }
        applyPreset("fps")
    }

    private fun autoDiscoverPc() {
        updateStatus("جاري البحث...", "#F59E0B")
        scanExecutor.execute {
            try {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    s.soTimeout = 1500
                    val msg = """{"t":"ping"}""".toByteArray(Charsets.UTF_8)
                    val bcast = InetAddress.getByName("255.255.255.255")
                    s.send(DatagramPacket(msg, msg.size, bcast, port))

                    val buf = ByteArray(256)
                    val resp = DatagramPacket(buf, buf.size)
                    s.receive(resp)
                    val foundIp = resp.address.hostAddress ?: return@execute
                    runOnUiThread {
                        etIp.setText(foundIp)
                        connectToIp(foundIp)
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    updateStatus("لم يتم العثور", "#EF4444")
                    Toast.makeText(
                        this,
                        "تأكد إن USB Tethering شغال وإن magic_mouse_usb.py مفتوح على الكمبيوتر",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun connectToIp(ip: String) {
        sendExecutor.execute {
            try {
                val addr = InetAddress.getByName(ip)
                if (udpSocket == null || udpSocket!!.isClosed) {
                    udpSocket = DatagramSocket()
                }
                targetIp = ip
                targetAddr = addr
                getSharedPreferences("magic_mouse_usb", MODE_PRIVATE).edit().putString("pc_ip", ip).apply()
                runOnUiThread { updateStatus("متصل: $ip", "#22C55E") }
            } catch (_: Exception) {
                runOnUiThread { updateStatus("IP غير صحيح", "#EF4444") }
            }
        }
    }

    private fun sendJson(json: String) {
        val addr = targetAddr ?: return
        sendExecutor.execute {
            try {
                val bytes = json.toByteArray(Charsets.UTF_8)
                val sock = udpSocket ?: return@execute
                sock.send(DatagramPacket(bytes, bytes.size, addr, port))
            } catch (_: Exception) {}
        }
    }

    private fun switchTab(game: Boolean) {
        panelPad.visibility = if (game) View.GONE else View.VISIBLE
        clickBar.visibility = if (game) View.GONE else View.VISIBLE
        panelGame.visibility = if (game) View.VISIBLE else View.GONE
        tabPad.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (game) "#1C2844" else "#2563EB"))
        tabGame.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (game) "#16A34A" else "#1C2844"))
    }

    private fun applyPreset(name: String) {
        val preset = presets[name] ?: presets["fps"]!!
        btnJump.text = preset.jumpLabel

        hotbarRow.removeAllViews()
        for (action in preset.hotbar) {
            val b = Button(this).apply {
                text = action.label
                textSize = 11f
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#18243E"))
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
                setPadding(0, 0, 0, 0)
                setOnClickListener {
                    sendJson("""{"t":"key","k":"${action.key}"}""")
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            }
            hotbarRow.addView(b)
        }

        extraRow.removeAllViews()
        for (action in preset.extra) {
            var toggled = false
            val b = Button(this).apply {
                text = action.label
                textSize = 10f
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1C2844"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(4) }
                setPadding(0, 0, 0, 0)
                setOnClickListener {
                    if (action.toggle) {
                        toggled = !toggled
                        sendJson("""{"t":"${if (toggled) "kdown" else "kup"}","k":"${action.key}"}""")
                        backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (toggled) "#B45309" else "#1C2844"))
                    } else {
                        sendJson("""{"t":"key","k":"${action.key}"}""")
                    }
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            }
            extraRow.addView(b)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun setupTrackpad(view: View) {
        var lastX = 0f
        var lastY = 0f
        var startX = 0f
        var startY = 0f
        var downTime = 0L
        var maxPointers = 0
        var moved = false
        var scrollLastY = 0f

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x; lastY = event.y
                    startX = event.x; startY = event.y
                    downTime = System.currentTimeMillis()
                    maxPointers = 1; moved = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    maxPointers = maxOf(maxPointers, event.pointerCount)
                    if (event.pointerCount == 2) {
                        scrollLastY = (event.getY(0) + event.getY(1)) / 2f
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount == 1 && maxPointers == 1) {
                        val dx = (event.x - lastX) * sensitivity
                        val dy = (event.y - lastY) * sensitivity
                        lastX = event.x; lastY = event.y
                        if (hypot(event.x - startX, event.y - startY) > 12f) moved = true
                        sendJson("""{"t":"move","dx":$dx,"dy":$dy}""")
                    } else if (event.pointerCount == 2) {
                        val avgY = (event.getY(0) + event.getY(1)) / 2f
                        val dy = avgY - scrollLastY
                        scrollLastY = avgY; moved = true
                        scrollAcc += dy * 0.14f
                        val wheel = scrollAcc.toInt()
                        if (wheel != 0) {
                            scrollAcc -= wheel
                            sendJson("""{"t":"scroll","dy":$wheel}""")
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val elapsed = System.currentTimeMillis() - downTime
                    if (!moved && elapsed < 240) {
                        if (maxPointers == 1) sendJson("""{"t":"click","btn":"left"}""")
                        else if (maxPointers == 2) sendJson("""{"t":"click","btn":"right"}""")
                    }
                    maxPointers = 0
                }
            }
            true
        }
    }

    private fun setupCameraLook(view: View) {
        var activeId = MotionEvent.INVALID_POINTER_ID
        var lastX = 0f
        var lastY = 0f

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val idx = event.actionIndex
                    activeId = event.getPointerId(idx)
                    lastX = event.getX(idx)
                    lastY = event.getY(idx)
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = event.findPointerIndex(activeId)
                    if (idx != -1) {
                        val x = event.getX(idx); val y = event.getY(idx)
                        val dx = (x - lastX) * sensitivity * 1.4f
                        val dy = (y - lastY) * sensitivity * 1.4f
                        lastX = x; lastY = y
                        sendJson("""{"t":"move","dx":$dx,"dy":$dy}""")
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> activeId = MotionEvent.INVALID_POINTER_ID
                MotionEvent.ACTION_POINTER_UP -> {
                    if (event.getPointerId(event.actionIndex) == activeId) activeId = MotionEvent.INVALID_POINTER_ID
                }
            }
            true
        }
    }

    private fun bindMouseButton(btn: Button, name: String) {
        btn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sendJson("""{"t":"down","btn":"$name"}""")
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    sendJson("""{"t":"up","btn":"$name"}""")
                }
            }
            false
        }
    }

    private fun bindHoldKey(btn: Button, key: String) {
        btn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sendJson("""{"t":"kdown","k":"$key"}""")
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    sendJson("""{"t":"kup","k":"$key"}""")
                }
            }
            false
        }
    }

    private fun updateStatus(text: String, colorHex: String) {
        tvStatus.text = text
        tvStatus.setTextColor(Color.parseColor(colorHex))
    }

    override fun onDestroy() {
        super.onDestroy()
        udpSocket?.close()
        sendExecutor.shutdown()
        scanExecutor.shutdown()
    }
}
