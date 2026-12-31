package com.pocketmind.core

import kotlin.math.ceil

enum class Accelerator { GPU, CPU }

/** A model the user can download. */
data class ModelSpec(
    val id: String,
    val name: String,
    val maker: String,
    val pitch: String,
    val repo: String,
    val revision: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    /** Least memory, in advertised GB, for the model to be usable at all. */
    val minRamGb: Int,
    /** Memory at which it runs with room to spare for other apps. */
    val goodRamGb: Int,
    /** True when it needs a fast processor to answer at a comfortable speed. */
    val needsFastChip: Boolean,
    /** Backends to try, best first. */
    val accelerators: List<Accelerator>,
    val license: String,
    val contextTokens: Int,
    /** False when the model is too small to work other apps' screens reliably. */
    val worksInApps: Boolean,
) {
    /** Small models follow tasks better when each one starts fresh, with the chat so far as a recap. */
    val needsRecap get() = !worksInApps

    val url get() = "https://huggingface.co/$repo/resolve/$revision/$fileName"
}

data class DeviceSpecs(
    val name: String,
    val ramGb: Int,
    val freeStorageBytes: Long,
    val maxCpuGhz: Double?,
    val is64Bit: Boolean,
) {
    /** Unknown speed counts as fast on phones with plenty of memory, which are rarely slow. */
    val hasFastChip get() = maxCpuGhz?.let { it >= FAST_GHZ } ?: (ramGb >= 8)

    val tier get() = when {
        !is64Bit || ramGb < 4 -> Tier.BASIC
        ramGb >= 12 && hasFastChip -> Tier.HIGH
        ramGb >= 8 && hasFastChip -> Tier.UPPER
        ramGb >= 6 -> Tier.MID
        else -> Tier.LOW
    }

    companion object { const val FAST_GHZ = 2.5 }
}

enum class Tier(val label: String) {
    BASIC("Very limited phone"), LOW("Entry-level phone"), MID("Mid-range phone"),
    UPPER("Fast phone"), HIGH("High-end phone"),
}

enum class Fit { RECOMMENDED, GOOD, HEAVY, UNSUPPORTED }

data class Recommendation(val model: ModelSpec, val fit: Fit, val reason: String)

/** Android reports a little less memory than the box says, so round up to a size that is sold. */
fun advertisedRamGb(totalBytes: Long): Int {
    val gib = totalBytes / (1024.0 * 1024 * 1024)
    val sold = listOf(1, 2, 3, 4, 6, 8, 10, 12, 16, 18, 24, 32)
    return sold.firstOrNull { gib <= it } ?: ceil(gib).toInt()
}

/** Extra space kept free on top of the model, for the engine's cache and for the phone itself. */
const val SPARE_STORAGE_BYTES = 1_000_000_000L

/**
 * Rates every model for this phone and marks one as recommended: the most capable model that runs
 * with room to spare. A model that has already been downloaded needs no more storage.
 */
fun recommend(device: DeviceSpecs, models: List<ModelSpec> = ModelCatalog.models, downloaded: Set<String> = emptySet()): List<Recommendation> {
    val rated = models.map { m ->
        val storageOk = m.id in downloaded || device.freeStorageBytes >= m.sizeBytes + SPARE_STORAGE_BYTES
        when {
            !device.is64Bit -> Recommendation(m, Fit.UNSUPPORTED, "Needs a 64-bit phone")
            device.ramGb < m.minRamGb -> Recommendation(m, Fit.UNSUPPORTED, "Needs ${m.minRamGb} GB of memory. This phone has ${device.ramGb} GB")
            !storageOk -> Recommendation(m, Fit.UNSUPPORTED, "Needs ${gb(m.sizeBytes + SPARE_STORAGE_BYTES)} of free storage")
            device.ramGb < m.goodRamGb -> Recommendation(m, Fit.HEAVY, "Tight on memory. Other apps may close")
            m.needsFastChip && !device.hasFastChip -> Recommendation(m, Fit.HEAVY, "Will be slow on this processor")
            else -> Recommendation(m, Fit.GOOD, "Runs well on this phone")
        }
    }
    val best = rated.lastOrNull { it.fit == Fit.GOOD } ?: rated.firstOrNull { it.fit == Fit.HEAVY }
    return rated.map {
        if (it !== best) it
        else it.copy(fit = Fit.RECOMMENDED, reason = if (it.fit == Fit.GOOD) "Best match for this phone" else "Lightest option. ${it.reason}")
    }
}

fun gb(bytes: Long): String =
    if (bytes >= 1_000_000_000) String.format(java.util.Locale.US, "%.1f GB", bytes / 1e9) else "${bytes / 1_000_000} MB"

/** Ordered from lightest to most capable. */
object ModelCatalog {
    val models = listOf(
        ModelSpec(
            id = "lfm2.5-1.2b-light", name = "LFM2.5 Light", maker = "Liquid AI",
            pitch = "The lightest choice. Good for alarms, notes, messages and short questions.",
            repo = "litert-community/LFM2.5-1.2B-Instruct", revision = "67763498b4299e912a83984906c3a7f54e5256ef",
            fileName = "LFM2.5-1.2B-Instruct_int4.litertlm",
            sizeBytes = 736_015_744, sha256 = "e904729a8a8a0160658cb7cd22992e270a0547c05cc45b08c47ece5c0e29425b",
            minRamGb = 3, goodRamGb = 4, needsFastChip = false,
            accelerators = listOf(Accelerator.CPU), license = "LFM Open License 1.0",
            contextTokens = 4096, worksInApps = false,
        ),
        ModelSpec(
            id = "lfm2.5-1.2b", name = "LFM2.5", maker = "Liquid AI",
            pitch = "The same model at higher precision, so it reasons a little better.",
            repo = "litert-community/LFM2.5-1.2B-Instruct", revision = "67763498b4299e912a83984906c3a7f54e5256ef",
            fileName = "LFM2.5-1.2B-Instruct_int8.litertlm",
            sizeBytes = 1_247_091_440, sha256 = "ed8201f88a1a116218bf03cf7cc5c33accdc2f6f502aa8d682f616beea1ec870",
            minRamGb = 4, goodRamGb = 6, needsFastChip = false,
            accelerators = listOf(Accelerator.CPU), license = "LFM Open License 1.0",
            contextTokens = 4096, worksInApps = false,
        ),
        ModelSpec(
            id = "gemma-4-e2b", name = "Gemma 4 E2B", maker = "Google",
            pitch = "Clear writing, many languages and dependable actions.",
            repo = "litert-community/gemma-4-E2B-it-litert-lm", revision = "c6a1202a829ddd234650c1adaebfa7215c935c8b",
            fileName = "gemma-4-E2B-it.litertlm",
            sizeBytes = 2_481_831_936, sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", minRamGb = 6, goodRamGb = 8, needsFastChip = true,
            accelerators = listOf(Accelerator.GPU, Accelerator.CPU), license = "Apache 2.0",
            contextTokens = 8192, worksInApps = true,
        ),
        ModelSpec(
            id = "gemma-4-e4b", name = "Gemma 4 E4B", maker = "Google",
            pitch = "The most capable choice, for longer and harder questions.",
            repo = "litert-community/gemma-4-E4B-it-litert-lm", revision = "b36a48015f01c40eb6f973fc4dd3b7e67d1f734e",
            fileName = "gemma-4-E4B-it.litertlm",
            sizeBytes = 3_486_040_064, sha256 = "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", minRamGb = 8, goodRamGb = 12, needsFastChip = true,
            accelerators = listOf(Accelerator.GPU, Accelerator.CPU), license = "Apache 2.0",
            contextTokens = 8192, worksInApps = true,
        ),
    )

    fun find(id: String) = models.find { it.id == id }
}
