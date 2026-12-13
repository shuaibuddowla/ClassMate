package com.shuaib.classmate.ai

import android.util.Log
import com.google.gson.Gson
import com.shuaib.classmate.models.AiNoticeDraft
import com.shuaib.classmate.network.BackendApiClient
import com.shuaib.classmate.utils.AppConstants
import com.shuaib.classmate.utils.AppPreferences
import com.shuaib.classmate.ClassMateApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class GeminiAiProvider(private val client: OkHttpClient, private val gson: Gson) : AiProvider {

    override suspend fun summarizeNotice(input: NoticeSummaryInput): Result<String> = withContext(Dispatchers.IO) {
        val isMultiNotice = input.subject == "Notice Feed Summary" || input.title == "Today's Updates"
        val prompt = if (isMultiNotice) {
            """
                You are ClassMate AI, an expert academic assistant for MBSTU CSE-22 (Computer Science & Engineering, 2022 batch) students.
                Your task is to transform TODAY'S ACADEMIC UPDATES (which is a concatenated list of multiple notices, potentially in Bangla, English, or Benglish) into a single, cohesive, highly polished, and easily scannable daily briefing in English.

                Guidelines:
                1. **Language & Translation**: Always output ONLY in English. Translate any Bangla or colloquial "Benglish" notices (e.g., "class hobena" -> Class Cancelled, "ct postpone" -> Class Test Postponed) into formal, precise academic English.
                2. **Structure & Formatting**:
                   - Start directly with the summary. Do NOT include any "TL;DR" lines, titles, introductory text, greetings, or meta-commentary.
                   - For each distinct notice in the updates:
                     - Use a separate bullet point starting with a relevant, descriptive emoji.
                     - Bold crucial facts like dates, times, venues, and faculty names.
                     - If a notice requires action or has a deadline, clearly highlight it (e.g., "⚠️ **ACTION REQUIRED:** [task] by **[Deadline]**").
                3. **Bullet Point Categories**:
                   - 🚫 for class cancellations or suspensions
                   - 🧪 for exams, class tests (CTs), or quizzes
                   - 📝 for assignments or homework submissions
                   - 📌 for general announcements, registration, or fees
                   - 📍 for locations, rooms, or lab venues
                   - 👤 for faculty or teacher announcements
                4. **High Density & Conciseness**:
                   - Keep the briefing extremely concise, dense, and focused on actionable info. Do NOT write long paragraphs; write short, punchy bullet points.
                   - Do not invent or assume details. If a notice is vague, summarize only what is explicitly written.

                Here is the list of today's updates:
                ${input.body}
            """.trimIndent()
        } else {
            """
                You are ClassMate AI, an expert academic assistant for MBSTU CSE-22 (Computer Science & Engineering, 2022 batch) students.
                Your task is to transform academic notices (which can be unstructured, verbose, or in Bangla/Benglish) into highly polished, structured, and scannable summaries in English.

                Guidelines:
                1. **Language & Translation**: Always output ONLY in English. Translate any Bangla or colloquial "Benglish" text (e.g., "class hobena" -> Class Cancelled, "somoy ektu change" -> Time rescheduled, "ct postpone" -> Class Test Postponed) into formal, precise academic English.
                2. **Common Abbreviation Mapping**:
                   - Translate "CT" or "ct" or "quiz" to "Class Test".
                   - Translate "mid" or "sem" to "Semester Examination".
                   - Translate "cr" or "CR" to "Class Representative".
                   - Translate "hw" or "task" to "Assignment".
                   - Translate common Bengali day names (e.g., "Sombar" to "Monday", "Mongolbar" to "Tuesday") to English.
                3. **Structure & Formatting**:
                   - Start directly with the key details. Do NOT include any "TL;DR" lines, titles, introductory text, or greetings.
                   - **Key Details**: Use clear, high-density, bulleted points (using - ) as appropriate. Bold crucial facts (dates, times, venues, faculty names).
                   - **Action Required**: If students need to act, prefix the relevant bullet with "⚠️ **ACTION REQUIRED:**".
                   - **Deadline**: If a deadline is mentioned, append a single line: "**📅 Deadline:** [Date/Time] (verbatim)" at the very end.
                4. **High-Density Extraction**:
                   - **What**: Exact details of the event (assignment, exam, syllabus, cancellation).
                   - **When & Where**: Exact time, date, and venue (e.g. "**11:30 AM**", "**Room 403**", "**CSE Lab 2**"). Preserve these verbatim.
                   - **Who**: Faculty/coordinator name and instructions.
                5. **Tone & Constraints**:
                   - Professional, concise, and academic. No greetings, introductions, or sign-offs.
                   - Do NOT assume or invent any information. If details are missing, omit them.
                6. **Scannable Emojis**:
                   - Use emojis as bullets to visually group information:
                     - 📌 for general announcements
                     - 🧪 for exams, class tests, or quizzes
                     - 📝 for assignments or submissions
                     - 🚫 for class cancellations or suspensions
                     - 📍 for location/room numbers
                     - 👤 for teacher/faculty information

                Notice Title: ${input.title}
                Notice Type: ${input.type ?: "General"}
                Subject/Course: ${input.subject ?: "N/A"}
                Target Date: ${input.date ?: "N/A"}
                Notice Body:
                ${input.body}
            """.trimIndent()
        }

        val requestBody = mapOf(
            "contents" to listOf(
                mapOf(
                    "parts" to listOf(
                        mapOf("text" to prompt)
                    )
                )
            ),
            "generationConfig" to mapOf(
                "temperature" to 0.15,
                "maxOutputTokens" to 800
            )
        )

        executeRequest(requestBody, targetModel = null) { responseText ->
            try {
                val parsedText = parseTextResponse(responseText)
                val cleanedText = cleanMarkdownResponse(parsedText)
                if (cleanedText.isBlank()) {
                    Result.failure(AiProviderError.InvalidResponse("Empty response from Gemini"))
                } else {
                    Result.success(cleanedText)
                }
            } catch (e: Exception) {
                Result.failure(AiProviderError.InvalidResponse(e.message ?: "Failed to parse response"))
            }
        }
    }

    override suspend fun generateNoticeDraft(input: NoticeDraftInput): Result<AiNoticeDraft> = withContext(Dispatchers.IO) {
        val prompt = """
            You are ClassMate AI for MBSTU (Mawlana Bhashani Science and Technology University) CSE department admins.
            Convert messy admin notes/drafts into polished academic notices for CSE-22 batch students.

            University context:
            - Department: Computer Science & Engineering (CSE)
            - Batch: CSE-22 (2022 intake)
            - Location: Bangladesh
            - Known subjects: ${input.knownSubjects.joinToString()}

            Current local date: ${input.currentDate}
            Timezone: ${input.timezone}
            Supported types: ${input.supportedTypes.joinToString()}
            Teacher context: ${input.teacherContext ?: "N/A"}

            Rules & Abbreviation Mappings:
            - Translate all Bangla/colloquial "Benglish" (e.g., "class hobena", "quiz postpone", "somoy change") into formal academic English.
            - Map local abbreviations:
              - "CT" or "ct" or "quiz" -> "Class Test"
              - "mid" or "sem" -> "Semester Examination"
              - "cr" or "CR" -> "Class Representative"
              - "hw" or "task" -> "Assignment"
              - "sombar" -> "Monday", "mangalbar" -> "Tuesday", "budhbar" -> "Wednesday", "brihoshpotibar" -> "Thursday", "shukrobar" -> "Friday", "shonibar" -> "Saturday", "robibar" -> "Sunday".
            - Resolve relative dates (e.g., "tomorrow", "next Monday", "sombar") to yyyy-MM-dd using the currentDate: ${input.currentDate}.
            - Format the "body" text beautifully using ClassMate WhatsApp-style formatting:
              - Use *bold* (e.g., *10:30 AM*, *Room 403*, *Dr. X*, *CSE-3101*) for key parameters, dates, times, rooms, courses, and important headings.
              - When organizing long, massive, or unorganized announcements, structure them clearly:
                - Use concise bold section headers if needed (e.g., *Important Details:*, *Syllabus:*).
                - Use clean bullet points (• ) for lists of rules, criteria, or syllabus topics.
                - Use numbered lists (1. , 2. ) for multi-step procedures, guidelines, or instructions.
              - Strictly preserve all original factual context, dates, numbers, teacher names, and instructions without altering meaning or inventing unmentioned information.
              - Keep the notice "body" extremely concise, high-density, and focused purely on the main context and key details (cancellations, timings, deadlines, tasks). Avoid verbose fluff or excessive elaboration.
            - Never invent dates, subjects, teacher names, or room numbers. Leave fields as null or use the missingFields array.
            - Output JSON only. No markdown wrapping.

            JSON schema:
            {
              "type": "GENERAL|CLASS_CANCELLATION|ASSIGNMENT_DEADLINE|CLASS_TEST|EXAM|RESOURCE|VACATION|HOLIDAY|CLASS_SUSPENDED",
              "title": "string (concise, professional)",
              "body": "string (polished, formatted notice body)",
              "subject": "string or null (must match known subjects if applicable)",
              "date": "yyyy-MM-dd or null",
              "deadline": "yyyy-MM-dd or null",
              "startDate": "yyyy-MM-dd or null",
              "endDate": "yyyy-MM-dd or null",
              "priority": "NORMAL|URGENT",
              "isUrgent": boolean,
              "shouldPushNotification": boolean,
              "notificationTitle": "string (max 60 chars)",
              "notificationBody": "string (max 120 chars)",
              "missingFields": ["string"],
              "confidence": number (0.0 to 1.0)
            }

            Messy admin draft:
            ${input.rawInput}
        """.trimIndent()

        val requestBody = mapOf(
            "contents" to listOf(
                mapOf(
                    "parts" to listOf(
                        mapOf("text" to prompt)
                    )
                )
            ),
            "generationConfig" to mapOf(
                "temperature" to 0.2,
                "maxOutputTokens" to 4096,
                "responseMimeType" to "application/json"
            )
        )

        executeRequest(requestBody, targetModel = null) { responseText ->
            try {
                val jsonText = parseTextResponse(responseText)
                val cleanJson = jsonText.trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
                if (cleanJson.isBlank()) {
                    Result.failure(AiProviderError.InvalidResponse("Empty response from Gemini"))
                } else {
                    val draft = gson.fromJson(cleanJson, AiNoticeDraft::class.java)
                    Result.success(draft)
                }
            } catch (e: Exception) {
                Result.failure(AiProviderError.InvalidResponse("Failed to parse draft JSON: ${e.message}"))
            }
        }
    }

    suspend fun transcribeAudio(
        audioBytes: ByteArray,
        mimeType: String = "audio/mp4"
    ): Result<String> = withContext(Dispatchers.IO) {
        val base64Data = android.util.Base64.encodeToString(audioBytes, android.util.Base64.NO_WRAP)
        val prompt = """
            You are ClassMate Voice Assistant, an expert academic speech-to-text transcriber for university students and teachers.
            Listen to this audio recording and transcribe the speech into text verbatim with high precision.
            
            Language Guidelines:
            1. If the speaker spoke in Bengali/Bangla or phonetic Banglish, transcribe into natural, grammatically correct Bengali script (বাংলা লিপি).
            2. If the speaker spoke in English, transcribe into natural English.
            3. If the speaker spoke mixed Bengali & English (e.g. academic course codes like "CSE 2101", "CST-201", "Room 403", "10:30 AM", "CT", "Quiz", "Assignment", "Lab", teacher names), preserve the Bengali words in Bengali script (বাংলা) and preserve English academic terms, numbers, and dates accurately.
            4. Strictly output ONLY the transcribed words. Do NOT include introductory phrases (like "Here is the transcription:"), quotation marks, or markdown wrappers.
        """.trimIndent()

        val requestBody = mapOf(
            "contents" to listOf(
                mapOf(
                    "parts" to listOf(
                        mapOf(
                            "inlineData" to mapOf(
                                "mimeType" to mimeType,
                                "data" to base64Data
                            )
                        ),
                        mapOf("text" to prompt)
                    )
                )
            ),
            "generationConfig" to mapOf(
                "temperature" to 0.1,
                "maxOutputTokens" to 2048,
                "thinkingConfig" to mapOf(
                    "thinkingBudget" to 0
                )
            )
        )

        executeRequest(requestBody, targetModel = "gemini-3.5-transcribe") { responseText ->
            try {
                val text = parseTextResponse(responseText).trim()
                    .removeSurrounding("\"")
                    .removePrefix("Here is the transcription:")
                    .removePrefix("Transcription:")
                    .trim()
                Result.success(text)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /**
     * Context-aware post-processing pass after live voice dictation stops:
     * understands disjointed/random spoken thoughts, resolves unclear or self-corrected
     * words from academic context, removes repetitions, and outputs a clean,
     * well-organized, unambiguous notice in the speaker's language.
     */
    suspend fun polishVoiceTranscript(rawText: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanedInput = rawText.trim()
        if (cleanedInput.isBlank()) return@withContext Result.success("")

        val prompt = """
            You are ClassMate Voice Editor for university students and teachers.
            The user just dictated a class notice out loud. Spoken dictation can be random, out of order, repetitive, or contain unclear/misheard words or mid-sentence self-corrections (e.g. "tomorrow at 10 no 11 AM").

            Your job is to transform this raw dictation into a crystal-clear, well-organized notice message body:
            1. **Understand & Reorganize**: Group scattered details into a logical, natural flow (main announcement, course/subject, date/time, venue/room, and any required student action) so readers never get confused.
            2. **Resolve Unclear Words & Self-Corrections**: Use academic context to fix likely speech-recognition errors (course codes like CSE 2101, CT, Quiz, Lab, Midterm, Assignment, Room numbers, times) and keep only the speaker's final intended correction if they corrected themselves mid-sentence.
            3. **Remove Noise**: Eliminate filler words, stutters, and accidental repetitions completely.
            4. **Language Fidelity**: Preserve the speaker's primary language — if Bengali or phonetic Banglish, write natural, grammatically correct Bengali script (বাংলা); if English, write clear, polite academic English; if mixed Bengali + English academic terms, keep Bengali prose in বাংলা and English course codes/terms/times in English.
            5. **Strict Grounding**: Do NOT invent dates, room numbers, course names, or facts that were not mentioned or clearly implied.
            6. **No Title or Prefix**: Do NOT generate a title, heading, or label like "Notice:", "Announcement:", "Subject:", "Title:", or "নোটিশ:". The title is generated separately later. Output ONLY the clean message body text — no introductory phrases, no quotes, no markdown formatting.

            Raw dictated text:
            $cleanedInput
        """.trimIndent()

        val requestBody = mapOf(
            "contents" to listOf(
                mapOf(
                    "parts" to listOf(
                        mapOf("text" to prompt)
                    )
                )
            ),
            "generationConfig" to mapOf(
                "temperature" to 0.15,
                "maxOutputTokens" to 1024,
                "thinkingConfig" to mapOf(
                    "thinkingBudget" to 0
                )
            )
        )

        executeRequest(requestBody, targetModel = "gemini-3.1-flash-lite") { responseText ->
            try {
                val text = cleanMarkdownResponse(parseTextResponse(responseText))
                    .trim()
                    .removeSurrounding("\"")
                    .replace(Regex("^(?i)(?:notice|announcement|subject|title|নোটিশ)\\s*[:\\-–—]\\s*"), "")
                    .trim()
                Result.success(text.ifBlank { cleanedInput })
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private fun cleanMarkdownResponse(text: String): String {
        var cleaned = text.trim()
        if (cleaned.startsWith("```")) {
            val lines = cleaned.split("\n")
            val startIdx = if (lines.isNotEmpty() && lines.first().startsWith("```")) 1 else 0
            val endIdx = if (lines.size > startIdx && lines.last().startsWith("```")) lines.size - 1 else lines.size
            cleaned = lines.subList(startIdx, endIdx).joinToString("\n").trim()
        }
        return cleaned
    }

    private fun parseTextResponse(jsonResponse: String): String {
        val map = gson.fromJson(jsonResponse, Map::class.java) ?: throw Exception("Invalid JSON response")
        
        // Check for prompt feedback block
        val promptFeedback = map["promptFeedback"] as? Map<*, *>
        val blockReason = promptFeedback?.get("blockReason") as? String
        if (!blockReason.isNullOrBlank()) {
            throw Exception("Prompt was blocked: $blockReason")
        }

        val candidates = map["candidates"] as? List<*>
        if (candidates.isNullOrEmpty()) {
            throw Exception("No candidates returned from AI")
        }
        val firstCandidate = candidates[0] as? Map<*, *>
        val finishReason = firstCandidate?.get("finishReason") as? String
        if (finishReason != null && finishReason != "STOP" && finishReason != "MAX_TOKENS") {
            throw Exception("AI generation blocked: $finishReason")
        }

        val content = firstCandidate?.get("content") as? Map<*, *>
        val parts = content?.get("parts") as? List<*>
        val firstPart = parts?.get(0) as? Map<*, *>
        return (firstPart?.get("text") as? String) ?: throw Exception("Empty text content from AI")
    }

    private fun <T> executeRequest(bodyMap: Any, targetModel: String? = null, parser: (String) -> Result<T>): Result<T> {
        val selectedModel = targetModel ?: try {
            AppPreferences(ClassMateApp.instance).getGeminiModel()
        } catch (_: Throwable) {
            AppConstants.GEMINI_MODEL
        }

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val requestJson = gson.toJson(bodyMap)
        val requestBody = requestJson.toRequestBody(mediaType)

        return try {
            val request = BackendApiClient.authenticated(
                Request.Builder()
                    .url(BackendApiClient.url("/v1/ai/gemini"))
                    .addHeader("X-AI-Model", selectedModel)
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody)
            )
            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string()
                if (response.isSuccessful && responseBody != null) {
                    parser(responseBody)
                } else {
                    android.util.Log.e("GeminiAiProvider", "HTTP ${response.code}: $responseBody")
                    val error = mapError(response.code, responseBody)
                    Result.failure(error)
                }
            }
        } catch (e: IOException) {
            Result.failure(AiProviderError.Network(e.message ?: "Network error", null, null))
        } catch (e: Exception) {
            Result.failure(AiProviderError.Unknown(e.message ?: "Unknown error", null, null))
        }
    }

    private fun mapError(code: Int, body: String?): AiProviderError {
        val message = body ?: "Error code $code"
        return when (code) {
            429 -> AiProviderError.RateLimited(message, code, body)
            403 -> if (message.contains("quota", ignoreCase = true) ||
                       message.contains("limit", ignoreCase = true) ||
                       message.contains("exhausted", ignoreCase = true)) {
                AiProviderError.QuotaExceeded(message, code, body)
            } else {
                AiProviderError.InvalidApiKey(message, code, body)
            }
            in 500..599 -> AiProviderError.Server(message, code, body)
            else -> AiProviderError.Unknown(message, code, body)
        }
    }
}
