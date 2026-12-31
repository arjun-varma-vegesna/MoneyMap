package com.jlees.mibudget.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Supported AI providers, prioritizing permanently free API tiers with no credit card required.
 * Users bring their own API key (encrypted at rest in Android Keystore).
 */
@Serializable
enum class AiProvider(
    val label: String,
    val baseUrl: String,
    val keyHint: String,
    val isGeminiNative: Boolean,
    val freeModels: List<AiModelPreset>,
    val note: String,
) {
    @SerialName("gemini")
    GEMINI(
        label = "Google Gemini (Free)",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
        keyHint = "Google AI Studio key (aistudio.google.com)",
        isGeminiNative = true,
        freeModels = listOf(
            AiModelPreset("gemini-2.5-flash", "Gemini 2.5 Flash", "Best overall reasoning · free tier"),
            AiModelPreset("gemini-2.5-flash-lite", "Gemini 2.5 Flash-Lite", "Faster & higher daily quota"),
            AiModelPreset("gemma-3-27b-it", "Gemma 3 27B", "Open model via AI Studio free tier"),
        ),
        note = "Free tier via Google AI Studio. Note: outside EEA/UK, free-tier prompts may be used by Google to improve models.",
    ),

    @SerialName("groq")
    GROQ(
        label = "Groq (Free & Fast)",
        baseUrl = "https://api.groq.com/openai/v1/chat/completions",
        keyHint = "Groq Console key (console.groq.com)",
        isGeminiNative = false,
        freeModels = listOf(
            AiModelPreset("openai/gpt-oss-120b", "GPT-OSS 120B", "Strongest free model on Groq"),
            AiModelPreset("openai/gpt-oss-20b", "GPT-OSS 20B", "Ultra-fast with high rate limit"),
            AiModelPreset("qwen/qwen3-32b", "Qwen 3 32B", "Great for math & structured advice"),
        ),
        note = "Free tier with very fast inference and no automatic training on inputs.",
    ),

    @SerialName("openrouter")
    OPENROUTER(
        label = "OpenRouter (Free Router)",
        baseUrl = "https://openrouter.ai/api/v1/chat/completions",
        keyHint = "OpenRouter key (openrouter.ai/keys)",
        isGeminiNative = false,
        freeModels = listOf(
            AiModelPreset("openrouter/free", "Auto Free Model", "Automatically routes to an available :free model"),
        ),
        note = "Free tier routes to open :free models (50 req/day without credits; 1,000 req/day with \$10 lifetime credits).",
    ),

    @SerialName("custom")
    CUSTOM(
        label = "Custom (OpenAI-Compatible)",
        baseUrl = "",
        keyHint = "API key (leave blank for local Ollama/LM Studio)",
        isGeminiNative = false,
        freeModels = emptyList(),
        note = "Works with any OpenAI-compatible chat completions endpoint (Ollama, LM Studio, Together, Mistral, etc.).",
    ),
}

data class AiModelPreset(
    val id: String,
    val label: String,
    val description: String,
)

enum class AiAdviceTopic(val label: String, val prompt: String) {
    LAST_WEEK(
        "Last 7 Days",
        "How much did I spend in the last 7 days? Break down every day and category from my exact last-7-day transactions, compare against the previous 7 days, list my biggest spends, and tell me 2 specific things I can cut next week.",
    ),
    OVERVIEW(
        "Full Review",
        "Give me a clear, data-backed financial review using my exact numbers: income vs spending vs EMIs, savings rate, debt-to-income ratio, recent 7-day and 30-day trends, top spending leaks, and 5 concrete actions for this month.",
    ),
    LOANS_EMI(
        "Reduce EMIs",
        "Analyze all my active loans and EMIs using my exact loan balances and interest rates. Compare Debt Avalanche (highest interest first) vs Debt Snowball (smallest balance first), tell me exactly which loan to clear first and why, and give specific ways to reduce my monthly EMI burden (prepayments, refinancing/balance transfer, tenure adjustments) with estimated savings.",
    ),
    EXPENDITURE(
        "Cut Spending",
        "Look at my actual recent transactions, spending categories, recurring subscriptions, and top merchants. Give me specific, practical tips to minimize my expenditure without hurting essentials, naming the exact merchants/categories/subscriptions to trim and a monthly savings target.",
    ),
    CARDS_BANKS(
        "Banks & Cards",
        "Based on my actual payment methods, card limits, monthly utilization, and merchants, recommend specific bank account features, credit/debit card strategies, cashback/reward alignment, autopay setups, and utilization rules to save fees and maximize returns.",
    ),
    SAVINGS_PLAN(
        "Savings Plan",
        "Build a realistic 6-month savings and debt-payoff roadmap using my exact income, average spending, EMIs, and active borrows/lends. Include an emergency fund target and exact monthly amounts to allocate.",
    ),
}

data class AiChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
)
