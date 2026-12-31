package com.help.app.shoplist.core.di

import com.help.app.shoplist.data.repository.ChatRepositoryImpl
import com.help.app.shoplist.domain.ChatRepository
import com.help.app.shoplist.data.repository.HistoryRepositoryImpl
import com.help.app.shoplist.data.repository.ShopRepositoryImpl
import com.help.app.shoplist.domain.HistoryRepository
import com.help.app.shoplist.domain.ShopRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindChatRepository(implementation: ChatRepositoryImpl): ChatRepository

    @Binds
    @Singleton
    abstract fun bindShopRepository(
        shopRepositoryImpl: ShopRepositoryImpl
    ): ShopRepository

    @Binds
    @Singleton
    abstract fun bindShopHistoryRepository(historyRepositoryImpl: HistoryRepositoryImpl): HistoryRepository
}