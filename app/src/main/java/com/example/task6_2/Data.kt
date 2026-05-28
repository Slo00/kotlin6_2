package com.example.task6_2

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.URLProtocol
import io.ktor.http.path
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ======================================================
// Data-слой: DTO + удалённый источник (Ktor) + реализация репозитория.
// Здесь же простой DI-контейнер (AppContainer).
// ======================================================

// ----- DTO (то, что реально приходит от nobelprize.org) -----
// Локализованные строки в API лежат как { "en": "...", "no": "..." }
@Serializable
data class LocalizedDto(
    val en: String? = null,
    val no: String? = null,
    val se: String? = null,
)

@Serializable
data class PrizesResponseDto(
    val nobelPrizes: List<PrizeDto> = emptyList(),
)

@Serializable
data class PrizeDto(
    val awardYear: String? = null,
    val category: LocalizedDto? = null,
    val laureates: List<LaureateDto> = emptyList(),
)

@Serializable
data class LaureateDto(
    val id: String? = null,
    val fullName: LocalizedDto? = null,
    val knownName: LocalizedDto? = null,
    val motivation: LocalizedDto? = null,
    val portion: String? = null,
)

@Serializable
data class LaureateDetailsDto(
    val id: String? = null,
    val fullName: LocalizedDto? = null,
    val birth: BirthDto? = null,
    val wikipedia: WikipediaDto? = null,
)

@Serializable
data class BirthDto(val place: PlaceDto? = null)

@Serializable
data class PlaceDto(
    val city: LocalizedDto? = null,
    val country: LocalizedDto? = null,
)

@Serializable
data class WikipediaDto(val url: String? = null)

// ----- Удалённый источник данных -----

class NobelApi(private val client: HttpClient) {

    suspend fun fetchPrizes(year: Int?, category: String?, limit: Int = 25, offset: Int = 0): PrizesResponseDto {
        return client.get("nobelPrizes") {
            parameter("limit", limit)
            parameter("offset", offset)
            if (year != null) parameter("nobelPrizeYear", year)
            if (!category.isNullOrBlank()) parameter("nobelPrizeCategory", category)
        }.body()
    }

    suspend fun fetchLaureate(id: String): LaureateDetailsDto {
        // v2.1 отдаёт по этому пути массив с одним элементом, а не объект — берём первый.
        val list: List<LaureateDetailsDto> = client.get("laureate/$id").body()
        return list.firstOrNull() ?: LaureateDetailsDto(id = id)
    }
}

// ----- Реализация репозитория: DTO -> Entity -----

class NobelRepositoryImpl(private val api: NobelApi) : NobelRepository {

    override suspend fun getLaureates(filter: Filter): Result<List<Laureate>> = runCatching {
        val response = api.fetchPrizes(filter.year, filter.category)
        // Раскладываем призы в плоский список лауреатов (один приз = несколько лауреатов).
        response.nobelPrizes.flatMap { prize ->
            prize.laureates.mapNotNull { l ->
                val id = l.id ?: return@mapNotNull null
                Laureate(
                    id = id,
                    fullName = l.fullName?.en ?: l.knownName?.en.orEmpty(),
                    motivation = l.motivation?.en.orEmpty(),
                    awardYear = prize.awardYear.orEmpty(),
                    category = prize.category?.en.orEmpty(),
                    portion = l.portion.orEmpty(),
                )
            }
        }
    }

    override suspend fun getLaureateDetails(id: String, fallback: Laureate): Result<LaureateDetails> = runCatching {
        val dto = api.fetchLaureate(id)
        LaureateDetails(
            id = id,
            fullName = dto.fullName?.en ?: fallback.fullName,
            awardYear = fallback.awardYear,
            category = fallback.category,
            motivation = fallback.motivation,
            birthCountry = dto.birth?.place?.country?.en,
            birthPlace = dto.birth?.place?.city?.en,
            portraitUrl = null, // в v2.1 портрета прямо нет; оставляем заглушку
        )
    }
}

// ----- DI: один HttpClient на приложение -----

object AppContainer {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: HttpClient by lazy {
        HttpClient(Android) {
            // Конвертация JSON <-> kotlinx-serialization
            install(ContentNegotiation) { json(json) }

            // Логирование (с интерсептором — см. отчёт)
            install(Logging) {
                logger = object : Logger {
                    override fun log(message: String) {
                        Log.d("KtorClient", message)
                    }
                }
                level = LogLevel.INFO
            }

            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }

            // baseUrl на все запросы
            defaultRequest {
                url {
                    protocol = URLProtocol.HTTPS
                    host = "api.nobelprize.org"
                    path("2.1/")
                }
            }
        }
    }

    val repository: NobelRepository by lazy { NobelRepositoryImpl(NobelApi(httpClient)) }
    val getLaureates by lazy { GetLaureatesUseCase(repository) }
    val getLaureateDetails by lazy { GetLaureateDetailsUseCase(repository) }

    // Простой in-memory кэш лауреатов из последней загрузки.
    // Лежит здесь, а не во ViewModel, чтобы оставаться общим между экраном списка и экраном детализации
    // (каждый NavBackStackEntry получает свою VM).
    val laureatesCache: MutableMap<String, Laureate> = mutableMapOf()
}
