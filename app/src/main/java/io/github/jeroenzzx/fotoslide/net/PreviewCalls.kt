package io.github.jeroenzzx.fotoslide.net

import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Asks for previews a few at a time. Making one can take a small server seconds, and it finishes
 * the work even when nobody waits for the answer any more. So a request that has gone out keeps its
 * place until the server answers; without that, scrolling past a thousand photos would leave the
 * server with hundreds of previews to make at once. A request still waiting its turn is dropped as
 * soon as its photo is off the screen.
 */
internal class PreviewCalls(client: OkHttpClient) : Call.Factory {
    private class Sent : AtomicBoolean()

    private val client = client.newBuilder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = AT_ONCE })
        .readTimeout(3, TimeUnit.MINUTES)
        .addInterceptor { chain ->
            chain.request().tag(Sent::class.java)?.set(true)
            chain.proceed(chain.request())
        }
        .build()

    override fun newCall(request: Request): Call {
        val sent = Sent()
        val call = client.newCall(request.newBuilder().tag(Sent::class.java, sent).build())
        return object : Call by call {
            override fun cancel() {
                if (!sent.get()) call.cancel()
            }
        }
    }

    companion object {
        const val AT_ONCE = 3
    }
}
