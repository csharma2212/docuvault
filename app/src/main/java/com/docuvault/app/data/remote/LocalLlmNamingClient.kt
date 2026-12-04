package com.docuvault.app.data.remote

import android.content.Context
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Optional Tier-2 on-device LLM inference hook for the hybrid naming pipeline.
 * Uses MediaPipe LlmInference via reflection if a local Gemma `.task`/`.bin` model
 * file is installed in app storage or Documents/DocuVault/models; otherwise returns
 * null cleanly so the pipeline falls back to DocumentTaxonomyEngine.
 */
object LocalLlmNamingClient {

    private val modelExtensions = setOf("task", "bin")

    fun findInstalledModel(context: Context): File? {
        val candidates = buildList {
            add(File(context.filesDir, "models"))
            @Suppress("DEPRECATION")
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            if (docsDir != null) {
                add(File(docsDir, "DocuVault/models"))
            }
        }
        return candidates.asSequence()
            .filter { it.exists() && it.isDirectory }
            .flatMap { dir -> dir.listFiles()?.asSequence() ?: emptySequence() }
            .firstOrNull { it.isFile && it.extension.lowercase() in modelExtensions && it.length() > 1024L * 1024L }
    }

    suspend fun suggestFilename(
        context: Context,
        extractedText: String,
        originalFileName: String,
        localCandidate: String,
        lockedCategory: String? = null,
        lockedDocType: String? = null
    ): GeminiNamingResult? = withContext(Dispatchers.IO) {
        val modelFile = findInstalledModel(context) ?: return@withContext null
        return@withContext try {
            val prompt = GeminiNamingClient.buildPrompt(
                extractedText = extractedText,
                originalFileName = originalFileName,
                localCandidate = localCandidate,
                lockedCategory = lockedCategory,
                lockedDocType = lockedDocType
            )
            // Invoke MediaPipe LlmInference if bundled/available at runtime
            val optionsClass = Class.forName("com.google.mediapipe.tasks.genai.llminference.LlmInference\$LlmInferenceOptions")
            val builderMethod = optionsClass.getMethod("builder")
            val builder = builderMethod.invoke(null)
            builder.javaClass.getMethod("setModelPath", String::class.java).invoke(builder, modelFile.absolutePath)
            builder.javaClass.getMethod("setMaxTokens", Int::class.javaPrimitiveType).invoke(builder, 256)
            val options = builder.javaClass.getMethod("build").invoke(builder)

            val llmClass = Class.forName("com.google.mediapipe.tasks.genai.llminference.LlmInference")
            val llm = llmClass.getMethod("createFromOptions", Context::class.java, optionsClass)
                .invoke(null, context, options)
            val rawJson = llmClass.getMethod("generateResponse", String::class.java)
                .invoke(llm, prompt) as? String
            runCatching { llmClass.getMethod("close").invoke(llm) }

            if (rawJson.isNullOrBlank()) null else GeminiNamingClient.parseJsonPayload(rawJson)
        } catch (t: Throwable) {
            Log.d("LocalLlmNaming", "On-device LLM unavailable (${t.javaClass.simpleName}): ${t.message}")
            null
        }
    }
}
