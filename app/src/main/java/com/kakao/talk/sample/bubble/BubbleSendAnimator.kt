package com.kakao.talk.sample.bubble

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.recyclerview.widget.RecyclerView

/**
 * 메시지 전송 시 입력창 → 채팅 리스트로 말풍선이 날아가는 애니메이션.
 *
 * ## 동작 원리
 *
 * ```
 * [Phase 1] Ghost Bubble 생성
 *   - EditText 위치에 동일한 스타일의 임시 말풍선(Ghost)을 overlay에 배치
 *   - EditText는 즉시 비움
 *
 * [Phase 2] 이동 애니메이션
 *   - Ghost Bubble을 EditText 위치 → RecyclerView 하단 위치로 translationY
 *   - 동시에 scaleX/Y 축소 → 확대 (Overshoot 효과)
 *   - RecyclerView에는 실제 아이템 추가 (alpha=0, pendingAnimation=true)
 *
 * [Phase 3] 착지 & 전환
 *   - 애니메이션 종료 시 Ghost Bubble 제거
 *   - RecyclerView의 실제 아이템을 alpha=1로 fade-in
 * ```
 *
 * ## 실제 코드와의 매핑
 *
 * - overlay → chat_room_fragment.xml의 FrameLayout을 추가하거나 DecorView 사용
 * - Ghost Bubble → chat_room_item_me_text.xml의 bubble 부분만 inflate
 * - RecyclerView scroll → ChatLogRecyclerView.scrollToBottom()
 * - 아이템 추가 → ChatLogAdapter.submitList() + DiffUtil
 * - itemAnimator = null 유지 (기존 설정), Ghost 방식으로 대체
 */
class BubbleSendAnimator(
    private val overlay: FrameLayout,
    private val recyclerView: RecyclerView,
    private val editText: View,
    private val adapter: ChatAdapter
) {
    companion object {
        private const val ANIM_DURATION_MS = 380L
        private const val GHOST_SCALE_START = 0.6f
        private const val GHOST_SCALE_END = 1.0f
        private const val GHOST_ALPHA_START = 0.5f
    }

    private var isAnimating = false

    /**
     * 전송 애니메이션 실행.
     *
     * @param messageText 전송할 텍스트
     * @param onAddMessage Ghost 생성 직후 호출 - 실제 메시지를 adapter에 추가하는 콜백
     * @param onComplete 전체 애니메이션 완료 후 콜백
     */
    fun animateSend(
        messageText: String,
        onAddMessage: () -> Unit,
        onComplete: () -> Unit = {}
    ) {
        if (isAnimating) {
            // 애니메이션 중이면 즉시 추가하고 pending 상태 해제
            onAddMessage()
            adapter.clearPendingAnimation()
            onComplete()
            return
        }
        isAnimating = true

        // === Phase 1: Ghost Bubble 생성 및 위치 계산 ===

        val ghostView = createGhostBubble(messageText)
        overlay.addView(ghostView)

        val bubble = ghostView.findViewById<View>(R.id.bubble)

        // EditText의 화면상 위치 (overlay 기준 상대좌표)
        val editTextLoc = IntArray(2)
        val overlayLoc = IntArray(2)
        editText.getLocationInWindow(editTextLoc)
        overlay.getLocationInWindow(overlayLoc)

        // Ghost 내부 bubble의 텍스트 위치와 EditText 텍스트 위치를 정렬
        val startX = editTextLoc[0] - overlayLoc[0] + editText.paddingLeft - bubble.left - bubble.paddingLeft
        val startY = editTextLoc[1] - overlayLoc[1] + editText.paddingTop - bubble.top - bubble.paddingTop

        // RecyclerView 하단 (새 메시지가 표시될 위치) - fallback용
        val recyclerLoc = IntArray(2)
        recyclerView.getLocationInWindow(recyclerLoc)

        val targetX = recyclerLoc[0] - overlayLoc[0]
        val targetY = recyclerLoc[1] - overlayLoc[1] + recyclerView.height - ghostView.measuredHeight

        // Ghost 초기 위치 및 상태 설정
        ghostView.x = startX.toFloat()
        ghostView.y = startY.toFloat()
        ghostView.alpha = GHOST_ALPHA_START
        ghostView.scaleX = GHOST_SCALE_START
        ghostView.scaleY = GHOST_SCALE_START

        // === Phase 2: 애니메이션 실행 ===

        // 실제 메시지를 adapter에 추가 (pendingAnimation=true → 투명)
        onAddMessage()

        // RecyclerView가 레이아웃 완료된 후 정확한 target 위치 계산
        recyclerView.post {
            // 실제 아이템의 최종 위치를 찾아서 target으로 사용
            val lastHolder = recyclerView.findViewHolderForAdapterPosition(adapter.itemCount - 1)
            val finalTargetY: Float
            val finalTargetX: Float

            if (lastHolder != null) {
                // Ghost와 ItemView가 동일 레이아웃이므로 root 정렬만으로 bubble이 일치
                val holderLoc = IntArray(2)
                lastHolder.itemView.getLocationInWindow(holderLoc)
                finalTargetX = (holderLoc[0] - overlayLoc[0]).toFloat()
                finalTargetY = (holderLoc[1] - overlayLoc[1]).toFloat()
            } else {
                finalTargetX = targetX.toFloat()
                finalTargetY = targetY.toFloat()
            }

            val moveX = ObjectAnimator.ofFloat(ghostView, View.X, ghostView.x, finalTargetX)
            val moveY = ObjectAnimator.ofFloat(ghostView, View.Y, ghostView.y, finalTargetY)

            // 축소 → 확대 효과 (살짝 줄었다가 원래 크기로)
            val scaleX = ObjectAnimator.ofFloat(ghostView, View.SCALE_X, GHOST_SCALE_START, GHOST_SCALE_END)
            val scaleY = ObjectAnimator.ofFloat(ghostView, View.SCALE_Y, GHOST_SCALE_START, GHOST_SCALE_END)

            // 시작 시 투명 → 도착 시 완전 불투명 (떠오르는 효과)
            val alpha = ObjectAnimator.ofFloat(ghostView, View.ALPHA, GHOST_ALPHA_START, 1.0f)

            val animatorSet = AnimatorSet().apply {
                playTogether(moveX, moveY, scaleX, scaleY, alpha)
                duration = ANIM_DURATION_MS
                interpolator = FastOutSlowInInterpolator()
            }

            animatorSet.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    // === Phase 3: 착지 ===

                    // 실제 아이템을 먼저 보이게 한 뒤 Ghost 제거 (깜빡임 방지)
                    adapter.clearPendingAnimation()

                    overlay.removeView(ghostView)

                    isAnimating = false
                    onComplete()
                }
            })

            animatorSet.start()
        }
    }

    /**
     * Ghost Bubble View 생성.
     * ghost_bubble_mine.xml을 inflate하고 텍스트 설정 후 measure.
     */
    private fun createGhostBubble(text: String): View {
        val ghostView = LayoutInflater.from(overlay.context)
            .inflate(R.layout.item_message_mine, overlay, false)

        ghostView.findViewById<TextView>(R.id.bubble).text = text
        ghostView.findViewById<View>(R.id.chat_time).visibility = View.INVISIBLE

        // RecyclerView와 동일한 폭(EXACTLY)으로 measure → 줄바꿈·크기 완전 일치
        ghostView.measure(
            View.MeasureSpec.makeMeasureSpec(recyclerView.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        ghostView.layout(0, 0, ghostView.measuredWidth, ghostView.measuredHeight)

        // scale 기준점을 bubble 중심으로
        val bubble = ghostView.findViewById<View>(R.id.bubble)
        ghostView.pivotX = bubble.left + bubble.measuredWidth / 2f
        ghostView.pivotY = bubble.top + bubble.measuredHeight / 2f

        return ghostView
    }

}