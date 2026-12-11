package ru.ardcode.boostytv.core.network

import ru.ardcode.boostytv.core.domain.auth.BoostySocialOAuth
import ru.ardcode.boostytv.core.domain.auth.SocialCode
import ru.ardcode.boostytv.core.domain.auth.SocialLogin
import ru.ardcode.boostytv.core.domain.auth.SocialLoginException
import ru.ardcode.boostytv.core.model.Session
import ru.ardcode.boostytv.core.network.di.BoostyRefresh
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

/** See [SocialLogin] for why the TV, not the browser, exchanges the code. */
class BoostySocialLogin @Inject constructor(
    @BoostyRefresh private val api: BoostyApi,
) : SocialLogin {

    override suspend fun exchange(code: SocialCode, deviceId: String): Session {
        val result = try {
            api.exchangeSocialCode(
                provider = code.provider.tokenPath,
                code = code.code,
                redirectUri = BoostySocialOAuth.REDIRECT_URI,
                unregId = BoostySocialOAuth.unregId(deviceId),
                fromId = deviceId,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            throw SocialLoginException(message(e))
        } catch (e: IOException) {
            throw SocialLoginException("ТВ не смог связаться с Boosty. Проверьте интернет на ТВ и повторите.")
        }
        if (result.accessToken.isBlank() || result.refreshToken.isBlank()) {
            throw SocialLoginException("Boosty вернул неполную сессию. Начните вход заново.")
        }
        val expiresAt = if (result.expiresIn > 0) System.currentTimeMillis() / 1000 + result.expiresIn else 0L
        return Session(result.accessToken, result.refreshToken, expiresAt, deviceId)
    }

    private fun message(e: HttpException): String {
        val error = runCatching {
            val body = e.response()?.errorBody()?.string().orEmpty()
            ((Json.parseToJsonElement(body) as? JsonObject)?.get("error") as? JsonPrimitive)?.content
        }.getOrNull()
        return when {
            error == "oauth_invalid_grant" ->
                "Код входа уже использован или устарел. Нажмите кнопку входа ещё раз и сразу вставьте новый адрес."
            e.code() == 429 -> "Слишком много попыток. Подождите несколько минут."
            e.code() in 400..499 -> "Boosty не принял вход. Нажмите кнопку входа ещё раз."
            else -> "Сервис входа Boosty временно недоступен. Попробуйте позже."
        }
    }
}
