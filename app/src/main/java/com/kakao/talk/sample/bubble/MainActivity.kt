package com.kakao.talk.sample.bubble

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kakao.talk.sample.bubble.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ChatRoomFragment 단순화 버전.
 *
 * 실제 구조 매핑:
 * - ChatRoomFragment → MainActivity
 * - ChatLogRecyclerView → recyclerView (itemAnimator = null)
 * - ChatLogAdapter → ChatAdapter (DiffUtil 기반)
 * - ChatRoomEditText → editText
 * - InputComponent/InputViewModel → sendMessage()
 * - animation_overlay → Ghost Bubble이 날아다니는 레이어
 * - BubbleSendAnimator → 전송 애니메이션 전체 오케스트레이션
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var recyclerView: RecyclerView
    private lateinit var editText: EditText
    private lateinit var sendButton: ImageView
    private lateinit var animationOverlay: FrameLayout
    private lateinit var adapter: ChatAdapter
    private lateinit var bubbleAnimator: BubbleSendAnimator

    // 답장 미리보기 UI
    private lateinit var replyPreviewContainer: LinearLayout
    private lateinit var replyPreviewSender: TextView
    private lateinit var replyPreviewText: TextView
    private lateinit var replyPreviewClose: ImageView

    private val messages = mutableListOf<ChatMessage>()
    private var messageIdCounter = 0L
    private var editTextRestoreAnimator: ValueAnimator? = null

    // 답장 모드 상태
    private var replyTargetMessage: ChatMessage? = null

    // 스레드 댓글 저장소 (메시지 ID -> 댓글 목록)
    private val threadRepliesMap = mutableMapOf<Long, ArrayList<ThreadReply>>()

    // 스레드 뷰 결과 처리
    @Suppress("UNCHECKED_CAST")
    private val threadLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.let { data ->
                val originalMessageId = data.getLongExtra(ThreadActivity.RESULT_ORIGINAL_MESSAGE_ID, 0)
                val updatedReplyCount = data.getIntExtra(ThreadActivity.RESULT_UPDATED_REPLY_COUNT, -1)
                val replyText = data.getStringExtra(ThreadActivity.RESULT_REPLY_TEXT)
                val originalMessageText = data.getStringExtra(ThreadActivity.RESULT_ORIGINAL_MESSAGE_TEXT)
                val originalSenderName = data.getStringExtra(ThreadActivity.RESULT_ORIGINAL_SENDER_NAME)
                val updatedReplies = data.getSerializableExtra(ThreadActivity.RESULT_REPLIES) as? ArrayList<ThreadReply>

                // 스레드 댓글 목록 저장
                if (originalMessageId != 0L && updatedReplies != null) {
                    threadRepliesMap[originalMessageId] = updatedReplies
                }

                // 항상 댓글 수 업데이트
                if (originalMessageId != 0L && updatedReplyCount >= 0) {
                    val originalMessage = messages.find { it.id == originalMessageId }
                    originalMessage?.let {
                        it.replyCount = updatedReplyCount
                        adapter.updateReplyCount(it.id, updatedReplyCount)
                    }
                }

                // "채팅방에 함께 보내기"가 체크된 경우 메시지 추가
                if (!replyText.isNullOrEmpty() && originalMessageId != 0L) {
                    addReplyFromThread(replyText, originalMessageId, originalMessageText, originalSenderName)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        initViews()
        setupRecyclerView()
        setupSwipeToReply()
        setupReplyPreview()
        setupInput()
        setupAnimator()
        loadDummyMessages()
    }

    private fun initViews() {
        recyclerView = findViewById(R.id.chat_log_recycler_list)
        editText = findViewById(R.id.message_edit_text)
        sendButton = findViewById(R.id.send_button)
        animationOverlay = findViewById(R.id.animation_overlay)

        // 답장 미리보기 UI
        replyPreviewContainer = findViewById(R.id.reply_preview_container)
        replyPreviewSender = findViewById(R.id.reply_preview_sender)
        replyPreviewText = findViewById(R.id.reply_preview_text)
        replyPreviewClose = findViewById(R.id.reply_preview_close)

        binding.root.setOnApplyWindowInsetsListener { v, insets ->
            val safeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.ime() or
                        WindowInsetsCompat.Type.displayCutout()
            )

            v.updatePadding(safeInsets.left, safeInsets.top, safeInsets.right, safeInsets.bottom)
            insets
        }
    }

    /**
     * ChatLogRecyclerView 초기화.
     * 실제 코드: ChatLogLayoutManager (inverted LinearLayoutManager),
     * itemAnimator = null, clipToPadding = false
     */
    private fun setupRecyclerView() {
        adapter = ChatAdapter(object : ReplyClickListener {
            override fun onReplyQuoteClick(originalMessageId: Long) {
                scrollToMessage(originalMessageId)
            }

            override fun onReplyCountChipClick(message: ChatMessage) {
                openThreadView(message)
            }

            override fun onOpenThreadByMessageId(originalMessageId: Long) {
                val originalMessage = messages.find { it.id == originalMessageId }
                originalMessage?.let { openThreadView(it) }
            }
        })

        val layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true  // 하단부터 쌓기 (채팅 UX)
        }

        recyclerView.apply {
            this.layoutManager = layoutManager
            this.adapter = this@MainActivity.adapter
            // 실제 코드와 동일: itemAnimator = null
            // Ghost Bubble 방식이므로 RecyclerView 자체 애니메이션은 비활성화
            itemAnimator = null
        }
    }

    /**
     * 특정 메시지로 스크롤
     */
    private fun scrollToMessage(messageId: Long) {
        val position = adapter.getMessagePosition(messageId)
        if (position >= 0) {
            recyclerView.smoothScrollToPosition(position)
            // 하이라이트 효과 추가 (선택적)
            recyclerView.postDelayed({
                val viewHolder = recyclerView.findViewHolderForAdapterPosition(position)
                viewHolder?.itemView?.let { view ->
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

    /**
     * 댓글 스레드 뷰 열기
     */
    private fun openThreadView(message: ChatMessage) {
        val intent = Intent(this, ThreadActivity::class.java).apply {
            putExtra(ThreadActivity.EXTRA_MESSAGE_ID, message.id)
            putExtra(ThreadActivity.EXTRA_MESSAGE_TEXT, message.text)
            putExtra(ThreadActivity.EXTRA_SENDER_NAME, message.senderName)
            putExtra(ThreadActivity.EXTRA_IS_MINE, message.isMine)
            putExtra(ThreadActivity.EXTRA_TIMESTAMP, message.timestamp)
            putExtra(ThreadActivity.EXTRA_REPLY_COUNT, message.replyCount)
            // 기존 댓글 목록 전달
            threadRepliesMap[message.id]?.let {
                putExtra(ThreadActivity.EXTRA_REPLIES, it)
            }
        }
        threadLauncher.launch(intent)
    }

    /**
     * 스레드 뷰에서 "채팅방에 함께 보내기"로 전송된 메시지 추가
     * 주의: 댓글 수는 이미 threadLauncher에서 업데이트됨
     */
    private fun addReplyFromThread(
        replyText: String,
        originalMessageId: Long,
        originalMessageText: String?,
        originalSenderName: String?
    ) {
        val replyInfo = ReplyInfo(
            messageId = originalMessageId,
            senderName = originalSenderName ?: "",
            text = originalMessageText ?: ""
        )

        val newMessage = ChatMessage(
            id = messageIdCounter++,
            text = replyText,
            isMine = true,
            timestamp = currentTime(),
            replyTo = replyInfo
        )

        messages.add(newMessage)
        adapter.submitList(messages.toList())
        recyclerView.scrollToPosition(adapter.itemCount - 1)
    }

    /**
     * 스와이프 답장 설정
     * - 일반 메시지 스와이프 → 답장 모드 (채팅방에서 답장)
     * - 댓글 메시지 스와이프 → 스레드 뷰로 진입
     */
    private fun setupSwipeToReply() {
        val swipeCallback = SwipeToReplyCallback { position ->
            adapter.getMessage(position)?.let { message ->
                if (message.replyTo != null) {
                    // 댓글 메시지인 경우: 원본 스레드로 진입
                    val originalMessage = messages.find { it.id == message.replyTo.messageId }
                    if (originalMessage != null) {
                        openThreadView(originalMessage)
                    }
                } else {
                    // 일반 메시지인 경우: 답장 모드
                    enterReplyMode(message)
                }
            }
        }
        ItemTouchHelper(swipeCallback).attachToRecyclerView(recyclerView)
    }

    /**
     * 답장 미리보기 설정
     */
    private fun setupReplyPreview() {
        replyPreviewClose.setOnClickListener {
            exitReplyMode()
        }
    }

    /**
     * 답장 모드 진입
     */
    private fun enterReplyMode(message: ChatMessage) {
        replyTargetMessage = message

        // 답장 미리보기 표시
        replyPreviewSender.text = if (message.isMine) "나에게 댓글" else "${message.senderName}에게 댓글"
        replyPreviewText.text = message.text
        replyPreviewContainer.visibility = View.VISIBLE

        // EditText에 포커스
        editText.requestFocus()
    }

    /**
     * 답장 모드 종료
     */
    private fun exitReplyMode() {
        replyTargetMessage = null
        replyPreviewContainer.visibility = View.GONE
    }

    /**
     * ChatRoomEditText + 전송 버튼 설정.
     * 실제 코드: ChatRoomEditText.onKeyPreIme → InputComponent → send
     */
    private fun setupInput() {
        sendButton.isEnabled = false

        editText.addTextChangedListener { text ->
            sendButton.isEnabled = !text.isNullOrBlank()
        }

        sendButton.setOnClickListener {
            sendMessage()
        }

        // IME_ACTION_SEND 처리 (키보드 전송 버튼)
        editText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND && editText.text.isNotBlank()) {
                sendMessage()
                true
            } else {
                false
            }
        }
    }

    private fun setupAnimator() {
        bubbleAnimator = BubbleSendAnimator(
            overlay = animationOverlay,
            recyclerView = recyclerView,
            editText = editText,
            adapter = adapter
        )
    }

    /**
     * 메시지 전송 핵심 플로우.
     *
     * 실제 코드 플로우:
     * 1. InputComponent에서 ChatSendingLog 생성
     * 2. ChatLogController가 리스트에 추가
     * 3. ChatLogAdapter.submitList() → DiffUtil
     * 4. ChatLogRecyclerView.dataObserver.onItemRangeInserted() → scrollToBottom()
     *
     * 여기서는 BubbleSendAnimator가 이 과정을 오케스트레이션:
     * 1. Ghost Bubble 생성 (EditText 위치)
     * 2. adapter에 pendingAnimation=true로 추가
     * 3. Ghost → RecyclerView 하단으로 이동 애니메이션
     * 4. 완료 시 Ghost 제거 + 실제 아이템 표시
     */
    private fun sendMessage() {
        val text = editText.text.toString().trim()
        if (text.isEmpty()) return

        // 진행 중인 복원 애니메이션 취소
        editTextRestoreAnimator?.cancel()

        // 애니메이션 동안 EditText 높이 유지 + 힌트 숨김
        val frozenHeight = editText.height
        val originalMinHeight = editText.minimumHeight
        val originalHintColor = editText.currentHintTextColor
        editText.minimumHeight = frozenHeight

        // EditText 즉시 비우기 (체감 속도 향상)
        editText.text.clear()

        // EditText 복원 애니메이션: 높이 축소 + 힌트 fade-in
        editText.setHintTextColor(ColorUtils.setAlphaComponent(originalHintColor, 0))

        editTextRestoreAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            interpolator = AccelerateInterpolator(2f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                editText.minimumHeight = lerp(frozenHeight, originalMinHeight, t)
                editText.setHintTextColor(
                    ColorUtils.setAlphaComponent(originalHintColor, (255 * t).toInt())
                )
            }
            start()
        }

        // 답장 정보 생성
        val replyInfo = replyTargetMessage?.let { target ->
            ReplyInfo(
                messageId = target.id,
                senderName = target.senderName,
                text = target.text
            )
        }

        // 답장 모드 종료
        exitReplyMode()

        val newMessage = ChatMessage(
            id = messageIdCounter++,
            text = text,
            isMine = true,
            timestamp = currentTime(),
            pendingAnimation = true,  // Ghost 애니메이션 동안 투명
            status = MessageStatus.SENDING,
            replyTo = replyInfo
        )

        bubbleAnimator.animateSend(
            messageText = text,
            onAddMessage = {
                // Adapter에 메시지 추가 + RecyclerView 스크롤
                messages.add(newMessage)
                adapter.submitList(messages.toList())
                recyclerView.scrollToPosition(adapter.itemCount - 1)

                // 원본 메시지의 댓글 수 증가 및 스레드 댓글 추가
                replyInfo?.let { info ->
                    val originalMessage = messages.find { it.id == info.messageId }
                    originalMessage?.let {
                        it.replyCount++
                        adapter.updateReplyCount(it.id, it.replyCount)

                        // 스레드 댓글 목록에도 추가
                        val threadReply = ThreadReply(
                            id = newMessage.id,
                            text = text,
                            senderName = "나",
                            timestamp = newMessage.timestamp,
                            isMine = true
                        )
                        val replies = threadRepliesMap.getOrPut(info.messageId) { arrayListOf() }
                        replies.add(threadReply)
                    }
                }
            },
            onComplete = {
                newMessage.pendingAnimation = false

                scheduleAutoReply(text)
            }
        )

        // 0.2초 후 전송 완료 상태로 변경 (payload로 부분 갱신 → 애니메이션 무관)
        recyclerView.postDelayed({
            newMessage.status = MessageStatus.SENT
            adapter.updateMessageStatus(newMessage.id, MessageStatus.SENT)
        }, 200)
    }

    /** 테스트용 자동 응답 */
    private fun scheduleAutoReply(originalText: String) {
        recyclerView.postDelayed({
            val reply = ChatMessage(
                id = messageIdCounter++,
                text = "\"$originalText\" 메시지를 받았습니다!",
                isMine = false,
                timestamp = currentTime(),
                senderName = "카카오봇"
            )
            messages.add(reply)
            adapter.submitList(messages.toList())
            recyclerView.scrollToPosition(adapter.itemCount - 1)
        }, 1500)
    }

    /** 더미 메시지 로드 */
    private fun loadDummyMessages() {
        messages.addAll(
            listOf(
                ChatMessage(messageIdCounter++, "안녕하세요!", false, "오후 3:40", "카카오봇"),
                ChatMessage(messageIdCounter++, "반갑습니다 :)", true, "오후 3:41"),
                ChatMessage(messageIdCounter++, "오늘 날씨가 좋네요.", false, "오후 3:41", "카카오봇"),
                ChatMessage(messageIdCounter++, "네, 산책하기 딱 좋은 날씨예요!", true, "오후 3:42"),
                ChatMessage(messageIdCounter++, "주말에 뭐 하실 계획이에요?", false, "오후 3:42", "카카오봇"),
            )
        )
        adapter.submitList(messages.toList())
    }

    private fun currentTime(): String {
        return SimpleDateFormat("a h:mm", Locale.KOREAN).format(Date())
    }

    private fun lerp(start: Int, end: Int, fraction: Float): Int {
        return start + ((end - start) * fraction).toInt()
    }
}
