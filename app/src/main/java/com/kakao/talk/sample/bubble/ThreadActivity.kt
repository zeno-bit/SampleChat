package com.kakao.talk.sample.bubble

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 댓글 스레드 뷰 Activity.
 * 원본 메시지와 해당 메시지에 대한 답장(댓글)들을 표시.
 */
class ThreadActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_MESSAGE_TEXT = "message_text"
        const val EXTRA_SENDER_NAME = "sender_name"
        const val EXTRA_IS_MINE = "is_mine"
        const val EXTRA_TIMESTAMP = "timestamp"
        const val EXTRA_REPLY_COUNT = "reply_count"
        const val EXTRA_REPLIES = "replies"

        // Result extras
        const val RESULT_REPLY_TEXT = "reply_text"
        const val RESULT_ORIGINAL_MESSAGE_ID = "original_message_id"
        const val RESULT_ORIGINAL_MESSAGE_TEXT = "original_message_text"
        const val RESULT_ORIGINAL_SENDER_NAME = "original_sender_name"
        const val RESULT_UPDATED_REPLY_COUNT = "updated_reply_count"
        const val RESULT_REPLIES = "result_replies"
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var scrollView: androidx.core.widget.NestedScrollView
    private lateinit var originalBubble: TextView
    private lateinit var originalSender: TextView
    private lateinit var originalTime: TextView
    private lateinit var originalProfile: ImageView
    private lateinit var originalMessageContainer: View
    private lateinit var dateDivider: TextView
    private lateinit var replyCountLabel: TextView
    private lateinit var backButton: ImageView
    private lateinit var titleText: TextView
    private lateinit var replyEditText: EditText
    private lateinit var sendButton: ImageView
    private lateinit var sendToChatCheckbox: CheckBox

    // B안: 답장 미리보기 UI
    private lateinit var replyPreviewContainer: LinearLayout
    private lateinit var replyPreviewSender: TextView
    private lateinit var replyPreviewText: TextView
    private lateinit var replyPreviewClose: ImageView
    private lateinit var sendToChatContainer: LinearLayout

    private val replies = mutableListOf<ThreadReply>()
    private lateinit var adapter: ThreadReplyAdapter
    private var originalMessageId: Long = 0
    private var currentReplyCount: Int = 0
    private var pendingChatMessage: String? = null  // 채팅방에 보낼 메시지 저장

    // B안: 답장 대상 댓글
    private var replyTargetReply: ThreadReply? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_thread)

        initViews()
        loadOriginalMessage()
        setupInput()
        loadReplies()
    }

    private fun initViews() {
        scrollView = findViewById(R.id.scroll_view)
        recyclerView = findViewById(R.id.replies_recycler)
        originalBubble = findViewById(R.id.original_bubble)
        originalSender = findViewById(R.id.original_sender)
        originalTime = findViewById(R.id.original_time)
        originalProfile = findViewById(R.id.original_profile)
        originalMessageContainer = findViewById(R.id.original_message_container)
        dateDivider = findViewById(R.id.date_divider)
        replyCountLabel = findViewById(R.id.reply_count_label)
        backButton = findViewById(R.id.back_button)
        titleText = findViewById(R.id.title_text)
        replyEditText = findViewById(R.id.reply_edit_text)
        sendButton = findViewById(R.id.send_button)
        sendToChatCheckbox = findViewById(R.id.send_to_chat_checkbox)

        // B안: 답장 미리보기 UI
        replyPreviewContainer = findViewById(R.id.reply_preview_container)
        replyPreviewSender = findViewById(R.id.reply_preview_sender)
        replyPreviewText = findViewById(R.id.reply_preview_text)
        replyPreviewClose = findViewById(R.id.reply_preview_close)
        replyPreviewClose.setOnClickListener { exitReplyMode() }

        // B안: 채팅방에도 보내기 체크박스 (상시 노출)
        sendToChatContainer = findViewById(R.id.send_to_chat_container)
        val mode = ReplyModeManager.getReplyMode(this)
        if (mode == ReplyModeManager.ReplyMode.PLAN_B) {
            sendToChatContainer.visibility = View.VISIBLE
        }

        backButton.setOnClickListener { finish() }

        // 현재 모드 표시
        updateTitle()

        adapter = ThreadReplyAdapter(replies) { quoteReplyId ->
            // 인용 영역 클릭 시 원문으로 스크롤
            if (quoteReplyId == null) {
                // 스레드 원문(상단)으로 스크롤
                scrollView.smoothScrollTo(0, 0)
            } else {
                // 인용된 댓글로 스크롤
                val position = replies.indexOfFirst { it.id == quoteReplyId }
                if (position >= 0) {
                    val viewHolder = recyclerView.findViewHolderForAdapterPosition(position)
                    if (viewHolder != null) {
                        // 화면에 보이는 경우 직접 스크롤
                        val targetY = viewHolder.itemView.top + recyclerView.top
                        scrollView.smoothScrollTo(0, targetY)
                    } else {
                        // 화면에 없는 경우 먼저 해당 위치로 스크롤
                        recyclerView.scrollToPosition(position)
                        recyclerView.post {
                            val vh = recyclerView.findViewHolderForAdapterPosition(position)
                            vh?.let {
                                val targetY = it.itemView.top + recyclerView.top
                                scrollView.smoothScrollTo(0, targetY)
                            }
                        }
                    }
                    // 하이라이트 효과
                    recyclerView.postDelayed({
                        recyclerView.findViewHolderForAdapterPosition(position)?.itemView?.let { view ->
                            view.animate()
                                .alpha(0.5f)
                                .setDuration(100)
                                .withEndAction {
                                    view.animate().alpha(1f).setDuration(200).start()
                                }
                                .start()
                        }
                    }, 300)
                }
            }
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        // B안: 댓글 스와이프로 답장 모드 진입
        setupSwipeToReply()

        // 오늘 날짜 표시
        val dateFormat = SimpleDateFormat("yyyy년 M월 d일 EEEE", Locale.KOREAN)
        dateDivider.text = dateFormat.format(Date())
    }

    private fun loadOriginalMessage() {
        originalMessageId = intent.getLongExtra(EXTRA_MESSAGE_ID, 0)
        val messageText = intent.getStringExtra(EXTRA_MESSAGE_TEXT) ?: ""
        val senderName = intent.getStringExtra(EXTRA_SENDER_NAME) ?: ""
        val isMine = intent.getBooleanExtra(EXTRA_IS_MINE, false)
        val timestamp = intent.getStringExtra(EXTRA_TIMESTAMP) ?: ""
        currentReplyCount = intent.getIntExtra(EXTRA_REPLY_COUNT, 0)

        originalBubble.text = messageText
        originalSender.text = if (isMine) "나" else senderName
        originalTime.text = timestamp

        // 내 메시지인 경우 레이아웃 조정 (프로필 숨기고 말풍선 오른쪽 정렬)
        if (isMine) {
            originalBubble.setBackgroundResource(R.drawable.bg_bubble_mine)
            originalProfile.visibility = View.GONE
            // 오른쪽 정렬을 위해 원본 메시지 컨테이너의 gravity 변경
            (originalMessageContainer as? android.widget.LinearLayout)?.gravity =
                android.view.Gravity.END
        }
    }

    private fun setupInput() {
        sendButton.isEnabled = false

        replyEditText.addTextChangedListener { text ->
            sendButton.isEnabled = !text.isNullOrBlank()
        }

        sendButton.setOnClickListener {
            sendReply()
        }

        replyEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND && replyEditText.text.isNotBlank()) {
                sendReply()
                true
            } else {
                false
            }
        }
    }

    private fun sendReply() {
        val text = replyEditText.text.toString().trim()
        if (text.isEmpty()) return

        val mode = ReplyModeManager.getReplyMode(this)
        val isSendToChat = mode == ReplyModeManager.ReplyMode.PLAN_B && sendToChatCheckbox.isChecked

        // B안: 스와이프로 답장 모드에 진입한 경우에만 인용 표시
        // 단, "채팅방에도 보내기" 체크 시에는 댓글뷰에서 일반 말풍선으로 표시
        val quoteText: String?
        val quoteSender: String?
        val quoteReplyId: Long?

        if (mode == ReplyModeManager.ReplyMode.PLAN_B && replyTargetReply != null && !isSendToChat) {
            // 답장 모드 + 채팅방에 안보냄: 선택한 댓글에 대한 대댓글
            quoteText = replyTargetReply!!.text
            quoteSender = replyTargetReply!!.senderName
            quoteReplyId = replyTargetReply!!.id
        } else {
            // 일반 말풍선 (답장 모드 아님, A안/기존, 또는 채팅방에도 보내기)
            quoteText = null
            quoteSender = null
            quoteReplyId = null
        }

        val newReply = ThreadReply(
            id = System.currentTimeMillis(),
            text = text,
            senderName = "나",
            timestamp = currentTime(),
            isMine = true,
            quoteText = quoteText,
            quoteSender = quoteSender,
            quoteReplyId = quoteReplyId
        )

        replies.add(newReply)
        adapter.notifyItemInserted(replies.size - 1)
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }

        // 댓글 수 증가 및 업데이트
        currentReplyCount++
        updateReplyCount()

        replyEditText.text.clear()

        // B안에서 체크박스가 체크되어 있으면 채팅방에도 보내기
        pendingChatMessage = if (isSendToChat) text else null

        // 답장 모드 종료
        exitReplyMode()

        // 결과 업데이트
        updateResult()

        // 자동 응답 (테스트용)
        scheduleAutoReply(text)
    }

    /** 테스트용 자동 응답 */
    private fun scheduleAutoReply(originalText: String) {
        recyclerView.postDelayed({
            // 봇 자동응답은 인용 없이 일반 말풍선으로
            val autoReply = ThreadReply(
                id = System.currentTimeMillis(),
                text = "\"$originalText\" 댓글을 받았습니다!",
                senderName = intent.getStringExtra(EXTRA_SENDER_NAME) ?: "상대방",
                timestamp = currentTime(),
                isMine = false,
                quoteText = null,
                quoteSender = null
            )

            replies.add(autoReply)
            adapter.notifyItemInserted(replies.size - 1)
            scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }

            // 댓글 수 증가 및 업데이트
            currentReplyCount++
            updateReplyCount()

            // 결과 업데이트
            updateResult()
        }, 1500)
    }

    private fun updateResult() {
        val resultIntent = android.content.Intent().apply {
            putExtra(RESULT_UPDATED_REPLY_COUNT, currentReplyCount)
            putExtra(RESULT_ORIGINAL_MESSAGE_ID, originalMessageId)
            putExtra(RESULT_REPLIES, ArrayList(replies))

            // pendingChatMessage가 있으면 채팅방에 메시지 전송
            // 채팅방에서는 항상 스레드 원문에 답장하는 것으로 표시
            pendingChatMessage?.let { text ->
                putExtra(RESULT_REPLY_TEXT, text)
                putExtra(RESULT_ORIGINAL_MESSAGE_TEXT, intent.getStringExtra(EXTRA_MESSAGE_TEXT))
                putExtra(RESULT_ORIGINAL_SENDER_NAME, intent.getStringExtra(EXTRA_SENDER_NAME))
            }
        }
        setResult(RESULT_OK, resultIntent)
    }

    @Suppress("UNCHECKED_CAST")
    private fun loadReplies() {
        // 기존 댓글 데이터 로드
        val existingReplies = intent.getSerializableExtra(EXTRA_REPLIES) as? ArrayList<ThreadReply>
        if (existingReplies != null) {
            replies.addAll(existingReplies)
            adapter.notifyDataSetChanged()
        }
        updateReplyCount()
    }

    private fun updateReplyCount() {
        if (currentReplyCount > 0) {
            replyCountLabel.text = "댓글 ${currentReplyCount}개"
            replyCountLabel.visibility = View.VISIBLE
        } else {
            replyCountLabel.visibility = View.GONE
        }
    }

    private fun currentTime(): String {
        return SimpleDateFormat("a h:mm", Locale.KOREAN).format(Date())
    }

    private fun updateTitle() {
        val mode = ReplyModeManager.getReplyMode(this)
        val modeLabel = when (mode) {
            ReplyModeManager.ReplyMode.PLAN_A -> "(A안)"
            ReplyModeManager.ReplyMode.PLAN_B -> "(B안)"
            ReplyModeManager.ReplyMode.LEGACY -> "(기존)"
        }
        titleText.text = "댓글 $modeLabel"
    }

    /**
     * B안: 댓글 스와이프로 답장 모드 진입
     */
    private fun setupSwipeToReply() {
        val mode = ReplyModeManager.getReplyMode(this)
        if (mode != ReplyModeManager.ReplyMode.PLAN_B) return

        val swipeCallback = SwipeToReplyCallback { position ->
            if (position in replies.indices) {
                enterReplyMode(replies[position])
            }
        }
        ItemTouchHelper(swipeCallback).attachToRecyclerView(recyclerView)
    }

    /**
     * B안: 답장 모드 진입
     */
    private fun enterReplyMode(reply: ThreadReply) {
        replyTargetReply = reply

        replyPreviewSender.text = if (reply.isMine) "나에게 답장" else "${reply.senderName}에게 답장"
        replyPreviewText.text = reply.text
        replyPreviewContainer.visibility = View.VISIBLE

        replyEditText.requestFocus()
    }

    /**
     * B안: 답장 모드 종료
     */
    private fun exitReplyMode() {
        replyTargetReply = null
        replyPreviewContainer.visibility = View.GONE
    }
}

data class ThreadReply(
    val id: Long,
    val text: String,
    val senderName: String,
    val timestamp: String,
    val isMine: Boolean,
    val quoteText: String? = null,
    val quoteSender: String? = null,
    val quoteReplyId: Long? = null  // 인용한 댓글의 ID (null이면 원문 인용)
) : java.io.Serializable

class ThreadReplyAdapter(
    private val replies: List<ThreadReply>,
    private val onQuoteClick: ((quoteReplyId: Long?) -> Unit)? = null  // 인용 영역 클릭 콜백 (null이면 원문)
) : RecyclerView.Adapter<ThreadReplyAdapter.ReplyViewHolder>() {

    companion object {
        private const val VIEW_TYPE_MINE = 0
        private const val VIEW_TYPE_OTHERS = 1
    }

    override fun getItemViewType(position: Int): Int {
        return if (replies[position].isMine) VIEW_TYPE_MINE else VIEW_TYPE_OTHERS
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ReplyViewHolder {
        val layoutRes = when (viewType) {
            VIEW_TYPE_MINE -> R.layout.item_thread_reply_mine
            else -> R.layout.item_thread_reply_others
        }
        val view = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
        return ReplyViewHolder(view)
    }

    override fun onBindViewHolder(holder: ReplyViewHolder, position: Int) {
        val reply = replies[position]
        holder.bind(reply) { onQuoteClick?.invoke(reply.quoteReplyId) }
    }

    override fun getItemCount() = replies.size

    class ReplyViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val bubble: TextView = itemView.findViewById(R.id.reply_bubble)
        private val time: TextView = itemView.findViewById(R.id.reply_time)
        private val nickname: TextView? = itemView.findViewById(R.id.nickname)
        private val bubbleContainer: LinearLayout? = itemView.findViewById(R.id.bubble_container)
        private val quoteContainer: LinearLayout? = itemView.findViewById(R.id.quote_container)
        private val quoteSender: TextView? = itemView.findViewById(R.id.quote_sender)
        private val quoteText: TextView? = itemView.findViewById(R.id.quote_text)
        private val replyIcon: ImageView? = itemView.findViewById(R.id.reply_icon)

        fun bind(reply: ThreadReply, onQuoteClick: (() -> Unit)?) {
            bubble.text = reply.text
            time.text = reply.timestamp
            nickname?.text = reply.senderName

            // 인용 영역 (대댓글) + 답장 아이콘
            if (reply.quoteText != null) {
                quoteContainer?.visibility = View.VISIBLE
                quoteSender?.text = reply.quoteSender ?: ""
                quoteText?.text = reply.quoteText
                replyIcon?.visibility = View.VISIBLE
                // 인용이 있을 때 말풍선 최소 크기 설정 (채팅방과 동일)
                bubbleContainer?.minimumWidth = (160 * itemView.context.resources.displayMetrics.density).toInt()
                // 인용 영역 탭 시 원문으로 스크롤
                quoteContainer?.setOnClickListener {
                    onQuoteClick?.invoke()
                }
            } else {
                quoteContainer?.visibility = View.GONE
                replyIcon?.visibility = View.GONE
                bubbleContainer?.minimumWidth = 0
                quoteContainer?.setOnClickListener(null)
            }
        }
    }
}
