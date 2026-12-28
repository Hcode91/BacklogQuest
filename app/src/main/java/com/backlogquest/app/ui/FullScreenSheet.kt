package com.backlogquest.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** A box on the screen, in pixels. */
data class ScreenBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** How far in [sheet]'s content must sit on each side to stay inside [clear], the part no system bar covers. */
fun sheetInsets(sheet: ScreenBox, clear: ScreenBox) = ScreenBox(
    left = (clear.left - sheet.left).coerceAtLeast(0),
    top = (clear.top - sheet.top).coerceAtLeast(0),
    right = (sheet.right - clear.right).coerceAtLeast(0),
    bottom = (sheet.bottom - clear.bottom).coerceAtLeast(0),
)

/**
 * A sheet that covers the screen and keeps its content clear of the status and navigation bars.
 *
 * Some phones start a dialog's window below the status bar yet leave it as tall as the screen, and tell it
 * about no bars at all, which pushed the bottom buttons off the screen. So the space to leave is measured
 * from where the sheet really is and what the main window says is clear.
 */
@Composable
fun FullScreenSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val main = LocalContext.current.activity()?.window?.decorView
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.apply {
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                if (Build.VERSION.SDK_INT >= 30) attributes = attributes.apply { fitInsetsTypes = 0 }
            }
        }
        var gap by remember { mutableStateOf(main?.let { clearOf(it) }?.let { sheetInsets(main.box(), it) } ?: ScreenBox(0, 0, 0, 0)) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        // Checked before each draw, because Android can move the window without the content changing.
        DisposableEffect(view, main) {
            val check = ViewTreeObserver.OnPreDrawListener {
                val clear = main?.let { clearOf(it) }
                if (clear != null && size != IntSize.Zero) {
                    val at = view.box()
                    gap = sheetInsets(ScreenBox(at.left, at.top, at.left + size.width, at.top + size.height), clear)
                }
                true
            }
            view.viewTreeObserver.addOnPreDrawListener(check)
            onDispose { view.viewTreeObserver.removeOnPreDrawListener(check) }
        }
        val pad = with(LocalDensity.current) {
            PaddingValues.Absolute(gap.left.toDp(), gap.top.toDp(), gap.right.toDp(), gap.bottom.toDp())
        }
        Column(
            Modifier
                .fillMaxSize()
                .onSizeChanged { size = it }
                .background(BQ.Shell)
                .padding(pad)
                .consumeWindowInsets(pad)
                .imePadding()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

private fun View.box(): ScreenBox {
    val at = IntArray(2).also { getLocationOnScreen(it) }
    return ScreenBox(at[0], at[1], at[0] + width, at[1] + height)
}

private fun clearOf(main: View): ScreenBox? {
    val bars = ViewCompat.getRootWindowInsets(main)
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()) ?: return null
    val b = main.box()
    return ScreenBox(b.left + bars.left, b.top + bars.top, b.right - bars.right, b.bottom - bars.bottom)
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
