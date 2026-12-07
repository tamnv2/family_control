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

    fun close() {
        closed = true
        generation++
        dialog?.dismiss()
        worker.shutdownNow()
    }

    private fun allowed(): Boolean = try {
        val ops = activity.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), activity.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }

    fun show() {
        if (closed || dialog?.isShowing == true) return
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        val description = TextView(activity).apply {
            text = "Đọc thống kê thời gian sử dụng và lưu lượng tổng hợp hôm nay. Chỉ hiển thị trên thiết bị này, không gửi qua mạng, không lưu tên ứng dụng hoặc lịch sử truy cập. Android có thể không cung cấp đủ dữ liệu."
        }
        val status = TextView(activity)
        val result = TextView(activity).apply { setTextIsSelectable(false) }
        val refresh = Button(activity).apply { text = "Đọc thống kê hôm nay"; isAllCaps = false }
        val grant = Button(activity).apply { text = "Mở cài đặt quyền thống kê"; isAllCaps = false }
        val consent = android.widget.CheckBox(activity).apply {
            text = "Tôi đồng ý đọc thống kê tại thiết bị"
            isChecked = prefs.getBoolean("usage_local_consent", false)
        }
        fun state() {
            refresh.isEnabled = consent.isChecked
            grant.isEnabled = consent.isChecked
            status.text = if (allowed()) "Quyền thống kê: đã cấp" else "Quyền thống kê: chưa cấp"
        }
        consent.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("usage_local_consent", checked).apply()
            generation++
            result.text = ""
            state()
        }
        grant.setOnClickListener {
            if (consent.isChecked) try {
                activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (_: Exception) { status.text = "Không mở được cài đặt quyền." }
        }
        refresh.setOnClickListener {
            if (!consent.isChecked || !allowed()) {
                result.text = "Cần đồng ý và cấp quyền thống kê trước."
                state()
            } else {
                refresh.isEnabled = false
                result.text = "Đang đọc..."
                val token = ++generation
                worker.execute {
                    val report = try { readReport() } catch (_: Exception) { "Không đọc được dữ liệu từ Android." }
                    activity.runOnUiThread {
                        if (!closed && token == generation && dialog?.isShowing == true &&
                            consent.isChecked && allowed()) {
                            result.text = report
                            state()
                        } else if (!closed && token == generation && dialog?.isShowing == true) {
                            result.text = "Quyền đã thay đổi. Không hiển thị dữ liệu."
                            state()
                        }
                    }
                }
            }
        }
        listOf(description, consent, status, grant, refresh, result).forEach { body.addView(it) }
        state()
        val scroll = ScrollView(activity).apply { addView(body) }
        dialog = AlertDialog.Builder(activity).setTitle("Thống kê cục bộ")
            .setView(scroll).setPositiveButton("Đóng", null).create().also {
                it.setOnDismissListener { generation++; dialog = null }
                it.show()
            }
    }

    @Suppress("DEPRECATION")
    private fun readReport(): String {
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
        for (entry in entries.take(100)) {
            val label = try {
                val pm = activity.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(entry.packageName, 0)).toString()
            } catch (_: Exception) { entry.packageName }
            val minutes = entry.totalTimeInForeground / 60000
            lines.append(label.take(100)).append(": ").append(minutes / 60).append("h ").append(minutes % 60).append("p\n")
        }
        if (entries.size > 100) lines.append("Chỉ hiển thị 100 ứng dụng sử dụng nhiều nhất.\n")
        val network = activity.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        fun traffic(type: Int): String = try {
            val b = network.querySummaryForDevice(type, null, start, end)
            if (b == null || b.rxBytes < 0 || b.txBytes < 0) "Không khả dụng"
            else String.format(java.util.Locale.US, "Xuống %.2f MiB · Lên %.2f MiB", b.rxBytes / 1048576.0, b.txBytes / 1048576.0)
        } catch (_: Exception) { "Không khả dụng hoặc thiếu quyền" }
        lines.append("\nLưu lượng Wi-Fi: ").append(traffic(ConnectivityManager.TYPE_WIFI))
        lines.append("\nDữ liệu di động: ").append(traffic(ConnectivityManager.TYPE_MOBILE))
        lines.append("\n\nSố liệu có thể trễ hoặc không đầy đủ; không phải phép đo thời gian thực.")
        return lines.toString()
    }
}
