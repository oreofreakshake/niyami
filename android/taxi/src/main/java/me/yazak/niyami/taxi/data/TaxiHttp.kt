package me.yazak.niyami.taxi.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class TaxiReply(val code: Int, val body: String)

/** The way to Malé Taxi's server. Tests replace this, so that they can never order a taxi. */
interface TaxiHttp {
    /** Sends a POST when there are [fields]. Throws an [IOException] only when there is no answer. */
    suspend fun send(url: String, fields: Map<String, String>?, token: String?): TaxiReply

    /** Sends [json], with nothing about who is signed in. */
    suspend fun sendJson(url: String, json: String): TaxiReply

    /** What arrives on a socket, until it closes. Each text can be answered with the function. */
    fun socket(url: String): Flow<Pair<String, (String) -> Unit>>
}

class OkTaxiHttp : TaxiHttp {
    private val client = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()

    override suspend fun send(url: String, fields: Map<String, String>?, token: String?): TaxiReply {
        val request = Request.Builder().url(url).header("Accept", "application/json")
        if (token != null) request.header("Authorization", "Bearer $token")
        if (fields != null) request.post(FormBody.Builder().apply { fields.forEach { (key, value) -> add(key, value) } }.build())
        return answer(request.build())
    }

    override suspend fun sendJson(url: String, json: String) =
        answer(Request.Builder().url(url).header("Accept", "application/json").post(json.toRequestBody("application/json".toMediaType())).build())

    private suspend fun answer(request: Request): TaxiReply {
        val call = client.newCall(request)
        return suspendCancellableCoroutine { waiting ->
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    runCatching { response.use { TaxiReply(it.code, it.body.string()) } }
                        .fold({ waiting.resume(it) }, { waiting.resumeWithException(it) })
                }
            })
        }
    }

    override fun socket(url: String): Flow<Pair<String, (String) -> Unit>> = callbackFlow {
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                trySend(Pair(text) { answer -> webSocket.send(answer) })
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close()
            }
        }
        val socket = client.newWebSocket(Request.Builder().url(url).build(), listener)
        awaitClose { socket.cancel() }
    }
}
