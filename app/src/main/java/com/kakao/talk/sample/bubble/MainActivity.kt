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
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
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
    private lateinit var menuButton: ImageView

    private val messages = mutableListOf<ChatMessage>()
    private var messageIdCounter = 0L
    private var editTextRestoreAnimator: ValueAnimator? = null

    // 답장 모드 상태
    private var replyTargetMessage: ChatMessage? = null

    // 스레드 댓글 저장소 (루트 메시지 ID -> 댓글 목록)
    private val threadRepliesMap = mutableMapOf<Long, ArrayList<ThreadReply>>()

    /**
     * 메시지의 스레드 루트를 찾는다.
     * 대댓글 체인을 따라가서 최초 원본 메시지를 반환.
     */
    private fun findThreadRootMessage(message: ChatMessage): ChatMessage {
        var current = message
        while (current.replyTo != null) {
            val parent = messages.find { it.id == current.replyTo!!.messageId }
            if (parent != null) {
                current = parent
            } else {
                break
            }
        }
        return current
    }

    /**
     * 메시지 ID로 스레드 루트를 찾는다.
     */
    private fun findThreadRootMessageById(messageId: Long): ChatMessage? {
        val message = messages.find { it.id == messageId } ?: return null
        return findThreadRootMessage(message)
    }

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
                val quoteText = data.getStringExtra(ThreadActivity.RESULT_QUOTE_TEXT)
                val quoteSender = data.getStringExtra(ThreadActivity.RESULT_QUOTE_SENDER)
                val quoteReplyId = data.getLongExtra(ThreadActivity.RESULT_QUOTE_REPLY_ID, 0).takeIf { it != 0L }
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
                    addReplyFromThread(replyText, originalMessageId, originalMessageText, originalSenderName, quoteText, quoteSender, quoteReplyId)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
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

        // 메뉴 버튼
        menuButton = findViewById(R.id.menu_button)
        menuButton.setOnClickListener { showReplyModeMenu() }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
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

            override fun onOpenThreadWithTargetReply(originalMessageId: Long, targetReplyId: Long) {
                val originalMessage = messages.find { it.id == originalMessageId }
                originalMessage?.let { openThreadView(it, targetReplyId) }
            }

            override fun getThreadReplyCount(messageId: Long): Int {
                // 해당 메시지의 스레드 루트를 찾아서 댓글 수 반환
                val rootMessage = findThreadRootMessageById(messageId)
                return rootMessage?.replyCount ?: 0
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
     * 항상 루트 메시지의 스레드를 연다.
     * @param targetReplyId 특정 댓글로 스크롤/하이라이트 (null이면 스크롤 없음)
     */
    private fun openThreadView(message: ChatMessage, targetReplyId: Long? = null) {
        // 루트 메시지 찾기
        val rootMessage = findThreadRootMessage(message)

        val intent = Intent(this, ThreadActivity::class.java).apply {
            putExtra(ThreadActivity.EXTRA_MESSAGE_ID, rootMessage.id)
            putExtra(ThreadActivity.EXTRA_MESSAGE_TEXT, rootMessage.text)
            putExtra(ThreadActivity.EXTRA_SENDER_NAME, rootMessage.senderName)
            putExtra(ThreadActivity.EXTRA_IS_MINE, rootMessage.isMine)
            putExtra(ThreadActivity.EXTRA_TIMESTAMP, rootMessage.timestamp)
            putExtra(ThreadActivity.EXTRA_REPLY_COUNT, rootMessage.replyCount)
            // 기존 댓글 목록 전달
            threadRepliesMap[rootMessage.id]?.let {
                putExtra(ThreadActivity.EXTRA_REPLIES, it)
            }
            // 특정 댓글로 스크롤하기 위한 ID
            targetReplyId?.let {
                putExtra(ThreadActivity.EXTRA_TARGET_REPLY_ID, it)
            }
        }
        threadLauncher.launch(intent)
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
    }

    /**
     * 스레드 뷰에서 "채팅방에도 보내기"로 전송된 메시지 추가
     * B안 스와이프 답장: 인용 정보 포함, 그 외: 스레드 원문에 답장
     */
    private fun addReplyFromThread(
        replyText: String,
        rootMessageId: Long,
        rootMessageText: String?,
        rootSenderName: String?,
        quoteText: String?,
        quoteSender: String?,
        quoteReplyId: Long? = null
    ) {
        // 인용 정보가 있으면 스와이프 답장, 없으면 스레드 원문에 답장
        val replyInfo = if (quoteText != null && quoteSender != null) {
            // B안 스와이프 답장: 스와이프한 댓글 인용
            ReplyInfo(
                messageId = rootMessageId,  // 스레드 진입 용도
                senderName = quoteSender,
                text = quoteText,
                quoteReplyId = quoteReplyId  // 댓글뷰 내 특정 댓글로 포커스
            )
        } else if (rootMessageText != null && rootSenderName != null) {
            // 일반 답장: 스레드 원문 인용
            ReplyInfo(
                messageId = rootMessageId,
                senderName = rootSenderName,
                text = rootMessageText
            )
        } else {
            null
        }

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

        // 루트 메시지의 댓글 수 증가 및 스레드 댓글 추가
        val rootMessage = messages.find { it.id == rootMessageId }
        rootMessage?.let { root ->
            root.replyCount++
            adapter.updateReplyCount(root.id, root.replyCount)

            // 스레드 댓글 목록에도 추가 (인용 정보 포함)
            val threadReply = ThreadReply(
                id = newMessage.id,
                text = replyText,
                senderName = "나",
                timestamp = newMessage.timestamp,
                isMine = true,
                quoteText = quoteText,
                quoteSender = quoteSender
            )
            val replies = threadRepliesMap.getOrPut(root.id) { arrayListOf() }
            replies.add(threadReply)
        }
    }

    /**
     * 스와이프 답장 설정
     * 모드에 따라 다른 동작:
     * - 기존: 댓글 메시지 스와이프 → 스레드 뷰로 진입
     * - A안/B안: 댓글 메시지 스와이프 → 채팅방에서 바로 답장
     */
    private fun setupSwipeToReply() {
        val swipeCallback = SwipeToReplyCallback { position ->
            adapter.getMessage(position)?.let { message ->
                // 현재 설정된 모드에 맞는 핸들러 사용
                val mode = ReplyModeManager.getReplyMode(this)
                val handler = getSwipeHandler(mode)

                handler.handleSwipe(
                    message = message,
                    allMessages = messages,
                    onEnterReplyMode = { enterReplyMode(it) },
                    onOpenThread = { openThreadView(it) }
                )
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

                // 루트 메시지의 댓글 수 증가 및 스레드 댓글 추가
                replyInfo?.let { info ->
                    val targetMessage = messages.find { it.id == info.messageId }
                    targetMessage?.let { target ->
                        // 루트 메시지 찾기
                        val rootMessage = findThreadRootMessage(target)

                        rootMessage.replyCount++
                        adapter.updateReplyCount(rootMessage.id, rootMessage.replyCount)

                        // 스레드 댓글 목록에도 추가 (루트 메시지의 스레드에)
                        // 항상 인용 정보 저장 (표시는 모드에 따라 결정)
                        // 인용 대상이 루트 메시지인지 댓글인지 확인
                        val quoteReplyId = if (info.messageId == rootMessage.id) null else info.messageId
                        val threadReply = ThreadReply(
                            id = newMessage.id,
                            text = text,
                            senderName = "나",
                            timestamp = newMessage.timestamp,
                            isMine = true,
                            quoteText = info.text,
                            quoteSender = info.senderName,
                            quoteReplyId = quoteReplyId
                        )
                        val replies = threadRepliesMap.getOrPut(rootMessage.id) { arrayListOf() }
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

    /**
     * 답장 모드 설정 메뉴 표시
     */
    private fun showReplyModeMenu() {
        val popup = PopupMenu(this, menuButton)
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

        // 댓글 표시 체크박스 상태 설정
        popup.menu.findItem(R.id.menu_show_reply_chip)?.isChecked =
            ReplyModeManager.isShowReplyChip(this)

        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.menu_plan_a, R.id.menu_plan_b, R.id.menu_legacy -> {
                    val newMode = when (menuItem.itemId) {
                        R.id.menu_plan_a -> ReplyModeManager.ReplyMode.PLAN_A
                        R.id.menu_plan_b -> ReplyModeManager.ReplyMode.PLAN_B
                        else -> ReplyModeManager.ReplyMode.LEGACY
                    }

                    ReplyModeManager.setReplyMode(this, newMode)
                    // 모드 변경 시 모든 말풍선 다시 그리기
                    adapter.notifyDataSetChanged()
                    Toast.makeText(this, "${newMode.displayName} 모드로 변경되었습니다", Toast.LENGTH_SHORT).show()
                    true
                }
                R.id.menu_show_reply_chip -> {
                    val newValue = !menuItem.isChecked
                    menuItem.isChecked = newValue
                    ReplyModeManager.setShowReplyChip(this, newValue)
                    // 댓글 표시 설정 변경 시 모든 말풍선 다시 그리기
                    adapter.notifyDataSetChanged()
                    val statusText = if (newValue) "표시" else "숨김"
                    Toast.makeText(this, "댓글 칩 $statusText", Toast.LENGTH_SHORT).show()
                    true
                }
                else -> false
            }
        }

        popup.show()
    }
}
