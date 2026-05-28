package com.example.task6_2

// ======================================================
// Domain-слой: чистые бизнес-объекты + контракты + сценарии.
// Ни о чём не знает: ни о Ktor, ни о Compose.
// ======================================================

data class Laureate(
    val id: String,
    val fullName: String,
    val motivation: String,
    val awardYear: String,
    val category: String,
    val portion: String,
)

data class LaureateDetails(
    val id: String,
    val fullName: String,
    val awardYear: String,
    val category: String,
    val motivation: String,
    val birthCountry: String?,
    val birthPlace: String?,
    val portraitUrl: String?,
)

data class Filter(
    val year: Int? = null,
    val category: String? = null, // physics / chemistry / literature / peace / medicine / economics
)

// Категории - захардкожены, ибо API их не отдаёт отдельным эндпоинтом.
val NobelCategories = listOf(
    "physics", "chemistry", "literature", "peace", "medicine", "economics"
)

interface NobelRepository {
    suspend fun getLaureates(filter: Filter): Result<List<Laureate>>
    suspend fun getLaureateDetails(id: String, fallback: Laureate): Result<LaureateDetails>
}

class GetLaureatesUseCase(private val repo: NobelRepository) {
    suspend operator fun invoke(filter: Filter) = repo.getLaureates(filter)
}

class GetLaureateDetailsUseCase(private val repo: NobelRepository) {
    suspend operator fun invoke(id: String, fallback: Laureate) =
        repo.getLaureateDetails(id, fallback)
}
