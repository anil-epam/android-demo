package com.my.interview

import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.platform.ComposeView
import com.my.interview.input.PhoneVolumeKeys
import com.my.interview.ui.InterviewApp
import com.my.interview.ui.theme.InterviewTheme

class MainActivity : ComponentActivity() {
    private val webHost get() = (application as ExamApp).container.webHost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        // The hidden WebViews sit at full size underneath the opaque app screen.
        val root = FrameLayout(this)
        root.addView(
            ComposeView(this).apply { setContent { InterviewTheme { InterviewApp() } } },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        webHost.attach(this, root)
        setContentView(root)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) PhoneVolumeKeys.mark()
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        webHost.onStart()
    }

    override fun onStop() {
        webHost.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        webHost.detach()
        super.onDestroy()
    }
}
