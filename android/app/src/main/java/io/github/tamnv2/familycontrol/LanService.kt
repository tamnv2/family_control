package io.github.tamnv2.familycontrol

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit user-started foreground service, visible and stoppable.
 * No boot receiver, wake lock, usage collection, overlay or sticky restart. */
class LanService : Service() {
    private val prefs by lazy { getSharedPreferences("preview",Context.MODE_PRIVATE) }
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val main=Handler(Looper.getMainLooper())
    private var engine:PairedLan?=null
    @Volatile private var running=false
    private var prompt:AlertDialog?=null
    private var lastText=""
    private val checkVisible=object:Runnable {
        override fun run(){
            if(!running)return
            if(!notificationsAvailable(this@LanService)){disable();return}
            main.postDelayed(this,5000)
        }
    }
    companion object {
        private const val CHANNEL="family_control_lan"
        private const val ID=191
        private const val STOP="io.github.tamnv2.familycontrol.STOP_LAN"
        @Volatile private var instance:LanService?=null
        // UI and callbacks are accessed only on the main thread.
        private var screen:WeakReference<MainActivity>?=null
        fun ensureChannel(c:Context){
            c.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL,"Kết nối Family Control",NotificationManager.IMPORTANCE_LOW).apply{
                    description="Hiển thị khi Family Control nhận nhắc nghỉ ngơi qua mạng nội bộ"
                    setShowBadge(false)
                })
        }
        fun notificationsAvailable(c:Context):Boolean{
            val n=c.getSystemService(NotificationManager::class.java)
            return n.areNotificationsEnabled() && n.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }
        fun attach(a:MainActivity){screen=WeakReference(a)}
        fun detach(a:MainActivity){if(screen?.get()===a){screen=null;instance?.prompt?.dismiss()}}
        fun enabled(c:Context)=c.getSharedPreferences("preview",Context.MODE_PRIVATE).getBoolean("paired_lan_enabled",false)
        fun paired(c:Context)=c.getSharedPreferences("paired_lan_v3",Context.MODE_PRIVATE).contains("token")
        fun active()=instance?.running==true
        fun state(c:Context):String=if(!enabled(c)) "Đã tắt" else instance?.engine?.state() ?: "Dịch vụ chưa chạy"
        fun start(a:Activity):Boolean{
            ensureChannel(a)
            if(!notificationsAvailable(a))return false
            val p=a.getSharedPreferences("preview",Context.MODE_PRIVATE)
            if(!p.edit().putBoolean("paired_lan_enabled",true).commit())return false
            return try{a.startForegroundService(Intent(a,LanService::class.java));true}
            catch(_:Exception){p.edit().putBoolean("paired_lan_enabled",false).apply();false}
        }
        fun stop(c:Context){
            c.getSharedPreferences("preview",Context.MODE_PRIVATE).edit().putBoolean("paired_lan_enabled",false).commit()
            instance?.disable()
            c.stopService(Intent(c,LanService::class.java))
        }
        fun revoke(c:Context){
            val service=instance
            if(service!=null){service.engine?.revoke() ?: clearPair(c)}
            else clearPair(c)
            screen?.get()?.refreshLanUi()
        }
        private fun clearPair(c:Context){
            c.getSharedPreferences("paired_lan_v3",Context.MODE_PRIVATE).edit().clear().commit()
            RestReminder.cancel(c);DailyRestReminder.cancel(c)
        }
        fun retry(a:Activity){
            if(!enabled(a))return
            if(instance?.running==true){instance?.engine?.pause();instance?.engine?.resume()}
            else start(a)
        }
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate(){super.onCreate();instance=this;ensureChannel(this)}
    private fun notification(text:String):Notification {
        val open=PendingIntent.getActivity(this,191,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop=PendingIntent.getService(this,192,Intent(this,LanService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_family)
            .setContentTitle("Family Control · Kết nối LAN")
            .setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null,"Dừng kết nối",stop).build()).build()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==STOP){disable();return START_NOT_STICKY}
        if(!enabled(this)||!notificationsAvailable(this)){disable();return START_NOT_STICKY}
        if(!running){
            try{
                if(Build.VERSION.SDK_INT>=29)startForeground(ID,notification("Đang khởi động kết nối nội bộ"),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                else startForeground(ID,notification("Đang khởi động kết nối nội bộ"))
            }catch(_:Exception){disable();return START_NOT_STICKY}
            running=true
            engine=PairedLan(applicationContext,prefs,{update()},{code,valid->confirm(code,valid)},{running&&enabled(this)&&notificationsAvailable(this)})
            engine?.resume()
            main.post(checkVisible)
        }
        update()
        return START_NOT_STICKY
    }
    private fun update(){
        if(!running)return
        if(!notificationsAvailable(this)){disable();return}
        val text=(engine?.state() ?: "Chờ Wi-Fi")+" · "+if(paired(this)) "Đã ghép nối" else "Chưa ghép nối"
        if(text!=lastText){lastText=text;manager.notify(ID,notification(text))}
        screen?.get()?.refreshLanUi()
    }
    private fun confirm(code:String,valid:()->Boolean):Boolean{
        val accepted=AtomicBoolean(false);val done=CountDownLatch(1)
        main.post {
            val a=screen?.get()
            if(a==null||a.isFinishing||a.isDestroyed||!valid()||!running){done.countDown();return@post}
            prompt=AlertDialog.Builder(a).setTitle("Ghép nối Family Control")
                .setMessage("So sánh mã trên EXE và APK:\n\n$code\n\nChỉ xác nhận nếu mã trùng và đây là máy của phụ huynh. Chỉ nhận nhắc nghỉ ngơi và lịch. Có thể dừng hoặc thu hồi bất cứ lúc nào.")
                .setNegativeButton("Từ chối"){_,_->done.countDown()}
                .setPositiveButton("Kết nối"){_,_->if(valid())accepted.set(true);done.countDown()}
                .create().also{it.setOnDismissListener{done.countDown();prompt=null};it.show()}
        }
        val complete=done.await(45,TimeUnit.SECONDS)
        if(!complete)main.post{prompt?.dismiss()}
        return complete&&accepted.get()&&valid()
    }
    private fun disable(){
        prefs.edit().putBoolean("paired_lan_enabled",false).commit()
        shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
        screen?.get()?.refreshLanUi()
    }
    private fun shutdown(){
        running=false;main.removeCallbacks(checkVisible);prompt?.dismiss();prompt=null
        engine?.pause();engine=null
    }
    override fun onDestroy(){
        shutdown()
        if(instance===this)instance=null
        screen?.get()?.refreshLanUi()
        super.onDestroy()
    }
}
