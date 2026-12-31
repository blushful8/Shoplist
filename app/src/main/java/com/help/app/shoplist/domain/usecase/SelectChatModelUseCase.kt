package com.help.app.shoplist.domain.usecase

import com.help.app.shoplist.domain.ChatRepository
import javax.inject.Inject

class SelectChatModelUseCase @Inject constructor(private val repository: ChatRepository) {
    operator fun invoke(slug: String) = repository.selectModel(slug)
}