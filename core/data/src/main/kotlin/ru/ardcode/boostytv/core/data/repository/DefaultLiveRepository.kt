package ru.ardcode.boostytv.core.data.repository

import retrofit2.HttpException
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.network.BoostyApi
import ru.ardcode.boostytv.core.network.mapper.toDomain
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultLiveRepository @Inject constructor(private val api: BoostyApi) : LiveRepository {
    override suspend fun stream(blogUrl: String): LiveStream? {
        val response = api.getLiveStream(blogUrl)
        return when {
            // "No broadcast" comes as 204 with an empty body, or as 404.
            response.isSuccessful -> response.body()?.toDomain(blogUrl)
            response.code() == HTTP_NOT_FOUND -> null
            else -> throw HttpException(response)
        }
    }
}
