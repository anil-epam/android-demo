package com.my.interview.ui.exam

import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.my.interview.data.model.ModelKey
import com.my.interview.data.web.WebModelHost

/**
 * Full-screen popup that shows a model's live web page: scroll, type, sign in, pinch-zoom.
 * The page is the same WebView the automation uses; it goes back behind the app when the popup closes.
 */
@Composable
fun WebPopup(host: WebModelHost, key: ModelKey, onClose: () -> Unit) {
    val webView: WebView = host.webViewFor(key) ?: return
    DisposableEffect(key) { onDispose { host.restore(key) } }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                    Text(key.displayName, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { host.session(key)?.reload() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload page")
                    }
                }
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { context -> FrameLayout(context) },
                    update = { frame ->
                        if (webView.parent !== frame) {
                            (webView.parent as? ViewGroup)?.removeView(webView)
                            frame.addView(
                                webView,
                                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                            )
                        }
                    },
                    onRelease = { frame -> frame.removeAllViews() },
                )
            }
        }
    }
}
