package com.help.app.shoplist.domain.model

data class VoiceCommand(
    val additions: List<ShopItemInfo>,
    val removalNames: List<String>,
    val hint: String
)