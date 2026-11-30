package com.chen.classtable

import com.chen.classtable.model.Course
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 课程数据校验：清理、去重、冲突检查，并生成与「小陈课表 JSON」完全一致的标准课程 JSON。
 *
 * 只做数据层处理，不修改课程模型（Course / WeekBean 保持不变）。
 */
object CourseDataValidator {

    private const val MAX_NOTES = 12

    data class Report(
        val courses: List<Course>,
        val found: Int,
        val duplicates: Int,
        val anomalies: List<String>,
        val conflicts: List<String>,
        val hiddenNotes: Int
    ) {
        val ok: Boolean get() = courses.isNotEmpty()
        val abnormal: Int get() = anomalies.size + conflicts.size + hiddenNotes
    }

    fun validate(input: List<Course>, maxWeek: Int, maxPeriods: Int): Report {
        val weekLimit = maxWeek.coerceIn(1, 60)
        val periodLimit = maxPeriods.coerceIn(1, 20)
        val anomalies = mutableListOf<String>()
        var hidden = 0
        var dropped = 0

        fun note(message: String) {
            if (anomalies.size < MAX_NOTES) anomalies.add(message) else hidden++
        }

        val cleaned = ArrayList<Course>(input.size)
        for (course in input) {
            val name = course.name.trim()
            if (name.isEmpty()) {
                dropped++
                note("有 1 条课程缺少课程名称，已跳过")
                continue
            }
            if (course.day !in 1..7) {
                dropped++
                note("「" + name + "」星期 " + course.day + " 不在 1-7 范围，已跳过")
                continue
            }
            if (course.startWeek > weekLimit || course.endWeek < 1) {
                dropped++
                note("「" + name + "」周次 " + course.startWeek + "-" + course.endWeek + " 超出学期周数，已跳过")
                continue
            }
            val startNode = course.startNode.coerceIn(1, periodLimit)
            val endNode = course.endNode.coerceIn(startNode, periodLimit)
            val startWeek = course.startWeek.coerceIn(1, weekLimit)
            val endWeek = course.endWeek.coerceIn(startWeek, weekLimit)
            val type = course.type.coerceIn(0, 2)
            val room = course.room.trim()
            val teacher = course.teacher.trim()
            if (startNode != course.startNode || endNode != course.endNode) {
                note("「" + name + "」节次已按第 1-" + periodLimit + " 节修正")
            }
            if (startWeek != course.startWeek || endWeek != course.endWeek) {
                note("「" + name + "」周次已按 1-" + weekLimit + " 周修正")
            }
            cleaned.add(
                course.copy(
                    name = name,
                    room = room,
                    teacher = teacher,
                    startNode = startNode,
                    endNode = endNode,
                    startWeek = startWeek,
                    endWeek = endWeek,
                    type = type
                )
            )
        }

        val seen = HashSet<String>()
        val unique = ArrayList<Course>(cleaned.size)
        var duplicates = 0
        for (course in cleaned) {
            if (!seen.add(fingerprint(course))) {
                duplicates++
                continue
            }
            unique.add(course)
        }

        val conflicts = mutableListOf<String>()
        val slots = HashMap<String, Course>()
        for (course in unique) {
            val key = slotKey(course)
            val previous = slots[key]
            if (previous == null) {
                slots[key] = course
            } else if (previous.name != course.name) {
                if (conflicts.size < MAX_NOTES) {
                    conflicts.add(
                        "同一时段存在不同课程：「" + previous.name + "」与「" + course.name +
                            "」（星期 " + course.day + " 第 " + course.startNode + "-" + course.endNode + " 节）"
                    )
                } else {
                    hidden++
                }
            }
        }

        val ordered = unique.sortedWith(
            compareBy<Course>({ it.day }, { it.startNode }, { it.startWeek }, { it.name })
        )
        return Report(
            courses = ordered,
            found = input.size,
            duplicates = duplicates,
            anomalies = anomalies,
            conflicts = conflicts,
            hiddenNotes = hidden
        )
    }

    /** 与 TimetableJson.encode 相同的课程字段，导入页可以直接用 TimetableJson.decode 读取。 */
    fun toTimetableJson(courses: List<Course>, tableName: String): String {
        val root = JSONObject()
            .put("app", TimetableJson.APP_ID)
            .put("format", TimetableJson.FORMAT)
            .put("version", TimetableJson.VERSION)
            .put(
                "exportedAt",
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date())
            )
            .put("table", JSONObject().put("name", tableName.ifBlank { "网页采集课表" }))
        val array = JSONArray()
        for (course in courses) {
            array.put(
                JSONObject()
                    .put("name", course.name)
                    .put("day", course.day)
                    .put("room", course.room)
                    .put("teacher", course.teacher)
                    .put("startNode", course.startNode)
                    .put("endNode", course.endNode)
                    .put("startWeek", course.startWeek)
                    .put("endWeek", course.endWeek)
                    .put("type", course.type)
                    .put("credit", course.credit.toDouble())
                    .put("note", course.note)
                    .put("startTime", course.startTime)
                    .put("endTime", course.endTime)
            )
        }
        root.put("courses", array)
        return root.toString()
    }

    private fun fingerprint(course: Course): String = listOf(
        course.name, course.day, course.room, course.teacher,
        course.startNode, course.endNode, course.startWeek, course.endWeek, course.type
    ).joinToString("|")

    private fun slotKey(course: Course): String = listOf(
        course.day, course.startNode, course.endNode,
        course.startWeek, course.endWeek, course.type
    ).joinToString("|")
}
