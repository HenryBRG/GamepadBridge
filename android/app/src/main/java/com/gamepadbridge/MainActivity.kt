package com.gamepadbridge

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.input.InputManager
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class MainActivity : Activity(), InputManager.InputDeviceListener {

    companion object { const val PORT = 26760 }

    private lateinit var tvPad: TextView
    private lateinit var tvPc: TextView
    private lateinit var tvDebug: TextView
    private lateinit var etIp: EditText
    private lateinit var inputManager: InputManager
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var padName: String? = null
    @Volatile private var running = false
    @Volatile private var lastAck = 0L
    @Volatile private var manualIp = ""
    @Volatile private var nintendoLayout = false
    private var gen = 0

    // estado do controle (layout XInput)
    @Volatile private var keyMask = 0
    @Volatile private var hatMask = 0
    @Volatile private var l2Key = false
    @Volatile private var r2Key = false
    @Volatile private var ltAxis = 0
    @Volatile private var rtAxis = 0
    @Volatile private var lx = 0
    @Volatile private var ly = 0
    @Volatile private var rx = 0
    @Volatile private var ry = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
        val prefs = getSharedPreferences("gb", MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(18, 18, 18))
            setPadding(48, 48, 48, 48)
            isFocusableInTouchMode = true
        }
        tvPad = TextView(this).apply {
            textSize = 26f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
        }
        tvPc = TextView(this).apply {
            textSize = 22f; gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 48, 0, 48)
        }
        tvDebug = TextView(this).apply {
            textSize = 12f; gravity = Gravity.CENTER; setTextColor(Color.GRAY)
            typeface = Typeface.MONOSPACE
        }
        etIp = EditText(this).apply {
            hint = "IP do PC (deixe vazio = automático)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(prefs.getString("ip", ""))
            manualIp = text.toString()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    manualIp = s.toString()
                    prefs.edit().putString("ip", manualIp).apply()
                }
            })
        }
        val swNintendo = Switch(this).apply {
            text = "Padrão Nintendo (inverter A/B e X/Y)  "
            setTextColor(Color.WHITE)
            isFocusable = false
            isChecked = prefs.getBoolean("nintendo", false)
            nintendoLayout = isChecked
            setOnCheckedChangeListener { _, checked ->
                nintendoLayout = checked
                keyMask = 0
                prefs.edit().putBoolean("nintendo", checked).apply()
            }
        }
        root.addView(tvPad)
        root.addView(tvPc)
        root.addView(tvDebug)
        root.addView(etIp, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 80 })
        root.addView(swNintendo, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 32 })
        setContentView(root)
        root.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        inputManager.registerInputDeviceListener(this, ui)
        running = true
        startSender()
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        running = false
        ui.removeCallbacks(tick)
        inputManager.unregisterInputDeviceListener(this)
    }

    // ---------- detecção do controle ----------
    override fun onInputDeviceAdded(id: Int) = refreshPad()
    override fun onInputDeviceRemoved(id: Int) = refreshPad()
    override fun onInputDeviceChanged(id: Int) = refreshPad()

    private fun findPad(): String? {
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            val s = d.sources
            if (!d.isVirtual &&
                ((s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                 (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)
            ) return d.name
        }
        return null
    }

    private fun refreshPad() {
        val n = findPad()
        if (n == null && padName != null) {
            keyMask = 0; hatMask = 0; l2Key = false; r2Key = false
            ltAxis = 0; rtAxis = 0; lx = 0; ly = 0; rx = 0; ry = 0
        }
        padName = n
    }

    // ---------- UI ----------
    private val tick = object : Runnable {
        override fun run() {
            refreshPad()
            val n = padName
            if (n != null) {
                tvPad.text = "🎮 Controle conectado\n$n"
                tvPad.setTextColor(Color.rgb(76, 217, 100))
            } else {
                tvPad.text = "Nenhum controle detectado\nLigue o 8BitDo (modo Android/Xbox)"
                tvPad.setTextColor(Color.rgb(255, 165, 0))
            }
            val ok = SystemClock.elapsedRealtime() - lastAck < 2000
            if (ok) {
                tvPc.text = "💻 PC conectado"
                tvPc.setTextColor(Color.rgb(76, 217, 100))
            } else {
                tvPc.text = "💻 Procurando o PC..."
                tvPc.setTextColor(Color.rgb(255, 165, 0))
            }
            tvDebug.text = "btn=0x%04X LT=%d RT=%d\nLX=%d LY=%d RX=%d RY=%d".format(
                keyMask or hatMask, if (l2Key) 255 else ltAxis, if (r2Key) 255 else rtAxis,
                lx, ly, rx, ry
            )
            ui.postDelayed(this, 200)
        }
    }

    // ---------- entrada do controle ----------
    private fun isPadSource(src: Int) =
        (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
        (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!isPadSource(e.source)) return super.dispatchKeyEvent(e)
        val down = e.action == KeyEvent.ACTION_DOWN
        val bit = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 0x0001
            KeyEvent.KEYCODE_DPAD_DOWN -> 0x0002
            KeyEvent.KEYCODE_DPAD_LEFT -> 0x0004
            KeyEvent.KEYCODE_DPAD_RIGHT -> 0x0008
            KeyEvent.KEYCODE_BUTTON_START -> 0x0010
            KeyEvent.KEYCODE_BUTTON_SELECT -> 0x0020
            KeyEvent.KEYCODE_BUTTON_THUMBL -> 0x0040
            KeyEvent.KEYCODE_BUTTON_THUMBR -> 0x0080
            KeyEvent.KEYCODE_BUTTON_L1 -> 0x0100
            KeyEvent.KEYCODE_BUTTON_R1 -> 0x0200
            KeyEvent.KEYCODE_BUTTON_MODE -> 0x0400
            KeyEvent.KEYCODE_BUTTON_A -> if (nintendoLayout) 0x2000 else 0x1000
            KeyEvent.KEYCODE_BUTTON_B -> if (nintendoLayout) 0x1000 else 0x2000
            KeyEvent.KEYCODE_BUTTON_X -> if (nintendoLayout) 0x8000 else 0x4000
            KeyEvent.KEYCODE_BUTTON_Y -> if (nintendoLayout) 0x4000 else 0x8000
            else -> 0
        }
        if (bit != 0) keyMask = if (down) keyMask or bit else keyMask and bit.inv()
        if (e.keyCode == KeyEvent.KEYCODE_BUTTON_L2) l2Key = down
        if (e.keyCode == KeyEvent.KEYCODE_BUTTON_R2) r2Key = down
        return true // consome (evita o botão B/voltar fechar o app)
    }

    private fun s16(v: Float) = (v.coerceIn(-1f, 1f) * 32767f).toInt()
    private fun u8(v: Float) = (v.coerceIn(0f, 1f) * 255f).toInt()
    private fun pick(a: Float, b: Float) = if (abs(a) >= abs(b)) a else b

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if ((e.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
            e.action == MotionEvent.ACTION_MOVE
        ) {
            lx = s16(e.getAxisValue(MotionEvent.AXIS_X))
            ly = -s16(e.getAxisValue(MotionEvent.AXIS_Y))
            rx = s16(pick(e.getAxisValue(MotionEvent.AXIS_Z), e.getAxisValue(MotionEvent.AXIS_RX)))
            ry = -s16(pick(e.getAxisValue(MotionEvent.AXIS_RZ), e.getAxisValue(MotionEvent.AXIS_RY)))
            ltAxis = u8(maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)))
            rtAxis = u8(maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)))
            val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
            var h = 0
            if (hy < -0.5f) h = h or 0x1
            if (hy > 0.5f) h = h or 0x2
            if (hx < -0.5f) h = h or 0x4
            if (hx > 0.5f) h = h or 0x8
            hatMask = h
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }

    // ---------- rede (UDP) ----------
    private fun buildPacket(): ByteArray {
        val b = ByteBuffer.allocate(15).order(ByteOrder.LITTLE_ENDIAN)
        b.put('G'.code.toByte()); b.put('P'.code.toByte())
        b.put((if (padName != null) 1 else 0).toByte())
        b.putShort((keyMask or hatMask).toShort())
        b.put((if (l2Key) 255 else ltAxis).toByte())
        b.put((if (r2Key) 255 else rtAxis).toByte())
        b.putShort(lx.toShort()); b.putShort(ly.toShort())
        b.putShort(rx.toShort()); b.putShort(ry.toShort())
        return b.array()
    }

    private fun targets(): List<InetAddress> {
        val l = ArrayList<InetAddress>()
        val ip = manualIp.trim()
        if (ip.isNotEmpty()) {
            try { l.add(InetAddress.getByName(ip)) } catch (_: Exception) {}
            if (l.isNotEmpty()) return l
        }
        try {
            @Suppress("DEPRECATION")
            val d = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).dhcpInfo
            if (d != null && d.ipAddress != 0 && d.netmask != 0) {
                val bc = (d.ipAddress and d.netmask) or d.netmask.inv()
                l.add(InetAddress.getByAddress(byteArrayOf(
                    bc.toByte(), (bc shr 8).toByte(), (bc shr 16).toByte(), (bc shr 24).toByte())))
            }
        } catch (_: Exception) {}
        try { l.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) {}
        try { l.add(InetAddress.getByName("192.168.43.255")) } catch (_: Exception) {} // hotspot do celular
        return l
    }

    private fun startSender() {
        val myGen = ++gen
        Thread {
            val sock: DatagramSocket
            try {
                sock = DatagramSocket()
                sock.broadcast = true
            } catch (e: Exception) { return@Thread }

            Thread { // recebe o "OK" do PC
                val buf = ByteArray(16)
                while (!sock.isClosed) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        sock.receive(p)
                        if (p.length >= 2 && buf[0] == 'O'.code.toByte() && buf[1] == 'K'.code.toByte())
                            lastAck = SystemClock.elapsedRealtime()
                    } catch (e: Exception) { break }
                }
            }.start()

            var cached = targets()
            var n = 0
            while (running && myGen == gen) {
                if (n++ % 200 == 0) cached = targets()
                val pad = padName != null
                val pkt = buildPacket()
                for (a in cached) {
                    try { sock.send(DatagramPacket(pkt, pkt.size, a, PORT)) } catch (_: Exception) {}
                }
                try { Thread.sleep(if (pad) 10L else 250L) } catch (_: InterruptedException) {}
            }
            sock.close()
        }.start()
    }
}
