package io.github.tamnv2.familycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.net.*
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal

/** Transparent discovery and persistent pairing for rest reminders only.
 * Active while Family Control is open; no background monitoring or device lock. */
class PairedLan(private val activity:Activity, private val prefs:SharedPreferences, private val changed:()->Unit) {
    private val pairing=activity.getSharedPreferences("paired_lan_v3",Context.MODE_PRIVATE)
    @Volatile private var session:Session?=null
    private var prompt:AlertDialog?=null
    private val lock=Any()
    private val cm=activity.getSystemService(ConnectivityManager::class.java)
    private var watching=false
    private var signature=""
    private val handler=android.os.Handler(android.os.Looper.getMainLooper())
    private val networkChanged=Runnable {
        if(watching){
            val now=networkSignature()
            if(now!=signature){signature=now;stop();start();changed()}
        }
    }
    private fun networkSignature():String {
        val net=cm.activeNetwork ?:return ""
        val caps=cm.getNetworkCapabilities(net) ?:return ""
        if(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return ""
        val ips=cm.getLinkProperties(net)?.linkAddresses?.filter{it.address is Inet4Address&&it.address.isSiteLocalAddress} ?:return ""
        return net.toString()+":"+ips.joinToString()
    }
    private fun networkEvent(){handler.removeCallbacks(networkChanged);handler.postDelayed(networkChanged,250)}
    private val callback=object:ConnectivityManager.NetworkCallback(){
        override fun onAvailable(network:android.net.Network){networkEvent()}
        override fun onLost(network:android.net.Network){networkEvent()}
        override fun onCapabilitiesChanged(network:android.net.Network,caps:NetworkCapabilities){networkEvent()}
        override fun onLinkPropertiesChanged(network:android.net.Network,props:android.net.LinkProperties){networkEvent()}
    }
    fun resume(){
        if(!watching){watching=true;signature=networkSignature();try{cm.registerDefaultNetworkCallback(callback)}catch(_:Exception){}}
        start()
    }
    fun pause(){
        if(watching){watching=false;try{cm.unregisterNetworkCallback(callback)}catch(_:Exception){}}
        handler.removeCallbacks(networkChanged);stop()
    }
    private class Session {
        val stopped=AtomicBoolean(false)
        @Volatile var server:SSLServerSocket?=null
        @Volatile var udp:DatagramSocket?=null
        @Volatile var peer:SSLSocket?=null
        fun stop() {
            stopped.set(true)
            try { peer?.close() } catch (_:Exception) {}
            try { server?.close() } catch (_:Exception) {}
            try { udp?.close() } catch (_:Exception) {}
        }
    }
    fun enabled()=prefs.getBoolean("paired_lan_enabled",false)
    fun paired()=pairing.contains("token")
    fun state()=if(!enabled()) "Đã tắt" else if(session?.server?.isBound==true && session?.stopped?.get()==false) "Đang tìm thiết bị" else "Chờ Wi-Fi"
    fun setEnabled(value:Boolean) {
        prefs.edit().putBoolean("paired_lan_enabled",value).apply()
        if(value) start() else stop()
        changed()
    }
    fun revoke() {
        synchronized(lock) {
            pairing.edit().clear().commit()
            RestReminder.cancel(activity)
            DailyRestReminder.cancel(activity)
        }
        changed()
    }
    fun stop() {
        synchronized(lock) { session?.stop(); session=null }
        prompt?.dismiss(); prompt=null
    }
    fun start() {
        if(!watching || !enabled() || session!=null) return
        val s=Session(); session=s
        Thread { serve(s) }.start()
    }
    private fun hex(b:ByteArray)=b.joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun validHex(v:String,n:Int)=v.length==n && v.all{it in '0'..'9'||it in 'a'..'f'}
    private fun confirm(s:Session,code:String):Boolean {
        val accepted=AtomicBoolean(false); val done=CountDownLatch(1)
        activity.runOnUiThread {
            if(session!==s || s.stopped.get() || activity.isFinishing || activity.isDestroyed || paired()) {done.countDown();return@runOnUiThread}
            prompt=AlertDialog.Builder(activity).setTitle("Ghép nối Family Control")
                .setMessage("So sánh mã trên EXE và APK:\n\n$code\n\nChỉ xác nhận nếu mã giống hệt và đây là máy tính của phụ huynh. Máy đó có thể gửi nhắc nghỉ ngơi và lịch; không được đọc thống kê hoặc khóa Android. Có thể thu hồi kết nối tại đây.")
                .setNegativeButton("Từ chối"){_,_->done.countDown()}
                .setPositiveButton("Kết nối"){_,_->accepted.set(true);done.countDown()}
                .create().also { it.setOnDismissListener{done.countDown();prompt=null};it.show() }
        }
        val finished=done.await(45,TimeUnit.SECONDS)
        if(!finished) activity.runOnUiThread {if(session===s)prompt?.dismiss()}
        return finished && accepted.get() && !s.stopped.get()
    }
    private fun serve(s:Session) {
        try {
            val cm=activity.getSystemService(ConnectivityManager::class.java)
            val net=cm.activeNetwork ?: return
            val caps=cm.getNetworkCapabilities(net) ?: return
            if(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return
            val link=cm.getLinkProperties(net)?.linkAddresses?.firstOrNull {it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 1..30} ?:return
            val ip=link.address as Inet4Address
            fun sameWifi():Boolean=cm.activeNetwork==net && cm.getNetworkCapabilities(net)?.let{it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&!it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)}==true && cm.getLinkProperties(net)?.linkAddresses?.any{it.address==ip}==true
            fun local(a:InetAddress):Boolean {
                if(a !is Inet4Address || !a.isSiteLocalAddress)return false
                val x=ip.address; val y=a.address
                return (0 until link.prefixLength).all{b->((x[b/8].toInt() shr (7-b%8)) and 1)==((y[b/8].toInt() shr (7-b%8)) and 1)}
            }
            val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
            val alias="familycontrol-lan-reminder-v1"
            if(!store.containsAlias(alias)) {
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore").apply {
                    initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE)
                        .setCertificateSubject(X500Principal("CN=Family Control LAN")).build())
                    generateKeyPair()
                }
            }
            val cert=store.getCertificate(alias) ?: return
            val pin=hex(MessageDigest.getInstance("SHA-256").digest(cert.encoded))
            val km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply{init(store,null)}
            val tls=SSLContext.getInstance("TLS").apply{init(km.keyManagers,null,SecureRandom())}
            val server=tls.serverSocketFactory.createServerSocket() as SSLServerSocket
            s.server=server
            if(s.stopped.get())return
            server.enabledProtocols=server.supportedProtocols.filter{it=="TLSv1.2"||it=="TLSv1.3"}.toTypedArray()
            server.bind(InetSocketAddress(ip,0));server.soTimeout=1000
            val udp=DatagramSocket(null);s.udp=udp
            if(s.stopped.get())return
            udp.reuseAddress=true;udp.bind(InetSocketAddress(45872));udp.soTimeout=1000
            activity.runOnUiThread{if(session===s)changed()}
            Thread {
                try {
                    val buf=ByteArray(64);var last=0L
                    while(!s.stopped.get()&&sameWifi()){
                        val p=DatagramPacket(buf,buf.size)
                        try{udp.receive(p)}catch(_:SocketTimeoutException){continue}
                        if(!local(p.address)||String(p.data,0,p.length,Charsets.US_ASCII)!="FC_FIND_3")continue
                        val now=SystemClock.elapsedRealtime()
                        if(now-last<100)continue
                        last=now
                        // Advertise model only, not user name, ID or activity history.
                        val name=android.os.Build.MODEL.filterNot{it.isISOControl()}.take(60).ifBlank{"Android"}
                        val msg="FC_DISCOVERY_3 ${server.localPort} $pin ${if(paired())1 else 0} ${hex(name.toByteArray(Charsets.UTF_8))}".toByteArray(Charsets.US_ASCII)
                        udp.send(DatagramPacket(msg,msg.size,p.address,p.port))
                    }
                } catch(_:Exception) {} finally {s.stop()}
            }.start()
            var nextPair=0L
            while(!s.stopped.get()&&sameWifi()){
                val peer=try{server.accept() as SSLSocket}catch(_:SocketTimeoutException){continue}
                s.peer=peer
                try{
                    if(!local(peer.inetAddress)||s.stopped.get())continue
                    peer.soTimeout=2500;peer.startHandshake()
                    val end=SystemClock.elapsedRealtime()+4000
                    val bytes=ArrayList<Byte>();var complete=false
                    for(i in 0 until 160){
                        if(s.stopped.get()||SystemClock.elapsedRealtime()>=end)break
                        val b=peer.inputStream.read()
                        if(b==10){complete=true;break}
                        if(b !in 32..126)break
                        bytes.add(b.toByte())
                    }
                    if(!complete||s.stopped.get()||!sameWifi())continue
                    val parts=bytes.toByteArray().toString(Charsets.US_ASCII).split(" ")
                    var response="ERR"
                    if(parts.size==2 && parts[0]=="FCP" && validHex(parts[1],32) && !paired() && SystemClock.elapsedRealtime()>=nextPair){
                        nextPair=SystemClock.elapsedRealtime()+3000
                        val comparison=hex(MessageDigest.getInstance("SHA-256").digest("FC_PAIR_3:$pin:${parts[1]}".toByteArray(Charsets.US_ASCII))).take(12).uppercase(java.util.Locale.ROOT)
                        if(confirm(s,comparison)) synchronized(lock){
                            if(session===s&&!s.stopped.get()&&sameWifi()&&!paired()){
                                val token=hex(ByteArray(32).also{SecureRandom().nextBytes(it)})
                                if(pairing.edit().putString("token",token).commit())response="PAIRED $token"
                            }
                        }
                        activity.runOnUiThread{if(session===s)changed()}
                    } else if(parts.size>=3 && parts[0]=="FCA" && validHex(parts[1],64)) synchronized(lock){
                        val token=pairing.getString("token",null)
                        if(session===s&&!s.stopped.get()&&sameWifi()&&token!=null&&MessageDigest.isEqual(token.toByteArray(),parts[1].toByteArray())){
                            val ok=when{
                                parts.size==3&&parts[2]=="P"->true
                                parts.size==4&&parts[2]=="R"->parts[3].toIntOrNull()?.takeIf{it in 1..120}?.let{RestReminder.schedule(activity.applicationContext,it)} ?:false
                                parts.size==5&&parts[2]=="D"->{
                                    val h=parts[3].toIntOrNull();val m=parts[4].toIntOrNull()
                                    h!=null&&m!=null&&DailyRestReminder.schedule(activity.applicationContext,h,m)
                                }
                                parts.size==3&&parts[2]=="U"->{
                                    val removed=pairing.edit().clear().commit()
                                    if(removed){RestReminder.cancel(activity);DailyRestReminder.cancel(activity)}
                                    removed
                                }
                                else->false
                            }
                            if(ok)response="OK"
                        }
                    }
                    peer.outputStream.write("$response\n".toByteArray(Charsets.US_ASCII));peer.outputStream.flush()
                    if(parts.size>=3 && parts[2]!="P") activity.runOnUiThread{if(session===s)changed()}
                }catch(_:Exception){}finally{try{peer.close()}catch(_:Exception){};s.peer=null}
            }
        }catch(_:Exception){}finally{
            s.stop()
            activity.runOnUiThread{if(session===s){session=null;changed()}}
        }
    }
}
