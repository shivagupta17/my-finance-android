package com.example.sms

import android.util.Log
import com.example.BuildConfig
import com.example.data.model.Bill
import com.example.data.model.Subscription
import com.example.data.model.BillPayment
import com.example.data.model.SubscriptionPayment
import com.example.data.model.Expense
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class GeminiSmsResult(
    val isDebit: Boolean,
    val amount: Double,
    val currency: String,
    val merchantOrPayee: String,
    val paymentSource: String,
    val accountOrCard: String,
    val matchedType: String, // "BILL", "SUBSCRIPTION", "EXPENSE", "UNCERTAIN"
    val matchedTargetId: Int?,
    val matchedTargetName: String?,
    val inferredCategory: String,
    val explanation: String
)

object GeminiSmsParser {

    private const val TAG = "GeminiSmsParser"
    private val FALLBACK_MODELS = listOf(
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-flash-latest"
    )
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val INTERACTIONS_URL = "https://generativelanguage.googleapis.com/v1beta/interactions"

    @Volatile
    private var cachedWorkingModel: String? = null

    @Volatile
    private var cachedUsesInteractionsApi: Boolean = false

    @Volatile
    private var discoveredModels: List<String> = emptyList()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    // Strict short timeout client for BroadcastReceiver (Android enforces 10s ANR limit on broadcasts)
    private val backgroundHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .callTimeout(5500, TimeUnit.MILLISECONDS)
            .build()
    }

    private data class HttpCallResult(val isSuccessful: Boolean, val code: Int, val body: String)

    /**
     * Executes an OkHttp request asynchronously with cooperative coroutine cancellation
     * and guaranteed Response body closing (preventing socket leaks and uninterruptible hangs).
     */
    private suspend fun executeCancellable(client: OkHttpClient, request: Request): HttpCallResult =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val bodyStr = try {
                            resp.body?.string() ?: ""
                        } catch (e: Exception) {
                            ""
                        }
                        if (continuation.isActive) {
                            continuation.resume(
                                HttpCallResult(
                                    isSuccessful = resp.isSuccessful,
                                    code = resp.code,
                                    body = bodyStr
                                )
                            )
                        }
                    }
                }
            })
        }

    private fun orderedCandidateModels(extraDiscovered: List<String> = discoveredModels): List<String> {
        val merged = LinkedHashSet<String>()
        cachedWorkingModel?.let { merged.add(it) }
        merged.addAll(extraDiscovered)
        merged.addAll(FALLBACK_MODELS)
        return merged.toList()
    }

    internal fun rankModelPriority(modelId: String): Int {
        val id = modelId.lowercase()
        val versionRegex = Regex("""gemini-(\d+)(?:\.(\d+))?""")
        val match = versionRegex.find(id)
        val major = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val minor = match?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
        val versionScore = major * 100 + minor * 10

        val isFlash = id.contains("flash")
        val isLite = id.contains("lite")
        val isPreviewOrExp = id.contains("preview") || id.contains("exp")
        val isLatestAlias = id == "gemini-flash-latest" || id == "gemini-flash-lite-latest"

        val tierBase = when {
            isFlash && !isLite && !isPreviewOrExp && !isLatestAlias -> 1000
            isLatestAlias -> 2000
            isFlash && isLite && !isPreviewOrExp -> 3000
            isFlash && isPreviewOrExp -> 4000
            else -> 5000
        }
        return tierBase - versionScore
    }

    internal fun parseAvailableModelsJson(jsonBody: String): List<String> {
        val root = JSONObject(jsonBody)
        val modelsArray = root.optJSONArray("models") ?: return emptyList()
        val excludedTokens = listOf(
            "embedding", "imagen", "veo", "tts", "audio", "image",
            "robotics", "computer-use", "aqa", "live", "2.0", "1.5", "1.0"
        )
        val validModels = mutableListOf<String>()
        for (i in 0 until modelsArray.length()) {
            val item = modelsArray.optJSONObject(i) ?: continue
            val rawName = item.optString("name", "")
            val modelId = rawName.removePrefix("models/").trim()
            if (!modelId.startsWith("gemini-", ignoreCase = true)) continue
            if (excludedTokens.any { modelId.contains(it, ignoreCase = true) }) continue

            val methods = item.optJSONArray("supportedGenerationMethods")
            var supportsGenerateContent = false
            if (methods != null) {
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGenerateContent = true
                        break
                    }
                }
            }
            if (supportsGenerateContent) {
                validModels.add(modelId)
            }
        }
        return validModels.distinct().sortedBy { rankModelPriority(it) }
    }

    private fun extractApiErrorMessage(code: Int, body: String): String {
        return try {
            val errJson = JSONObject(body)
            errJson.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: "HTTP $code"
        } catch (_: Exception) {
            "HTTP $code"
        }
    }

    private fun isAuthOrKeyError(code: Int, message: String): Boolean {
        return code == 401 || code == 403 ||
            message.contains("API key not valid", ignoreCase = true) ||
            message.contains("API_KEY_INVALID", ignoreCase = true) ||
            message.contains("invalid api key", ignoreCase = true) ||
            message.contains("permission denied", ignoreCase = true)
    }

    private fun isModelUnavailableError(code: Int, message: String): Boolean {
        if (isAuthOrKeyError(code, message)) return false
        return code == 404 ||
            message.contains("no longer available", ignoreCase = true) ||
            message.contains("not found", ignoreCase = true) ||
            message.contains("not supported", ignoreCase = true) ||
            message.contains("deprecated", ignoreCase = true) ||
            message.contains("retired", ignoreCase = true)
    }

    private data class DiscoveryResult(
        val models: List<String>,
        val fatalAuthError: String? = null
    )

    private suspend fun discoverAvailableModels(apiKey: String, client: OkHttpClient): DiscoveryResult {
        return try {
            val request = Request.Builder()
                .url(BASE_URL)
                .header("x-goog-api-key", apiKey)
                .get()
                .build()
            val response = executeCancellable(client, request)
            if (response.isSuccessful) {
                val parsed = parseAvailableModelsJson(response.body)
                if (parsed.isNotEmpty()) {
                    discoveredModels = parsed
                }
                DiscoveryResult(models = parsed)
            } else {
                val msg = extractApiErrorMessage(response.code, response.body)
                if (isAuthOrKeyError(response.code, msg)) {
                    DiscoveryResult(models = emptyList(), fatalAuthError = msg)
                } else {
                    DiscoveryResult(models = emptyList())
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            DiscoveryResult(models = emptyList())
        }
    }

    internal fun extractGenerateContentText(responseBody: String): String? {
        val responseJson = JSONObject(responseBody)
        val candidates = responseJson.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val content = candidates.getJSONObject(0).optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        if (parts.length() == 0) return null

        val nonThoughtBuilder = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotBlank()) {
                nonThoughtBuilder.append(text)
            }
        }
        val combined = nonThoughtBuilder.toString().trim()
        if (combined.isNotEmpty()) return combined
        return parts.optJSONObject(0)?.optString("text", "")?.trim()?.takeIf { it.isNotEmpty() }
    }

    internal fun extractInteractionsText(responseBody: String): String? {
        val root = JSONObject(responseBody)

        // Shape 1: outputs[] with { type: "text", text: "..." }
        val outputs = root.optJSONArray("outputs")
        if (outputs != null) {
            val sb = StringBuilder()
            for (i in 0 until outputs.length()) {
                val out = outputs.optJSONObject(i) ?: continue
                val type = out.optString("type", "")
                if (type == "text" || type.isBlank()) {
                    val txt = out.optString("text", "")
                    if (txt.isNotBlank()) sb.append(txt)
                }
            }
            val result = sb.toString().trim()
            if (result.isNotEmpty()) return result
        }

        // Shape 2: steps[] with { type: "model_output", content: [ { type: "text", text: "..." } ] }
        val steps = root.optJSONArray("steps")
        if (steps != null) {
            val sb = StringBuilder()
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                if (step.optString("type", "") == "thought") continue
                val content = step.optJSONArray("content") ?: continue
                for (j in 0 until content.length()) {
                    val block = content.optJSONObject(j) ?: continue
                    if (block.optString("type", "") == "text") {
                        val txt = block.optString("text", "")
                        if (txt.isNotBlank()) sb.append(txt)
                    }
                }
            }
            val result = sb.toString().trim()
            if (result.isNotEmpty()) return result
        }

        return root.optString("text", "").trim().takeIf { it.isNotEmpty() }
    }

    private suspend fun tryInteractionsRequest(
        client: OkHttpClient,
        apiKey: String,
        model: String,
        prompt: String
    ): String? {
        return try {
            val payload = JSONObject().apply {
                put("model", model)
                put("input", prompt)
            }
            val body = payload.toString().toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url(INTERACTIONS_URL)
                .header("x-goog-api-key", apiKey)
                .post(body)
                .build()

            val response = executeCancellable(client, request)
            if (response.isSuccessful) {
                extractInteractionsText(response.body)
            } else {
                Log.w(TAG, "Gemini Interactions API error with model $model (HTTP ${response.code})")
                null
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Exception calling Gemini Interactions API with model $model: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * Resolves the user-configured parsing mode:
     * - "HYBRID": AI-first with smart local heuristic fallback (Recommended)
     * - "GEMINI_AI": Pure Gemini AI only
     * - "RULE_BASED": Local regex & heuristic parsing only (zero network)
     */
    fun getParsingMode(context: android.content.Context?): String {
        if (context == null) return "HYBRID"
        return try {
            context.getSharedPreferences("user_profile_prefs", android.content.Context.MODE_PRIVATE)
                .getString("sms_parsing_mode", "HYBRID") ?: "HYBRID"
        } catch (e: Exception) {
            "HYBRID"
        }
    }

    /**
     * Resolves the effective API key:
     * 1. Checks user's personal API key saved in encrypted SecureApiKeyStore.
     * 2. Checks BuildConfig.GEMINI_API_KEY (if non-empty and non-placeholder).
     */
    fun getEffectiveApiKey(context: android.content.Context?): String {
        if (context != null) {
            val userSaved = try {
                SecureApiKeyStore.getApiKey(context)
            } catch (e: Exception) {
                ""
            }
            if (userSaved.isNotBlank()) {
                return userSaved
            }
        }

        val buildConfigKey = try {
            BuildConfig.GEMINI_API_KEY
        } catch (e: Exception) {
            ""
        }
        if (buildConfigKey.isNotBlank() && buildConfigKey != "MY_GEMINI_API_KEY") {
            return buildConfigKey
        }
        return ""
    }

    /**
     * Tests a Gemini API key by discovering active models for the key and sending a minimal prompt.
     * Automatically falls back to the Interactions API if generateContent endpoints reject the model.
     */
    suspend fun validateApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isBlank()) {
            return@withContext Result.failure(Exception("API Key cannot be blank"))
        }

        // Reset cached working state so the tested key is freshly verified
        cachedWorkingModel = null
        cachedUsesInteractionsApi = false

        // 1. Discover models actively enabled for this API key
        val discovery = discoverAvailableModels(trimmedKey, httpClient)
        if (discovery.fatalAuthError != null) {
            return@withContext Result.failure(Exception(discovery.fatalAuthError))
        }

        val candidateModels = orderedCandidateModels(discovery.models).take(8)
        val testPayload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply {
                            put("text", "Respond with the word OK.")
                        })
                    })
                })
            })
        }
        val requestBody = testPayload.toString().toRequestBody("application/json".toMediaType())
        var lastErrorMsg = "Unable to connect to Gemini API"

        // 2. Try standard generateContent across discovered & modern fallback models
        for (model in candidateModels) {
            try {
                val url = "$BASE_URL/$model:generateContent"
                val request = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", trimmedKey)
                    .post(requestBody)
                    .build()

                val response = executeCancellable(httpClient, request)
                if (response.isSuccessful) {
                    cachedWorkingModel = model
                    cachedUsesInteractionsApi = false
                    return@withContext Result.success("Connection successful! Ready with $model.")
                } else {
                    lastErrorMsg = extractApiErrorMessage(response.code, response.body)
                    if (isModelUnavailableError(response.code, lastErrorMsg)) {
                        continue
                    } else {
                        return@withContext Result.failure(Exception(lastErrorMsg))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErrorMsg = e.message ?: "Connection error"
            }
        }

        // 3. Fallback to Interactions API (recommended for Gemini 3.8+ models)
        val interactionModels = (listOf("gemini-3.8-flash") + candidateModels).distinct().take(4)
        for (model in interactionModels) {
            try {
                val interactionPayload = JSONObject().apply {
                    put("model", model)
                    put("input", "Respond with the word OK.")
                }
                val interactionBody = interactionPayload.toString().toRequestBody("application/json".toMediaType())
                val request = Request.Builder()
                    .url(INTERACTIONS_URL)
                    .header("x-goog-api-key", trimmedKey)
                    .post(interactionBody)
                    .build()

                val response = executeCancellable(httpClient, request)
                if (response.isSuccessful) {
                    cachedWorkingModel = model
                    cachedUsesInteractionsApi = true
                    return@withContext Result.success("Connection successful! Ready with $model (Interactions API).")
                } else {
                    val err = extractApiErrorMessage(response.code, response.body)
                    lastErrorMsg = err
                    if (isModelUnavailableError(response.code, err)) {
                        continue
                    } else {
                        return@withContext Result.failure(Exception(err))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErrorMsg = e.message ?: "Connection error"
            }
        }

        return@withContext Result.failure(Exception(lastErrorMsg))
    }

    /**
     * Parses an incoming financial SMS based on user-configured mode:
     * - HYBRID: Uses Gemini AI when key is present, falls back cleanly to local heuristics if offline.
     * - GEMINI_AI: Pure Gemini AI. No local heuristic matching.
     * - RULE_BASED: Local heuristics & regex only. Zero network requests.
     *
     * Cross-references active Bills, active Subscriptions, and recent Payment History
     * to accurately decide if the payment satisfies a Bill, renews a Subscription, or is an Expense.
     */
    suspend fun parseWithGemini(
        context: android.content.Context?,
        sender: String,
        messageText: String,
        activeBills: List<Bill>,
        activeSubs: List<Subscription>,
        recentBillPayments: List<BillPayment> = emptyList(),
        recentSubPayments: List<SubscriptionPayment> = emptyList(),
        recentExpenses: List<Expense> = emptyList(),
        fastTimeoutForBackground: Boolean = false
    ): GeminiSmsResult? = withContext(Dispatchers.IO) {
        val parsingMode = getParsingMode(context)
        val apiKey = getEffectiveApiKey(context)

        Log.i(TAG, "Parsing SMS with mode=$parsingMode, hasKey=${apiKey.isNotBlank()}, bg=$fastTimeoutForBackground, bills=${activeBills.size}, subs=${activeSubs.size}")

        // Option 1: Rule-based parsing only (Zero network requests, 100% offline)
        if (parsingMode == "RULE_BASED") {
            return@withContext smartLocalFallback(
                sender = sender,
                messageText = messageText,
                activeBills = activeBills,
                activeSubs = activeSubs,
                hasApiKey = false,
                customModeLabel = "Rule-Based Parser (Offline)"
            )
        }

        // Option 2: Gemini AI only (Requires API key, no heuristic fallback)
        if (parsingMode == "GEMINI_AI") {
            if (apiKey.isBlank()) {
                Log.w(TAG, "Parsing mode is GEMINI_AI but no API key is configured!")
                return@withContext null
            }
            try {
                val aiResult = callGeminiApi(
                    apiKey, sender, messageText, activeBills, activeSubs,
                    recentBillPayments, recentSubPayments, recentExpenses,
                    fastTimeoutForBackground
                )
                if (aiResult != null && aiResult.isDebit && aiResult.amount > 0.0) {
                    Log.i(TAG, "Gemini AI parsed SMS: type=${aiResult.matchedType}")
                    return@withContext aiResult
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gemini AI call failed in GEMINI_AI mode: ${e.javaClass.simpleName}")
            }
            return@withContext null
        }

        // Option 3: Hybrid mode (Recommended - AI first, offline heuristics fallback)
        if (apiKey.isNotBlank()) {
            try {
                val aiResult = callGeminiApi(
                    apiKey, sender, messageText, activeBills, activeSubs,
                    recentBillPayments, recentSubPayments, recentExpenses,
                    fastTimeoutForBackground
                )
                if (aiResult != null && aiResult.isDebit && aiResult.amount > 0.0) {
                    Log.i(TAG, "Hybrid mode: Gemini parsed SMS: type=${aiResult.matchedType}")
                    return@withContext aiResult
                }
            } catch (e: Exception) {
                Log.e(TAG, "Hybrid mode: Gemini API call failed (${e.javaClass.simpleName}), falling back to smart local parser")
            }
        } else {
            Log.w(TAG, "Hybrid mode: No user Gemini API key configured, using smart local parser")
        }

        // Smart local fallback for Hybrid mode
        return@withContext smartLocalFallback(
            sender = sender,
            messageText = messageText,
            activeBills = activeBills,
            activeSubs = activeSubs,
            hasApiKey = apiKey.isNotBlank(),
            customModeLabel = if (apiKey.isNotBlank()) "Hybrid Offline Fallback" else "Smart Local Parser"
        )
    }

    // Overload for backward compatibility
    suspend fun parseWithGemini(
        sender: String,
        messageText: String,
        activeBills: List<Bill>,
        activeSubs: List<Subscription>
    ): GeminiSmsResult? = parseWithGemini(null, sender, messageText, activeBills, activeSubs)

    private suspend fun callGeminiApi(
        apiKey: String,
        sender: String,
        messageText: String,
        activeBills: List<Bill>,
        activeSubs: List<Subscription>,
        recentBillPayments: List<BillPayment> = emptyList(),
        recentSubPayments: List<SubscriptionPayment> = emptyList(),
        recentExpenses: List<Expense> = emptyList(),
        fastTimeoutForBackground: Boolean = false
    ): GeminiSmsResult? {
        val billsJson = JSONArray().apply {
            activeBills.forEach { bill ->
                put(JSONObject().apply {
                    put("id", bill.id)
                    put("name", bill.name)
                    put("amount", bill.amount)
                    put("category", bill.category)
                    put("dueDay", bill.dueDay)
                    put("notes", bill.notes)
                })
            }
        }.toString()

        val subsJson = JSONArray().apply {
            activeSubs.forEach { sub ->
                put(JSONObject().apply {
                    put("id", sub.id)
                    put("name", sub.name)
                    put("amount", sub.amount)
                    put("category", sub.category)
                    put("platform", sub.platform)
                    put("billingCycle", sub.billingCycle)
                })
            }
        }.toString()

        val billHistoryJson = JSONArray().apply {
            recentBillPayments.takeLast(10).forEach { p ->
                put(JSONObject().apply {
                    put("billId", p.billId)
                    put("billName", p.billName)
                    put("amountPaid", p.amount)
                    put("monthYear", p.monthYear)
                    put("category", p.category)
                })
            }
        }.toString()

        val subHistoryJson = JSONArray().apply {
            recentSubPayments.takeLast(10).forEach { p ->
                put(JSONObject().apply {
                    put("subId", p.subscriptionId)
                    put("subName", p.subscriptionName)
                    put("amountPaid", p.amount)
                    put("monthYear", p.monthYear)
                    put("platform", p.platform)
                })
            }
        }.toString()

        val expensesHistoryJson = JSONArray().apply {
            recentExpenses.takeLast(15).forEach { e ->
                put(JSONObject().apply {
                    put("title", e.title)
                    put("amount", e.amount)
                    put("category", e.category)
                    put("monthYear", e.monthYear)
                })
            }
        }.toString()

        val prompt = """
            You are an expert Indian banking & personal finance transaction intelligence AI.
            The user is an Indian citizen and their financial transactions are denominated in Indian Rupees (INR / ₹) by default.

            PRIMARY GOAL:
            Accurately analyze the incoming bank or UPI SMS debit alert, extract the precise transacted amount, identify the true beneficiary, and cross-reference the user's active Bills, active Subscriptions, and recent Payment History to determine whether:
            1. This payment satisfies an ACTIVE BILL (e.g. Credit Card bill, Rent, Electricity, Tuition, Maintenance, Broadband, EMI, Insurance).
            2. This payment renews an ACTIVE SUBSCRIPTION (e.g. Netflix, Spotify, Amazon Prime, YouTube Premium, Gym, Disney+ Hotstar).
            3. This is a one-off discretionary EXPENSE that should be logged as a new expense (e.g. Swiggy, Zomato, groceries, shopping, dining, person-to-person UPI transfer).

            CRITICAL ACCURACY & INDIAN SMS RULES:

            1. AMOUNT EXTRACTION PRECISION (MANDATORY):
               - Indian banking SMS messages format amounts as: "INR 33,000.00", "Rs. 33,000", "Rs 33000/-", "₹33,000", "1,50,000", "Rs 33000.00 debited".
               - You MUST extract the full numeric amount as a number (e.g., 33000.0). NEVER truncate or drop zeros (e.g., NEVER return 330.0 for 33,000)!
               - NEVER confuse the DEBIT amount with:
                 * Available Balance (e.g., "Avl Bal: Rs 52,330.00" or "Bal Rs 330" is the account balance, NOT the spent amount!).
                 * Reference or Transaction IDs (e.g., "Ref 3309871...", "UPI Ref 330129", "Txn ID 3309...").
                 * Account or Card numbers (e.g., "A/c ending 3301", "Card XX3300").
               - Currency: Default to "₹" (INR) for Indian banking SMS (HDFC, SBI, ICICI, Axis, Kotak, PNB, Canara, UPI, Cred, Paytm, PhonePe, Google Pay).

            2. INTELLIGENT MATCHING USING PAST PAYMENT HISTORY & REGISTERED BILLS/SUBSCRIPTIONS:
               - Check PAST BILL PAYMENTS, PAST SUBSCRIPTION PAYMENTS, and RECENT EXPENSES:
                 * If the merchant name or amount matches a past payment made for an active Bill (for instance, the user previously paid ~₹33,000 for "Rent" or "HDFC Credit Card"), match it to that Bill!
                 * If the merchant or recurring pattern matches a past payment for an active Subscription (e.g., ₹649 or ₹799 for "Netflix" or "Spotify"), match it to that Subscription!
               - Active Bills matching:
                 * If matched, set "matchedType": "BILL", "matchedTargetId": <id>, "matchedTargetName": "<exact bill name>".
               - Active Subscriptions matching:
                 * If matched, set "matchedType": "SUBSCRIPTION", "matchedTargetId": <id>, "matchedTargetName": "<exact subscription name>".
               - If this payment does NOT correspond to an existing recurring bill or subscription, or is a personal one-off purchase (dining, grocery, shopping, rideshare, local store, peer transfer), classify as:
                 * "matchedType": "EXPENSE", "matchedTargetId": null, "matchedTargetName": null.

            3. DISTINGUISH PAYMENT SOURCE VS. ACTUAL BENEFICIARY / PAYEE:
               - Payment Source (debit instrument): The bank, account, card, or UPI app the money came FROM (e.g. "HDFC Bank A/c 4582", "Axis Bank", "SBI", "ICICI Bank", "UPI").
               - Merchant / Payee: The person, vendor, or service receiving the payment (e.g. "Landlord Rent", "Swiggy", "Amazon", "Airtel", "Car Cleaner").
               - NEVER set the debit bank as the merchant! (e.g., if "INR 33,000 debited from HDFC Bank towards Landlord", payee="Landlord", paymentSource="HDFC Bank", NOT "HDFC Bank").
               - NEVER match an "HDFC Credit Card" bill just because the debit was made FROM an HDFC Bank savings account! Only match if the beneficiary itself is the credit card payment.

            4. NON-TRANSACTIONS:
               - If the message is an OTP, login code, or promotional loan spam (not a real money debit), set "isDebit": false, "amount": 0.0.

            USER'S ACTIVE REGISTERED BILLS:
            $billsJson

            USER'S ACTIVE REGISTERED SUBSCRIPTIONS:
            $subsJson

            USER'S PAST BILL PAYMENT HISTORY:
            $billHistoryJson

            USER'S PAST SUBSCRIPTION PAYMENT HISTORY:
            $subHistoryJson

            USER'S RECENT EXPENSE HISTORY:
            $expensesHistoryJson

            INCOMING SMS:
            Sender: "$sender"
            Message: "$messageText"

            Output a strictly valid JSON object (no markdown, no backticks):
            {
              "isDebit": true,
              "amount": 33000.0,
              "currency": "₹",
              "merchantOrPayee": "Landlord Rent",
              "paymentSource": "HDFC Bank A/c 4582",
              "accountOrCard": "4582",
              "matchedType": "BILL" | "SUBSCRIPTION" | "EXPENSE",
              "matchedTargetId": 5 or null,
              "matchedTargetName": "House Rent" or null,
              "inferredCategory": "Housing" or "Bills" or "Dining" or "Transport" or "Groceries" or "Shopping",
              "explanation": "Paid ₹33,000 to Landlord Rent via HDFC Bank. Matched with active Bill 'House Rent' based on past payment history."
            }
        """.trimIndent()

        val client = if (fastTimeoutForBackground) backgroundHttpClient else httpClient

        // Discover active models automatically on foreground requests when none are cached yet
        if (!fastTimeoutForBackground && cachedWorkingModel == null && discoveredModels.isEmpty()) {
            val discovery = discoverAvailableModels(apiKey, client)
            if (discovery.fatalAuthError != null) {
                Log.w(TAG, "Gemini API authentication failed during model discovery")
                return null
            }
        }

        val modelsToTry = if (fastTimeoutForBackground) {
            orderedCandidateModels().take(2)
        } else {
            orderedCandidateModels().take(6)
        }

        var rawText: String? = null

        // If Interactions API was verified as the active transport, try it first
        if (cachedUsesInteractionsApi && cachedWorkingModel != null) {
            rawText = tryInteractionsRequest(client, apiKey, cachedWorkingModel!!, prompt)
        }

        // Standard generateContent path
        if (rawText.isNullOrBlank()) {
            val requestJson = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply {
                                put("text", prompt)
                            })
                        })
                    })
                })
                put("generationConfig", JSONObject().apply {
                    put("responseMimeType", "application/json")
                    put("temperature", 0.1)
                })
            }
            val requestBody = requestJson.toString().toRequestBody("application/json".toMediaType())

            for (model in modelsToTry) {
                try {
                    val url = "$BASE_URL/$model:generateContent"
                    val request = Request.Builder()
                        .url(url)
                        .header("x-goog-api-key", apiKey)
                        .post(requestBody)
                        .build()

                    val response = executeCancellable(client, request)
                    if (response.isSuccessful) {
                        val extracted = extractGenerateContentText(response.body)
                        if (!extracted.isNullOrBlank()) {
                            cachedWorkingModel = model
                            cachedUsesInteractionsApi = false
                            rawText = extracted
                            break
                        }
                    } else {
                        val errMsg = extractApiErrorMessage(response.code, response.body)
                        Log.w(TAG, "Gemini API error with model $model (HTTP ${response.code})")
                        if (isModelUnavailableError(response.code, errMsg)) {
                            if (cachedWorkingModel == model) cachedWorkingModel = null
                            continue
                        } else {
                            return null
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Exception calling Gemini API with model $model: ${e.javaClass.simpleName}")
                    if (fastTimeoutForBackground) break
                }
            }
        }

        // Interactions API fallback if generateContent did not return a result
        if (rawText.isNullOrBlank() && !fastTimeoutForBackground) {
            for (model in modelsToTry.take(3)) {
                val extracted = tryInteractionsRequest(client, apiKey, model, prompt)
                if (!extracted.isNullOrBlank()) {
                    cachedWorkingModel = model
                    cachedUsesInteractionsApi = true
                    rawText = extracted
                    break
                }
            }
        }

        if (rawText.isNullOrBlank()) return null
        val cleanedJsonText = rawText
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val jsonStart = cleanedJsonText.indexOf('{')
        val jsonEnd = cleanedJsonText.lastIndexOf('}')
        val jsonSlice = if (jsonStart >= 0 && jsonEnd > jsonStart) {
            cleanedJsonText.substring(jsonStart, jsonEnd + 1)
        } else {
            cleanedJsonText
        }

        val parsedObj = JSONObject(jsonSlice)
        val isDebit = parsedObj.optBoolean("isDebit", true)
        val amount = parsedObj.optDouble("amount", 0.0)

        if (!isDebit || amount <= 0.0) {
            return null
        }

        val currency = parsedObj.optString("currency", "$")
        val merchant = parsedObj.optString("merchantOrPayee", "Merchant")
        val paymentSource = parsedObj.optString("paymentSource", sender)
        val accountOrCard = parsedObj.optString("accountOrCard", "")
        val matchedType = parsedObj.optString("matchedType", "EXPENSE")
        val matchedTargetId = if (parsedObj.has("matchedTargetId") && !parsedObj.isNull("matchedTargetId")) {
            parsedObj.optInt("matchedTargetId")
        } else null
        val matchedTargetName = if (parsedObj.has("matchedTargetName") && !parsedObj.isNull("matchedTargetName")) {
            parsedObj.optString("matchedTargetName")
        } else null
        val category = parsedObj.optString("inferredCategory", "Other")
        val explanation = parsedObj.optString("explanation", "Parsed with Gemini AI")

        return GeminiSmsResult(
            isDebit = true,
            amount = amount,
            currency = currency,
            merchantOrPayee = merchant,
            paymentSource = paymentSource,
            accountOrCard = accountOrCard,
            matchedType = matchedType,
            matchedTargetId = matchedTargetId,
            matchedTargetName = matchedTargetName,
            inferredCategory = category,
            explanation = explanation
        )
    }

    /**
     * Smart fallback parser that prevents the exact bug the user experienced:
     * Never falsely marks a bill when the detected word is merely the bank name (e.g. Axis Bank).
     */
    private fun smartLocalFallback(
        sender: String,
        messageText: String,
        activeBills: List<Bill>,
        activeSubs: List<Subscription>,
        hasApiKey: Boolean = false,
        customModeLabel: String? = null
    ): GeminiSmsResult? {
        val parsed = SmsTransactionParser.parse(sender, messageText) ?: return null
        val match = SmsTransactionMatcher.match(parsed, activeBills, activeSubs)

        // Safety verification: If matched bill has a bank name (like "Axis Bank Credit Card"),
        // make sure the merchant wasn't just "Axis Bank" extracted from sender!
        val sanitizedMatchedType: String
        val sanitizedTargetId: Int?
        val sanitizedTargetName: String?

        val merchantLower = parsed.merchantOrPayee.lowercase()
        val bankKeywords = listOf("axis", "hdfc", "icici", "sbi", "chase", "wells", "citi", "bank", "bofa")
        val isMerchantJustBank = bankKeywords.any { merchantLower.contains(it) }

        if (isMerchantJustBank && match.matchedType == "BILL") {
            // Check if the bill name is a credit card / loan
            val billNameLower = (match.matchedTargetName ?: "").lowercase()
            if (billNameLower.contains("card") || billNameLower.contains("loan") || billNameLower.contains("bank")) {
                // False match! The bank is the payment source, NOT the bill!
                sanitizedMatchedType = "EXPENSE"
                sanitizedTargetId = null
                sanitizedTargetName = null
            } else {
                sanitizedMatchedType = match.matchedType
                sanitizedTargetId = match.matchedTargetId
                sanitizedTargetName = match.matchedTargetName
            }
        } else {
            sanitizedMatchedType = match.matchedType
            sanitizedTargetId = match.matchedTargetId
            sanitizedTargetName = match.matchedTargetName
        }

        val explanationText = customModeLabel ?: if (!hasApiKey) {
            "Smart Offline Parser (Add your Gemini API Key in Profile for 100% AI precision)"
        } else {
            "Network Offline Fallback (${if (sanitizedMatchedType == "EXPENSE") "Logged to Expense" else "Matched $sanitizedTargetName"})"
        }

        return GeminiSmsResult(
            isDebit = parsed.isDebit,
            amount = parsed.amount,
            currency = parsed.currency,
            merchantOrPayee = parsed.merchantOrPayee,
            paymentSource = sender,
            accountOrCard = parsed.accountOrCard,
            matchedType = sanitizedMatchedType,
            matchedTargetId = sanitizedTargetId,
            matchedTargetName = sanitizedTargetName,
            inferredCategory = parsed.inferredCategory,
            explanation = explanationText
        )
    }
}
