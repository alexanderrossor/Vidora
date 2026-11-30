package com.example.data.remote

import com.squareup.moshi.Moshi
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

interface BackendApiService {
    @GET("api/v1/health")
    suspend fun healthCheck(): Response<HealthResponse>

    @POST("api/v1/resolve")
    suspend fun resolveLink(@Body request: ResolveLinkRequest): Response<ResolveLinkResponse>
}

class BackendApiClient(
    private val baseOkHttpClient: OkHttpClient,
    private val moshi: Moshi,
) {
    fun createService(baseUrl: String, authToken: String): BackendApiService {
        val clientBuilder = baseOkHttpClient.newBuilder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)

        if (authToken.isNotBlank()) {
            clientBuilder.addInterceptor(
                Interceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("Authorization", "Bearer $authToken")
                        .build()
                    chain.proceed(request)
                }
            )
        }

        val logging = HttpLoggingInterceptor().apply {
            redactHeader("Authorization")
            redactHeader("Cookie")
            level = HttpLoggingInterceptor.Level.BASIC
        }
        clientBuilder.addInterceptor(logging)

        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(clientBuilder.build())
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(BackendApiService::class.java)
    }
}
