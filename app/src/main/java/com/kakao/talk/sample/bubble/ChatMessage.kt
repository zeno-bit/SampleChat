package com.kakao.talk.sample.bubble

enum class MessageStatus {
    SENDING, SENT
}

/**
 * 답장 대상 메시지 정보
 */
data class ReplyInfo(
    val messageId: Long,       // 스레드 루트 메시지 ID (채팅방 스크롤 또는 스레드 진입용)
    val senderName: String,
    val text: String,
    val quoteReplyId: Long? = null  // 댓글뷰 내 답장 ID (null이면 원문 인용)
)

/**
 * ChatLog / ChatSendingLog 단순화.
 * 실제 코드에서는 ChatLogItem 인터페이스를 구현하고
 * ChatSendingLog가 전송중 상태를 관리함.
 */
data class ChatMessage(
    val id: Long,
    val text: String,
    val isMine: Boolean,
    val timestamp: String,
    val senderName: String = "",
    /** 애니메이션 직후 최초 표시 시 투명 처리를 위한 플래그 */
    var pendingAnimation: Boolean = false,
    var status: MessageStatus = MessageStatus.SENT,
    /** 답장 대상 메시지 (없으면 null) */
    val replyTo: ReplyInfo? = null,
    /** 이 메시지에 대한 댓글(답장) 수 */
    var replyCount: Int = 0
)