package com.help.app.shoplist.data.repository

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.help.app.shoplist.data.chat.LoginService
import com.help.app.shoplist.data.chat.SessionVault
import com.help.app.shoplist.domain.ChatRepository
import com.help.app.shoplist.domain.model.ChatModel
import com.help.app.shoplist.domain.model.ShopItemInfo
import com.help.app.shoplist.domain.model.VoiceCommand
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

private const val AUTH = "https://auth.openai.com"
private const val API = "https://api.openai.com/v1"
private const val PLAN = "chatgpt.tokens.use.direct"

class ChatRepositoryImpl @Inject constructor(
    private val app: Application
) : ChatRepository {
    private val foreground = MutableStateFlow(false)

    override fun setForeground(isForeground: Boolean) {
        foreground.value = isForeground
    }
    private val settings = app.getSharedPreferences("chat_registration", 0)
    override var stage = "OAuth"
        private set
    private val vault = SessionVault(app)
    private var session = vault.read()
    private var token = session?.getString("access")
    override var account = session?.getString("account")
        private set

    private fun saveSession(result: JSONObject, name: String) {
        require(PLAN in result.getString("scope").split(' '))
        val record = JSONObject()
            .put("access", result.getString("access_token"))
            .put("refresh", result.getString("refresh_token"))
            .put("account", name)
            .put("expires", System.currentTimeMillis() / 1000 + result.getLong("expires_in"))
        vault.write(record)
        session = record
        token = record.getString("access")
        account = name
    }

    private fun refreshIfNeeded() {
        val current = checkNotNull(session)
        if (current.getLong("expires") > System.currentTimeMillis() / 1000 + 30) return
        stage = "Session refresh"
        val form = Uri.Builder().appendQueryParameter("grant_type", "refresh_token")
            .appendQueryParameter("client_id", checkNotNull(settings.getString("client", null)))
            .appendQueryParameter("refresh_token", current.getString("refresh"))
            .appendQueryParameter("resource", API).build().encodedQuery
        val result = JSONObject(request("$AUTH/api/accounts/oauth/token", form, true))
        saveSession(result, current.getString("account"))
    }

    fun logout() {
        vault.clear()
        session = null
        token = null
        account = null
        settings.edit().remove("client").remove("subject").remove("pending_client").apply()
    }

    private fun randomValue(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return encode(bytes)
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun decode(value: String) = Base64.decode(value, Base64.URL_SAFE)

    private fun request(url: String, body: String? = null, form: Boolean = false): String {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 60000
            if (url.startsWith("$API/")) connection.setRequestProperty("Authorization", "Bearer ${checkNotNull(token)}")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            if (connection.responseCode == 401 || (stage == "Session refresh" && connection.responseCode == 400)) {
                vault.clear()
                session = null
                token = null
                account = null
            }
            if (connection.responseCode !in 200..299) {
                val reason = if (form) {
                    runCatching {
                        val raw = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                        val error = JSONObject(raw)
                        val code = error.optJSONObject("error")?.optString("code") ?: error.optString("error")
                        when (code) {
                            "invalid_grant", "invalid_client", "invalid_request", "invalid_scope",
                            "unauthorized_client", "access_denied", "invalid_target", "invalid_code",
                            "invalid_redirect_uri", "invalid_code_verifier", "unsupported_grant_type" -> code
                            else -> "other"
                        }
                    }.getOrDefault("unknown")
                } else ""
                stage += " (HTTP ${connection.responseCode} $reason)"
                error("HTTP failure")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun verify(jwt: String, client: String, nonce: String): JSONObject {
        val parts = jwt.split('.')
        require(parts.size == 3)
        val header = JSONObject(String(decode(parts[0])))
        require(header.getString("alg") == "RS256")
        stage = "OpenAI JWKS"
        val keys = JSONObject(request("$AUTH/.well-known/jwks.json")).getJSONArray("keys")
        stage = "Signature"
        val key = (0 until keys.length()).map { keys.getJSONObject(it) }
            .single { it.getString("kid") == header.getString("kid") && it.getString("kty") == "RSA" }
        val spec = RSAPublicKeySpec(BigInteger(1, decode(key.getString("n"))), BigInteger(1, decode(key.getString("e"))))
        val signature = Signature.getInstance("SHA256withRSA")
        signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(spec))
        signature.update("${parts[0]}.${parts[1]}".toByteArray())
        require(signature.verify(decode(parts[2])))
        stage = "Identity claims"
        val claims = JSONObject(String(decode(parts[1])))
        stage = "Issuer"
        require(claims.getString("iss") == AUTH)
        stage = "Audience"
        val audience = claims.optJSONArray("aud")
        if (audience == null) {
            require(claims.getString("aud") == client)
        } else {
            require((0 until audience.length()).any { audience.getString(it) == client })
            if (audience.length() > 1) require(claims.optString("azp") == client)
        }
        stage = "Token expiration"
        val remaining = claims.getLong("exp") - System.currentTimeMillis() / 1000
        if (remaining <= 0) stage = "Token expiration ($remaining s)"
        require(remaining > 0)
        stage = "Nonce"
        require(claims.getString("nonce") == nonce)
        stage = "Subject"
        require(claims.getString("sub").isNotBlank())
        return claims
    }

    @Volatile private var pendingLogin: ServerSocket? = null

    override fun cancelLogin() {
        pendingLogin?.close()
    }

    override suspend fun login(): String {
        val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
        val service = Intent(app, LoginService::class.java).putExtra("ready",
            object : android.os.ResultReceiver(null) {
                override fun onReceiveResult(resultCode: Int, resultData: android.os.Bundle?) {
                    ready.complete(Unit)
                }
            })
        try {
            androidx.core.content.ContextCompat.startForegroundService(app, service)
            kotlinx.coroutines.withTimeout(5000) { ready.await() }
            return authorize()
        } finally {
            app.stopService(service)
        }
    }

    private suspend fun authorize(): String = withContext(Dispatchers.IO) {
        stage = "Browser"
        val state = randomValue()
        val nonce = randomValue()
        val verifier = randomValue()
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val host = settings.getString("host", null) ?: "urn:uuid:${UUID.randomUUID()}".also {
            settings.edit().putString("host", it).commit()
        }
        val saved = settings.getString("client", null)
        val pending = if (saved == null && !settings.contains("subject")) {
            settings.getString("pending_client", null)
        } else null
        val requestedClient = saved ?: pending
        val listener = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val redirect = "http://127.0.0.1:${listener.localPort}/auth/callback"
        val loginTimeoutMs = if (saved == null) 180_000 else 60_000
        val deadline = android.os.SystemClock.elapsedRealtime() + loginTimeoutMs
        val callback = listener.use {
            pendingLogin = it
            it.soTimeout = loginTimeoutMs
            val url = Uri.parse("$AUTH/api/accounts/authorize").buildUpon()
                .appendQueryParameter("client_id", requestedClient ?: "dynamic_agent_client")
                .appendQueryParameter("ext_agent_host_id", host)
                .appendQueryParameter("redirect_uri", redirect)
                .appendQueryParameter("resource", API)
                .appendQueryParameter("scope", "openid profile email offline_access resource.invoke $PLAN")
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("state", state)
                .appendQueryParameter("nonce", nonce)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", challenge)
            if (requestedClient == null) url.appendQueryParameter("agent_name_hint", "Shoplist")
            app.startActivity(Intent(Intent.ACTION_VIEW, url.build()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            stage = "Callback timeout"
            val mode = when {
                saved != null -> "registered"
                pending != null -> "retry"
                else -> "new"
            }
            android.util.Log.i("ShoplistLogin", "Waiting for browser: $loginTimeoutMs ms ($mode)")
            try {
                receiveCallback(it, state, deadline)
            } catch (_: java.net.SocketTimeoutException) {
                android.util.Log.i("ShoplistLogin", "Browser timeout")
                return@withContext "Час входу минув. Почніть нову спробу."
            } catch (failure: java.net.SocketException) {
                if (it.isClosed) return@withContext "Вхід скасовано"
                throw failure
            } finally {
                pendingLogin = null
            }
        }
        android.util.Log.i("ShoplistLogin", "Browser response accepted")
        if (callback.getQueryParameter("error") != null) return@withContext "Вхід скасовано"
        stage = "Client registration"
        val client = callback.getQueryParameter("client_id") ?: checkNotNull(requestedClient)
        require(client.isNotBlank() && client != "dynamic_agent_client")
        require(requestedClient == null || requestedClient == client)
        if (saved == null && !settings.contains("subject")) {
            check(settings.edit().putString("pending_client", client).commit())
            android.util.Log.i("ShoplistLogin", "Pending registration saved")
        }
        val form = Uri.Builder().appendQueryParameter("grant_type", "authorization_code")
            .appendQueryParameter("client_id", client)
            .appendQueryParameter("code", checkNotNull(callback.getQueryParameter("code")))
            .appendQueryParameter("code_verifier", verifier)
            .appendQueryParameter("redirect_uri", redirect)
            .appendQueryParameter("resource", API).build().encodedQuery
        stage = "Return to Shoplist"
        val remaining = 60_000L
        if (kotlinx.coroutines.withTimeoutOrNull(remaining) { foreground.first { it } } == null) {
            return@withContext "Час входу минув. Почніть нову спробу."
        }
        kotlinx.coroutines.delay(500)
        android.util.Log.i("ShoplistLogin", "Shoplist resumed")
        stage = "Token exchange"
        val result = try {
            JSONObject(request("$AUTH/api/accounts/oauth/token", form, true))
        } catch (_: java.net.UnknownHostException) {
            kotlinx.coroutines.delay(2500)
            JSONObject(request("$AUTH/api/accounts/oauth/token", form, true))
        }
        stage = "ID token"
        val identity = verify(result.getString("id_token"), client, nonce)
        val subject = identity.getString("sub")
        require(saved == null || subject == settings.getString("subject", null))
        stage = "ChatGPT plan permission"
        require(PLAN in result.getString("scope").split(' '))
        saveSession(result, identity.optString("email", "ChatGPT"))
        android.util.Log.i("ShoplistLogin", "Session saved")
        settings.edit().putString("client", client).putString("subject", subject)
            .remove("pending_client").apply()
        "Вхід виконано. Натисніть мікрофон, щоб диктувати."
    }

    private fun receiveCallback(listener: ServerSocket, state: String, deadline: Long): Uri {
        while (true) {
            val remaining = deadline - android.os.SystemClock.elapsedRealtime()
            if (remaining <= 0) throw java.net.SocketTimeoutException()
            listener.soTimeout = remaining.toInt()
            val socket = listener.accept()
            android.util.Log.i("ShoplistLogin", "Local connection")
            socket.use {
                try {
                    socket.soTimeout = minOf(1500, remaining.toInt())
                    val reader = socket.getInputStream().bufferedReader()
                    val line = reader.readLine()?.split(" ") ?: continue
                    if (line.size < 2 || line.first() != "GET") continue
                    val uri = Uri.parse(line[1])
                    val valid = uri.path == "/auth/callback" && uri.getQueryParameter("state") == state &&
                        (uri.getQueryParameter("code") != null || uri.getQueryParameter("error") != null)
                    if (!valid) {
                        socket.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        continue
                    }
                    val link = "intent://return#Intent;scheme=shoplist;package=com.help.app.shoplist;launchFlags=0x24000000;end"
                    val body = """
                        <!doctype html><html lang="uk"><meta charset="utf-8">
                        <meta name="viewport" content="width=device-width, initial-scale=1">
                        <title>Shoplist</title>
                        <body style="font:18px system-ui;text-align:center;padding:15vh 16px">
                        <a href="$link">Повернутися до Shoplist</a>
                        <script>location.replace("$link")</script>
                        </body></html>
                    """.trimIndent()
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                    socket.getOutputStream().write(response.toByteArray())
                    return uri
                } catch (_: java.io.IOException) {
                    android.util.Log.i("ShoplistLogin", "Incomplete local connection")
                }
            }
        }
    }

    private val modelKey get() = "model_" + settings.getString("client", "")
    override val selectedModel get() = settings.getString(modelKey, null)
    override val lastRequest get() = settings.getString("${modelKey}_last", null)

    override fun selectModel(slug: String) {
        settings.edit().putString(modelKey, slug).apply()
    }

    override suspend fun models(): List<ChatModel> = withContext(Dispatchers.IO) {
        refreshIfNeeded()
        stage = "Models"
        val catalog = JSONObject(request("$API/models")).getJSONArray("models")
        (0 until catalog.length()).map { catalog.getJSONObject(it) }
            .filter { it.optString("visibility") == "list" }
            .map { ChatModel(it.getString("slug"), it.optString("display_name", it.getString("slug"))) }
            .distinctBy { it.slug }
            .also { require(it.isNotEmpty()) }
    }

    override suspend fun interpret(text: String): VoiceCommand = withContext(Dispatchers.IO) {
        val available = models()
        val model = selectedModel ?: available.first().slug
        if (available.none { it.slug == model }) {
            return@withContext VoiceCommand(emptyList(), emptyList(), "Виберіть доступну модель у налаштуваннях")
        }
        val input = JSONObject().put("role", "user").put("content", text)
        val instructions = """
            Interpret the Ukrainian shopping command.
            Return only one JSON object with fields add (array), remove (array of product names as strings), hint (string).
            Add explicitly requested products. For a dish, plan the necessary ingredients for the requested number
            of servings, using a typical recipe unless specified. If servings are missing use four. Respect exclusions.
            Each addition has Ukrainian strings name, category, note. Put quantities and units in note.
            Combine repeated ingredients. Use common Ukrainian product names in nominative case.
            Remove only products explicitly requested for deletion, using their exact spoken names in nominative case.
            Never delete for an exclusion, recipe, vague reference or unrelated statement.
            For a vague deletion request return empty arrays and a Ukrainian hint asking for the product name.
            For an unrelated request return empty arrays. For successful changes use an empty hint.
        """.trimIndent()
        val payload = JSONObject().put("model", model).put("store", false).put("stream", true)
            .put("input", JSONArray().put(input)).put("instructions", instructions)
        stage = "ChatGPT request"
        val stream = request("$API/responses", payload.toString())
        stage = "ChatGPT response"
        val event = stream.lineSequence().filter { it.startsWith("data:") }
            .map { it.substringAfter(':').trim() }.filter { it != "[DONE]" }
            .map { JSONObject(it) }.first { it.optString("type") == "response.completed" }
        val response = event.getJSONObject("response")
        val reported = response.optString("model").takeIf { it.isNotBlank() }
        val total = response.optJSONObject("usage")?.optInt("total_tokens", -1)
        val summary = buildString {
            append("Запит: $model")
            append("\nВідповідь: ${reported ?: "модель не вказана"}")
            if (total != null && total >= 0) append("\nТокенів: $total")
        }
        settings.edit().putString("${modelKey}_last", summary).apply()
        val output = response.getJSONArray("output")
        val message = (0 until output.length()).map { output.getJSONObject(it) }
            .single { it.getString("type") == "message" }
        val raw = message.getJSONArray("content").getJSONObject(0).getString("text").trim()
        val result = JSONObject(raw.removePrefix("```json").removeSuffix("```").trim())
        val add = result.getJSONArray("add")
        val remove = result.getJSONArray("remove")
        require(add.length() <= 100 && remove.length() <= 100)
        val additions = (0 until add.length()).map {
            val item = add.getJSONObject(it)
            val name = item.getString("name").trim()
            val category = item.getString("category").trim()
            require(name.isNotBlank() && category.isNotBlank())
            ShopItemInfo(productName = name, categoryName = category, productNote = item.getString("note").trim())
        }
        val names = (0 until remove.length()).map { index ->
            remove.getString(index).trim().also { require(it.isNotBlank()) }
        }
        VoiceCommand(additions, names, result.getString("hint").trim())
    }
}