package io.github.tamnv2.familycontrol

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.*

/** A normal, dismissible activity opened only when the user taps a notification. */
class RestActivity : Activity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val bg=Color.rgb(18,24,33); val fg=Color.rgb(237,242,249); val muted=Color.rgb(171,187,207)
        fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
        fun text(t:String,size:Float,bold:Boolean=false)=TextView(this).apply {
            this.text=t; textSize=size; gravity=Gravity.CENTER; setTextColor(if(bold)fg else muted)
            if(bold) setTypeface(null,Typeface.BOLD); setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_HORIZONTAL; setBackgroundColor(bg); setPadding(dp(20),dp(12),dp(20),dp(20)) }
        root.setOnApplyWindowInsetsListener { v,i ->
            @Suppress("DEPRECATION")
            v.setPadding(dp(20)+i.systemWindowInsetLeft,dp(12)+i.systemWindowInsetTop,dp(20)+i.systemWindowInsetRight,dp(20)+i.systemWindowInsetBottom)
            i
        }
        root.addView(text("Family Control",18f,true))
        val center=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER
            addView(ImageView(this@RestActivity).apply { setImageResource(R.drawable.ic_family); contentDescription="Nhắc nghỉ ngơi" },LinearLayout.LayoutParams(dp(76),dp(76)))
            addView(text("Thiết bị cần nghỉ ngơi",26f,true))
            addView(text("Đã đến giờ nghỉ đã đặt",16f))
            addView(Button(this@RestActivity).apply { this.text="Đóng nhắc nghỉ"; isAllCaps=false; setOnClickListener { finish() } })
        }
        root.addView(center,LinearLayout.LayoutParams(-1,0,1f))
        root.addView(text("Cảnh báo thời gian sử dụng từ Family Control.\nKhông phải cảnh báo hệ thống Android.",12f))
        setContentView(root); root.requestApplyInsets()
    }
}
