package com.kakao.talk.sample.bubble

import android.content.Context
import android.content.SharedPreferences

/**
 * 답장 모드 설정 관리자
 *
 * 모드 설명:
 * - 기존: 댓글 메시지 스와이프 시 스레드 뷰로 진입, 스레드 뷰에서 댓글에 답장 불가
 * - A안: 댓글 메시지 스와이프 시 채팅방에서 바로 답장, 스레드 뷰에서도 댓글에 답장 가능
 * - B안: (추후 정의)
 */
object ReplyModeManager {
    private const val PREFS_NAME = "reply_mode_prefs"
    private const val KEY_REPLY_MODE = "reply_mode"

    enum class ReplyMode(val displayName: String) {
        LEGACY("기존"),      // 기존 동작: 댓글 스와이프 → 스레드 뷰
        PLAN_A("A안"),       // A안: 댓글 스와이프 → 채팅방에서 답장
        PLAN_B("B안")        // B안: (추후 정의)
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getReplyMode(context: Context): ReplyMode {
        val modeName = getPrefs(context).getString(KEY_REPLY_MODE, ReplyMode.LEGACY.name)
        return try {
            ReplyMode.valueOf(modeName ?: ReplyMode.LEGACY.name)
        } catch (e: IllegalArgumentException) {
            ReplyMode.LEGACY
        }
    }

    fun setReplyMode(context: Context, mode: ReplyMode) {
        getPrefs(context).edit().putString(KEY_REPLY_MODE, mode.name).apply()
    }
}
