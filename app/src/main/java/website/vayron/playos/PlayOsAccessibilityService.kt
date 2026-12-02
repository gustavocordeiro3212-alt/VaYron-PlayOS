package website.vayron.playos

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class PlayOsAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var active: PlayOsAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() { super.onServiceConnected(); active = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun tap(x: Float, y: Float): Boolean {
        val m = resources.displayMetrics
        val p = Path().apply { moveTo(x.coerceIn(0f, 1f) * m.widthPixels, y.coerceIn(0f, 1f) * m.heightPixels) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 70)).build(), null, null)
    }

    fun swipe(x: Float, y: Float, x2: Float, y2: Float): Boolean {
        val m = resources.displayMetrics
        val p = Path().apply {
            moveTo(x.coerceIn(0f, 1f) * m.widthPixels, y.coerceIn(0f, 1f) * m.heightPixels)
            lineTo(x2.coerceIn(0f, 1f) * m.widthPixels, y2.coerceIn(0f, 1f) * m.heightPixels)
        }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 350)).build(), null, null)
    }

    override fun onDestroy() { if (active === this) active = null; super.onDestroy() }
}
