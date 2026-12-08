package com.example.data.repository

import com.example.data.model.RegistrySource
import com.example.data.remote.FbiWantedApi
import com.example.data.remote.InterpolNoticesApi
import com.example.security.InputSanitizer
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import okhttp3.ConnectionSpec
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

data class PublicNotice(
    val id: String,
    val source: RegistrySource,
    val title: String,
    val subtitle: String,
    val jurisdiction: String,
    val summary: String,
    val officialUrl: String,
    val thumbnailUrl: String,
    val publicationDate: String,
    val rewardText: String,
)

class PublicRegistryRepository {
    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient by lazy {
        val headerInterceptor = Interceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "SentinelOSINT/1.0 (Android; Public Registry Research)")
                .header("Accept", "application/json")
                .build()
            chain.proceed(request)
        }
        OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .addInterceptor(headerInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val fbiApi: FbiWantedApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.fbi.gov/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(FbiWantedApi::class.java)
    }

    private val interpolApi: InterpolNoticesApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://ws-public.interpol.int/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(InterpolNoticesApi::class.java)
    }

    suspend fun fetchFbiNotices(query: String, page: Int = 1): Result<Pair<Int, List<PublicNotice>>> {
        return try {
            val cleanQuery = InputSanitizer.sanitizeText(query, maxLength = 80, allowNewlines = false)
                .ifBlank { null }
            val response = fbiApi.listWanted(title = cleanQuery, page = page)
            val notices = response.items.map { item ->
                val rawSummary = listOfNotNull(
                    item.caution?.takeIf { it.isNotBlank() },
                    item.description?.takeIf { it.isNotBlank() },
                    item.warningMessage?.takeIf { it.isNotBlank() },
                ).joinToString("\n\n")
                val image = item.images?.firstOrNull()
                val rawThumb = image?.thumb ?: image?.large ?: image?.original ?: ""
                PublicNotice(
                    id = item.uid.ifBlank { "fbi_${item.title.hashCode()}" },
                    source = RegistrySource.FBI_WANTED,
                    title = InputSanitizer.sanitizeText(item.title ?: "Untitled Notice", 200, false),
                    subtitle = InputSanitizer.sanitizeText(
                        item.subjects?.joinToString(" • ").orEmpty().ifBlank { "Public Notice" },
                        300,
                        false
                    ),
                    jurisdiction = InputSanitizer.sanitizeText(
                        item.fieldOffices?.joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } }
                            .orEmpty().ifBlank { "Federal Bureau of Investigation" },
                        120,
                        false
                    ),
                    summary = InputSanitizer.sanitizeText(
                        rawSummary.ifBlank { "View official FBI Wanted notice for complete public advisories." },
                        2000
                    ),
                    officialUrl = InputSanitizer.sanitizeHttpsUrl(item.url.orEmpty())
                        .ifEmpty { "https://www.fbi.gov/wanted" },
                    thumbnailUrl = InputSanitizer.sanitizeHttpsUrl(rawThumb),
                    publicationDate = InputSanitizer.sanitizeText(item.publication.orEmpty().take(10), 20, false),
                    rewardText = InputSanitizer.sanitizeText(item.rewardText.orEmpty(), 240, false),
                )
            }
            Result.success(response.total to notices)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchInterpolRedNotices(query: String, page: Int = 1): Result<Pair<Int, List<PublicNotice>>> {
        return try {
            val cleanQuery = InputSanitizer.sanitizeText(query, maxLength = 80, allowNewlines = false)
                .ifBlank { null }
            val response = interpolApi.listRedNotices(name = cleanQuery, page = page)
            val items = response.embedded?.notices.orEmpty()
            val notices = items.map { item ->
                val fullName = listOfNotNull(
                    item.forename?.takeIf { it.isNotBlank() },
                    item.name?.takeIf { it.isNotBlank() },
                ).joinToString(" ").ifBlank { "INTERPOL Notice ${item.entityId}" }
                val nationalities = item.nationalities?.joinToString(", ").orEmpty().ifBlank { "Unspecified" }
                val dob = item.dateOfBirth?.takeIf { it.isNotBlank() } ?: "Not listed"
                val officialPortal = "https://www.interpol.int/How-we-work/Notices/Red-Notices/View-Red-Notices#${item.entityId}"
                PublicNotice(
                    id = item.entityId.ifBlank { "interpol_${fullName.hashCode()}" },
                    source = RegistrySource.INTERPOL_RED,
                    title = InputSanitizer.sanitizeText(fullName, 200, false),
                    subtitle = InputSanitizer.sanitizeText("Red Notice • DOB: $dob", 300, false),
                    jurisdiction = InputSanitizer.sanitizeText("Nationalities: $nationalities", 120, false),
                    summary = InputSanitizer.sanitizeText(
                        "Official INTERPOL Public Red Notice (${item.entityId}). Nationalities: $nationalities. Date of birth: $dob.",
                        2000
                    ),
                    officialUrl = InputSanitizer.sanitizeHttpsUrl(officialPortal),
                    thumbnailUrl = InputSanitizer.sanitizeHttpsUrl(item.links?.thumbnail?.href.orEmpty()),
                    publicationDate = "",
                    rewardText = "",
                )
            }
            Result.success(response.total to notices)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
