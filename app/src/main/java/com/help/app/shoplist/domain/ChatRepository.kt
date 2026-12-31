package com.help.app.shoplist.domain

import com.help.app.shoplist.domain.model.ChatModel
import com.help.app.shoplist.domain.model.VoiceCommand

interface ChatRepository {
    val account: String?
    val selectedModel: String?
    val lastRequest: String?
    val stage: String

    fun setForeground(isForeground: Boolean)
    fun cancelLogin()
    suspend fun login(): String
    suspend fun models(): List<ChatModel>
    fun selectModel(slug: String)
    suspend fun interpret(text: String): VoiceCommand
}