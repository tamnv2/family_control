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

/** Local development build. Network access is limited to the user-enabled visible LAN service. No system overlay.
 * Local statistics are opt-in and user-triggered only. */
class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("preview", Context.MODE_PRIVATE) }
    private var page = 0
    private lateinit var localUsage: LocalUsagePanel
    private lateinit var parentSettings: ParentSettings
    private lateinit var root: LinearLayout
    private var statistics: LocalUsagePanel.Dashboard? = null
    private var reading = false
    private var statsStatus = "Chưa đọc thống kê"
    private var statsGeneration=0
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
        background = surface(panel, 8, true)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }
    private fun surface(fill: Int, radius: Int = 6, border: Boolean = false) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radius).toFloat()
        if (border) setStroke(dp(1), color("#D9E2ED", "#2C3D50"))
    }
    private fun action(text: String, fn: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 13f; setTypeface(null, Typeface.BOLD)
        setTextColor(accent); minHeight = dp(42); minimumHeight = dp(42)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(color("#220F55CF", "#338AAFFF")), surface(panel, 6, true), null)
        layoutParams = LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(7) }
        setOnClickListener { fn() }
    }
    private fun section(title: String) = block().apply { addView(label(title, 16f, true)); addView(rule()) }
    private fun rule() = View(this).apply { setBackgroundColor(color("#DDE5EF", "#2A3949")); layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin=dp(5); bottomMargin=dp(5) } }
    private fun row(parent: LinearLayout, title: String, detail: String, value: String) {
        val line = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(4),0,dp(4)) }
        val left = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; addView(label(title,14f,true)); if(detail.isNotEmpty()) addView(label(detail,12f)) }
        line.addView(left,LinearLayout.LayoutParams(0,-2,1f))
        line.addView(label(value,12f,true).apply { gravity=Gravity.END; maxWidth=dp(145) })
        parent.addView(line); parent.addView(rule())
    }
    private fun wifi(): Boolean = try {
        val cm=getSystemService(android.net.ConnectivityManager::class.java)
        val caps=cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)==true && !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
    } catch (_:Exception) { false }
    private fun notificationPermission() = getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
    private fun version() = packageManager.getPackageInfo(packageName,0).versionName ?: ""
    private fun statValue(ms: Long?): String = ms?.let { val m=it/60000; "${m/60}g ${m%60}p" } ?: "—"
    private fun traffic(v: Pair<Long,Long>?): String = v?.let { String.format(java.util.Locale.US,"%.1f MiB",(it.first.toDouble()+it.second)/1048576.0) } ?: "—"
    private fun metricRow(body:LinearLayout, a:Pair<String,String>, b:Pair<String,String>) {
        val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        listOf(a,b).forEachIndexed { i, p ->
            val tile=block().apply { addView(label(p.first,12f)); addView(label(p.second,22f,true)) }
            row.addView(tile,LinearLayout.LayoutParams(0,-2,1f).apply { bottomMargin=dp(8); if(i==0) rightMargin=dp(8) })
        }
        body.addView(row)
    }
    private fun refreshStats() {
        if (reading) return
        val request=++statsGeneration
        reading=true; statsStatus="Đang đọc thống kê…"; render()
        localUsage.loadDashboard { data ->
            if(request!=statsGeneration || isFinishing || isDestroyed) return@loadDashboard
            reading=false; statistics=data
            statsStatus=if(data==null) "Cần đồng ý và cấp quyền thống kê." else "Cập nhật: "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date())
            render()
        }
    }
    private fun openStatsSettings() {
        ++statsGeneration
        reading=false; statistics=null; statsStatus="Chưa đọc thống kê"
        render()
        localUsage.show { if(!isFinishing && !isDestroyed) render() }
    }
    private fun renderStats(body:LinearLayout) {
        if (!localUsage.canRead()) statistics=null
        val data=statistics
        body.addView(block().apply {
            addView(label(statsStatus,12f))
            addView(action("Đọc thống kê hôm nay") { refreshStats() }.apply { isEnabled=!reading })
            addView(action("Quyền và lịch sử thống kê") { openStatsSettings() })
        })
        metricRow(body,"Sử dụng hôm nay" to statValue(data?.appMillis),"Wi-Fi" to traffic(data?.wifi))
        metricRow(body,"Di động" to traffic(data?.mobile),"Cảnh báo hôm nay" to (data?.warnings?.toString() ?: "—"))
        body.addView(section("Ứng dụng hôm nay").apply {
            if(data==null || data.apps.isEmpty()) addView(label("Chưa có dữ liệu đã cấp quyền.",13f))
            else {
                val max=data.apps.maxOf { it.millis }.coerceAtLeast(1L)
                data.apps.take(8).forEach { app ->
                    addView(label(app.label + if(app.warning) " · Vượt giới hạn" else "",14f,true))
                    addView(label(statValue(app.millis),12f))
                    addView(ProgressBar(this@MainActivity,null,android.R.attr.progressBarStyleHorizontal).apply {
                        this.max=1000; progress=(app.millis.toDouble()/max*1000).toInt()
                        progressTintList=android.content.res.ColorStateList.valueOf(if(app.warning) color("#A76B08","#F5C56F") else accent)
                        layoutParams=LinearLayout.LayoutParams(-1,dp(5))
                    })
                    addView(rule())
                }
            }
            addView(action("Đặt giới hạn / Lưu tổng hợp") { openStatsSettings() })
        })
        body.addView(section("7 ngày gần nhất").apply {
            val series=localUsage.sevenDays()
            val peak=series.mapNotNull { it.second }.maxOrNull()?.coerceAtLeast(1L) ?: 1L
            val chart=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.BOTTOM }
            series.forEach { (day,ms) ->
                val col=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
                col.addView(label(statValue(ms),10f).apply { gravity=Gravity.CENTER })
                val bar=View(this@MainActivity).apply { background=surface(if(ms==null) color("#DFE5EF","#2A3949") else accent,3) }
                col.addView(bar,LinearLayout.LayoutParams(dp(22),dp(if(ms==null) 2 else (ms.toDouble()/peak*85).toInt().coerceAtLeast(2))))
                col.addView(label(day,10f).apply { gravity=Gravity.CENTER })
                chart.addView(col,LinearLayout.LayoutParams(0,dp(128),1f))
            }
            addView(chart); addView(label("Chỉ hiển thị tổng hợp đã lưu tại máy. Không có dữ liệu = —.",12f))
        })
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getInt("page") ?: 0
        if (!prefs.contains("id")) prefs.edit().putString("id", UUID.randomUUID().toString()).apply()
        localUsage = LocalUsagePanel(this, prefs)
        parentSettings = ParentSettings(this, prefs)
        LanService.ensureChannel(this)
        render()
    }
    override fun onResume() {
        super.onResume()
        LanService.attach(this)
        if(LanService.enabled(this)&&!LanService.active()&&LanService.notificationsAvailable(this)) LanService.start(this)
        if (::root.isInitialized) render()
    }
    override fun onPause(){LanService.detach(this);super.onPause()}
    fun refreshLanUi(){if(!isFinishing&&!isDestroyed&&::root.isInitialized&&page==0)render()}
    override fun onStop() {
        if (::localUsage.isInitialized) localUsage.hide()
        ++statsGeneration
        statistics=null; reading=false; statsStatus="Chưa đọc thống kê"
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
            orientation = LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(10))
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.ic_family); contentDescription="Family Control" },LinearLayout.LayoutParams(dp(42),dp(42)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation=LinearLayout.VERTICAL; setPadding(dp(9),0,0,0)
                addView(label("Family Control",20f,true)); addView(label("Quản lý thời gian",12f))
            },LinearLayout.LayoutParams(0,-2,1f))
            addView(label(if(wifi()) "LAN" else "Ngoại tuyến",12f,true).apply {
                setPadding(dp(9),dp(5),dp(9),dp(5))
                setTextColor(if(wifi()) color("#08784E","#87D4A5") else muted)
                background=surface(if(wifi()) color("#E1F3E9","#193C30") else panel)
            })
        }
        root.addView(header)
        val nav=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; setPadding(dp(12),0,dp(12),dp(7)) }
        listOf("Thiết bị","Thống kê","Quản lý","Thông tin").forEachIndexed { index,title ->
            val view=TextView(this).apply {
                text=title; gravity=Gravity.CENTER; textSize=13f; setTypeface(null,Typeface.BOLD)
                setTextColor(if(page==index) accent else muted)
                if(page==index) background=surface(color("#E1EAFC","#293F62"))
                setPadding(dp(2),dp(11),dp(2),dp(11)); isFocusable=true
                setOnClickListener { if(page!=index) { ++statsGeneration; reading=false; statistics=null; statsStatus="Chưa đọc thống kê"; page=index; render() } }
            }
            nav.addView(view,LinearLayout.LayoutParams(0,-2,1f).apply { rightMargin=dp(3) })
        }
        root.addView(nav); root.addView(rule())
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        when(page) {
            0 -> {
                body.addView(block().apply {
                    addView(label("Thiết bị này",12f,true))
                    addView(label(prefs.getString("alias",Build.MODEL) ?: Build.MODEL,22f,true))
                    addView(label("ID: "+prefs.getString("id",""),12f))
                    row(this,"Trạng thái","","Không hạn chế")
                    addView(action("Đổi tên ghi nhớ") { rename() })
                })
                body.addView(section("Kết nối & lịch").apply {
                    row(this,"Máy điều khiển","Ghép nối một lần",if(LanService.paired(this@MainActivity)) "Đã ghép nối" else "Chưa ghép nối")
                    row(this,"Dịch vụ kết nối","Có thể dừng trong thông báo",LanService.state(this@MainActivity))
                    addView(label(DailyRestReminder.description(this@MainActivity),13f))
                    addView(action(if(LanService.enabled(this@MainActivity)) "Tắt kết nối LAN" else "Bật kết nối LAN") {
                        if(LanService.enabled(this@MainActivity)) {LanService.stop(this@MainActivity);render()}
                        else android.app.AlertDialog.Builder(this@MainActivity).setTitle("Bật tìm thiết bị LAN")
                            .setMessage("Family Control giữ kết nối cùng Wi-Fi kể cả khi chuyển sang ứng dụng khác. Có thông báo thường trực và nút dừng. Chỉ nhận nhắc nghỉ ngơi và lịch; không đọc thống kê qua mạng. Lần đầu ghép nối cần mở APK để xác nhận.")
                            .setNegativeButton("Hủy",null).setPositiveButton("Bật"){_,_->enableLan()}.show()
                    })
                    if(LanService.paired(this@MainActivity)) addView(action("Thu hồi ghép nối tại thiết bị") {
                        android.app.AlertDialog.Builder(this@MainActivity).setTitle("Thu hồi kết nối?")
                            .setMessage("Xóa quyền của EXE và hủy lịch nhắc hiện tại.")
                            .setNegativeButton("Hủy",null).setPositiveButton("Thu hồi"){_,_->LanService.revoke(this@MainActivity)}.show()
                    })
                    addView(action("Kiểm tra / tìm lại mạng") { LanService.retry(this@MainActivity);render() })
                })
                body.addView(section("Quyền cần thiết").apply {
                    row(this,"Thông báo","Nhắc nghỉ ngơi",if(notificationPermission()) "Đã cấp" else "Chưa cấp")
                    if(!notificationPermission()) addView(action("Cấp quyền thông báo") {
                        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),93)
                        else startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,packageName))
                    })
                    row(this,"Thống kê sử dụng","Chỉ đọc khi đồng ý",if(localUsage.canRead()) "Đã cấp" else "Chưa cấp")
                    row(this,"Mạng nội bộ","Wi-Fi trực tiếp",if(wifi()) "Sẵn sàng" else "Chưa sẵn sàng")
                    addView(action("Cài đặt quyền thống kê") { openStatsSettings() })
                })
                val mem=ActivityManager.MemoryInfo()
                getSystemService(ActivityManager::class.java).getMemoryInfo(mem)
                val disk=StatFs(Environment.getDataDirectory().absolutePath)
                val battery=registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level=battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
                val scale=battery?.getIntExtra(BatteryManager.EXTRA_SCALE,-1) ?: -1
                body.addView(section("Phần cứng & pin").apply {
                    row(this,"Hãng / Model","",Build.MANUFACTURER+" "+Build.MODEL)
                    row(this,"Android","",Build.VERSION.RELEASE)
                    row(this,"Kiến trúc","",Build.SUPPORTED_ABIS.firstOrNull() ?: "—")
                    row(this,"RAM tổng","",String.format(java.util.Locale.US,"%.1f GiB",mem.totalMem/1073741824.0))
                    row(this,"Bộ nhớ còn trống","",String.format(java.util.Locale.US,"%.1f GiB",disk.availableBytes/1073741824.0))
                    row(this,"Pin","",if(level>=0 && scale>0) "${level*100/scale}%" else "—")
                })
            }
            1 -> renderStats(body)
            2 -> {
                body.addView(section("Xác thực phụ huynh").apply {
                    row(this,"PIN quản lý","Bảo vệ cài đặt trong ứng dụng",if(prefs.contains("parent_hash")) "Đã thiết lập" else "Chưa thiết lập")
                    addView(action("Cài đặt / Thay đổi PIN") { parentSettings.open() })
                })
                body.addView(section("Thống kê & dữ liệu").apply {
                    row(this,"Thu thập thống kê","Có thể thu hồi bất cứ lúc nào",if(localUsage.canRead()) "Đã cấp" else "Chưa cấp")
                    row(this,"Lưu lịch sử","Xóa dữ liệu quá hạn",prefs.getInt("usage_retention_days",30).toString()+" ngày")
                    row(this,"Đồng bộ","Không truyền lịch sử","Cục bộ")
                    addView(action("Quản lý thống kê, giới hạn và xóa lịch sử") { openStatsSettings() })
                })
                body.addView(section("An toàn & giao diện").apply {
                    row(this,"Mất mạng","Không khóa hệ điều hành","An toàn")
                    addView(label(DailyRestReminder.description(this@MainActivity),13f))
                    addView(action("Đặt lịch nhắc") { parentSettings.open() })
                    addView(action("Hủy nhắc một lần") { RestReminder.cancel(this@MainActivity); render() })
                    addView(action("Hủy lịch hằng ngày") { DailyRestReminder.cancel(this@MainActivity); render() })
                    row(this,"Chủ đề","Theo Android","Hệ thống")
                })
            }
            else -> body.addView(section("Thông tin phần mềm").apply {
                addView(label("Family Control hỗ trợ quản lý thời gian sử dụng thiết bị gia đình. Chỉ đọc thống kê khi được cho phép, không đọc nội dung cá nhân, không gửi qua Internet."))
                addView(label("Chủ thiết bị có thể dừng, thu hồi quyền hoặc gỡ ứng dụng qua Android."))
                addView(label("Phiên bản "+version()+" · Ứng viên kiểm thử",13f))
                addView(action("Xác thực phụ huynh") { parentSettings.open() })
            })
        }
        root.addView(label("Family Control "+version()+" · tamnv2",11f).apply { gravity=Gravity.CENTER; setPadding(0,dp(8),0,dp(10)) })
        setContentView(root)
        root.requestApplyInsets()
    }
    private fun enableLan(){
        LanService.ensureChannel(this)
        if(!LanService.notificationsAvailable(this)){
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),94)
            }else startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,packageName)
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,"family_control_lan"))
            Toast.makeText(this,"Cần cho phép thông báo để bật dịch vụ LAN.",Toast.LENGTH_LONG).show()
            return
        }
        if(!LanService.start(this))Toast.makeText(this,"Không khởi động được dịch vụ LAN.",Toast.LENGTH_LONG).show()
        render()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==94&&grantResults.firstOrNull()==android.content.pm.PackageManager.PERMISSION_GRANTED&&!isFinishing)enableLan()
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
