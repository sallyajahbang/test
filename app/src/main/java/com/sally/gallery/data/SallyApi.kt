package com.sally.gallery.data

import com.sally.gallery.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class ApiException(message: String) : Exception(message)

@Serializable
private data class Suggestion(val value: String? = null, val label: String? = null)

/**
 * Klien API Sally. API key dan user_id diambil dari BuildConfig (GitHub Secrets saat CI).
 * Key tidak pernah di-log, dan pesan error tidak memuat URL.
 */
class SallyApi(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /** Cari post berdasarkan tag (sudah termasuk meta-tag sort). */
    suspend fun search(tags: String, page: Int, limit: Int = PAGE_SIZE): Result<List<Post>> =
        postRequest(
            "tags" to tags,
            "pid" to page.toString(),
            "limit" to limit.toString(),
        )

    suspend fun fetchPost(id: Long): Result<Post> =
        postRequest("id" to id.toString()).mapCatching {
            it.firstOrNull() ?: throw ApiException("Post tidak ditemukan")
        }

    /** Saran tag untuk satu kata yang sedang diketik. */
    suspend fun autocomplete(text: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = AUTOCOMPLETE_URL.newBuilder()
                .addQueryParameter("q", text)
                .build()
            json.decodeFromString<List<Suggestion>>(execute(url))
                .mapNotNull { it.value ?: it.label?.substringBefore(" (") }
        }
    }

    private suspend fun postRequest(vararg params: Pair<String, String>): Result<List<Post>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder = POST_URL.newBuilder()
                    .addQueryParameter("page", "dapi")
                    .addQueryParameter("s", "post")
                    .addQueryParameter("q", "index")
                    .addQueryParameter("json", "1")

                params
                    .filter { it.second.isNotBlank() }
                    .forEach { (key, value) -> builder.addQueryParameter(key, value) }

                builder
                    .addQueryParameter("api_key", BuildConfig.SALLY_API_KEY)
                    .addQueryParameter("user_id", BuildConfig.SALLY_USER_ID)

                parsePosts(execute(builder.build()))
            }
        }

    private fun execute(url: HttpUrl): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SallyGallery/0.1")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ApiException("HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }

    /**
     * Respons sukses berupa array JSON. Respons gagal berupa objek
     * {"success": false, "message": "search down"} atau mirip.
     */
    private fun parsePosts(body: String): List<Post> {
        val text = body.trim()
        return when {
            text.isEmpty() -> emptyList()
            text.startsWith("[") -> json.decodeFromString<List<RawPost>>(text).mapNotNull { it.toPost() }
            text.startsWith("{") -> {
                val error = json.decodeFromString<ApiError>(text)
                throw ApiException(error.message ?: "Pencarian sedang tidak tersedia")
            }
            else -> throw ApiException("Respons API tidak dikenali")
        }
    }

    companion object {
        const val PAGE_SIZE = 100
        private val POST_URL = "https://api.rule34.xxx/index.php".toHttpUrl()
        private val AUTOCOMPLETE_URL = "https://api.rule34.xxx/autocomplete.php".toHttpUrl()
    }
}
