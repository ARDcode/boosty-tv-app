package ru.ardcode.boostytv.core.network

import ru.ardcode.boostytv.core.network.dto.BlogTagDto
import ru.ardcode.boostytv.core.network.dto.BlogDto
import ru.ardcode.boostytv.core.network.dto.FeedResponse
import ru.ardcode.boostytv.core.network.dto.LiveStreamDto
import ru.ardcode.boostytv.core.network.dto.PagedResponse
import ru.ardcode.boostytv.core.network.dto.PostDto
import ru.ardcode.boostytv.core.network.dto.SubscriptionLevelDto
import ru.ardcode.boostytv.core.network.dto.TokenResponseDto
import ru.ardcode.boostytv.core.network.dto.PhoneCodeResponseDto
import ru.ardcode.boostytv.core.network.dto.UserSubscriptionDto
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Boosty's private JSON API. Base URL: https://api.boosty.to/
 *
 * Endpoints marked VERIFIED were probed live on 2026-08-18. Endpoints marked
 * UNVERIFIED are inferred and must be confirmed in DevTools before use.
 */
interface BoostyApi {

    /** VERIFIED -- works without auth. */
    @GET("v1/blog/{blog}")
    suspend fun getBlog(@Path("blog") blog: String): BlogDto

    /** VERIFIED -- works without auth; returns richer data when authenticated. */
    @GET("v1/blog/{blog}/post/")
    suspend fun getBlogPosts(
        @Path("blog") blog: String,
        @Query("limit") limit: Int = DEFAULT_PAGE_SIZE,
        @Query("offset") offset: String? = null,
        @Query("comments_limit") commentsLimit: Int = 0,
        @Query("reply_limit") replyLimit: Int = 0,
        @Query("tags_ids") tagId: Long? = null,
    ): PagedResponse<PostDto>

    @GET("v1/blog/{blog}/post/tag/")
    suspend fun getBlogTags(@Path("blog") blog: String): PagedResponse<BlogTagDto>

    /** VERIFIED. */
    @GET("v1/blog/{blog}/post/{postId}")
    suspend fun getPost(
        @Path("blog") blog: String,
        @Path("postId") postId: String,
        @Query("comments_limit") commentsLimit: Int = 0,
        @Query("reply_limit") replyLimit: Int = 0,
    ): PostDto

    /** VERIFIED. */
    @GET("v1/blog/{blog}/subscription_level/")
    suspend fun getSubscriptionLevels(
        @Path("blog") blog: String,
        @Query("show_free_level") showFreeLevel: Boolean = true,
    ): PagedResponse<SubscriptionLevelDto>

    /**
     * VERIFIED 2026-12-26 -- works without auth. 204 with no body when the
     * author has no broadcast, hence the wrapper: a bare DTO cannot be absent.
     */
    @GET("v1/blog/{blog}/video_stream")
    suspend fun getLiveStream(@Path("blog") blog: String): Response<LiveStreamDto>

    /** VERIFIED to exist -- returns 401 without a token. The "my channels" list. */
    @GET("v1/user/subscriptions")
    suspend fun getSubscriptions(
        @Query("limit") limit: Int = DEFAULT_PAGE_SIZE,
        @Query("offset") offset: String? = null,
        @Query("with_follow") withFollow: Boolean = true,
    ): PagedResponse<UserSubscriptionDto>

    /** VERIFIED with an account on 2026-12-27. The subscriptions feed; note its own envelope. */
    @GET("v1/feed/post/")
    suspend fun getFeed(
        @Query("limit") limit: Int = DEFAULT_PAGE_SIZE,
        @Query("offset") offset: String? = null,
        @Query("only_allowed") onlyAllowed: Boolean = true,
    ): FeedResponse

    /** Verified against Boosty's own web client on 2026-10-19. */
    @FormUrlEncoded
    @POST("oauth/token/")
    suspend fun refreshToken(
        @Field("device_id") deviceId: String,
        @Field("device_os") deviceOs: String = "web",
        @Field("grant_type") grantType: String = "refresh_token",
        @Field("refresh_token") refreshToken: String,
        @Header("X-From-Id") fromId: String = deviceId,
    ): TokenResponseDto

    /**
     * Exchanges a Google authorization code issued to Boosty's web
     * client. Matches the call boosty.to's redirect page makes (checked
     * 2026-12-11): a GET, with `state` carrying `web:<device id>`.
     */
    @GET("oauth/{provider}/token")
    suspend fun exchangeSocialCode(
        @Path("provider") provider: String,
        @Query("code") code: String,
        @Query("redirect_uri") redirectUri: String,
        @Query("state") unregId: String,
        @Header("X-From-Id") fromId: String,
    ): TokenResponseDto

    @FormUrlEncoded
    @POST("auth/phone/verification_code/send")
    suspend fun sendPhoneCode(
        @Field("phone") phone: String,
        @Field("device_id") deviceId: String,
        @Field("device_os") deviceOs: String = "web",
        @Header("X-From-Id") fromId: String = deviceId,
    ): PhoneCodeResponseDto

    @FormUrlEncoded
    @PUT("auth/phone/verification_code/confirm")
    suspend fun confirmPhoneCode(
        @Field("phone") phone: String,
        @Field("code") code: String,
        @Field("sms_code") smsCode: String,
        @Field("device_id") deviceId: String,
        @Field("device_os") deviceOs: String = "web",
        @Header("X-From-Id") fromId: String = deviceId,
    ): TokenResponseDto

    companion object {
        const val BASE_URL = "https://api.boosty.to/"
        const val DEFAULT_PAGE_SIZE = 20
    }
}
