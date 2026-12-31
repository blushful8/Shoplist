package com.help.app.shoplist.domain.usecase

import com.help.app.shoplist.domain.ChatRepository
import com.help.app.shoplist.domain.ShopRepository
import com.help.app.shoplist.domain.model.ShopItemInfo
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class ApplyVoiceCommandUseCase @Inject constructor(
    private val chatRepository: ChatRepository,
    private val shopRepository: ShopRepository,
    private val addShopItem: AddShopItemUseCase,
    private val removeShopItem: RemoveShopItemUseCase
) {
    private val deleteVerb = Regex("""(?<![\p{L}\p{N}])(?:видал(?:и|іть|ити)|прибери|приберіть|прибрати|забери|заберіть|викресли|викресліть|вилучи|вилучіть|зніми|зніміть)(?![\p{L}\p{N}])""")
    private val negation = Regex("""(?<![\p{L}\p{N}])не\s+""")
    private val wordSeparator = Regex("""[^\p{L}\p{N}]+""")

    suspend operator fun invoke(text: String, snapshot: List<ShopItemInfo>): String {
        val command = chatRepository.interpret(text)
        if (command.hint.isNotEmpty()) return command.hint
        if (command.additions.isEmpty() && command.removalNames.isEmpty()) return "Список без змін"

        val removals = mutableListOf<ShopItemInfo>()
        if (command.removalNames.isNotEmpty()) {
            val speech = text.lowercase()
            if (!deleteVerb.containsMatchIn(speech) || negation.containsMatchIn(speech)) {
                return "Для видалення скажіть «Видали» та назву продукту."
            }
            val spoken = speech.split(wordSeparator)
            for (name in command.removalNames) {
                val words = name.lowercase().split(Regex("""\s+"""))
                if (words.any { word -> spoken.none { it.startsWith(word.dropLast(1).ifEmpty { word }) } }) {
                    return "Уточніть назву продукту для видалення."
                }
                val matches = snapshot.filter { it.productName.trim().equals(name, ignoreCase = true) }
                if (matches.isEmpty()) return "У списку немає «$name»"
                if (matches.size > 1) return "Кілька позицій «$name». Уточніть назву."
                removals.add(matches.single())
            }
            require(removals.distinctBy { it.id }.size == removals.size)
        }

        val applied = shopRepository.inTransaction {
            if (removals.isNotEmpty()) {
                val current = shopRepository.getAllShopItems().first()
                if (!current.containsAll(removals)) return@inTransaction false
            }
            removals.forEach { removeShopItem.invoke(it) }
            command.additions.forEach { addShopItem(it) }
            true
        }
        if (!applied) return "Список змінився. Повторіть команду."
        return listOfNotNull(
            removals.takeIf { it.isNotEmpty() }?.let { "Видалено: " + it.joinToString { item -> item.productName } },
            command.additions.takeIf { it.isNotEmpty() }?.let { "Додано: ${it.size}" }
        ).joinToString(" · ")
    }
}