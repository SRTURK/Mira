package com.mira.capture

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.webkit.*
import android.widget.*
import com.mira.capture.ui.dp

/** Local hint only. A website visit alone cannot prove server-side authorization. */
internal object MomentSession {
    private fun prefs(context:android.content.Context)=context.getSharedPreferences("moment-status",0)
    fun mayBeSignedIn(context:android.content.Context):Boolean {
        val status=prefs(context)
        // Cookies left by an anonymous visit do not mean the user logged in.
        if(!status.getBoolean("signedIn",false))return false
        return runCatching { CookieManager.getInstance().hasCookies() }.getOrDefault(false)
    }
    fun record(context:android.content.Context, signedIn:Boolean) {
        prefs(context).edit().putBoolean("signedIn",signedIn).apply()
    }
}

class LoginActivity:Activity(){
    private lateinit var web:WebView
    private fun allowed(uri:Uri):Boolean {
        val host=uri.host?.lowercase() ?: return false
        return uri.scheme=="https" && (host=="xiaomi.com" || host.endsWith(".xiaomi.com")
            || host=="mi.com" || host.endsWith(".mi.com"))
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(!MomentCloud.available){finish();return}
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setOnApplyWindowInsetsListener { v,i ->
                v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom)
                i
            }
        }
        val back=TextView(this).apply{
            text="‹    小米账号"
            textSize=19f
            gravity=Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            setPadding(dp(22),0,0,0)
            setOnClickListener{finish()}
        }
        root.addView(back,-1,back.dp(58))
        web=WebView(this)
        root.addView(web,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        CookieManager.getInstance().setAcceptCookie(true)
        web.settings.apply{
            javaScriptEnabled=true
            domStorageEnabled=true
            allowFileAccess=false
            allowContentAccess=false
            mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        web.webViewClient=object:WebViewClient(){
            override fun onPageFinished(view:WebView,url:String) {
                val uri=Uri.parse(url)
                if(!allowed(uri) || uri.host!="account.xiaomi.com" || url!=view.url)return
                val path=uri.path.orEmpty()
                when {
                    path.contains("login",true) || path.contains("logout",true) ->
                        MomentSession.record(this@LoginActivity,false)
                    path.startsWith("/pass/auth/") || path.startsWith("/fe/service/account") ||
                        path.startsWith("/pass/user/") -> MomentSession.record(this@LoginActivity,true)
                    // Redirects and informational pages do not change the last known state.
                }
            }
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean =
                !allowed(request.url)
        }
        web.loadUrl("https://account.xiaomi.com/")
    }
    override fun onPause(){
        CookieManager.getInstance().flush()
        super.onPause()
    }
    override fun onDestroy(){
        if(!::web.isInitialized){super.onDestroy();return}
        web.stopLoading()
        (web.parent as? LinearLayout)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }
}
