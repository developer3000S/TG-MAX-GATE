package com.example.ui.bridge

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.domain.MessengerTarget

/**
 * Custom FrameLayout that keeps MAX & Telegram WebViews permanently attached to the
 * Activity window across all Compose tabs while ignoring touch events when covered.
 */
class TouchGateFrameLayout(context: Context) : FrameLayout(context) {
    var interactive: Boolean = false

    val singleLayer = FrameLayout(context)
    val splitRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }
    val splitDivider = View(context)

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (!interactive) return false
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean {
        if (!interactive) return true
        return super.onInterceptTouchEvent(ev)
    }
}

/**
 * Renders both WebViews inside a single permanently-attached host container.
 * Inactive WebViews stay attached (View.VISIBLE, alpha 0, non-interactive) so
 * Chromium never tears down the renderer, resets sessions, or drops WebSockets.
 */
@Composable
fun PersistentWebViewHost(
    bridgeManager: WebBridgeManager,
    bridgeState: WebBridgeState,
    isSessionsTabVisible: Boolean,
    activeTarget: MessengerTarget,
    splitMode: Boolean,
    topOffsetPx: Int,
    dividerColorArgb: Int,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TouchGateFrameLayout(ctx).apply {
                clipToPadding = false
                singleLayer.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                splitDivider.setBackgroundColor(dividerColorArgb)
                addView(singleLayer)
            }
        },
        update = { host ->
            host.interactive = isSessionsTabVisible
            host.descendantFocusability = if (isSessionsTabVisible) {
                ViewGroup.FOCUS_AFTER_DESCENDANTS
            } else {
                ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            host.alpha = if (isSessionsTabVisible) 1f else 0f
            host.importantForAccessibility = if (isSessionsTabVisible) {
                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            } else {
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }

            val topPad = if (isSessionsTabVisible) topOffsetPx.coerceAtLeast(0) else 0
            if (host.paddingTop != topPad) {
                host.setPadding(0, topPad, 0, 0)
            }

            val maxWv = bridgeManager.getMaxWebView()?.takeIf { bridgeState.maxAlive }
            val tgWv = bridgeManager.getTgWebView()?.takeIf { bridgeState.tgAlive }
            val useSplit = isSessionsTabVisible && splitMode && maxWv != null && tgWv != null

            if (useSplit) {
                if (host.splitRow.parent !== host) {
                    host.removeView(host.singleLayer)
                    host.addView(host.splitRow)
                }
                host.splitRow.visibility = View.VISIBLE
                host.splitDivider.setBackgroundColor(dividerColorArgb)

                if (maxWv.parent !== host.splitRow) {
                    (maxWv.parent as? ViewGroup)?.removeView(maxWv)
                    host.splitRow.addView(
                        maxWv,
                        0,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    )
                } else {
                    val lp = maxWv.layoutParams as? LinearLayout.LayoutParams
                    if (lp == null || lp.weight != 1f || lp.width != 0) {
                        maxWv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    }
                }
                if (host.splitDivider.parent !== host.splitRow) {
                    (host.splitDivider.parent as? ViewGroup)?.removeView(host.splitDivider)
                    val idx = (host.splitRow.indexOfChild(maxWv) + 1).coerceIn(0, host.splitRow.childCount)
                    host.splitRow.addView(
                        host.splitDivider,
                        idx,
                        LinearLayout.LayoutParams(2, ViewGroup.LayoutParams.MATCH_PARENT)
                    )
                }
                if (tgWv.parent !== host.splitRow) {
                    (tgWv.parent as? ViewGroup)?.removeView(tgWv)
                    host.splitRow.addView(
                        tgWv,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    )
                } else {
                    val lp = tgWv.layoutParams as? LinearLayout.LayoutParams
                    if (lp == null || lp.weight != 1f || lp.width != 0) {
                        tgWv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    }
                }
                styleWebViewSlot(maxWv, visible = true)
                styleWebViewSlot(tgWv, visible = true)
            } else {
                if (host.singleLayer.parent !== host) {
                    host.splitRow.removeAllViews()
                    host.removeView(host.splitRow)
                    host.addView(host.singleLayer)
                }
                host.singleLayer.visibility = View.VISIBLE

                attachToSingleLayer(host.singleLayer, maxWv)
                attachToSingleLayer(host.singleLayer, tgWv)

                val showMax = isSessionsTabVisible && activeTarget == MessengerTarget.MAX
                val showTg = isSessionsTabVisible && activeTarget == MessengerTarget.TELEGRAM

                if (maxWv != null) {
                    styleWebViewSlot(maxWv, visible = showMax)
                }
                if (tgWv != null) {
                    styleWebViewSlot(tgWv, visible = showTg)
                }
                // Bring the active WebView to the front so it receives touch/focus
                if (showMax && maxWv != null) maxWv.bringToFront()
                if (showTg && tgWv != null) tgWv.bringToFront()
            }
        }
    )
}

private fun attachToSingleLayer(container: FrameLayout, wv: WebView?) {
    if (wv == null) return
    if (wv.parent !== container) {
        (wv.parent as? ViewGroup)?.removeView(wv)
        container.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    } else if (wv.layoutParams !is FrameLayout.LayoutParams ||
        wv.layoutParams.width != ViewGroup.LayoutParams.MATCH_PARENT ||
        wv.layoutParams.height != ViewGroup.LayoutParams.MATCH_PARENT
    ) {
        wv.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }
}

private fun styleWebViewSlot(wv: WebView, visible: Boolean) {
    if (wv.visibility != View.VISIBLE) wv.visibility = View.VISIBLE
    wv.alpha = if (visible) 1f else 0f
    // Keep enabled=true so background DOM injection (execCommand/focus/click) works when covered;
    // TouchGateFrameLayout prevents accidental touch or focus stealing when hidden.
    wv.isEnabled = true
    wv.isFocusable = visible
    wv.isFocusableInTouchMode = visible
    wv.importantForAccessibility = if (visible) {
        View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    } else {
        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    if (visible) {
        runCatching { wv.onResume() }
    }
}
