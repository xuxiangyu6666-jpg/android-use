package dev.pegoku.androiduse

import dev.pegoku.androiduse.auth.PlanAuth
import dev.pegoku.androiduse.llm.*
import kotlinx.serialization.json.*
import java.security.*
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class FairyTest {
    @Test fun checksCallback() {
        assertEquals("registered",PlanAuth.callback("ok","ok",null,"registered"))
        assertThrows(IllegalArgumentException::class.java) { PlanAuth.callback("other","ok","registered",null) }
        assertThrows(IllegalArgumentException::class.java) { PlanAuth.callback("ok","ok","other","registered") }
        assertThrows(IllegalArgumentException::class.java) { PlanAuth.callback("ok","ok","dynamic_agent_client",null) }
    }

    @Test fun identityAloneCannotUsePlan() {
        assertThrows(IllegalArgumentException::class.java) { PlanAuth.checkGrant("openid profile") }
        PlanAuth.checkGrant("openid resource.invoke chatgpt.tokens.use.direct")
    }

    @Test fun verifiedIdentityMustMatchRegistration() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pub = pair.public as RSAPublicKey
        fun enc(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
        val keys = buildJsonArray { add(buildJsonObject {
            put("kid","test"); put("kty","RSA"); put("e",enc(pub.publicExponent.toByteArray())); put("n",enc(pub.modulus.toByteArray()))
        }) }
        val header = buildJsonObject { put("kid","test"); put("alg","RS256") }
        val payload = buildJsonObject {
            put("iss","https://auth.openai.com"); put("aud","local"); put("nonce","n")
            put("sub","user"); put("exp",System.currentTimeMillis()/1000 + 60)
        }
        val input = enc(header.toString().toByteArray()) + "." + enc(payload.toString().toByteArray())
        val sig = Signature.getInstance("SHA256withRSA").apply { initSign(pair.private); update(input.toByteArray()) }
        val sample = input + "." + enc(sig.sign())
        assertEquals(payload, PlanAuth.verified(sample,keys,"local","n","user"))
        assertThrows(IllegalArgumentException::class.java) { PlanAuth.verified(sample,keys,"local","other","user") }
        assertThrows(IllegalArgumentException::class.java) { PlanAuth.verified(sample,keys,"local","n","other") }
        assertThrows(IllegalArgumentException::class.java) { PlanAuth.verified(sample,keys,"wrong","n","user") }
    }

    @Test fun localFunctionsAreGrouped() {
        val tools = planTools(buildJsonArray {
            add(buildJsonObject { put("type","function"); put("name","tap") })
            add(buildJsonObject { put("type","web_search") })
        })
        assertEquals("namespace",tools.first().jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("web_search",tools.last().jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun incompleteStreamCannotDispatchTool() {
        val partial = """data: {"type":"response.output_item.done","item":{"type":"function_call","name":"tap"}}""" + "\n"
        fun response(text: String) = Response.Builder().request(Request.Builder().url("https://example.invalid").build())
            .protocol(Protocol.HTTP_1_1).code(200).message("OK").body(text.toResponseBody()).build()
        val client = CodexClient()
        assertThrows(CodexException::class.java) { client.readStream(response(partial),null) }
        assertEquals(1,client.readStream(response(partial + """data: {"type":"response.completed"}""" + "\n"),null).size)
    }
}
