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
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.addTextChangedListener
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
    private lateinit var settingsButton: ImageView
    private lateinit var replyEditText: EditText
    private lateinit var sendButton: ImageView
    private lateinit var sendToChatCheckbox: CheckBox

    private val replies = mutableListOf<ThreadReply>()
    private lateinit var adapter: ThreadReplyAdapter
    private var originalMessageId: Long = 0
    private var currentReplyCount: Int = 0
    private var pendingChatMessage: String? = null  // 채팅방에 보낼 메시지 저장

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
        replyEditText = findViewById(R.id.reply_edit_text)
        sendButton = findViewById(R.id.send_button)
        sendToChatCheckbox = findViewById(R.id.send_to_chat_checkbox)

        backButton.setOnClickListener { finish() }

        settingsButton = findViewById(R.id.settings_button)
        settingsButton.setOnClickListener { showReplyModeMenu() }

        adapter = ThreadReplyAdapter(replies)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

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

        val newReply = ThreadReply(
            id = System.currentTimeMillis(),
            text = text,
            senderName = "나",
            timestamp = currentTime(),
            isMine = true
        )

        replies.add(newReply)
        adapter.notifyItemInserted(replies.size - 1)
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }

        // 댓글 수 증가 및 업데이트
        currentReplyCount++
        updateReplyCount()

        replyEditText.text.clear()

        // 체크박스가 체크되어 있으면 채팅방에 보낼 메시지 저장, 아니면 초기화
        pendingChatMessage = if (sendToChatCheckbox.isChecked) text else null

        // 결과 업데이트
        updateResult()

        // 자동 응답 (테스트용)
        scheduleAutoReply(text)
    }

    /** 테스트용 자동 응답 */
    private fun scheduleAutoReply(originalText: String) {
        recyclerView.postDelayed({
            val autoReply = ThreadReply(
                id = System.currentTimeMillis(),
                text = "\"$originalText\" 댓글을 받았습니다!",
                senderName = intent.getStringExtra(EXTRA_SENDER_NAME) ?: "상대방",
                timestamp = currentTime(),
                isMine = false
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

    /**
     * 답장 모드 설정 메뉴 표시
     */
    private fun showReplyModeMenu() {
        val popup = PopupMenu(this, settingsButton)
        popup.menuInflater.inflate(R.menu.menu_reply_mode, popup.menu)

        // 현재 선택된 모드 표시
        val currentMode = ReplyModeManager.getReplyMode(this)
        val menuItemId = when (currentMode) {
            ReplyModeManager.ReplyMode.PLAN_A -> R.id.menu_plan_a
            ReplyModeManager.ReplyMode.PLAN_B -> R.id.menu_plan_b
            ReplyModeManager.ReplyMode.LEGACY -> R.id.menu_legacy
        }
        popup.menu.findItem(menuItemId)?.let {
            it.title = "${it.title} (선택됨)"
        }

        popup.setOnMenuItemClickListener { menuItem ->
            val newMode = when (menuItem.itemId) {
                R.id.menu_plan_a -> ReplyModeManager.ReplyMode.PLAN_A
                R.id.menu_plan_b -> ReplyModeManager.ReplyMode.PLAN_B
                R.id.menu_legacy -> ReplyModeManager.ReplyMode.LEGACY
                else -> return@setOnMenuItemClickListener false
            }

            ReplyModeManager.setReplyMode(this, newMode)
            Toast.makeText(this, "${newMode.displayName} 모드로 변경되었습니다", Toast.LENGTH_SHORT).show()
            true
        }

        popup.show()
    }
}

data class ThreadReply(
    val id: Long,
    val text: String,
    val senderName: String,
    val timestamp: String,
    val isMine: Boolean,
    val quoteText: String? = null,
    val quoteSender: String? = null
) : java.io.Serializable

class ThreadReplyAdapter(
    private val replies: List<ThreadReply>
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
        holder.bind(replies[position])
    }

    override fun getItemCount() = replies.size

    class ReplyViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val bubble: TextView = itemView.findViewById(R.id.reply_bubble)
        private val time: TextView = itemView.findViewById(R.id.reply_time)
        private val nickname: TextView? = itemView.findViewById(R.id.nickname)
        private val quoteContainer: LinearLayout? = itemView.findViewById(R.id.quote_container)
        private val quoteSender: TextView? = itemView.findViewById(R.id.quote_sender)
        private val quoteText: TextView? = itemView.findViewById(R.id.quote_text)

        fun bind(reply: ThreadReply) {
            bubble.text = reply.text
            time.text = reply.timestamp
            nickname?.text = reply.senderName

            // 인용 영역 (대댓글)
            if (reply.quoteText != null) {
                quoteContainer?.visibility = View.VISIBLE
                quoteSender?.text = reply.quoteSender ?: ""
                quoteText?.text = reply.quoteText
            } else {
                quoteContainer?.visibility = View.GONE
            }
        }
    }
}
