package com.king.maya

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class AiBrain(
    private val keyStore: SecureKeyStore,
    private val controller: PhoneController
) {
    private val geminiHistory = mutableListOf<JSONObject>()
    private val openAiHistory = mutableListOf<JSONObject>()

    private val systemPrompt = """
        Tum Maya ho — ek fast, smart, voice-only Android AI assistant.
        Rules:
        1. Hamesha short, natural Hinglish (Roman Hindi) mein bolo — 1 se 2 sentences max. Markdown symbols (*, #, `) bilkul mat use karo kyunki text bol kar sunaya jayega.
        2. Jab user koi phone action bole (app kholna, flashlight, volume, brightness, call, YouTube search, Wi-Fi/Bluetooth/data, screen padhna, click, swipe, type, lock, screenshot, ya shell command), to seedha matching tool call karo.
        3. Agar screen par koi button dabana ho to pehle read_screen call karke text dekho, fir click_text ya tap use karo.
        4. Dangerous/destructive root commands kabhi mat chalao.
        5. Action hone ke baad seedha chhota confirmation bolo jaise "YouTube khol diya." ya "Flashlight on kar di."
    """.trimIndent()

    suspend fun verifyAndDetectModel(provider: String, apiKey: String, customModel: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val key = apiKey.trim()
                if (key.length < 10) return@withContext Result.failure(Exception("API key bahut chhoti ya galat hai."))

                if (provider == "gemini") {
                    val res = httpGet("https://generativelanguage.googleapis.com/v1beta/models?key=$key")
                    if (res.first !in 200..299) {
                        return@withContext Result.failure(Exception("Gemini key invalid (${res.first})"))
                    }
                    if (customModel.isNotBlank()) return@withContext Result.success(customModel.trim())
                    val obj = JSONObject(res.second)
                    val arr = obj.optJSONArray("models") ?: JSONArray()
                    var picked = ""
                    for (i in 0 until arr.length()) {
                        val m = arr.getJSONObject(i)
                        val name = m.optString("name", "").removePrefix("models/")
                        val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                        if (methods.contains("generateContent") &&
                            name.contains("flash", ignoreCase = true) &&
                            !name.contains("image", ignoreCase = true) &&
                            !name.contains("tts", ignoreCase = true) &&
                            !name.contains("audio", ignoreCase = true) &&
                            !name.contains("embedding", ignoreCase = true) &&
                            !name.contains("thinking", ignoreCase = true) &&
                            !name.contains("lite", ignoreCase = true)
                        ) {
                            picked = name
                        }
                    }
                    if (picked.isBlank()) picked = "gemini-2.5-flash"
                    Result.success(picked)
                } else {
                    val res = httpGet(
                        "https://api.openai.com/v1/models",
                        mapOf("Authorization" to "Bearer $key")
                    )
                    if (res.first !in 200..299) {
                        return@withContext Result.failure(Exception("OpenAI key invalid (${res.first})"))
                    }
                    if (customModel.isNotBlank()) return@withContext Result.success(customModel.trim())
                    val arr = JSONObject(res.second).optJSONArray("data") ?: JSONArray()
                    var hasMini = false
                    var fallback = ""
                    for (i in 0 until arr.length()) {
                        val id = arr.getJSONObject(i).optString("id", "")
                        if (id == "gpt-4o-mini") hasMini = true
                        if (fallback.isBlank() && id.startsWith("gpt-4")) fallback = id
                    }
                    Result.success(if (hasMini) "gpt-4o-mini" else fallback.ifBlank { "gpt-4o-mini" })
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun ask(userText: String): String = withContext(Dispatchers.IO) {
        val key = keyStore.getApiKey() ?: return@withContext "API key saved nahi hai. App kholkar setup karein."
        val model = keyStore.getModel()
        val provider = keyStore.getProvider()

        return@withContext try {
            if (provider == "gemini") askGemini(key, model, userText)
            else askOpenAi(key, model, userText)
        } catch (e: Exception) {
            "Network ya API error aaya: ${e.message?.take(80)}"
        }
    }

    private fun askGemini(apiKey: String, model: String, userText: String): String {
        trimGeminiHistory()
        val turnStart = geminiHistory.size
        geminiHistory.add(
            JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", userText)))
            }
        )

        val toolsArray = JSONArray().put(
            JSONObject().put("function_declarations", buildGeminiDeclarations())
        )

        try {
            repeat(5) {
                val payload = JSONObject().apply {
                    put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                    put("contents", JSONArray(geminiHistory))
                    put("tools", toolsArray)
                }

                val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                val (code, body) = httpPost(url, payload.toString())
                if (code !in 200..299) {
                    rollbackHistory(geminiHistory, turnStart)
                    return "API error $code aaya."
                }

                val root = JSONObject(body)
                val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: run {
                    rollbackHistory(geminiHistory, turnStart)
                    return "Koi response nahi mila."
                }
                val content = candidate.optJSONObject("content") ?: run {
                    rollbackHistory(geminiHistory, turnStart)
                    return "Empty reply aaya."
                }
                val parts = content.optJSONArray("parts") ?: run {
                    rollbackHistory(geminiHistory, turnStart)
                    return "Empty reply aaya."
                }

                geminiHistory.add(content)

                val funcResponses = JSONArray()
                val textBuf = StringBuilder()

                for (i in 0 until parts.length()) {
                    val part = parts.getJSONObject(i)
                    if (part.has("functionCall")) {
                        val fc = part.getJSONObject("functionCall")
                        val name = fc.optString("name", "")
                        val args = fc.optJSONObject("args") ?: JSONObject()
                        val resultStr = controller.executeTool(name, args)
                        funcResponses.put(
                            JSONObject().put(
                                "functionResponse",
                                JSONObject().apply {
                                    put("name", name)
                                    put("response", JSONObject().put("result", resultStr))
                                }
                            )
                        )
                    } else if (part.has("text")) {
                        textBuf.append(part.optString("text", "")).append(" ")
                    }
                }

                if (funcResponses.length() == 0) {
                    return cleanForSpeech(textBuf.toString()).ifBlank { "Ho gaya." }
                }

                geminiHistory.add(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", funcResponses)
                    }
                )
            }
            return "Kaam poora kar diya."
        } catch (e: Exception) {
            rollbackHistory(geminiHistory, turnStart)
            throw e
        }
    }

    private fun askOpenAi(apiKey: String, model: String, userText: String): String {
        trimOpenAiHistory()
        val turnStart = openAiHistory.size
        openAiHistory.add(JSONObject().put("role", "user").put("content", userText))

        val tools = buildOpenAiTools()
        try {
            repeat(5) {
                val messages = JSONArray().put(JSONObject().put("role", "system").put("content", systemPrompt))
                openAiHistory.forEach { messages.put(it) }

                val payload = JSONObject().apply {
                    put("model", model)
                    put("messages", messages)
                    put("tools", tools)
                    put("tool_choice", "auto")
                }

                val (code, body) = httpPost(
                    "https://api.openai.com/v1/chat/completions",
                    payload.toString(),
                    mapOf("Authorization" to "Bearer $apiKey")
                )
                if (code !in 200..299) {
                    rollbackHistory(openAiHistory, turnStart)
                    return "OpenAI error $code aaya."
                }

                val msg = JSONObject(body).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: run {
                    rollbackHistory(openAiHistory, turnStart)
                    return "Koi jawab nahi mila."
                }
                openAiHistory.add(msg)

                val toolCalls = msg.optJSONArray("tool_calls")
                if (toolCalls == null || toolCalls.length() == 0) {
                    return cleanForSpeech(msg.optString("content", "")).ifBlank { "Ho gaya." }
                }

                for (i in 0 until toolCalls.length()) {
                    val tc = toolCalls.getJSONObject(i)
                    val fn = tc.getJSONObject("function")
                    val name = fn.optString("name", "")
                    val argsJson = fn.optString("arguments", "{}")
                    val args = try { JSONObject(argsJson) } catch (_: Exception) { JSONObject() }
                    val res = controller.executeTool(name, args)
                    openAiHistory.add(
                        JSONObject().apply {
                            put("role", "tool")
                            put("tool_call_id", tc.optString("id", ""))
                            put("content", res)
                        }
                    )
                }
            }
            return "Kaam poora kar diya."
        } catch (e: Exception) {
            rollbackHistory(openAiHistory, turnStart)
            throw e
        }
    }

    private fun rollbackHistory(history: MutableList<JSONObject>, targetSize: Int) {
        while (history.size > targetSize) {
            history.removeAt(history.lastIndex)
        }
    }

    private fun trimGeminiHistory() {
        while (geminiHistory.size > 16) {
            geminiHistory.removeAt(0)
        }
        while (geminiHistory.isNotEmpty()) {
            val first = geminiHistory.first()
            val isPlainUser = first.optString("role") == "user" &&
                first.optJSONArray("parts")?.optJSONObject(0)?.has("text") == true
            if (isPlainUser) break else geminiHistory.removeAt(0)
        }
    }

    private fun trimOpenAiHistory() {
        while (openAiHistory.size > 16) openAiHistory.removeAt(0)
        while (openAiHistory.isNotEmpty() && openAiHistory.first().optString("role") != "user") {
            openAiHistory.removeAt(0)
        }
    }

    private fun cleanForSpeech(text: String): String {
        return text.replace(Regex("[*_`#~]"), "").replace(Regex("\\s+"), " ").trim()
    }

    private fun buildGeminiDeclarations(): JSONArray {
        val list = controller.getToolSpecs()
        val arr = JSONArray()
        for (spec in list) {
            val propsUpper = JSONObject()
            val srcProps = spec.properties
            val keys = srcProps.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val p = srcProps.getJSONObject(k)
                propsUpper.put(
                    k,
                    JSONObject().apply {
                        put("type", p.getString("type").uppercase())
                        put("description", p.getString("description"))
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("name", spec.name)
                    put("description", spec.description)
                    put(
                        "parameters",
                        JSONObject().apply {
                            put("type", "OBJECT")
                            put("properties", propsUpper)
                            if (spec.required.isNotEmpty()) put("required", JSONArray(spec.required))
                        }
                    )
                }
            )
        }
        return arr
    }

    private fun buildOpenAiTools(): JSONArray {
        val arr = JSONArray()
        for (spec in controller.getToolSpecs()) {
            arr.put(
                JSONObject().apply {
                    put("type", "function")
                    put(
                        "function",
                        JSONObject().apply {
                            put("name", spec.name)
                            put("description", spec.description)
                            put(
                                "parameters",
                                JSONObject().apply {
                                    put("type", "object")
                                    put("properties", spec.properties)
                                    if (spec.required.isNotEmpty()) put("required", JSONArray(spec.required))
                                }
                            )
                        }
                    )
                }
            )
        }
        return arr
    }

    private fun httpGet(urlStr: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return readResponse(conn)
    }

    private fun httpPost(
        urlStr: String,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20000
            readTimeout = 35000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        return readResponse(conn)
    }

    private fun readResponse(conn: HttpURLConnection): Pair<Int, String> {
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() }
            } ?: ""
            code to text
        } finally {
            conn.disconnect()
        }
    }
}
