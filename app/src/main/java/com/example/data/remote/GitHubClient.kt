package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Builds an HTTPS-only Retrofit client for api.github.com.
 * Uses a NetworkInterceptor to avoid forwarding the Authorization header to external
 * redirect targets (e.g., GitHub's signed blob storage URLs for logs and artifact ZIPs).
 */
object GitHubClient {
    const val API_HOST = "api.github.com"
    private const val BASE_URL = "https://$API_HOST/"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun create(tokenProvider: () -> String?): GitHubApiService {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val builder = request.newBuilder()
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "ApkForge-Android/1.0")

                val token = tokenProvider()?.trim().orEmpty()
                if (request.url.isHttps && request.url.host.equals(API_HOST, ignoreCase = true) && token.isNotEmpty()) {
                    builder.header("Authorization", "Bearer $token")
                } else {
                    builder.removeHeader("Authorization")
                }
                chain.proceed(builder.build())
            }
            .build()

        return Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GitHubApiService::class.java)
    }

    fun isValidRepoName(name: String): Boolean {
        return name.isNotBlank() &&
            name.length <= 100 &&
            REPO_NAME_REGEX.matches(name)
    }

    fun sanitizeRepoName(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9._-]+"), "-")
            .trim('-', '.')
        return cleaned.ifBlank { "my-apk-app" }.take(60)
    }

    private val REPO_NAME_REGEX = Regex("^[a-zA-Z0-9._-]+$")
}
