package jp.airpodshub.app

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay

object AppVisibility { @Volatile var foreground = false }
private class OverlayOwner : SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
    override val viewModelStore = ViewModelStore()
    fun start() { controller.performAttach(); controller.performRestore(null); lifecycleRegistry.currentState = Lifecycle.State.RESUMED }
    fun finish() { lifecycleRegistry.currentState = Lifecycle.State.DESTROYED; viewModelStore.clear() }
}
class StatusOverlay(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private val dismiss = Runnable { remove() }
    fun show(message: String) {
        if (AppVisibility.foreground || !Settings.canDrawOverlays(context) || !context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("overlay", false)) return
        remove()
        val lifecycleOwner = OverlayOwner(); lifecycleOwner.start()
        val content = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner); setViewTreeSavedStateRegistryOwner(lifecycleOwner); setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { visible = true; delay(2000); visible = false }
                AnimatedVisibility(visible, enter = expandHorizontally(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)), exit = shrinkHorizontally(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))) {
                    Text(message, modifier = Modifier.background(Color(0xFF17191D), CircleShape).padding(horizontal = 24.dp, vertical = 12.dp), color = Color.White, fontSize = 13.sp)
                }
            }
        }
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        val statusBar = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        params.y = if (statusBar != 0) context.resources.getDimensionPixelSize(statusBar) else (24 * context.resources.displayMetrics.density).toInt()
        try { manager.addView(content, params); owner = lifecycleOwner; view = content; handler.postDelayed(dismiss, 2450) } catch (_: RuntimeException) { lifecycleOwner.finish() }
    }
    fun remove() { handler.removeCallbacks(dismiss); view?.let { try { manager.removeView(it) } catch (_: IllegalArgumentException) {} }; view = null; owner?.finish(); owner = null }
}
