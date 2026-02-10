package com.kakao.talk.sample.bubble

/**
 * 스와이프 답장 처리 인터페이스
 * 모드별로 다른 동작을 구현
 */
interface SwipeReplyHandler {
    /**
     * 메시지 스와이프 시 호출
     * @param message 스와이프된 메시지
     * @param onEnterReplyMode 답장 모드 진입 콜백
     * @param onOpenThread 스레드 뷰 열기 콜백
     */
    fun handleSwipe(
        message: ChatMessage,
        allMessages: List<ChatMessage>,
        onEnterReplyMode: (ChatMessage) -> Unit,
        onOpenThread: (ChatMessage) -> Unit
    )
}

/**
 * 기존 모드: 댓글 메시지 스와이프 시 스레드 뷰로 진입
 */
class LegacySwipeHandler : SwipeReplyHandler {
    override fun handleSwipe(
        message: ChatMessage,
        allMessages: List<ChatMessage>,
        onEnterReplyMode: (ChatMessage) -> Unit,
        onOpenThread: (ChatMessage) -> Unit
    ) {
        if (message.replyTo != null) {
            // 댓글 메시지인 경우: 원본 스레드로 진입
            val originalMessage = allMessages.find { it.id == message.replyTo.messageId }
            if (originalMessage != null) {
                onOpenThread(originalMessage)
            }
        } else {
            // 일반 메시지인 경우: 답장 모드
            onEnterReplyMode(message)
        }
    }
}

/**
 * A안: 댓글 메시지 스와이프 시에도 채팅방에서 바로 답장
 * 원문은 스와이프한 메시지가 됨
 */
class PlanASwipeHandler : SwipeReplyHandler {
    override fun handleSwipe(
        message: ChatMessage,
        allMessages: List<ChatMessage>,
        onEnterReplyMode: (ChatMessage) -> Unit,
        onOpenThread: (ChatMessage) -> Unit
    ) {
        // A안: 모든 메시지에 대해 답장 모드 진입
        // 스와이프한 메시지가 원문이 됨
        onEnterReplyMode(message)
    }
}

/**
 * B안: (추후 정의)
 * 현재는 A안과 동일하게 동작
 */
class PlanBSwipeHandler : SwipeReplyHandler {
    override fun handleSwipe(
        message: ChatMessage,
        allMessages: List<ChatMessage>,
        onEnterReplyMode: (ChatMessage) -> Unit,
        onOpenThread: (ChatMessage) -> Unit
    ) {
        // B안: 현재는 A안과 동일
        onEnterReplyMode(message)
    }
}

/**
 * 현재 설정에 맞는 SwipeReplyHandler 반환
 */
fun getSwipeHandler(mode: ReplyModeManager.ReplyMode): SwipeReplyHandler {
    return when (mode) {
        ReplyModeManager.ReplyMode.LEGACY -> LegacySwipeHandler()
        ReplyModeManager.ReplyMode.PLAN_A -> PlanASwipeHandler()
        ReplyModeManager.ReplyMode.PLAN_B -> PlanBSwipeHandler()
    }
}
