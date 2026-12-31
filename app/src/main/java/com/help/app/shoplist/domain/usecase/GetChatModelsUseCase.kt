package com.help.app.shoplist.domain.usecase

import com.help.app.shoplist.domain.ChatRepository
import com.help.app.shoplist.domain.model.ChatModel
import javax.inject.Inject

class GetChatModelsUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(): List<ChatModel> = repository.models()
}