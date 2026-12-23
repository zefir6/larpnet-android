package pl.larpnet.android.network

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import pl.larpnet.android.data.model.Account
import pl.larpnet.android.data.model.LarpnetSubviews
import pl.larpnet.android.data.model.ProfileDetails
import pl.larpnet.android.data.model.Circle
import pl.larpnet.android.data.model.Conversation
import pl.larpnet.android.data.model.DirectMessage
import pl.larpnet.android.data.model.FcmRegistrationResult
import pl.larpnet.android.data.model.FollowerListResponse
import pl.larpnet.android.data.model.FriendicaPhoto
import pl.larpnet.android.data.model.FriendicaPhotoAlbum
import pl.larpnet.android.data.model.LegacyStatusRef
import pl.larpnet.android.data.model.LinkedAccount
import pl.larpnet.android.data.model.LinkedAccountToken
import pl.larpnet.android.data.model.Instance
import pl.larpnet.android.data.model.MatrixEncryptionInfo
import pl.larpnet.android.data.model.MatrixLoginResponse
import pl.larpnet.android.data.model.MatrixMuteRequest
import pl.larpnet.android.data.model.MatrixMutesResponse
import pl.larpnet.android.data.model.MediaAttachment
import pl.larpnet.android.data.model.Notification
import pl.larpnet.android.data.model.Poll
import pl.larpnet.android.data.model.Preferences
import pl.larpnet.android.data.model.PushConfig
import pl.larpnet.android.data.model.Relationship
import pl.larpnet.android.data.model.SearchResults
import pl.larpnet.android.data.model.Status
import pl.larpnet.android.data.model.StatusContext
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import retrofit2.http.Url

/**
 * Authenticated Mastodon-compatible endpoints (Bearer token attached by AuthInterceptor).
 * List-returning calls return `Response<List<T>>`, not a bare `List<T>`, specifically so
 * callers can reach the `Link` pagination header via [parseLinkHeader] -- Retrofit hides
 * response headers from the caller once you unwrap to the bare body type.
 *
 * Endpoint coverage matches static/routes.config.php in friendica-larpnet; routes that map
 * to Module\Api\Mastodon\Unimplemented server-side (streaming, filters, featured tags, admin,
 * domain blocks) are intentionally not declared here -- see the plan doc's "v1 exclusions"
 * section. Poll voting/creation (below) is local-only server-side: it works against this
 * instance but never federates.
 */
interface FriendicaApi {

    // -- Accounts --------------------------------------------------------

    @GET("api/v1/accounts/verify_credentials")
    suspend fun verifyCredentials(): Account

    /** GET-only route (static/routes.config.php) -- no write endpoint exists for any preferences field. */
    @GET("api/v1/preferences")
    suspend fun preferences(): Preferences

    @PATCH("api/v1/accounts/update_credentials")
    @FormUrlEncoded
    suspend fun updateCredentials(
        @Field("display_name") displayName: String?,
        @Field("note") note: String?,
        @Field("locked") locked: Boolean?,
        @Field("discoverable") discoverable: Boolean?,
        @Field("bot") bot: Boolean?,
    ): Account

    @GET("api/v1/accounts/{id}")
    suspend fun getAccount(@Path("id") id: String): Account

    /** Exact local-account lookup by nickname -- used to open a chat peer's profile. */
    @GET("api/v1/accounts/lookup")
    suspend fun lookupAccount(@Query("acct") acct: String): Account

    @GET("api/v1/accounts/search")
    suspend fun searchAccounts(
        @Query("q") query: String,
        @Query("limit") limit: Int = 20,
        @Query("resolve") resolve: Boolean = false,
    ): List<Account>

    /** With an http(s) URL as [query] and [resolve], the server fetches that post or account from
     * its own instance (Search::searchLinks) and returns it with a local id -- how fediverse links
     * open natively (domain/links/LinkRouter.kt). */
    @GET("api/v2/search")
    suspend fun search(
        @Query("q") query: String,
        @Query("resolve") resolve: Boolean = true,
        @Query("limit") limit: Int = 1,
    ): SearchResults

    /** No Link-header pagination here (Directory.php just does `jsonExit`) -- callers page via [offset]. */
    @GET("api/v1/directory")
    suspend fun directory(
        @Query("offset") offset: Int = 0,
        @Query("limit") limit: Int = 40,
        @Query("order") order: String = "active",
        @Query("local") local: Boolean = true,
    ): List<Account>

    @GET("api/v1/accounts/{id}/following")
    suspend fun following(@Path("id") id: String, @Query("max_id") maxId: String? = null, @Query("limit") limit: Int = 40): Response<List<Account>>

    @GET("api/v1/accounts/{id}/followers")
    suspend fun followers(@Path("id") id: String, @Query("max_id") maxId: String? = null, @Query("limit") limit: Int = 40): Response<List<Account>>

    /** Larpnet: birthday, location, homepage, custom fields... and whether contacts are visible (`LarpnetProfile.php`). */
    @GET("api/v1/larpnet/accounts/{id}/profile")
    suspend fun profileDetails(@Path("id") id: String): ProfileDetails

    /** Pending incoming follow requests (standard Mastodon endpoint, Link-header paged). */
    @GET("api/v1/follow_requests")
    suspend fun followRequests(@Query("max_id") maxId: String? = null): Response<List<Account>>

    /** [action]: "authorize" or "reject". */
    @POST("api/v1/follow_requests/{id}/{action}")
    suspend fun respondToFollowRequest(@Path("id") id: String, @Path("action") action: String): Relationship

    @GET("api/v1/accounts/{id}/statuses")
    suspend fun getAccountStatuses(
        @Path("id") id: String,
        @Query("max_id") maxId: String?,
    ): Response<List<Status>>

    /**
     * Legacy Twitter-compat endpoint, field name `image` -- the Mastodon-compatible
     * `PATCH api/v1/accounts/update_credentials` above silently swallows avatar-upload failures
     * server-side (its multipart-over-PATCH parser discards Photo::uploadAvatar's return value
     * uninspected), while this one throws a real error on failure. Returns a legacy Twitter-shaped
     * user object, not our [Account] shape -- declared as raw [ResponseBody] (bypasses the JSON
     * converter entirely) since callers only need success/failure and re-fetch via
     * [verifyCredentials] afterward, never parse this response.
     */
    @Multipart
    @POST("api/account/update_profile_image")
    suspend fun updateProfileImage(@Part image: MultipartBody.Part): ResponseBody

    @POST("api/v1/accounts/{id}/follow")
    suspend fun follow(@Path("id") id: String): Relationship

    @POST("api/v1/accounts/{id}/unfollow")
    suspend fun unfollow(@Path("id") id: String): Relationship

    @GET("api/v1/accounts/relationships")
    suspend fun relationships(@Query("id[]") ids: List<String>): List<Relationship>

    // -- Blocks & Reports ----------------------------------------------------

    @POST("api/v1/accounts/{id}/block")
    suspend fun block(@Path("id") id: String): Relationship

    @POST("api/v1/accounts/{id}/unblock")
    suspend fun unblock(@Path("id") id: String): Relationship

    @GET("api/v1/blocks")
    suspend fun blockedAccounts(@Query("max_id") maxId: String? = null): Response<List<Account>>

    /** [statusIds] empty (or null) means an account-only report, no specific post attached. */
    @FormUrlEncoded
    @POST("api/v1/reports")
    suspend fun report(
        @Field("account_id") accountId: String,
        @Field("comment") comment: String?,
        @Field("category") category: String,
        @Field("status_ids[]") statusIds: List<String>?,
    )

    /**
     * Fetches raw bytes from an arbitrary (already-authenticated-instance-relative or absolute)
     * URL through the same Bearer-authenticated client every other call here uses -- needed to
     * byte-compare an avatar before/after upload (see ProfileRepository.uploadAvatar). Distinct
     * from Coil's image-loading client, which deliberately carries no auth (see AppContainer's
     * imageOkHttpClient doc comment).
     */
    @Streaming
    @GET
    suspend fun fetchBytes(@Url url: String): ResponseBody

    // -- Timelines ---------------------------------------------------------

    @GET("api/v1/timelines/home")
    suspend fun homeTimeline(
        @Query("max_id") maxId: String? = null,
        @Query("since_id") sinceId: String? = null,
        @Query("limit") limit: Int = 40,
    ): Response<List<Status>>

    @GET("api/v1/timelines/public")
    suspend fun publicTimeline(
        @Query("max_id") maxId: String? = null,
        @Query("since_id") sinceId: String? = null,
        @Query("limit") limit: Int = 40,
        @Query("local") local: Boolean? = null,
        @Query("larpnet_subview") larpnetSubview: String? = null,
    ): Response<List<Status>>

    /** Larpnet: the home tab with the web /network filters (`LarpnetNetwork.php`), see [pl.larpnet.android.data.model.HomeView]. */
    @GET("api/v1/larpnet/network")
    suspend fun larpnetNetwork(
        @Query("view") view: String,
        @Query("filter") filter: String? = null,
        @Query("max_id") maxId: String? = null,
        @Query("since_id") sinceId: String? = null,
        @Query("limit") limit: Int = 40,
    ): Response<List<Status>>

    /** Larpnet: the web /network sidebar for the home tab (`LarpnetNetwork.php`). */
    @GET("api/v1/larpnet/network/filters")
    suspend fun larpnetNetworkFilters(): pl.larpnet.android.data.model.NetworkFilters

    /** Larpnet: the user's own subviews of the Larpnet tab, their channels (`LarpnetSubviews.php`). */
    @GET("api/v1/larpnet/subviews")
    suspend fun larpnetSubviews(): LarpnetSubviews

    @GET("api/v1/timelines/tag/{hashtag}")
    suspend fun tagTimeline(
        @Path("hashtag") hashtag: String,
        @Query("max_id") maxId: String? = null,
    ): Response<List<Status>>

    // -- Statuses ------------------------------------------------------------

    @GET("api/v1/statuses/{id}")
    suspend fun getStatus(@Path("id") id: String): Status

    @GET("api/v1/statuses/{id}/context")
    suspend fun getContext(@Path("id") id: String): StatusContext

    @FormUrlEncoded
    @POST("api/v1/statuses")
    suspend fun postStatus(
        @Field("status") status: String,
        @Field("in_reply_to_id") inReplyToId: String? = null,
        @Field("visibility") visibility: String = "public",
        @Field("spoiler_text") spoilerText: String? = null,
        @Field("sensitive") sensitive: Boolean? = null,
        @Field("media_ids[]") mediaIds: List<String>? = null,
        // Poll and media are mutually exclusive server-side; only ever send one. Local-only, see [Poll].
        @Field("poll[options][]") pollOptions: List<String>? = null,
        @Field("poll[multiple]") pollMultiple: Boolean? = null,
        @Field("poll[expires_in]") pollExpiresIn: Int? = null,
    ): Status

    /**
     * Posts through the legacy Twitter-compat API instead of the Mastodon one above: it's the
     * only endpoint that accepts an arbitrary combination of circles ([circleAllow]) and
     * individual people ([contactAllow]) as a post's audience -- the Mastodon endpoint only
     * accepts a single circle id in place of `visibility`. No `sensitive` param exists here
     * (see ComposeViewModel doc). [mediaIds] is comma-separated, not repeated fields, unlike
     * [postStatus] -- confirmed against `Module\Api\Twitter\Statuses\Update.php`. The response
     * is Twitter-shaped; callers should re-fetch via [getStatus] using [LegacyStatusRef.idStr]
     * (which is the item's uri-id) rather than parsing it further.
     */
    @FormUrlEncoded
    @POST("api/statuses/update.json")
    suspend fun postStatusWithAudience(
        @Field("status") status: String,
        @Field("in_reply_to_status_id") inReplyToStatusId: String? = null,
        @Field("title") title: String? = null,
        @Field("contact_allow[]") contactAllow: List<String>? = null,
        @Field("circle_allow[]") circleAllow: List<String>? = null,
        @Field("media_ids") mediaIds: String? = null,
    ): LegacyStatusRef

    @GET("api/friendica/circle_show.json")
    suspend fun circles(): List<Circle>

    /** [count] is capped server-side at 200 (`ContactEndpoint::MAX_COUNT`); cursor pagination beyond that is unused here. */
    @GET("api/followers/list.json")
    suspend fun followersList(@Query("count") count: Int = 200): FollowerListResponse

    @DELETE("api/v1/statuses/{id}")
    suspend fun deleteStatus(@Path("id") id: String)

    @POST("api/v1/statuses/{id}/favourite")
    suspend fun favourite(@Path("id") id: String): Status

    @POST("api/v1/statuses/{id}/unfavourite")
    suspend fun unfavourite(@Path("id") id: String): Status

    @POST("api/v1/statuses/{id}/reblog")
    suspend fun reblog(@Path("id") id: String): Status

    @POST("api/v1/statuses/{id}/unreblog")
    suspend fun unreblog(@Path("id") id: String): Status

    @POST("api/v1/statuses/{id}/bookmark")
    suspend fun bookmark(@Path("id") id: String): Status

    @POST("api/v1/statuses/{id}/unbookmark")
    suspend fun unbookmark(@Path("id") id: String): Status

    // -- Polls (local voting/creation only, not federated) --------------------

    @GET("api/v1/polls/{id}")
    suspend fun getPoll(@Path("id") id: String): Poll

    @FormUrlEncoded
    @POST("api/v1/polls/{id}/votes")
    suspend fun votePoll(@Path("id") id: String, @Field("choices[]") choices: List<Int>): Poll

    // -- Notifications -----------------------------------------------------

    @GET("api/v1/notifications")
    suspend fun notifications(@Query("max_id") maxId: String? = null): Response<List<Notification>>

    @POST("api/v1/notifications/clear")
    suspend fun clearNotifications()

    @POST("api/v1/notifications/{id}/dismiss")
    suspend fun dismissNotification(@Path("id") id: String)

    // -- Conversations (DMs) ------------------------------------------------
    //
    // GET/DELETE/read use the Mastodon-compatible /api/v1/conversations surface, which reads
    // and mutates Friendica's legacy `mail` table -- the same store the web UI's own Messages
    // uses. There is no Mastodon-API endpoint to *send* into that store (POST /api/v1/statuses
    // with visibility=direct is a fully separate, disconnected mechanism -- see
    // ConversationRepository), so sending and fetching one conversation's full message history
    // go through the Twitter-compat /api/direct_messages endpoints instead, which read/write
    // the same `mail` rows. Both surfaces share the same OAuth Bearer auth via BaseApi.

    @GET("api/v1/conversations")
    suspend fun conversations(@Query("max_id") maxId: String? = null): Response<List<Conversation>>

    /** Requires the server-side inverted-condition fix (see friendica-larpnet PR #14) to ever return non-422. */
    @POST("api/v1/conversations/{id}/read")
    suspend fun markConversationRead(@Path("id") id: String): Conversation

    /** Requires the server-side inverted-condition fix (see friendica-larpnet PR #14) to ever return non-422. */
    @DELETE("api/v1/conversations/{id}")
    suspend fun deleteConversation(@Path("id") id: String)

    /** All messages exchanged with one contact (both directions), newest first, Link-header paginated. */
    @GET("api/direct_messages/all.json")
    suspend fun directMessages(
        @Query("profileurl") profileUrl: String,
        @Query("count") count: Int = 40,
        @Query("max_id") maxId: String? = null,
    ): Response<List<DirectMessage>>

    /**
     * NewDM.php's own early guard is `empty($text) || empty($screen_name) && empty($user_id)`
     * (note the `&&` binds tighter than `||`) -- it only checks for the presence of
     * `screen_name` or `user_id`, never `profileurl`, even though `profileurl` is a valid
     * resolvable identifier further down in getContactIDForSearchterm(). Passing only
     * `profileurl` trips that guard and the endpoint silently no-ops (200, empty body) --
     * confirmed live. `screen_name` (nickname, or `nick@host` for remote accounts -- both
     * handled by getContactIDForSearchterm) sidesteps it entirely.
     */
    @FormUrlEncoded
    @POST("api/direct_messages/new.json")
    suspend fun sendDirectMessage(
        @Field("screen_name") screenName: String,
        @Field("text") text: String,
    ): DirectMessage

    // -- Media ---------------------------------------------------------------

    @Multipart
    @POST("api/v1/media")
    suspend fun uploadMedia(
        @Part file: MultipartBody.Part,
        @Part("description") description: RequestBody? = null,
    ): MediaAttachment

    // -- Photo Albums ----------------------------------------------------------
    //
    // Friendica-native endpoints (Module\Api\Friendica\Photo*), not part of the Mastodon-API
    // surface. Both list calls return a bare JSON array (not enveloped in a wrapper object,
    // despite what the third-party wiki docs show) -- confirmed against the server's own
    // addFormattedContent, which only uses a wrapper key to name an XML root element; the JSON
    // formatter strips it. There is no album-creation endpoint: uploading the first photo with
    // a new album name implicitly creates it server-side.

    @GET("api/friendica/photoalbums")
    suspend fun photoAlbums(): List<FriendicaPhotoAlbum>

    @GET("api/friendica/photoalbum")
    suspend fun photosInAlbum(@Query("album") album: String): List<FriendicaPhoto>

    /** Field name `media`, not base64 -- confirmed against Photo/Create.php, which reads `$_FILES['media']`. */
    @Multipart
    @POST("api/friendica/photo/create")
    suspend fun createPhoto(
        @Part media: MultipartBody.Part,
        @Part("album") album: RequestBody,
        @Part("desc") desc: RequestBody? = null,
    ): FriendicaPhoto

    @FormUrlEncoded
    @POST("api/friendica/photo/delete")
    suspend fun deletePhoto(@Field("photo_id") photoId: String)

    // -- Instance ------------------------------------------------------------

    @GET("api/v1/instance")
    suspend fun instance(): Instance

    // -- Push notifications ---------------------------------------------------

    /** Server-side native-client counterpart of the larpnet_notifications theme's browser push setup. */
    @GET("api/v1/larpnet_push_config")
    suspend fun larpnetPushConfig(): PushConfig

    /**
     * Registers (or, with unregister=1, deletes) an FCM device token -- see the larpnet_fcm
     * addon server-side. Not under api/v1/: it's a plain Friendica module route, not a
     * Mastodon-API-compatible endpoint. Requires the "push" OAuth scope.
     */
    @FormUrlEncoded
    @POST("larpnet_fcm")
    suspend fun registerFcmToken(
        @Field("token") token: String,
        @Field("unregister") unregister: Int? = null,
    ): FcmRegistrationResult

    // -- Groups and pages (larpnet) ------------------------------------------

    /**
     * The person's groups and pages, and ones they were given to manage
     * (`LarpnetLinkedAccounts.php`). Call through the person's API ([AppContainer.personApi]).
     */
    @GET("api/v1/larpnet/linked_accounts")
    suspend fun linkedAccounts(): List<LinkedAccount>

    /** [type] is one of [LinkedAccount.Kind]'s keys; errors carry `error_description`. */
    @FormUrlEncoded
    @POST("api/v1/larpnet/linked_accounts")
    suspend fun createLinkedAccount(
        @Field("display_name") displayName: String,
        @Field("username") username: String,
        @Field("type") type: String,
    ): LinkedAccount

    /** A token for this app to act as the group or page. */
    @POST("api/v1/larpnet/linked_accounts/{uid}/token")
    suspend fun linkedAccountToken(@Path("uid") uid: String): LinkedAccountToken

    // -- Matrix chat -----------------------------------------------------------

    /**
     * `POST larpnet_matrix` -- the `larpnet_matrix` addon's native-app identity endpoint
     * (`larpnet_matrix_post()`). Any valid app token works, same trust level as reading the
     * user's own timeline. Returns a short-lived (60s) JWT the caller trades at the returned
     * homeserver's `/login` for a real Matrix session -- see `MatrixRepository`.
     */
    @POST("larpnet_matrix")
    suspend fun matrixLogin(): MatrixLoginResponse

    /**
     * `POST larpnet_matrix/encryption` (`larpnet_matrix_encryption_endpoint()`) -- [action] is
     * `get`, `confirm`, `set_private` or `prepare_standard`. See [MatrixEncryptionInfo].
     */
    @FormUrlEncoded
    @POST("larpnet_matrix/encryption")
    suspend fun matrixEncryption(@Field("action") action: String): MatrixEncryptionInfo

    /**
     * `POST larpnet_matrix/mute` (`larpnet_matrix_mute_endpoint()`) -- the shared per-room mute,
     * the same one the web client uses: a Matrix push rule written server-side, so a timed mute
     * also ends with no client running. See [MatrixMuteRequest].
     */
    @POST("larpnet_matrix/mute")
    suspend fun matrixMute(@Body body: MatrixMuteRequest): MatrixMutesResponse
}
