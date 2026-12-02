package com.tplayer.app.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.tplayer.app.R
import java.util.function.Consumer

/** Corner radius of the glass panel, shared with the content so both clip alike. */
val GlassRadius = 26.dp

/** Whether the panel can be a separate frosted window (Android 12+, not on TV where it needs key focus). */
fun glassSupported(isTv: Boolean): Boolean =
    !isTv && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Shows [content] in its own small window above the player, frosted by the system compositor:
 * the moving video underneath shows through, blurred. Touches outside the window and every key
 * still go to the player (the window never takes focus), so Back keeps working as before.
 *
 * In landscape the window floats at the right edge, in portrait at the bottom.
 */
@Composable
fun GlassWindow(landscape: Boolean, width: Dp, height: Dp, margin: Dp, content: @Composable (blurred: Boolean) -> Unit) {
    val view = LocalView.current
    val activity = remember(view) { view.context.findActivity() as ComponentActivity }
    val parent = rememberCompositionContext()
    val latest by rememberUpdatedState(content)
    val density = LocalDensity.current
    val wm = remember(activity) { activity.getSystemService(WindowManager::class.java) }
    var blurred by remember { mutableStateOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wm.isCrossWindowBlurEnabled) }

    // Power saving can switch blur off (and on again) at any time.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        DisposableEffect(wm) {
            val listener = Consumer<Boolean> { blurred = it }
            wm.addCrossWindowBlurEnabledListener(activity.mainExecutor, listener)
            onDispose { wm.removeCrossWindowBlurEnabledListener(listener) }
        }
    }

    // A new window per orientation so it slides in from the matching edge.
    val dialog = remember(landscape) {
        Dialog(activity, R.style.GlassWindow).apply {
            setCancelable(false)
            setCanceledOnTouchOutside(false)
            window!!.decorView.apply {
                setViewTreeLifecycleOwner(activity)
                setViewTreeViewModelStoreOwner(activity)
                setViewTreeSavedStateRegistryOwner(activity)
            }
            setContentView(ComposeView(activity).apply {
                setParentCompositionContext(parent)
                setContent { latest(blurred) }
            })
        }
    }

    fun configure() {
        val window = dialog.window ?: return
        fun px(value: Dp) = with(density) { value.roundToPx() }
        window.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = px(GlassRadius).toFloat()
            // Dark tint over the blur keeps white text readable on bright pictures.
            setColor(if (blurred) 0x8C141417.toInt() else 0xEB161618.toInt())
            setStroke(px(1.dp).coerceAtLeast(1), 0x2EFFFFFF)
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setBackgroundBlurRadius(if (blurred) px(34.dp) else 0)
        window.setLayout(px(width), px(height))
        window.attributes = window.attributes.apply {
            gravity = if (landscape) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = if (landscape) px(margin) else 0
            y = if (landscape) 0 else px(margin)
            flags = (flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS) and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            windowAnimations = if (landscape) R.style.GlassSlideSide else R.style.GlassSlideUp
        }
    }

    DisposableEffect(dialog) {
        configure()
        dialog.show()
        // The blur only takes hold once the window is attached; set it again from there.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dialog.window?.decorView?.post {
                val window = dialog.window ?: return@post
                window.setBackgroundBlurRadius(0)
                if (blurred) window.setBackgroundBlurRadius(with(density) { 34.dp.roundToPx() })            }
        }
        onDispose { dialog.dismiss() }
    }
    SideEffect { configure() }
}
