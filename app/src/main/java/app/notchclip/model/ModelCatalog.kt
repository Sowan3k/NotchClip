package app.notchclip.model

/**
 * Whisper models published by the whisper.cpp project on Hugging Face (MIT licence).
 * URLs are pinned to an exact repository revision so the published SHA-256 values cannot drift.
 * Sizes and SHA-256 values were taken from the Hugging Face API (LFS object ids) and
 * verified by downloading the default model.
 */
data class ModelSpec(
    val id: String,
    val title: String,
    val summary: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val recommended: Boolean = false,
) {
    val url: String get() = "$BASE/$fileName"

    companion object {
        private const val REVISION = "5359861c739e955e79d9a303bcbc70fb988958b1"
        const val BASE = "https://huggingface.co/ggerganov/whisper.cpp/resolve/$REVISION"
    }
}

object ModelCatalog {
    val BASE_EN = ModelSpec(
        id = "base.en",
        title = "English · Standard",
        summary = "Whisper base.en at full precision. The best balance of accuracy and speed for English.",
        fileName = "ggml-base.en.bin",
        sizeBytes = 147_964_211L,
        sha256 = "a03779c86df3323075f5e796cb2ce5029f00ec8869eee3fdfb897afe36c6d002",
        recommended = true,
    )
    val SMALL_EN_Q5 = ModelSpec(
        id = "small.en-q5_1",
        title = "English · High accuracy",
        summary = "Whisper small.en, 5-bit quantised. More accurate on accents, names and fast speech. About 2× slower.",
        fileName = "ggml-small.en-q5_1.bin",
        sizeBytes = 190_098_681L,
        sha256 = "bfdff4894dcb76bbf647d56263ea2a96645423f1669176f4844a1bf8e478ad30",
    )
    val BASE_EN_Q5 = ModelSpec(
        id = "base.en-q5_1",
        title = "English · Compact",
        summary = "Whisper base.en, 5-bit quantised. Smaller download, slightly lower accuracy. For phones short on storage.",
        fileName = "ggml-base.en-q5_1.bin",
        sizeBytes = 59_721_011L,
        sha256 = "4baf70dd0d7c4247ba2b81fafd9c01005ac77c2f9ef064e00dcf195d0e2fdd2f",
    )

    val all = listOf(BASE_EN, SMALL_EN_Q5, BASE_EN_Q5)

    fun byId(id: String): ModelSpec? = all.firstOrNull { it.id == id }
    fun bySha(sha: String): ModelSpec? = all.firstOrNull { it.sha256.equals(sha, ignoreCase = true) }

    const val CUSTOM_ID = "custom"
}
