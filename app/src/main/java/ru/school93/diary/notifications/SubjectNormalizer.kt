package ru.school93.diary.notifications

import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.data.ScheduleSlotEntity
import kotlin.math.min

data class ExtractedLessonPart(
    val subjectName: String,
    val explicitRoom: String?
)

object SubjectNormalizer {

    private val aliasToCanonical: Map<String, String> = mapOf(
        "ров" to "Разговор о важном",
        "разговор о важном" to "Разговор о важном",
        "разговоры о важном" to "Разговор о важном",
        "общество" to "Обществознание",
        "общ" to "Обществознание",
        "обществозн" to "Обществознание",
        "обществознание" to "Обществознание",
        "русский" to "Русский язык",
        "рус" to "Русский язык",
        "русс" to "Русский язык",
        "рус яз" to "Русский язык",
        "русский яз" to "Русский язык",
        "русский язык" to "Русский язык",
        "английский" to "Английский язык",
        "англ" to "Английский язык",
        "анг" to "Английский язык",
        "анг яз" to "Английский язык",
        "английский язык" to "Английский язык",
        "физкультура" to "Физическая культура",
        "физ культура" to "Физическая культура",
        "физра" to "Физическая культура",
        "физ ра" to "Физическая культура",
        "фк" to "Физическая культура",
        "физическая культура" to "Физическая культура",
        "вис" to "Вероятность и статистика",
        "вероятность" to "Вероятность и статистика",
        "вероятность и статистика" to "Вероятность и статистика",
        "труд" to "Труд (технология)",
        "технология" to "Труд (технология)",
        "труд технология" to "Труд (технология)",
        "кл час" to "Классный час",
        "классный час" to "Классный час",
        "решение задач" to "Методы решения задач по математике",
        "методы решения задач" to "Методы решения задач по математике",
        "методы решения задач по математике" to "Методы решения задач по математике",
        "обзр" to "ОБЗР",
        "обж" to "ОБЗР",
        "инф" to "Информатика",
        "информатика" to "Информатика",
        "лит" to "Литература",
        "литра" to "Литература",
        "литература" to "Литература",
        "геогр" to "География",
        "география" to "География",
        "геом" to "Геометрия",
        "геометрия" to "Геометрия",
        "алг" to "Алгебра",
        "алгебра" to "Алгебра",
        "биол" to "Биология",
        "био" to "Биология",
        "биология" to "Биология",
        "хим" to "Химия",
        "химия" to "Химия",
        "физ" to "Физика",
        "физика" to "Физика",
        "ист" to "История",
        "история" to "История",
        "семьеведение" to "Семьеведение",
        "выбор профессии" to "Выбор профессии",
        "рмг" to "Россия — мои горизонты",
        "россия мои горизонты" to "Россия — мои горизонты",
        "сочинение" to "Особенности написания сочинения",
        "особенности написания сочинения" to "Особенности написания сочинения"
    )

    private val subgroupMarkerRegex = Regex("""\(\s*[дмДМ]\s*/\s*[-дмДМ]\s*\)""")
    private val dopModifierRegex = Regex("""\(\s*доп\.?\s*\)|\bдоп\.?$""", RegexOption.IGNORE_CASE)
    private val roomParensRegex = Regex("""\(\s*([^)]*(?:зал|каб|акт|маст|муз|библ)[^)]*)\s*\)""", RegexOption.IGNORE_CASE)
    private val trailingRoomRegex = Regex("""\s+(\d{1,4}[а-яА-Яa-zA-Z]?)$""")
    private val cleanKeyRegex = Regex("""[^\p{L}\p{N}\s]""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun extractSubjectAndRoom(
        rawBody: String,
        dayOfWeek: Int,
        lessonNumber: Int,
        baseSlotsForDay: List<ScheduleSlotEntity>,
        knownSubjects: List<String>
    ): ExtractedLessonPart? {
        var text = rawBody.trim()
        if (text.isEmpty() || text in setOf("-", "—", "–", "нет", "нет урока")) {
            return null
        }

        // Remove gender subgroup markers like "(д/-)"
        text = subgroupMarkerRegex.replace(text, " ").trim()

        // If slash-separated dual-group lesson like "Английский 214/информатика", pick user's subject
        if (text.contains('/')) {
            text = pickUserGroupSide(text, dayOfWeek, lessonNumber, baseSlotsForDay, knownSubjects)
        }

        var explicitRoom: String? = null

        // Extract room in parentheses, e.g. "(акт. зал)" or "(актовый зал)"
        val parenMatch = roomParensRegex.find(text)
        if (parenMatch != null) {
            explicitRoom = parenMatch.groupValues[1].trim()
            text = text.removeRange(parenMatch.range).trim()
        }

        // Extract trailing room number, e.g. "История 214" or "Выбор профессии 108"
        val roomMatch = trailingRoomRegex.find(text)
        if (roomMatch != null) {
            if (explicitRoom == null) {
                explicitRoom = roomMatch.groupValues[1].trim()
            }
            text = text.removeRange(roomMatch.range).trim()
        }

        if (text.isEmpty() || text in setOf("-", "—", "–")) return null

        val canonical = normalizeSubject(text, knownSubjects)
        return ExtractedLessonPart(subjectName = canonical, explicitRoom = explicitRoom)
    }

    private fun pickUserGroupSide(
        rawDual: String,
        dayOfWeek: Int,
        lessonNumber: Int,
        baseSlotsForDay: List<ScheduleSlotEntity>,
        knownSubjects: List<String>
    ): String {
        val parts = rawDual.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return rawDual

        val normalizedParts = parts.map { part ->
            val cleaned = trailingRoomRegex.replace(subgroupMarkerRegex.replace(part, ""), "").trim()
            part to normalizeSubject(cleaned, knownSubjects)
        }

        // 1. Check base schedule for this weekday & lesson number
        val baseSlot = baseSlotsForDay.firstOrNull { it.lessonNumber == lessonNumber }
        if (baseSlot != null) {
            val match = normalizedParts.firstOrNull { (_, canon) ->
                areEquivalent(canon, baseSlot.subjectName, knownSubjects)
            }
            if (match != null) return match.first
        }

        // 2. Group 1 rule: Informatics on Wed lesson 5, English otherwise
        val infPart = normalizedParts.firstOrNull { (_, c) -> c == "Информатика" }
        val engPart = normalizedParts.firstOrNull { (_, c) -> c == "Английский язык" }
        if (infPart != null && engPart != null) {
            return if (dayOfWeek == 3 && lessonNumber == 5) infPart.first else engPart.first
        }

        return parts.first()
    }

    fun normalizeSubject(raw: String, knownSubjects: List<String> = ScheduleSeed.builtInSubjects): String {
        var working = raw.trim()
        if (working.isEmpty()) return ""

        val hasDop = dopModifierRegex.containsMatchIn(working)
        if (hasDop) {
            working = dopModifierRegex.replace(working, "").trim()
        }

        val key = toLookupKey(working)
        val exactAlias = aliasToCanonical[key]
        val baseResolved = if (exactAlias != null) {
            exactAlias
        } else {
            val exactKnown = knownSubjects.firstOrNull { toLookupKey(it) == key }
            exactKnown ?: fuzzyResolveBase(key, working, hasDop, knownSubjects)
        }

        return if (hasDop && !baseResolved.contains("доп", ignoreCase = true)) {
            "$baseResolved (доп)"
        } else {
            baseResolved
        }
    }

    private fun fuzzyResolveBase(
        key: String,
        originalTrimmed: String,
        hasDop: Boolean,
        knownSubjects: List<String>
    ): String {
        if (key.length < 4) return capitalizeFirst(originalTrimmed)

        // Do not collapse distinct modifiers like "электив" into regular subjects
        val isElective = key.contains("электив")

        val candidates = mutableListOf<Pair<String, String>>()
        aliasToCanonical.forEach { (aliasKey, canonical) ->
            candidates += aliasKey to canonical
        }
        knownSubjects.forEach { subj ->
            val subjHasDop = dopModifierRegex.containsMatchIn(subj)
            if (!subjHasDop) {
                candidates += toLookupKey(subj) to subj
            }
        }

        var bestCanonical: String? = null
        var bestDistance = Int.MAX_VALUE

        for ((candKey, canonical) in candidates) {
            if (candKey.length < 4) continue
            if (isElective != candKey.contains("электив")) continue
            if (hasDop && canonical.contains("электив", ignoreCase = true)) continue

            val minLen = min(key.length, candKey.length)
            val maxAllowed = if (minLen >= 7) 2 else 1
            // Guard against short false matches unless first letter matches
            if (minLen < 6 && key.first() != candKey.first()) continue

            val dist = levenshtein(key, candKey)
            if (dist in 1..maxAllowed && dist < bestDistance) {
                bestDistance = dist
                bestCanonical = canonical
            }
        }

        return bestCanonical ?: capitalizeFirst(originalTrimmed)
    }

    fun areEquivalent(
        a: String,
        b: String,
        knownSubjects: List<String> = ScheduleSeed.builtInSubjects
    ): Boolean {
        val normA = normalizeSubject(a, knownSubjects)
        val normB = normalizeSubject(b, knownSubjects)
        if (normA.equals(normB, ignoreCase = true)) return true

        val keyA = toLookupKey(normA)
        val keyB = toLookupKey(normB)
        if (keyA == keyB) return true

        val dopA = normA.contains("доп", ignoreCase = true)
        val dopB = normB.contains("доп", ignoreCase = true)
        val elecA = keyA.contains("электив")
        val elecB = keyB.contains("электив")
        if (dopA != dopB || elecA != elecB) return false

        val minLen = min(keyA.length, keyB.length)
        if (minLen < 5) return false
        val maxAllowed = if (minLen >= 7) 2 else 1
        return levenshtein(keyA, keyB) <= maxAllowed
    }

    private fun toLookupKey(input: String): String =
        cleanKeyRegex.replace(input.lowercase().replace('ё', 'е'), " ")
            .let { multiSpaceRegex.replace(it, " ").trim() }

    private fun capitalizeFirst(s: String): String =
        s.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
