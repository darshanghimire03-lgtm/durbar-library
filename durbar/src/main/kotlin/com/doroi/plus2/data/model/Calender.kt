package com.doroi.plus2.data.model

import android.content.Context
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import java.util.Locale

fun Context.dpPx(value: Int): Int = (value * resources.displayMetrics.density).toInt()

object NepaliMonths {
    val NAMES = listOf(
        "Baisakh", "Jestha", "Asadh", "Shrawan", "Bhadra", "Ashwin",
        "Kartik", "Mangsir", "Poush", "Magh", "Falgun", "Chaitra"
    )
    val ENGLISH_SHORT = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    fun name(month: Int): String = NAMES.getOrElse(month - 1) { "" }
}

enum class CalendarType(
    val key: String,
    val label: String,
    val color: Int
) {
    TEST("test", "Test", 0xFFEF6C00.toInt()),
    EXAM("exam", "Exam", 0xFF1A4FBF.toInt()),
    FESTIVAL("festival", "Festival", 0xFFD32F2F.toInt()),
    NATIONAL_DAY("national_day", "National Day", 0xFFC2185B.toInt()),
    SCHOOL_EVENT("school_event", "School Event", 0xFF2E7D32.toInt()),
    VACATION("vacation", "Vacation", 0xFF0288D1.toInt()),
    HOLIDAY("emergency", "Holiday", 0xFFE5484D.toInt());

    companion object {
        fun fromKey(key: String): CalendarType =
            values().firstOrNull { it.key == key } ?: FESTIVAL

        fun findByKey(key: String): CalendarType? =
            values().firstOrNull { it.key == key }
    }
}

data class BsDate(val year: Int, val month: Int, val day: Int) {
    fun key(): Int = year * 10000 + month * 100 + day

    companion object {
        fun fromKey(key: Int): BsDate = BsDate(key / 10000, (key / 100) % 100, key % 100)
    }
}

data class AdDate(val year: Int, val month: Int, val day: Int)

data class BsMonthData(
    val year: Int,
    val month: Int,
    val days: Int,
    val startWeekday: Int,
    val adDays: Map<Int, AdDate>
)

data class CalendarEvent(
    val id: String = "",
    val type: String = CalendarType.FESTIVAL.key,
    val title: String = "",
    val description: String = "",
    val subjects: List<String> = emptyList(),
    val startTime: String = "",
    val endTime: String = "",
    val photoUrl: String = "",
    val startKey: Int = 0,
    val endKey: Int = 0,
    val path: String = ""
) {
    fun covers(key: Int): Boolean = key >= startKey && key <= maxOf(startKey, endKey)

    fun resolveType(): CalendarType = CalendarType.fromKey(type)
}

data class NationalDay(
    val path: String,
    val id: String,
    val month: Int,
    val day: Int,
    val title: String,
    val description: String,
    val photoUrl: String
) {
    fun toEvent(year: Int): CalendarEvent {
        val key = BsDate(year, month, day).key()
        return CalendarEvent(
            id = id,
            type = CalendarType.NATIONAL_DAY.key,
            title = title,
            description = description,
            photoUrl = photoUrl,
            startKey = key,
            endKey = key,
            path = path
        )
    }
}

fun CalendarEvent.rangeText(): String {
    val start = BsDate.fromKey(startKey)
    val end = BsDate.fromKey(maxOf(startKey, endKey))
    fun part(date: BsDate) = "${NepaliMonths.name(date.month)} ${date.day}"
    return when {
        start.key() == end.key() -> "${part(start)}, ${start.year}"
        start.year == end.year -> "${part(start)} - ${part(end)}, ${start.year}"
        else -> "${part(start)}, ${start.year} - ${part(end)}, ${end.year}"
    }
}

fun formatClock(value: String): String {
    val parts = value.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return value
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: return value
    val suffix = if (hour >= 12) "PM" else "AM"
    val twelve = if (hour % 12 == 0) 12 else hour % 12
    return String.format(Locale.US, "%d:%02d %s", twelve, minute, suffix)
}

fun CalendarEvent.timeText(): String {
    if (startTime.isBlank()) return ""
    if (endTime.isBlank()) return formatClock(startTime)
    return "${formatClock(startTime)} - ${formatClock(endTime)}"
}

object CalendarPermission {

    fun canEdit(user: User?): Boolean {
        val role = user?.role.orEmpty().trim().lowercase(Locale.ROOT)
        return role == "professor" || role == "captain"
    }
}

object CalendarDb {

    const val NATIONAL_NODE = "national_day"

    fun yearDoc(year: Int): DocumentReference = FirebaseUtils.calendarDoc(year.toString())

    fun nationalDoc(): DocumentReference = FirebaseUtils.calendarDoc(NATIONAL_NODE)

    fun newId(): String = FirebaseUtils.newId()

    private fun Any?.asMap(): Map<String, Any?>? =
        (this as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }

    private fun Map<String, Any?>.text(name: String): String = (this[name] as? String).orEmpty()

    private fun Map<String, Any?>.number(name: String): Int? = (this[name] as? Number)?.toInt()

    fun parseYear(year: Int, data: Map<String, Any?>): List<CalendarEvent> {
        val out = mutableListOf<CalendarEvent>()
        for ((monthKey, monthValue) in data) {
            val month = monthKey.toIntOrNull() ?: continue
            val monthMap = monthValue.asMap() ?: continue
            for ((typeKey, typeValue) in monthMap) {
                val type = CalendarType.findByKey(typeKey) ?: continue
                if (type == CalendarType.NATIONAL_DAY) continue
                val typeMap = typeValue.asMap() ?: continue
                for ((eventKey, eventValue) in typeMap) {
                    val eventMap = eventValue.asMap() ?: continue
                    val event = buildEvent(year, month, type, eventKey, eventMap) ?: continue
                    out.add(event)
                }
            }
        }
        return out
    }

    fun parseNational(data: Map<String, Any?>): List<NationalDay> {
        val out = mutableListOf<NationalDay>()
        for ((key, value) in data) {
            val child = value.asMap() ?: continue
            val month = child.number("month") ?: continue
            val day = child.number("day") ?: continue
            out.add(
                NationalDay(
                    path = "$NATIONAL_NODE/$key",
                    id = child.text("id").ifBlank { key },
                    month = month,
                    day = day,
                    title = child.text("title"),
                    description = child.text("description"),
                    photoUrl = child.text("photoUrl")
                )
            )
        }
        return out
    }

    private fun buildEvent(
        year: Int,
        month: Int,
        type: CalendarType,
        id: String,
        data: Map<String, Any?>
    ): CalendarEvent? {
        val path = "$year/$month/${type.key}/$id"

        if (type == CalendarType.VACATION) {
            val startMonth = data.number("startMonth") ?: month
            val startDay = data.number("startDay") ?: return null
            val endMonth = data.number("endMonth") ?: startMonth
            val endDay = data.number("endDay") ?: startDay
            return CalendarEvent(
                id = id,
                type = type.key,
                title = data.text("title"),
                description = data.text("description"),
                startKey = BsDate(year, startMonth, startDay).key(),
                endKey = BsDate(year, endMonth, endDay).key(),
                path = path
            )
        }

        val day = data.number("day") ?: return null
        val key = BsDate(year, month, day).key()

        return when (type) {
            CalendarType.EXAM -> {
                val subject = data.text("subject")
                CalendarEvent(
                    id = id,
                    type = type.key,
                    title = if (subject.isBlank()) "Exam" else "$subject Exam",
                    subjects = if (subject.isBlank()) emptyList() else listOf(subject),
                    startTime = data.text("startTime"),
                    endTime = data.text("endTime"),
                    startKey = key,
                    endKey = key,
                    path = path
                )
            }
            CalendarType.TEST -> {
                val subjects = (data["subjects"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    .orEmpty()
                CalendarEvent(
                    id = id,
                    type = type.key,
                    title = if (subjects.isEmpty()) "Test" else "${subjects.joinToString(" · ")} Test",
                    subjects = subjects,
                    startKey = key,
                    endKey = key,
                    path = path
                )
            }
            CalendarType.FESTIVAL -> CalendarEvent(
                id = id,
                type = type.key,
                title = data.text("title"),
                description = data.text("description"),
                photoUrl = data.text("photoUrl"),
                startKey = key,
                endKey = key,
                path = path
            )
            CalendarType.SCHOOL_EVENT, CalendarType.HOLIDAY -> CalendarEvent(
                id = id,
                type = type.key,
                title = data.text("title"),
                description = data.text("description"),
                startKey = key,
                endKey = key,
                path = path
            )
            else -> null
        }
    }

    fun pathFor(event: CalendarEvent): String {
        val start = BsDate.fromKey(event.startKey)
        return if (event.resolveType() == CalendarType.NATIONAL_DAY) {
            "$NATIONAL_NODE/${String.format(Locale.US, "%02d-%02d", start.month, start.day)}"
        } else {
            "${start.year}/${start.month}/${event.type}/${event.id}"
        }
    }

    fun toDbMap(event: CalendarEvent): Map<String, Any?> {
        val start = BsDate.fromKey(event.startKey)
        val end = BsDate.fromKey(maxOf(event.startKey, event.endKey))
        return when (event.resolveType()) {
            CalendarType.EXAM -> mapOf(
                "id" to event.id,
                "day" to start.day,
                "subject" to event.subjects.firstOrNull().orEmpty(),
                "startTime" to event.startTime,
                "endTime" to event.endTime
            )
            CalendarType.TEST -> mapOf(
                "id" to event.id,
                "day" to start.day,
                "subjects" to event.subjects
            )
            CalendarType.FESTIVAL -> mapOf(
                "id" to event.id,
                "day" to start.day,
                "title" to event.title,
                "description" to event.description,
                "photoUrl" to event.photoUrl
            )
            CalendarType.SCHOOL_EVENT, CalendarType.HOLIDAY -> mapOf(
                "id" to event.id,
                "day" to start.day,
                "title" to event.title,
                "description" to event.description
            )
            CalendarType.VACATION -> mapOf(
                "id" to event.id,
                "title" to event.title,
                "description" to event.description,
                "startMonth" to start.month,
                "startDay" to start.day,
                "endMonth" to end.month,
                "endDay" to end.day
            )
            CalendarType.NATIONAL_DAY -> mapOf(
                "id" to event.id,
                "title" to event.title,
                "description" to event.description,
                "photoUrl" to event.photoUrl,
                "month" to start.month,
                "day" to start.day
            )
        }
    }

    private fun nest(segments: List<String>, value: Any?): Map<String, Any?> {
        var result: Any? = value
        for (segment in segments.asReversed()) {
            result = mapOf(segment to result)
        }
        @Suppress("UNCHECKED_CAST")
        return result as Map<String, Any?>
    }

    private fun split(path: String): Pair<DocumentReference, List<String>>? {
        val parts = path.split("/").filter { it.isNotBlank() }
        if (parts.size < 2) return null
        return FirebaseUtils.calendarDoc(parts.first()) to parts.drop(1)
    }

    fun save(
        event: CalendarEvent,
        previousPath: String?,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        if (event.id.isBlank()) {
            onFailure("Invalid event")
            return
        }
        val newPath = pathFor(event)
        val target = split(newPath)
        if (target == null) {
            onFailure("Invalid event")
            return
        }

        val batch = FirebaseUtils.db().batch()

        if (!previousPath.isNullOrBlank() && previousPath != newPath) {
            val previous = split(previousPath)
            if (previous != null) {
                batch.set(
                    previous.first,
                    nest(previous.second, FieldValue.delete()),
                    SetOptions.merge()
                )
            }
        }

        batch.set(target.first, nest(target.second, toDbMap(event)), SetOptions.merge())

        batch.commit()
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it.message.orEmpty()) }
    }

    fun remove(
        path: String,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        val target = split(path)
        if (target == null) {
            onFailure("Invalid event")
            return
        }
        target.first
            .set(nest(target.second, FieldValue.delete()), SetOptions.merge())
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it.message.orEmpty()) }
    }
}