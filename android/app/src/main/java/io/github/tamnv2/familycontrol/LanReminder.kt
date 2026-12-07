package io.github.tamnv2.familycontrol

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.widget.TextView
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.security.auth.x500.X500Principal

/** Foreground-only, explicit, expiring LAN session. Only a reminder is accepted.
 * No remote data access, overlay, persistent listener or auto-start. */
class LanReminder(private val activity: Activity) {
    private var dialog: AlertDialog? = null
    private var session: Session? = null
    private class Session {
        val stopped = AtomicBoolean(false)
        @Volatile var server: SSLServerSocket? = null
        @Volatile var peer: SSLSocket? = null
        @Synchronized fun scheduleIfActive(context: Context, minutes: Int, deadline: Long): Boolean {
            if (stopped.get() || SystemClock.elapsedRealtime() >= deadline) return false
            return RestReminder.schedule(context, minutes)
        }
        @Synchronized fun dailyIfActive(context: Context, hour: Int, minute: Int, deadline: Long): Boolean {
            if (stopped.get() || SystemClock.elapsedRealtime() >= deadline) return false
            return DailyRestReminder.schedule(context, hour, minute)
        }
        @Synchronized fun close() {
            stopped.set(true)
            try { peer?.close() } catch (_: Exception) {}
            try { server?.close() } catch (_: Exception) {}
        }
    }
    fun close() {
        session?.close()
        session = null
        dialog?.dismiss()
        dialog = null
    }
    fun open(daily: Boolean = false) {
        if (dialog?.isShowing == true) return
        val notifications = activity.getSystemService(NotificationManager::class.java)
        if (!notifications.areNotificationsEnabled()) {
            AlertDialog.Builder(activity).setMessage("Hãy cấp quyền thông báo trong Android trước khi mở phiên LAN.")
                .setPositiveButton("Đóng", null).show()
            return
        }
        val text = TextView(activity).apply {
            setPadding(30, 24, 30, 24)
            this.text = if (daily) "Đang mở phiên nhận một lịch nhắc hằng ngày; tự đóng sau 120 giây." else "Đang mở phiên nhận một nhắc nghỉ ngơi; tự đóng sau 120 giây."
            setTextIsSelectable(true)
        }
        val s = Session()
        session = s
        dialog = AlertDialog.Builder(activity).setTitle(if (daily) "Nhận lịch hằng ngày qua LAN" else "Nhận nhắc một lần qua LAN")
            .setView(text).setNegativeButton("Dừng phiên", null).create().also {
                it.setOnDismissListener { s.close(); if (session === s) { session = null; dialog = null } }
                it.show()
            }
        val handler = Handler(Looper.getMainLooper())
        val deadline = SystemClock.elapsedRealtime() + 120000
        val expire = Runnable {
            s.close()
            if (session === s && dialog?.isShowing == true) text.text = "Phiên đã hết hạn. Mở lại nếu cần."
        }
        handler.postDelayed(expire, 120000)
        Thread {
            fun show(message: String) = activity.runOnUiThread {
                if (session === s && dialog?.isShowing == true) text.text = message
            }
            try {
                val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val net = cm.activeNetwork ?: error("No active network")
                val caps = cm.getNetworkCapabilities(net) ?: error("No capabilities")
                require(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
                val link = cm.getLinkProperties(net)?.linkAddresses?.firstOrNull {
                    it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 1..30
                } ?: error("No private Wi-Fi IPv4")
                val address = link.address as Inet4Address
                fun sameWifi(): Boolean = cm.activeNetwork == net &&
                    cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    cm.getLinkProperties(net)?.linkAddresses?.any { it.address == address } == true
                fun localPeer(peer: Inet4Address): Boolean {
                    if (!peer.isSiteLocalAddress) return false
                    val a = address.address; val b = peer.address
                    val bits = link.prefixLength
                    return (0 until bits).all { bit ->
                        ((a[bit / 8].toInt() shr (7 - bit % 8)) and 1) ==
                            ((b[bit / 8].toInt() shr (7 - bit % 8)) and 1)
                    }
                }
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val alias = "familycontrol-lan-reminder-v1"
                if (!store.containsAlias(alias)) {
                    KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                        initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
                            .setCertificateSubject(X500Principal("CN=Family Control LAN")).build())
                        generateKeyPair()
                    }
                }
                val cert = store.getCertificate(alias) ?: error("No certificate")
                fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
                val fingerprint = hex(MessageDigest.getInstance("SHA-256").digest(cert.encoded))
                val code = hex(ByteArray(16).also { SecureRandom().nextBytes(it) })
                val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                kmf.init(store, null)
                val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, SecureRandom()) }
                val server = ctx.serverSocketFactory.createServerSocket() as SSLServerSocket
                s.server = server
                if (s.stopped.get()) return@Thread
                server.enabledProtocols = server.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
                server.bind(InetSocketAddress(address, 0))
                server.soTimeout = 1000
                show("Địa chỉ: ${address.hostAddress}:${server.localPort}\n\nMã chứng chỉ:\n$fingerprint\n\nMã phiên:\n$code\n\nChỉ nhập trên EXE của phụ huynh. Phiên hết hạn sau 120 giây. Đóng cửa sổ để dừng. Lịch nhận được có thể hủy trong ứng dụng.")
                var attempts = 0
                while (!s.stopped.get() && sameWifi() && SystemClock.elapsedRealtime() < deadline && attempts < 6) {
                    val peer = try { server.accept() as SSLSocket } catch (_: java.net.SocketTimeoutException) { continue }
                    s.peer = peer
                    if (s.stopped.get()) { peer.close(); break }
                    attempts++
                    try {
                        val ip = peer.inetAddress as? Inet4Address ?: continue
                        if (!localPeer(ip)) continue
                        peer.soTimeout = 2000
                        peer.startHandshake()
                        val input = peer.inputStream
                        val bytes = ArrayList<Byte>()
                        var complete = false
                        for (i in 0 until 80) {
                            if (s.stopped.get() || SystemClock.elapsedRealtime() >= deadline) break
                            val value = input.read()
                            if (value == 10) { complete = true; break }
                            if (value !in 32..126) break
                            bytes.add(value.toByte())
                        }
                        if (!complete || s.stopped.get() || !sameWifi() || SystemClock.elapsedRealtime() >= deadline) continue
                        val parts = bytes.toByteArray().toString(Charsets.US_ASCII).split(" ")
                        if (parts.size < 3 || !MessageDigest.isEqual(parts[1].toByteArray(), code.toByteArray())) continue
                        val ok: Boolean
                        val summary: String
                        if (daily && parts.size == 5 && parts[0] == "FC2" && parts[2] == "D") {
                            val hour = parts[3].toIntOrNull() ?: continue
                            val minute = parts[4].toIntOrNull() ?: continue
                            if (hour !in 0..23 || minute !in 0..59) continue
                            summary = String.format(java.util.Locale.ROOT, "lịch hằng ngày %02d:%02d", hour, minute)
                            ok = notifications.areNotificationsEnabled() && s.dailyIfActive(activity.applicationContext, hour, minute, deadline)
                        } else if (!daily && parts.size == 3 && parts[0] == "FC1") {
                            val minutes = parts[2].toIntOrNull() ?: continue
                            if (minutes !in 1..120) continue
                            summary = "nhắc nghỉ ngơi sau $minutes phút"
                            ok = notifications.areNotificationsEnabled() && s.scheduleIfActive(activity.applicationContext, minutes, deadline)
                        } else continue
                        peer.outputStream.write(if (ok) "OK\n".toByteArray() else "ERR\n".toByteArray())
                        peer.outputStream.flush()
                        show(if (ok) "Đã nhận và đặt $summary. Phiên đã đóng." else "Không đặt được nhắc. Phiên đã đóng.")
                        return@Thread
                    } catch (_: Exception) {
                        // No secret or request contents are logged.
                    } finally {
                        try { peer.close() } catch (_: Exception) {}
                        s.peer = null
                    }
                }
                show("Phiên đã kết thúc. Không nhận thêm yêu cầu.")
            } catch (_: Exception) {
                show("Không mở được phiên LAN. Kiểm tra Wi-Fi riêng và quyền thông báo.")
            } finally { s.close(); handler.removeCallbacks(expire) }
        }.start()
    }
}
