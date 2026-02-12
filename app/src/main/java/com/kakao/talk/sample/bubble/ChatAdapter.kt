package com.kakao.talk.sample.bubble

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView

/**
 * 답장 관련 클릭 리스너 인터페이스
 */
interface ReplyClickListener {
    /** 인용 영역 클릭 시 원본 메시지로 이동 */
    fun onReplyQuoteClick(originalMessageId: Long)
    /** 댓글 더보기 칩 클릭 시 댓글 스레드 뷰 열기 */
    fun onReplyCountChipClick(message: ChatMessage)
    /** 원본 메시지 ID로 스레드 뷰 열기 */
    fun onOpenThreadByMessageId(originalMessageId: Long)
    /** 원본 메시지 ID로 스레드 뷰 열고 특정 댓글로 포커스 */
    fun onOpenThreadWithTargetReply(originalMessageId: Long, targetReplyId: Long)
    /** 스레드 루트의 댓글 수 조회 */
    fun getThreadReplyCount(messageId: Long): Int
}

/**
 * ChatLogAdapter 단순화.
 * 실제 코드에서는 ChatLogViewType enum으로 100+개 ViewType을 관리하고
 * ViewHolderCreator 패턴으로 ViewHolder를 생성함.
 *
 * 여기서는 MINE/OTHERS 두 가지만 처리.
 */
class ChatAdapter(
    private val replyClickListener: ReplyClickListener? = null
) : RecyclerView.Adapter<ChatAdapter.MessageViewHolder>() {

    private val messages = mutableListOf<ChatMessage>()
    private val pendingBounceIds = mutableSetOf<Long>()

    companion object {
        private const val VIEW_TYPE_MINE = 0
        private const val VIEW_TYPE_OTHERS = 1
        private const val PAYLOAD_CLEAR_PENDING = "clear_pending"
        private const val PAYLOAD_STATUS_UPDATE = "status_update"
    }

    override fun getItemViewType(position: Int): Int {
        return if (messages[position].isMine) VIEW_TYPE_MINE else VIEW_TYPE_OTHERS
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val layoutRes = when (viewType) {
            VIEW_TYPE_MINE -> R.layout.item_message_mine
            else -> R.layout.item_message_others
        }
        val view = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
        return MessageViewHolder(view)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        val message = messages[position]
        holder.bind(message, replyClickListener)

        if (pendingBounceIds.remove(message.id)) {
            holder.animateBounceIn()
        }
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            // payload가 있으면 해당 속성만 부분 갱신 (전체 rebind 스킵)
            if (payloads.contains(PAYLOAD_CLEAR_PENDING)) {
                holder.itemView.alpha = 1f
            }
            if (payloads.contains(PAYLOAD_STATUS_UPDATE)) {
                holder.bindStatus(messages[position])
            }
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun getItemCount() = messages.size

    /** 특정 위치의 메시지를 반환 */
    fun getMessage(position: Int): ChatMessage? {
        return if (position in messages.indices) messages[position] else null
    }

    /** 특정 ID의 메시지 위치를 반환 */
    fun getMessagePosition(messageId: Long): Int {
        return messages.indexOfFirst { it.id == messageId }
    }

    /** 특정 메시지의 댓글 수 업데이트 및 스레드 내 모든 메시지 새로고침 */
    fun updateReplyCount(messageId: Long, count: Int) {
        val index = messages.indexOfFirst { it.id == messageId }
        if (index >= 0) {
            messages[index].replyCount = count
            notifyItemChanged(index)
        }

        // 해당 스레드에 속한 모든 메시지도 새로고침 (댓글 칩 숫자 동기화)
        messages.forEachIndexed { idx, msg ->
            if (msg.replyTo != null) {
                // replyTo 체인을 따라가서 이 메시지가 해당 스레드에 속하는지 확인
                var currentId = msg.replyTo.messageId
                while (currentId != messageId) {
                    val parent = messages.find { it.id == currentId }
                    if (parent?.replyTo != null) {
                        currentId = parent.replyTo.messageId
                    } else {
                        break
                    }
                }
                if (currentId == messageId) {
                    notifyItemChanged(idx)
                }
            }
        }
    }

    /**
     * DiffUtil 기반 업데이트.
     * 실제 ChatLogAdapter.submitList()에서 DiffResult.dispatchUpdatesTo(this) 사용과 동일.
     */
    fun submitList(newMessages: List<ChatMessage>) {
        val oldIds = messages.map { it.id }.toSet()

        val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = messages.size
            override fun getNewListSize() = newMessages.size
            override fun areItemsTheSame(old: Int, new: Int) = messages[old].id == newMessages[new].id
            override fun areContentsTheSame(old: Int, new: Int) = messages[old] == newMessages[new]
        })

        // 기존 데이터가 있을 때만 새로 추가된 상대방 메시지에 바운스 예약
        // (초기 로드 시에는 바운스하지 않음)
        if (oldIds.isNotEmpty()) {
            for (msg in newMessages) {
                if (!msg.isMine && msg.id !in oldIds) {
                    pendingBounceIds.add(msg.id)
                }
            }
        }

        messages.clear()
        messages.addAll(newMessages)
        diffResult.dispatchUpdatesTo(this)
    }

    /** 특정 메시지의 전송 상태를 변경 (payload로 부분 갱신, 애니메이션 무관) */
    fun updateMessageStatus(messageId: Long, status: MessageStatus) {
        val index = messages.indexOfFirst { it.id == messageId }
        if (index >= 0) {
            messages[index].status = status
            notifyItemChanged(index, PAYLOAD_STATUS_UPDATE)
        }
    }

    /** 모든 pendingAnimation 플래그를 해제하고 visible로 전환 (payload로 부분 갱신) */
    fun clearPendingAnimation() {
        for (i in messages.indices) {
            if (messages[i].pendingAnimation) {
                messages[i] = messages[i].copy(pendingAnimation = false)
                notifyItemChanged(i, PAYLOAD_CLEAR_PENDING)
            }
        }
    }

    class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val bubble: TextView = itemView.findViewById(R.id.bubble)
        private val bubbleContainer: LinearLayout? = itemView.findViewById(R.id.bubble_container)
        private val chatTime: TextView = itemView.findViewById(R.id.chat_time)
        private val nickname: TextView? = itemView.findViewById(R.id.nickname)
        private val profile: ImageView? = itemView.findViewById(R.id.profile)
        private val replyQuoteContainer: LinearLayout? = itemView.findViewById(R.id.reply_quote_container)
        private val replySender: TextView? = itemView.findViewById(R.id.reply_sender)
        private val replyText: TextView? = itemView.findViewById(R.id.reply_text)
        private val replyCountChip: TextView? = itemView.findViewById(R.id.reply_count_chip)

        private companion object {
            const val BOUNCE_OFFSET_DP = 30f
            const val BOUNCE_DURATION_MS = 350L
            const val BOUNCE_OVERSHOOT = 1.5f
            const val MIN_REPLY_BUBBLE_WIDTH_DP = 140
        }

        fun bind(message: ChatMessage, replyClickListener: ReplyClickListener?) {
            // 진행 중인 애니메이션을 먼저 취소하여 값 충돌 방지
            itemView.animate().cancel()

            bubble.text = message.text
            bindStatus(message)
            nickname?.text = message.senderName

            // 답장 인용 영역 바인딩
            bindReplyQuote(message, replyClickListener)

            // 댓글 수 칩 바인딩
            bindReplyCountChip(message, replyClickListener)

            // 답장 말풍선 클릭 시 댓글뷰로 이동 (댓글 표시 꺼진 경우)
            bindBubbleClick(message, replyClickListener)

            // 재활용된 ViewHolder의 애니메이션 잔여 상태 초기화
            itemView.translationY = 0f
            itemView.alpha = if (message.pendingAnimation) 0f else 1f
        }

        private fun bindReplyQuote(message: ChatMessage, replyClickListener: ReplyClickListener?) {
            val replyInfo = message.replyTo
            val density = itemView.resources.displayMetrics.density

            if (replyInfo != null) {
                replyQuoteContainer?.visibility = View.VISIBLE
                replySender?.text = if (replyInfo.senderName.isEmpty()) "나" else replyInfo.senderName
                replyText?.text = replyInfo.text

                // 답장 말풍선 최소 크기 보장
                bubbleContainer?.minimumWidth = (MIN_REPLY_BUBBLE_WIDTH_DP * density).toInt()

                // 인용 영역 클릭 시 동작
                replyQuoteContainer?.setOnClickListener {
                    if (replyInfo.quoteReplyId != null) {
                        // 댓글뷰 내 댓글에 답장한 경우 → 채팅방에 원본이 없으므로 토스트 표시
                        android.widget.Toast.makeText(
                            itemView.context,
                            "원본 메시지로 이동할 수 없습니다",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        // 원문에 답장한 경우 → 채팅방 내 원본 메시지로 스크롤
                        replyClickListener?.onReplyQuoteClick(replyInfo.messageId)
                    }
                }
            } else {
                replyQuoteContainer?.visibility = View.GONE
                replyQuoteContainer?.setOnClickListener(null)
                // 일반 메시지는 최소 크기 제한 없음
                bubbleContainer?.minimumWidth = 0
            }
        }

        private fun bindReplyCountChip(message: ChatMessage, replyClickListener: ReplyClickListener?) {
            val context = itemView.context
            val showReplyChip = ReplyModeManager.isShowReplyChip(context)

            when {
                // 이 메시지에 댓글이 달린 경우 (원문 "댓글 N개 더보기" - 항상 표시)
                message.replyCount > 0 -> {
                    replyCountChip?.visibility = View.VISIBLE
                    replyCountChip?.text = "댓글 ${message.replyCount}개 더보기"
                    replyCountChip?.setOnClickListener {
                        replyClickListener?.onReplyCountChipClick(message)
                    }
                }
                // 이 메시지가 다른 메시지에 대한 답장인 경우 (설정에 따라 표시/숨김)
                message.replyTo != null && showReplyChip -> {
                    replyCountChip?.visibility = View.VISIBLE
                    // 스레드 루트의 댓글 수 조회하여 표시
                    val count = replyClickListener?.getThreadReplyCount(message.replyTo.messageId) ?: 0
                    replyCountChip?.text = if (count > 0) "댓글 ${count}개" else "댓글 보기"
                    replyCountChip?.setOnClickListener {
                        // 원본 메시지의 스레드 뷰 열기
                        replyClickListener?.onOpenThreadByMessageId(message.replyTo.messageId)
                    }
                }
                else -> {
                    replyCountChip?.visibility = View.GONE
                    replyCountChip?.setOnClickListener(null)
                }
            }
        }

        /**
         * 답장 말풍선 클릭 처리
         * "댓글 표시" 설정이 꺼진 경우, 답장 말풍선 클릭 시 댓글뷰로 이동
         */
        private fun bindBubbleClick(message: ChatMessage, replyClickListener: ReplyClickListener?) {
            val context = itemView.context
            val showReplyChip = ReplyModeManager.isShowReplyChip(context)

            // "댓글 표시" 꺼짐 + 답장 메시지인 경우에만 클릭 리스너 설정
            if (!showReplyChip && message.replyTo != null) {
                bubbleContainer?.setOnClickListener {
                    replyClickListener?.onOpenThreadByMessageId(message.replyTo.messageId)
                }
            } else {
                bubbleContainer?.setOnClickListener(null)
            }
        }

        fun bindStatus(message: ChatMessage) {
            chatTime.text = if (message.isMine && message.status == MessageStatus.SENDING) {
                "전송 중"
            } else {
                message.timestamp
            }
        }

        fun animateBounceIn() {
            itemView.animate().cancel()

            val offsetPx = BOUNCE_OFFSET_DP * itemView.resources.displayMetrics.density
            itemView.translationY = offsetPx
            itemView.alpha = 0f
            itemView.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(BOUNCE_DURATION_MS)
                .setInterpolator(OvershootInterpolator(BOUNCE_OVERSHOOT))
                .start()
        }
    }
}