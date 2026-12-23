package app.thyme108.compose

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.thyme108.compose.ui.DesignSystemScreen

/**
 * Thyme108 Compose — Phase 1 minimal shell activity.
 *
 * Edge-to-edge, locked to portrait, and blocks multi-touch zoom / outer scrolling.
 * The screen itself is a Material 3 Expressive design-system proof only; no camera work
 * happens in Phase 1.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        enableEdgeToEdge()
        setContent { DesignSystemScreen() }
    }

    /**
     * Hard block for pinch zoom: second and later pointers never reach Compose's gesture
     * detectors. The shell has no scrollable container at all (no outer scroll).
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.pointerCount > 1) return true
        return super.dispatchTouchEvent(ev)
    }
}
