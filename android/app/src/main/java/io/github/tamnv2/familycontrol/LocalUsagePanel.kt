package io.github.tamnv2.familycontrol

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import java.time.LocalDate
import org.json.JSONObject
import android.widget.CheckBox
import android.widget.EditText
import familycontrol.core.UsageLimit
import java.util.concurrent.Executors

/**
 * Explicit, local-only usage review. No background polling, no remote export,
 * no content access and no device-wide package visibility permission.
 */
class LocalUsagePanel(private val activity: Activity, private val prefs: SharedPreferences) {
    private val worker = Executors.newSingleThreadExecutor()
    private var dialog: AlertDialog? = null
    private var generation = 0
    private var closed = false
    private val history = activity.getSharedPreferences("usage_daily_totals", Context.MODE_PRIVATE)
    private data class AppTotal(val packageName: String, val label: String, val millis: Long)
    private data class Report(val text: String, val day: Long, val appMillis: Long?, val wifi: Pair<Long,Long>?, val mobile: Pair<Long,Long>?, val apps: List<AppTotal>)
    private val limits = activity.getSharedPreferences("local_usage_limits", Context.MODE_PRIVATE)
    private var latest: Report? = null

    private fun retention() = prefs.getInt("usage_retention_days", 30).coerceIn(1,365)
    private fun purge() {
        val today = LocalDate.now().toEpochDay()
        val cutoff = today - retention() + 1
        val edit = history.edit()
        for (key in history.all.keys) {
            val day = key.toLongOrNull()
            if (day == null || day < cutoff || day > today) edit.remove(key)
        }
        edit.apply()
    }
    init { purge() }

    private fun clearHistory() { history.edit().clear().apply(); latest = null }
    private fun saveSummary(report: Report): Boolean {
        if (report.day != LocalDate.now().toEpochDay()) return false
        if (report.appMillis == null && report.wifi == null && report.mobile == null) return false
        val json = JSONObject()
        report.appMillis?.let { json.put("app_ms", it) }
        report.wifi?.let { json.put("wifi_rx", it.first); json.put("wifi_tx", it.second) }
        report.mobile?.let { json.put("mobile_rx", it.first); json.put("mobile_tx", it.second) }
        history.edit().putString(report.day.toString(), json.toString()).apply()
        purge()
        return true
    }
    private fun historyText(): String {
        purge()
        fun traffic(j: JSONObject, prefix: String): String = if (j.has(prefix+"_rx") && j.has(prefix+"_tx"))
            String.format(java.util.Locale.US, "%.1f / %.1f MiB", j.optLong(prefix+"_rx") / 1048576.0, j.optLong(prefix+"_tx") / 1048576.0) else "Không khả dụng"
        val rows = history.all.keys.mapNotNull { it.toLongOrNull() }.sortedDescending().mapNotNull { day ->
            try {
                val j = JSONObject(history.getString(day.toString(), "{}") ?: "{}")
                val mins = j.optLong("app_ms", -1) / 60000
                val usage = if (j.has("app_ms")) "${mins / 60}h ${mins % 60}p" else "Không khả dụng"
                "${LocalDate.ofEpochDay(day)} · $usage\nWi-Fi (xuống/lên): ${traffic(j,"wifi")}\nDi động (xuống/lên): ${traffic(j,"mobile")}"
            } catch (_: Exception) { null }
        }
        return if (rows.isEmpty()) "Chưa có tổng hợp nào được lưu." else rows.joinToString("\n\n")
    }
    fun hide() { generation++; latest = null; dialog?.dismiss(); dialog = null }

    fun close() {
        closed = true
        generation++
        hide()
        worker.shutdownNow()
    }

    data class DashboardApp(val label:String,val millis:Long,val warning:Boolean)
    data class Dashboard(val appMillis:Long?,val wifi:Pair<Long,Long>?,val mobile:Pair<Long,Long>?,val warnings:Int,val apps:List<DashboardApp>)
    fun canRead() = prefs.getBoolean("usage_local_consent",false) && allowed()
    fun loadDashboard(done:(Dashboard?)->Unit) {
        if(closed || !canRead()) { done(null); return }
        val token=++generation
        worker.execute {
            val report=try { readReport() } catch (_:Exception) { null }
            activity.runOnUiThread {
                if(!closed && token==generation) {
                    if(report==null || !canRead()) done(null)
                    else {
                        val apps=report.apps.map { a -> DashboardApp(a.label,a.millis,UsageLimit.reached(a.millis,limits.getInt(a.packageName,0))) }
                        done(Dashboard(report.appMillis,report.wifi,report.mobile,apps.count { it.warning },apps))
                    }
                }
            }
        }
    }
    fun sevenDays(): List<Pair<String,Long?>> {
        purge()
        val today=LocalDate.now()
        return (6 downTo 0).map { i ->
            val date=today.minusDays(i.toLong())
            val value=if(!canRead()) null else try {
                val j=JSONObject(history.getString(date.toEpochDay().toString(),"{}") ?: "{}")
                if(j.has("app_ms")) j.getLong("app_ms").takeIf { it>=0 } else null
            } catch (_:Exception) { null }
            date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM")) to value
        }
    }
    private fun allowed(): Boolean = try {
        val ops = activity.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), activity.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }

    fun show(onDismiss:()->Unit = {}) {
        if (closed || dialog?.isShowing == true) return
        latest = null
        purge()
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        val description = TextView(activity).apply {
            text = "Đọc thống kê thời gian sử dụng và lưu lượng tổng hợp hôm nay. Chỉ hiển thị trên thiết bị này, không gửi qua mạng. Có thể tự chọn lưu tổng hợp theo ngày; không lưu lịch sử truy cập chi tiết. Giới hạn do bạn chọn chỉ lưu mã ứng dụng và số phút tại máy. Android có thể không cung cấp đủ dữ liệu."
        }
        val status = TextView(activity)
        val result = TextView(activity).apply { setTextIsSelectable(false) }
        val refresh = Button(activity).apply { text = "Đọc thống kê hôm nay"; isAllCaps = false }
        val grant = Button(activity).apply { text = "Mở cài đặt quyền thống kê"; isAllCaps = false }
        val consent = android.widget.CheckBox(activity).apply {
            text = "Tôi đồng ý đọc thống kê tại thiết bị"
            isChecked = prefs.getBoolean("usage_local_consent", false)
        }
        val save = Button(activity).apply { text = "Lưu tổng hợp hôm nay"; isAllCaps = false }
        val historyButton = Button(activity).apply { text = "Lịch sử tổng hợp cục bộ"; isAllCaps = false }
        val retentionButton = Button(activity).apply { text = "Thời gian lưu: "+retention()+" ngày"; isAllCaps = false }
        val limitsButton = Button(activity).apply { text = "Giới hạn ứng dụng cục bộ"; isAllCaps = false }
        val delete = Button(activity).apply { text = "Xóa toàn bộ lịch sử"; isAllCaps = false }
        fun state() {
            refresh.isEnabled = consent.isChecked
            grant.isEnabled = consent.isChecked
            save.isEnabled = consent.isChecked && latest != null && allowed()
            historyButton.isEnabled = consent.isChecked && allowed()
            limitsButton.isEnabled = consent.isChecked && allowed()
            status.text = if (allowed()) "Quyền thống kê: đã cấp" else "Quyền thống kê: chưa cấp"
        }
        consent.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("usage_local_consent", checked).apply()
            generation++
            latest = null
            if (!checked) { clearHistory(); limits.edit().clear().apply() }
            result.text = ""
            state()
        }
        grant.setOnClickListener {
            if (consent.isChecked) try {
                activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (_: Exception) { status.text = "Không mở được cài đặt quyền." }
        }
        refresh.setOnClickListener {
            latest = null
            save.isEnabled = false
            if (!consent.isChecked || !allowed()) {
                result.text = "Cần đồng ý và cấp quyền thống kê trước."
                state()
            } else {
                refresh.isEnabled = false
                result.text = "Đang đọc..."
                val token = ++generation
                worker.execute {
                    val report = try { readReport() } catch (_: Exception) { null }
                    activity.runOnUiThread {
                        if (!closed && token == generation && dialog?.isShowing == true &&
                            consent.isChecked && allowed()) {
                            latest = report
                            result.text = report?.let { renderReport(it) } ?: "Không đọc được dữ liệu từ Android."
                            state()
                        } else if (!closed && token == generation && dialog?.isShowing == true) {
                            result.text = "Quyền đã thay đổi. Không hiển thị dữ liệu."
                            state()
                        }
                    }
                }
            }
        }
        save.setOnClickListener {
            val report = latest
            if (consent.isChecked && allowed() && report != null && saveSummary(report)) {
                status.text = "Đã lưu tổng hợp ngày hôm nay."
            } else status.text = "Không có dữ liệu hợp lệ để lưu."
        }
        historyButton.setOnClickListener {
            if (consent.isChecked && allowed()) result.text = historyText()
        }
        retentionButton.setOnClickListener {
            val input = EditText(activity).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText(retention().toString())
                filters = arrayOf(android.text.InputFilter.LengthFilter(3))
            }
            val d = AlertDialog.Builder(activity).setTitle("Lưu lịch sử từ 1 đến 365 ngày")
                .setMessage("Dữ liệu cũ hơn sẽ bị xóa khi mở thống kê hoặc thay đổi thời gian lưu.")
                .setView(input).setNegativeButton("Hủy", null).setPositiveButton("Lưu", null).create()
            d.setOnShowListener {
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val days = input.text.toString().toIntOrNull()
                    if (days == null || days !in 1..365) input.error = "Nhập từ 1 đến 365"
                    else {
                        prefs.edit().putInt("usage_retention_days", days).apply()
                        purge()
                        retentionButton.text = "Thời gian lưu: $days ngày"
                        result.text = ""
                        d.dismiss()
                    }
                }
            }
            d.show()
        }
        limitsButton.setOnClickListener {
            if (consent.isChecked && allowed()) {
                val report = latest
                editLimits(report?.apps.orEmpty()) {
                    latest?.let { result.text = renderReport(it) }
                }
            }
        }
        delete.setOnClickListener {
            AlertDialog.Builder(activity).setTitle("Xóa toàn bộ lịch sử?")
                .setMessage("Chỉ xóa tổng hợp đã lưu trong Family Control.")
                .setNegativeButton("Hủy", null).setPositiveButton("Xóa") { _, _ ->
                    generation++
                    clearHistory()
                    result.text = ""
                    state()
                }.show()
        }
        listOf(description, consent, status, grant, refresh, save, historyButton, retentionButton, limitsButton, delete, result).forEach { body.addView(it) }
        state()
        val scroll = ScrollView(activity).apply { addView(body) }
        dialog = AlertDialog.Builder(activity).setTitle("Thống kê cục bộ")
            .setView(scroll).setPositiveButton("Đóng", null).create().also {
                it.setOnDismissListener { generation++; latest = null; dialog = null; onDismiss() }
                it.show()
            }
    }

    private fun renderReport(report: Report): String {
        val warnings = report.apps.mapNotNull { app ->
            val limit = limits.getInt(app.packageName, 0)
            if (UsageLimit.reached(app.millis, limit)) "${app.label}: đã đạt giới hạn $limit phút"
            else null
        }
        val summary = if (warnings.isEmpty()) "" else "\n\nCảnh báo giới hạn:\n" + warnings.joinToString("\n")
        return report.text + summary
    }

    private fun editLimits(apps: List<AppTotal>, changed: () -> Unit) {
        val labels = apps.associate { it.packageName to it.label }
        val ids = (labels.keys + limits.all.keys).distinct().sortedBy { labels[it] ?: it }
        if (ids.isEmpty()) {
            AlertDialog.Builder(activity).setTitle("Giới hạn cục bộ")
                .setMessage("Hãy đọc thống kê hôm nay trước để chọn ứng dụng. Không có dữ liệu được tải qua mạng.")
                .setPositiveButton("Đóng", null).show()
            return
        }
        val choices = ids.map { id ->
            val limit = limits.getInt(id, 0)
            (labels[id] ?: id) + if (limit > 0) " · $limit phút" else " · chưa đặt"
        }.toTypedArray()
        AlertDialog.Builder(activity).setTitle("Giới hạn ứng dụng")
            .setItems(choices) { _, index ->
                val id = ids[index]
                val input = EditText(activity).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    filters = arrayOf(android.text.InputFilter.LengthFilter(4))
                    setText(limits.getInt(id, 0).toString())
                }
                val d = AlertDialog.Builder(activity).setTitle(labels[id] ?: id)
                    .setMessage("Nhập 1–1440 phút mỗi ngày; 0 để bỏ giới hạn. Cảnh báo hiển thị khi bạn chủ động đọc thống kê. Không khóa ứng dụng, không chạy nền.")
                    .setView(input).setNegativeButton("Hủy", null).setPositiveButton("Lưu", null).create()
                d.setOnShowListener {
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val limit = input.text.toString().toIntOrNull()
                        if (!prefs.getBoolean("usage_local_consent", false) || !allowed()) {
                            d.dismiss()
                        } else if (limit == null || !UsageLimit.valid(limit)) {
                            input.error = "Nhập từ 0 đến 1440"
                        } else {
                            if (limit == 0) limits.edit().remove(id).apply()
                            else limits.edit().putInt(id, limit).apply()
                            changed()
                            d.dismiss()
                        }
                    }
                }
                d.show()
            }.setNegativeButton("Đóng", null).show()
    }

    @Suppress("DEPRECATION")
    private fun readReport(): Report {
        val end = System.currentTimeMillis()
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val usage = activity.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val stats = usage.queryAndAggregateUsageStats(start, end)
        val lines = StringBuilder("Ứng dụng · thời gian foreground Android báo cáo\n")
        val entries = stats.values.filter { it.totalTimeInForeground > 0 }.sortedByDescending { it.totalTimeInForeground }
        if (entries.isEmpty()) lines.append("Không có dữ liệu khả dụng.\n")
        val apps = ArrayList<AppTotal>()
        for (entry in entries.take(100)) {
            val label = try {
                val pm = activity.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(entry.packageName, 0)).toString()
            } catch (_: Exception) { entry.packageName }
            apps.add(AppTotal(entry.packageName, label.take(100), entry.totalTimeInForeground))
            val minutes = entry.totalTimeInForeground / 60000
            lines.append(label.take(100)).append(": ").append(minutes / 60).append("h ").append(minutes % 60).append("p\n")
        }
        if (entries.size > 100) lines.append("Chỉ hiển thị 100 ứng dụng sử dụng nhiều nhất.\n")
        val network = activity.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        fun traffic(type: Int): Pair<Long,Long>? = try {
            val b = network.querySummaryForDevice(type, null, start, end)
            if (b == null || b.rxBytes < 0 || b.txBytes < 0) null
            else Pair(b.rxBytes, b.txBytes)
        } catch (_: Exception) { null }
        fun format(value: Pair<Long,Long>?): String = if (value == null) "Không khả dụng hoặc thiếu quyền"
            else String.format(java.util.Locale.US, "Xuống %.2f MiB · Lên %.2f MiB", value.first / 1048576.0, value.second / 1048576.0)
        val wifi = traffic(ConnectivityManager.TYPE_WIFI)
        val mobile = traffic(ConnectivityManager.TYPE_MOBILE)
        lines.append("\nLưu lượng Wi-Fi: ").append(format(wifi))
        lines.append("\nDữ liệu di động: ").append(format(mobile))
        lines.append("\n\nSố liệu có thể trễ hoặc không đầy đủ; không phải phép đo thời gian thực.")
        lines.append("\nTổng foreground có thể cộng chồng khi nhiều ứng dụng hoạt động cùng lúc.")
        val day = java.time.Instant.ofEpochMilli(start).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
        return Report(lines.toString(), day, if (entries.isEmpty()) null else entries.sumOf { it.totalTimeInForeground }, wifi, mobile, apps)
    }
}
