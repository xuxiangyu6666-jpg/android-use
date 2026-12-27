package dev.pegoku.androiduse.auth

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.pegoku.androiduse.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import java.util.UUID
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.math.BigInteger

@Serializable
data class CodexTokens(
    val idToken: String, val accessToken: String, val refreshToken: String,
    val clientId: String, val subject: String, val email: String?,
    val expiresAt: Long, val scope: String
) {
    override fun toString() = "Fairy session"
}

internal object PlanAuth {
    val json = Json { ignoreUnknownKeys = true }
    fun decode(v: String) = java.util.Base64.getUrlDecoder().decode(v)
    fun checkGrant(scope: String) {
        require("chatgpt.tokens.use.direct" in scope.split(" ")) { "未获得套餐使用权限，请在 ChatGPT 中确认授权。" }
    }
    fun callback(state: String?, expected: String, issued: String?, previous: String?): String {
        require(state == expected && expected.isNotBlank()) { "授权状态不匹配" }
        val id = issued ?: previous ?: error("未收到应用注册信息")
        require(id.isNotBlank() && id != "dynamic_agent_client" && (previous == null || id == previous)) { "应用注册信息不匹配" }
        return id
    }
    fun verified(jwt: String, keys: JsonArray, client: String, nonce: String?, subject: String?): JsonObject {
        val parts = jwt.split('.')
        require(parts.size == 3)
        fun parse(s: String) = json.parseToJsonElement(decode(s).decodeToString()).jsonObject
        val h = parse(parts[0])
        require(h["alg"]?.jsonPrimitive?.content == "RS256")
        val kid = h.getValue("kid").jsonPrimitive.content
        val key = keys.map { it.jsonObject }.single {
            it["kid"]?.jsonPrimitive?.content == kid && it["kty"]?.jsonPrimitive?.content == "RSA" &&
                (it["use"] == null || it["use"]?.jsonPrimitive?.content == "sig")
        }
        fun number(field: String) = BigInteger(1, decode(key.getValue(field).jsonPrimitive.content))
        val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(number("n"), number("e")))
        val sig = Signature.getInstance("SHA256withRSA")
        sig.initVerify(pub)
        sig.update((parts[0] + "." + parts[1]).toByteArray())
        require(sig.verify(decode(parts[2])))
        val claims = parse(parts[1])
        fun claim(k: String) = (claims[k] as? JsonPrimitive)?.contentOrNull
        require(claim("iss") == "https://auth.openai.com")
        val audiences = (claims["aud"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: listOf(claim("aud"))
        require(client in audiences)
        if (audiences.size > 1 || claim("azp") != null) require(claim("azp") == client)
        val now = System.currentTimeMillis()/1000
        require(claim("exp")!!.toLong() > now && (claim("nbf")?.toLong() ?: 0) <= now)
        require(nonce == null || nonce == claim("nonce"))
        require(!claim("sub").isNullOrBlank() && (subject == null || subject == claim("sub")))
        return claims
    }
}

object CodexAuth {
    private const val BASE = "https://auth.openai.com/api/accounts"
    private const val RESOURCE = "https://api.openai.com/v1"
    private const val DYNAMIC = "dynamic_agent_client"
    private lateinit var prefs: SharedPreferences
    private val lock = Mutex()
    private val http = Http.client.newBuilder().followRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(45, java.util.concurrent.TimeUnit.SECONDS).build()
    private val _tokens = MutableStateFlow<CodexTokens?>(null)
    val tokens = _tokens.asStateFlow()
    private val json = PlanAuth.json
    @Volatile private var active: Login? = null

    @Suppress("DEPRECATION")
    fun init(context: Context) {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        prefs = EncryptedSharedPreferences.create(context,"fairy_auth",key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        if (!prefs.contains("host")) check(prefs.edit().putString("host","urn:uuid:" + UUID.randomUUID()).commit())
        _tokens.value = prefs.getString("session",null)?.let { runCatching { json.decodeFromString<CodexTokens>(it) }.getOrNull() }
    }

    private fun save(t: CodexTokens?) {
        val edit = prefs.edit()
        if (t == null) edit.remove("session")
        else edit.putString("session",json.encodeToString(t)).putString("subject",t.subject).putString("registration",t.clientId)
        check(edit.commit())
        _tokens.value = t
    }

    suspend fun signOut(): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        lock.withLock {
            val old = _tokens.value ?: return@withLock true
            val form = FormBody.Builder().add("token",old.refreshToken).add("client_id",old.clientId)
                .add("token_type_hint","refresh_token").build()
            val revoked = runCatching {
                http.newCall(Request.Builder().url("$BASE/oauth/revoke").post(form).build()).execute().use { it.code == 200 }
            }.getOrDefault(false)
            save(null)
            revoked
        }
    }

    private fun read(request: Request): JsonObject = http.newCall(request).execute().use { r ->
        if (!r.isSuccessful) {
            if (r.code == 400 || r.code == 401) error("授权失效，请重新登录。")
            throw IOException("授权服务不可用（${r.code}）")
        }
        runCatching { json.parseToJsonElement(r.body.string()).jsonObject }.getOrElse { error("授权响应格式异常") }
    }

    private fun exchange(form: FormBody.Builder, id: String, nonce: String?, old: CodexTokens? = null): CodexTokens {
        val body = form.add("client_id",id).add("resource",RESOURCE).build()
        val r = read(Request.Builder().url("$BASE/oauth/token").post(body).build())
        fun field(k: String) = (r[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val scope = field("scope") ?: old?.scope ?: error("缺少套餐授权")
        PlanAuth.checkGrant(scope)
        val token = field("id_token")
        val claims = token?.let {
            val jwks = read(Request.Builder().url("https://auth.openai.com/.well-known/jwks.json").build())
            runCatching { PlanAuth.verified(it,jwks.getValue("keys").jsonArray,id,nonce,old?.subject ?: prefs.getString("subject",null)) }
                .getOrElse { error("账号身份验证失败，请检查系统时间并重新登录。") }
        }
        return CodexTokens(token ?: old?.idToken ?: error("缺少身份信息"),
            field("access_token") ?: error("授权不完整"),field("refresh_token") ?: old?.refreshToken ?: error("未授权离线访问"),
            id,claims?.get("sub")?.jsonPrimitive?.content ?: old?.subject ?: error("缺少账号信息"),
            claims?.get("email")?.jsonPrimitive?.contentOrNull ?: old?.email,
            System.currentTimeMillis()/1000 + (field("expires_in")?.toLongOrNull() ?: 300),scope)
    }

    suspend fun fresh(force: Boolean = false): CodexTokens = withContext(Dispatchers.IO) {
        lock.withLock {
            val t = _tokens.value ?: error("请先登录 ChatGPT")
            if (!force && t.expiresAt > System.currentTimeMillis()/1000 + 90) return@withLock t
            val form = FormBody.Builder().add("grant_type","refresh_token").add("refresh_token",t.refreshToken)
            exchange(form,t.clientId,null,t).also { save(it) }
        }
    }

    fun registered() = prefs.contains("registration")

    @Synchronized fun startLogin(newAccount: Boolean = false): Login {
        active?.cancel()
        if (newAccount) check(prefs.edit().remove("registration").remove("subject").commit())
        return Login(prefs.getString("registration",null)).also { active = it }
    }

    class Login internal constructor(private val previous: String?) {
        private fun encode(v: ByteArray) = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(v)
        private fun random() = encode(ByteArray(32).also(SecureRandom()::nextBytes))
        private val state = random()
        private val nonce = random()
        private val verifier = random()
        private val server = ServerSocket(0,4,InetAddress.getByName("127.0.0.1")).apply { soTimeout = 1000 }
        private val redirect = "http://127.0.0.1:${server.localPort}/auth/callback"
        val url = Uri.parse("$BASE/authorize").buildUpon().apply {
            appendQueryParameter("client_id",previous ?: DYNAMIC)
            if (previous == null) appendQueryParameter("agent_name_hint","Fairy")
            appendQueryParameter("ext_agent_host_id",prefs.getString("host",null))
            appendQueryParameter("response_type","code")
            appendQueryParameter("redirect_uri",redirect)
            appendQueryParameter("scope","openid profile email offline_access resource.invoke chatgpt.tokens.use.direct")
            appendQueryParameter("resource",RESOURCE)
            appendQueryParameter("state",state)
            appendQueryParameter("nonce",nonce)
            appendQueryParameter("code_challenge_method","S256")
            appendQueryParameter("code_challenge",encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
        }.build().toString()
        @Volatile private var cancelled = false
        fun cancel() { cancelled = true; runCatching { server.close() } }

        suspend fun complete() = withContext(Dispatchers.IO) {
            val deadline = System.nanoTime() + 300_000_000_000L
            try {
                while (!cancelled && System.nanoTime() < deadline) {
                    ensureActive()
                    val s = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    val uri = s.use { socket ->
                        socket.soTimeout = 3000
                        val raw = runCatching {
                            val reader = socket.getInputStream().bufferedReader()
                            buildString { while (length < 16384) { val ch = reader.read(); if (ch < 0 || ch == 13 || ch == 10) break; append(ch.toChar()) } }
                        }.getOrNull() ?: return@use null
                        val target = raw.split(' ').getOrNull(1) ?: return@use null
                        if (!raw.startsWith("GET /auth/callback?")) return@use null
                        val u = Uri.parse("http://127.0.0.1$target")
                        if (u.getQueryParameter("state") != state) return@use null
                        val msg = "请返回 Fairy 查看授权结果。".toByteArray()
                        runCatching { socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray()+msg) }
                        u
                    } ?: continue
                    if (uri.getQueryParameter("error") != null) error("未完成授权，请重试。")
                    val code = uri.getQueryParameter("code") ?: error("缺少授权码")
                    val id = PlanAuth.callback(uri.getQueryParameter("state"),state,uri.getQueryParameter("client_id"),previous)
                    lock.withLock {
                        check(!cancelled && active === this@Login)
                        check(prefs.edit().putString("registration",id).commit())
                        val form = FormBody.Builder().add("grant_type","authorization_code").add("code",code)
                            .add("redirect_uri",redirect).add("code_verifier",verifier)
                        val result = exchange(form,id,nonce)
                        ensureActive()
                        check(!cancelled && active === this@Login)
                        save(result)
                    }
                    return@withContext
                }
                error("授权已取消或超时")
            } finally { server.close() }
        }
    }
}
