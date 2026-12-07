package io.github.tamnv2.familycontrol

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.*
import java.util.UUID

/** Local development build. Network access is limited to an explicitly opened LAN reminder session. No background service or system overlay.
 * Local statistics are opt-in and user-triggered only. */
class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("preview", Context.MODE_PRIVATE) }
    private var page = 0
    private lateinit var localUsage: LocalUsagePanel
    private lateinit var parentSettings: ParentSettings
    private lateinit var lanReminder: LanReminder
    private lateinit var root: LinearLayout
    private val dark get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun color(light: String, night: String) = Color.parseColor(if (dark) night else light)
    private val bg get() = color("#F4F6F9", "#10161E")
    private val panel get() = color("#FFFFFF", "#18212C")
    private val fg get() = color("#182436", "#E5EAF1")
    private val muted get() = color("#53657B", "#A9B7C9")
    private val accent get() = color("#235DBE", "#8AAFFF")
    private fun dp(v: Int) = (resources.displayMetrics.density * v + .5f).toInt()
    private fun label(text: String, size: Float = 15f, strong: Boolean = false) =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(if (strong) fg else muted)
            if (strong) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(5), 0, dp(5))
        }
    private fun block(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = GradientDrawable().apply { setColor(panel); cornerRadius = dp(12).toFloat() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }
    private fun action(text: String, fn: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; setTextColor(accent)
        setOnClickListener { fn() }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getInt("page") ?: 0
        if (!prefs.contains("id")) prefs.edit().putString("id", UUID.randomUUID().toString()).apply()
        localUsage = LocalUsagePanel(this, prefs)
        parentSettings = ParentSettings(this, prefs)
        lanReminder = LanReminder(this)
        render()
    }
    override fun onStop() {
        if (::lanReminder.isInitialized) lanReminder.close()
        if (::localUsage.isInitialized) localUsage.hide()
        super.onStop()
    }
    override fun onDestroy() {
        if (::localUsage.isInitialized) localUsage.close()
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", page); super.onSaveInstanceState(outState)
    }
    private fun render() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(bg)
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
            addView(label("Family Control", 24f, true))
            addView(label("Family Control · nhắc nghỉ ngơi và thống kê cục bộ", 13f))
        }
        root.addView(header)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        when (page) {
            0 -> {
                val b = block()
                b.addView(label(prefs.getString("alias", Build.MODEL) ?: Build.MODEL, 20f, true))
                b.addView(label("ID: " + prefs.getString("id", "")))
                b.addView(label("Android " + Build.VERSION.RELEASE))
                b.addView(label("Kết nối LAN theo phiên xác nhận tại chỗ"))
                b.addView(action("Đổi tên ghi nhớ") { rename() })
                body.addView(b)
                val c = block()
                c.addView(label("Thông tin thiết bị", 18f, true))
                c.addView(label("Hãng: " + Build.MANUFACTURER))
                c.addView(label("Model: " + Build.MODEL))
                c.addView(label("Kiến trúc: " + Build.SUPPORTED_ABIS.joinToString()))
                body.addView(c)
            }
            1 -> {
                val b = block()
                b.addView(label("Phần cứng & pin", 20f, true))
                val mem = ActivityManager.MemoryInfo()
                (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mem)
                val stat = StatFs(Environment.getDataDirectory().absolutePath)
                fun gb(n: Long) = String.format(java.util.Locale.US, "%.1f GB", n / 1073741824.0)
                b.addView(label("RAM tổng: " + gb(mem.totalMem)))
                b.addView(label("RAM khả dụng: " + gb(mem.availMem)))
                b.addView(label("Bộ nhớ dữ liệu còn trống: " + gb(stat.availableBytes)))
                val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                b.addView(label("Pin: " + if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Không khả dụng"))
                b.addView(action("Làm mới thông tin") { render() })
                body.addView(b)
                val c = block()
                c.addView(label("Ứng dụng & lưu lượng", 18f, true))
                c.addView(label("Thống kê chỉ đọc tại thiết bị khi người dùng đồng ý và nhấn làm mới. Không gửi thống kê ra mạng."))
                c.addView(action("Mở thống kê sử dụng cục bộ") { localUsage.show() })
                body.addView(c)
            }
            2 -> {
                val b = block()
                b.addView(label("Quản lý", 20f, true))
                b.addView(label("Không có lớp phủ hoặc dịch vụ chạy nền. Phiên LAN phải được mở tại đây."))
                b.addView(label("Cài đặt cục bộ được bảo vệ bằng PIN phụ huynh. Nhắc nghỉ ngơi bằng thông báo, không khóa hệ điều hành."))
                b.addView(action("Cài đặt phụ huynh") { parentSettings.open() })
                b.addView(action("Hủy nhắc nghỉ ngơi") {
                    RestReminder.cancel(this)
                    Toast.makeText(this, "Đã hủy nhắc nghỉ ngơi", Toast.LENGTH_SHORT).show()
                })
                b.addView(label(DailyRestReminder.description(this)))
                b.addView(action("Hủy lịch nhắc hằng ngày") {
                    DailyRestReminder.cancel(this)
                    render()
                })
                b.addView(action("Mở phiên nhận nhắc một lần qua LAN") { openLan(false) })
                b.addView(action("Mở phiên nhận lịch hằng ngày qua LAN") { openLan(true) })
                b.addView(label("Chọn đúng loại nhắc muốn nhận. Phiên LAN chỉ mở tại đây, tự đóng sau một yêu cầu hoặc 120 giây."))
                body.addView(b)
            }
            else -> {
                val b = block()
                b.addView(label("Thông tin phần mềm", 20f, true))
                b.addView(label("Family Control hỗ trợ quản lý thời gian sử dụng thiết bị gia đình."))
                b.addView(label("Phiên bản " + packageManager.getPackageInfo(packageName, 0).versionName + " · Ứng viên kiểm thử, chưa phát hành chính thức."))
                b.addView(label("Chỉ mở phiên LAN có xác nhận tại chỗ. Không tự khởi động hoặc gửi thống kê qua mạng."))
                b.addView(label("Phát triển hệ thống bởi tamnv2"))
                body.addView(b)
            }
        }
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setBackgroundColor(panel) }
        listOf("Thiết bị", "Thống kê", "Quản lý", "Thông tin").forEachIndexed { index, title ->
            val view = TextView(this).apply {
                text = title; gravity = Gravity.CENTER; textSize = 12f
                setTextColor(if (page == index) accent else muted)
                setPadding(dp(2), dp(16), dp(2), dp(16))
                setOnClickListener { page = index; render() }
                isFocusable = true
            }
            nav.addView(view, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        root.requestApplyInsets()
    }
    private fun openLan(daily: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 93)
            Toast.makeText(this, "Cấp quyền thông báo, sau đó mở lại phiên.", Toast.LENGTH_SHORT).show()
            return
        }
        lanReminder.open(daily)
    }
    private fun rename() {
        val input = EditText(this).apply { setSingleLine(true); setText(prefs.getString("alias", Build.MODEL)); filters = arrayOf(android.text.InputFilter.LengthFilter(60)) }
        android.app.AlertDialog.Builder(this).setTitle("Đổi tên ghi nhớ").setView(input)
            .setNegativeButton("Hủy", null).setPositiveButton("Lưu") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) { prefs.edit().putString("alias", name).apply(); render() }
            }.show()
    }
}
