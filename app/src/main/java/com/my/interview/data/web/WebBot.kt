package com.my.interview.data.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.my.interview.data.model.ModelKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

private const val TAG = "WebBot"

/** One model's website inside a WebView, plus the page script that types the question and reads the answer. */
@SuppressLint("SetJavaScriptEnabled")
class WebBot(
    context: Context,
    val key: ModelKey,
    private val spec: WebSpec,
) : WebSession {

    private val page = MutableStateFlow(PageState.LOADING)
    private var failedLoad = false

    override var lastError: String? = null
        private set

    val webView: WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        // Google refuses sign-in from embedded WebViews, which it detects via "; wv" in the user agent.
        settings.userAgentString = settings.userAgentString
            .replace("; wv", "")
            .replace(Regex("Version/\\d+\\.\\d+ "), "")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                Log.d(TAG, "[${key.name}] loading $url")
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (url == null || url == "about:blank") return
                view.evaluateJavascript(bootstrapJs(), null)
                if (!failedLoad) page.value = PageState.READY
                Log.d(TAG, "[${key.name}] finished $url")
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    failedLoad = true
                    lastError = error.description?.toString()
                    page.value = PageState.ERROR
                    Log.w(TAG, "[${key.name}] load error: $lastError")
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                failedLoad = true
                lastError = "The web view crashed"
                page.value = PageState.ERROR
                return true
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                if (message.message().startsWith("CMPLOG")) Log.d(TAG, "[${key.name}] ${message.message()}")
                return true
            }
        }
    }

    init {
        reload()
    }

    override fun reload() {
        failedLoad = false
        lastError = null
        page.value = PageState.LOADING
        webView.stopLoading()
        webView.loadUrl(spec.url)
    }

    override suspend fun awaitPage(timeoutMs: Long): PageState =
        withTimeoutOrNull(timeoutMs) { page.first { it != PageState.LOADING } } ?: PageState.LOADING

    override suspend fun prepare() {
        eval("window.__cmp ? window.__cmp.reset() : 'no-bootstrap'")
    }

    override suspend fun hasInput(): Boolean = eval("window.__cmp ? window.__cmp.hasInput() : 'no'") == "yes"

    override suspend fun sendStep(text: String): SendStep {
        val result = eval("window.__cmp ? window.__cmp.step(${JSONObject.quote(text)}) : 'no-bootstrap'")
        Log.d(TAG, "[${key.name}] step -> $result")
        return when {
            result.startsWith("sent") -> SendStep.SENT
            result == "typed" -> SendStep.TYPED
            result == "no-send" -> SendStep.NO_SEND
            else -> SendStep.NO_INPUT
        }
    }

    override suspend fun readAnswer(): WebSample {
        val json = runCatching { JSONObject(eval("window.__cmp ? window.__cmp.read() : '{}'").ifEmpty { "{}" }) }
            .getOrDefault(JSONObject())
        return WebSample(json.optString("text"), json.optBoolean("busy"))
    }

    /** Logs the buttons and inputs on the page. Used when the selectors in [WebSpecs] stop matching. */
    suspend fun dump() {
        eval("window.__cmp ? window.__cmp.dump() : 'no-bootstrap'")
    }

    fun destroy() {
        webView.stopLoading()
        webView.destroy()
    }

    private suspend fun eval(js: String): String = suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(js) { raw -> if (cont.isActive) cont.resume(decode(raw)) }
    }

    private fun decode(raw: String?): String {
        if (raw == null || raw == "null") return ""
        return runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw
    }

    private fun bootstrapJs(): String {
        val selectors = JSONObject()
            .put("input", spec.input).put("send", spec.send)
            .put("answer", spec.answer).put("busy", spec.busy)
        return BOOTSTRAP.replace("__SELECTORS__", selectors.toString())
    }

    private companion object {
        val BOOTSTRAP = """
(function(){
  if (window.__cmp) return;
  var C = __SELECTORS__;
  function q(s){ try { return document.querySelector(s); } catch(e){ return null; } }
  function all(s){ try { return document.querySelectorAll(s); } catch(e){ return []; } }
  function d(el){
    if(!el||!el.tagName) return 'null';
    var s = el.tagName.toLowerCase();
    if(el.id) s += '#' + el.id;
    if(typeof el.className === 'string' && el.className.trim()) s += '.' + el.className.trim().split(/\s+/).slice(0,3).join('.');
    ['aria-label','data-testid','role','type','contenteditable','name'].forEach(function(a){
      var v = el.getAttribute && el.getAttribute(a); if(v) s += '[' + a + '=' + v + ']';
    });
    return s;
  }

  var st = {typed:false, sent:false, tries:0};
  window.__cmp = {
    reset: function(){ st = {typed:false, sent:false, tries:0}; return 'ok'; },
    hasInput: function(){ return q(C.input) ? 'yes' : 'no'; },
    step: function(text){
      try {
        if (st.sent) return 'sent';
        var el = q(C.input);
        if (!el) return 'no-input';
        if (!st.typed) {
          el.focus();
          if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') {
            var set = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(el), 'value').set;
            set.call(el, text);
            el.dispatchEvent(new Event('input', {bubbles:true}));
          } else {
            document.execCommand('selectAll', false, null);
            document.execCommand('insertText', false, text);
          }
          st.typed = true;
          return 'typed';
        }
        var b = q(C.send);
        if (b && !b.disabled && b.getAttribute('aria-disabled') !== 'true') { b.click(); st.sent = true; return 'sent'; }
        st.tries++;
        if (st.tries >= 6) {
          ['keydown','keypress','keyup'].forEach(function(t){
            el.dispatchEvent(new KeyboardEvent(t, {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true, cancelable:true}));
          });
          st.sent = true;
          return 'sent-enter';
        }
        return 'no-send';
      } catch(e) { return 'error:' + e; }
    },
    read: function(){
      var a = all(C.answer);
      var last = a.length ? a[a.length-1] : null;
      return JSON.stringify({text: last ? last.innerText : '', busy: !!q(C.busy)});
    },
    dump: function(){
      var out = [];
      all('textarea, [contenteditable], input, button').forEach(function(e,i){ if(i<60) out.push(d(e)); });
      console.log('CMPLOG dump url=' + location.href + ' :: ' + out.join(' | '));
      return 'ok';
    }
  };

  // Let the page be pinch-zoomed inside the popup, even when the site tries to forbid it.
  var m = document.querySelector('meta[name=viewport]');
  if (m) m.setAttribute('content', 'width=device-width, initial-scale=1, maximum-scale=5, user-scalable=yes');
  console.log('CMPLOG bootstrap ' + location.href);
})();
""".trimIndent()
    }
}
