package com.kakao.talk.sample.bubble

import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.min

/**
 * 메시지 스와이프 답장 콜백.
 * 오른쪽으로 스와이프하면 답장 모드로 진입.
 */
class SwipeToReplyCallback(
    private val onReplySwipe: (position: Int) -> Unit
) : ItemTouchHelper.Callback() {

    companion object {
        private const val SWIPE_THRESHOLD = 100f // dp
        private const val REPLY_ICON_MARGIN = 24f // dp
        private const val REPLY_ICON_SIZE = 24f // dp
    }

    private var swipeTriggered = false
    private var replyIcon: Drawable? = null

    override fun getMovementFlags(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder
    ): Int {
        // 왼쪽으로 스와이프만 허용 (END → START)
        return makeMovementFlags(0, ItemTouchHelper.START)
    }

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean = false

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        // 스와이프 완료 시 호출되지 않도록 getSwipeThreshold를 높게 설정
    }

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float {
        // 절대 스와이프 완료되지 않도록 (onSwiped 호출 방지)
        return Float.MAX_VALUE
    }

    override fun getSwipeEscapeVelocity(defaultValue: Float): Float {
        return Float.MAX_VALUE
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        val itemView = viewHolder.itemView
        val density = recyclerView.resources.displayMetrics.density
        val thresholdPx = SWIPE_THRESHOLD * density
        val iconMarginPx = REPLY_ICON_MARGIN * density
        val iconSizePx = (REPLY_ICON_SIZE * density).toInt()

        // 왼쪽 스와이프이므로 dX가 음수, 절댓값 사용
        val absDx = abs(dX)
        // 스와이프 거리 제한
        val clampedDx = min(absDx, thresholdPx * 1.2f)

        // 뷰 이동 (왼쪽으로)
        itemView.translationX = -clampedDx

        // 답장 아이콘 그리기 (오른쪽에 표시)
        if (clampedDx > 0) {
            if (replyIcon == null) {
                replyIcon = ContextCompat.getDrawable(recyclerView.context, R.drawable.ic_reply)
            }

            replyIcon?.let { icon ->
                val progress = min(clampedDx / thresholdPx, 1f)
                val alpha = (progress * 255).toInt()
                icon.alpha = alpha

                // 아이콘을 오른쪽에 표시
                val iconRight = itemView.right - iconMarginPx.toInt()
                val iconLeft = iconRight - iconSizePx
                val iconTop = itemView.top + (itemView.height - iconSizePx) / 2
                val iconBottom = iconTop + iconSizePx

                icon.setBounds(iconLeft, iconTop, iconRight, iconBottom)
                icon.draw(c)
            }

            // 임계값 도달 시 햅틱 피드백 + 콜백
            if (clampedDx >= thresholdPx && !swipeTriggered && isCurrentlyActive) {
                swipeTriggered = true
                itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onReplySwipe(viewHolder.bindingAdapterPosition)
            }
        }

        // 스와이프가 끝나면 플래그 리셋
        if (!isCurrentlyActive) {
            swipeTriggered = false
        }
    }

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
        viewHolder.itemView.translationX = 0f
        swipeTriggered = false
    }
}
