package io.github.tamnv2.familycontrol

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.Base64
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PIN only protects in-app configuration; never controls OS settings or uninstall. */
class ParentSettings(private val activity: Activity, private val prefs: SharedPreferences) {
    private var failures = 0
    private var cooldown = 0L
    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    private fun input() = EditText(activity).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        filters = arrayOf(android.text.InputFilter.LengthFilter(12))
        isSaveEnabled = false
        hint = "PIN 6–12 chữ số"
    }
    private fun derive(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, 120000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword(); pin.fill('\u0000') }
    }
    private fun save(pin: String): Boolean {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin.toCharArray(), salt)
        return try {
            prefs.edit().putString("parent_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("parent_hash", Base64.encodeToString(hash, Base64.NO_WRAP)).commit()
        } finally { hash.fill(0) }
    }
    private fun verify(pin: String): Boolean = try {
        val salt = Base64.decode(prefs.getString("parent_salt", null) ?: error("missing salt"), Base64.NO_WRAP)
        val stored = Base64.decode(prefs.getString("parent_hash", null) ?: error("missing hash"), Base64.NO_WRAP)
        val actual = derive(pin.toCharArray(), salt)
        try { MessageDigest.isEqual(stored, actual) } finally { stored.fill(0); actual.fill(0) }
    } catch (_: Exception) { false }

    fun open() {
        if (!prefs.contains("parent_hash")) {
            createPin { options() }
            return
        }
        val remaining = cooldown - SystemClock.elapsedRealtime()
        if (remaining > 0) { toast("Thử lại sau " + ((remaining + 999) / 1000) + " giây"); return }
        if (cooldown != 0L) { failures = 0; cooldown = 0L }
        val field = input()
        val dialog = AlertDialog.Builder(activity).setTitle("Xác thực phụ huynh")
            .setView(field).setNegativeButton("Hủy", null).setPositiveButton("Xác nhận", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = field.text.toString()
                field.text.clear()
                if (verify(pin)) { failures = 0; cooldown = 0; dialog.dismiss(); options() }
                else {
                    failures++
                    if (failures >= 3) { cooldown = SystemClock.elapsedRealtime() + 300000; dialog.dismiss(); toast("Tạm ngừng nhập PIN trong 5 phút") }
                    else field.error = "PIN không đúng"
                }
            }
        }
        dialog.setOnDismissListener { field.text.clear() }
        dialog.show()
    }
    private fun createPin(after: () -> Unit) {
        val first = input()
        val confirm = input().apply { hint = "Nhập lại PIN" }
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; addView(first); addView(confirm) }
        val dialog = AlertDialog.Builder(activity).setTitle("Thiết lập PIN phụ huynh")
            .setMessage("PIN chỉ bảo vệ cài đặt ứng dụng. Chủ thiết bị vẫn có thể dừng hoặc gỡ ứng dụng bằng Android.")
            .setView(body).setNegativeButton("Hủy", null).setPositiveButton("Lưu", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = first.text.toString()
                if (pin.length !in 6..12 || pin.any { it !in '0'..'9' }) { first.error = "Cần 6–12 chữ số"; return@setOnClickListener }
                if (pin != confirm.text.toString()) { confirm.error = "PIN không trùng"; return@setOnClickListener }
                if (try { save(pin) } catch (_: Exception) { false }) { dialog.dismiss(); after() }
                else toast("Không lưu được PIN")
            }
        }
        dialog.setOnDismissListener { first.text.clear(); confirm.text.clear() }
        dialog.show()
    }
    private fun options() {
        AlertDialog.Builder(activity).setTitle("Cài đặt phụ huynh")
            .setItems(arrayOf("Đặt nhắc nghỉ ngơi", "Đổi PIN", "Hủy nhắc nghỉ ngơi", "Đặt lịch nhắc hằng ngày", "Hủy lịch nhắc hằng ngày")) { _, index ->
                when (index) {
                    0 -> reminder()
                    1 -> createPin { toast("Đã đổi PIN") }
                    2 -> { RestReminder.cancel(activity); toast("Đã hủy") }
                    3 -> dailyReminder()
                    4 -> { DailyRestReminder.cancel(activity); toast("Đã hủy lịch hằng ngày") }
                }
            }.setNegativeButton("Đóng", null).show()
    }
    private fun dailyReminder() {
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 92)
            toast("Cấp quyền thông báo, sau đó mở lại mục này.")
            return
        }
        android.app.TimePickerDialog(activity, { _, hour, minute ->
            if (DailyRestReminder.schedule(activity, hour, minute)) toast("Đã đặt lịch nhắc hằng ngày.")
            else toast("Không đặt được lịch; kiểm tra quyền thông báo.")
        }, 20, 30, true).show()
    }
    private fun reminder() {
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 91)
            toast("Cấp quyền thông báo, sau đó mở lại mục này.")
            return
        }
        val options = intArrayOf(5, 10, 15, 30, 60)
        AlertDialog.Builder(activity).setTitle("Nhắc nghỉ ngơi sau")
            .setItems(options.map { "$it phút" }.toTypedArray()) { _, index ->
                if (RestReminder.schedule(activity, options[index])) toast("Đã đặt nhắc nghỉ ngơi. Android có thể trì hoãn thông báo.")
                else toast("Không đặt được nhắc nghỉ ngơi.")
            }.setNegativeButton("Hủy", null).show()
    }
}
