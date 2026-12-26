package ru.ardcode.boostytv.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.domain.repository.FeedRepository
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.domain.usecase.GetHomeFeed
import ru.ardcode.boostytv.core.domain.usecase.GetLiveStreams

@Module
@InstallIn(SingletonComponent::class)
object DomainModule {
    @Provides
    fun provideHomeFeed(feeds: FeedRepository, blogs: BlogRepository): GetHomeFeed = GetHomeFeed(feeds, blogs)

    @Provides
    fun provideLiveStreams(live: LiveRepository): GetLiveStreams = GetLiveStreams(live)
}
