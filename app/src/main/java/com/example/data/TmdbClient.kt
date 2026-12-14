package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class TmdbClient(
    private val apiToken: String = "eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiIzMWE2OTNkMWQzNTY1MDRhOGIwZDNlYTZjZTdkNzZjOSIsIm5iZiI6MTc2MDQ2OTU5My43MDU5OTk5LCJzdWIiOiI2OGVlYTI1OWEzYmMwNzIzNzFhZWRjMTMiLCJzY29wZXMiOlsiYXBpX3JlYWQiXSwidmVyc2lvbiI6MX0.2ZwGDWYXWhP0dCqmUTwQduIdSuBtvmg5R6TJJe3OZz8"
) {
    private val baseUrl = "https://api.themoviedb.org/3/"
    private val imageBaseUrl = "https://image.tmdb.org/t/p/w500"

    suspend fun fetchMetadata(title: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val encodedTitle = URLEncoder.encode(title, "UTF-8")
        val url = URL("${baseUrl}search/multi?query=$encodedTitle&include_adult=false&language=en-US&page=1")

        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $apiToken")
            setRequestProperty("accept", "application/json")
        }

        try {
            if (connection.responseCode == 200) {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)
                val results = json.optJSONArray("results")

                if (results != null && results.length() > 0) {
                    val firstItem = results.getJSONObject(0)
                    val plotSummary = firstItem.optString("overview").takeIf { it.isNotEmpty() }
                    val posterPath = firstItem.optString("poster_path").takeIf { it.isNotEmpty() && it != "null" }
                    val posterUrl = posterPath?.let { "$imageBaseUrl$it" }

                    return@withContext Pair(plotSummary, posterUrl)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            connection.disconnect()
        }

        return@withContext Pair(null, null)
    }
}
