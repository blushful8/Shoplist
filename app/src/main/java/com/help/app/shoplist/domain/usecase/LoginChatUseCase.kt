package com.help.app.shoplist.domain.usecase

import com.help.app.shoplist.domain.ChatRepository
import javax.inject.Inject

class LoginChatUseCase @Inject constructor(private val repository: ChatRepository) {
    suspend operator fun invoke(): String = repository.login()
}