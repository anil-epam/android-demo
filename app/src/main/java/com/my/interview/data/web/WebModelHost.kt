package com.my.interview.data.web

import android.app.Activity
import android.app.Application
import android.content.MutableContextWrapper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.FrameLayout
import com.my.interview.data.model.ModelKey

/**
 * Owns one hidden WebView per selected UI-mode model. They live as long as the app process, so a running
 * cycle survives switching tabs. The container sits at full size *behind* the app screen: a hidden or
 * zero-size WebView gets throttled by Chromium, a covered one does not.
 */
class WebModelHost(private val app: Application) : WebSessions, WebPages {

    private val contextWrapper = MutableContextWrapper(app)
    val container = FrameLayout(app)
    private val bots = LinkedHashMap<ModelKey, WebBot>()

    /** Called by the activity when it is created. The container goes under the activity's content. */
    fun attach(activity: Activity, parent: ViewGroup) {
        contextWrapper.baseContext = activity
        (container.parent as? ViewGroup)?.removeView(container)
        parent.addView(container, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun detach() {
        contextWrapper.baseContext = app
        (container.parent as? ViewGroup)?.removeView(container)
    }

    /** Makes the set of loaded pages match the selected UI-mode models. Must run on the main thread. */
    fun sync(wanted: List<ModelKey>) {
        bots.keys.filter { it !in wanted }.forEach { key ->
            bots.remove(key)?.let { bot ->
                (bot.webView.parent as? ViewGroup)?.removeView(bot.webView)
                bot.destroy()
            }
        }
        wanted.filter { it !in bots }.forEach { key ->
            val spec = WebSpecs.forModel(key) ?: return@forEach
            val bot = WebBot(contextWrapper, key, spec)
            container.addView(bot.webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            bots[key] = bot
        }
    }

    override fun session(key: ModelKey): WebSession? = bots[key]

    override fun reloadAll() = bots.values.forEach { it.reload() }

    fun webViewFor(key: ModelKey) = bots[key]?.webView

    /** Gives a WebView back to the hidden container after the popup closed. */
    fun restore(key: ModelKey) {
        val view = bots[key]?.webView ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun onStart() {
        bots.values.forEach { it.webView.onResume() }
        bots.values.firstOrNull()?.webView?.resumeTimers()
    }

    /** The app is not supported in the background, so the pages sleep and the sign-in cookies are saved. */
    fun onStop() {
        bots.values.forEach { it.webView.onPause() }
        bots.values.firstOrNull()?.webView?.pauseTimers()
        CookieManager.getInstance().flush()
    }
}
