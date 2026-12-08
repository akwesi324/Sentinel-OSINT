package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class FbiWantedResponse(
    val total: Int = 0,
    val page: Int = 1,
    val items: List<FbiWantedItem> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class FbiWantedItem(
    val uid: String = "",
    val title: String? = null,
    val description: String? = null,
    val caution: String? = null,
    @Json(name = "warning_message") val warningMessage: String? = null,
    @Json(name = "reward_text") val rewardText: String? = null,
    val subjects: List<String>? = null,
    @Json(name = "field_offices") val fieldOffices: List<String>? = null,
    val publication: String? = null,
    val url: String? = null,
    val images: List<FbiImage>? = null,
)

@JsonClass(generateAdapter = true)
data class FbiImage(
    val original: String? = null,
    val thumb: String? = null,
    val large: String? = null,
    val caption: String? = null,
)

interface FbiWantedApi {
    @GET("wanted/v1/list")
    suspend fun listWanted(
        @Query("title") title: String? = null,
        @Query("field_offices") fieldOffices: String? = null,
        @Query("pageSize") pageSize: Int = 20,
        @Query("page") page: Int = 1,
    ): FbiWantedResponse
}

@JsonClass(generateAdapter = true)
data class InterpolRedResponse(
    val total: Int = 0,
    @Json(name = "_embedded") val embedded: InterpolEmbedded? = null,
)

@JsonClass(generateAdapter = true)
data class InterpolEmbedded(
    val notices: List<InterpolNoticeItem> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class InterpolNoticeItem(
    @Json(name = "entity_id") val entityId: String = "",
    val forename: String? = null,
    val name: String? = null,
    @Json(name = "date_of_birth") val dateOfBirth: String? = null,
    val nationalities: List<String>? = null,
    @Json(name = "_links") val links: InterpolLinks? = null,
)

@JsonClass(generateAdapter = true)
data class InterpolLinks(
    val self: InterpolHref? = null,
    val thumbnail: InterpolHref? = null,
)

@JsonClass(generateAdapter = true)
data class InterpolHref(
    val href: String? = null,
)

interface InterpolNoticesApi {
    @GET("notices/v1/red")
    suspend fun listRedNotices(
        @Query("name") name: String? = null,
        @Query("nationality") nationality: String? = null,
        @Query("resultPerPage") resultPerPage: Int = 20,
        @Query("page") page: Int = 1,
    ): InterpolRedResponse
}
