package com.hypercat.ai.llm

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared pooled HTTP transports for model, streaming and cloud speech requests.
 * Streaming gets a longer read/call window but reuses the same connection pool.
 */
object ModelHttpClient {
    val client: OkHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(100, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val streamingClient: OkHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        client.newBuilder()
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(130, TimeUnit.SECONDS)
            .build()
    }
}
