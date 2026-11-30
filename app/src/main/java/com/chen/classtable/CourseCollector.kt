package com.chen.classtable

import com.chen.classtable.model.Course

/**
 * 课程采集：把各文档解析出的课程合并、校验，并生成标准课程 JSON。
 *
 * 只使用真实页面数据；无法访问的 iframe、登录页、非课表页都会给出可核对的原因，
 * 不会伪造“采集成功”。
 */
class CourseCollector(
    private val maxWeek: Int,
    private val maxPeriods: Int
) {

    data class Result(
        val courses: List<Course>,
        val json: String?,
        val found: Int,
        val success: Int,
        val abnormal: Int,
        val log: List<String>,
        val failure: String?
    ) {
        val ok: Boolean get() = failure == null && courses.isNotEmpty()
    }

    fun collect(analysis: WebPageParser.PageAnalysis): Result {
        val log = mutableListOf<String>()
        val docs = analysis.docs
        val readable = docs.filter { it.accessible }
        log.add("可读文档 " + readable.size + " / " + docs.size + " 个")

        for (doc in docs) {
            val where = if (doc.level == 0) "主文档" else "iframe 第 " + doc.level + " 层"
            if (doc.accessible) {
                log.add(
                    where + "：" + doc.typeName + "，解析到 " + doc.courses.size +
                        " 条课程（表格 " + doc.tableCount + " 个）"
                )
            } else {
                log.add(
                    where + "不可读：" + doc.status +
                        (if (doc.message.isNotBlank()) " · " + doc.message else "")
                )
            }
        }
        analysis.diagnostics.take(6).forEach { log.add("诊断：" + it) }

        if (readable.isEmpty()) {
            return Result(
                courses = emptyList(),
                json = null,
                found = 0,
                success = 0,
                abnormal = 0,
                log = log,
                failure = "没有任何可读取的页面文档，无法采集"
            )
        }

        val raw = readable.flatMap { it.courses }
        if (raw.isEmpty()) {
            val reason = when {
                analysis.loginPage -> "当前停留在登录页，请先完成登录再采集"
                analysis.tableCount == 0 -> "页面中没有表格结构，可能不是课表页（或课表由脚本动态渲染）"
                else -> "页面中未解析到课程，请确认已经进入课表页面"
            }
            return Result(emptyList(), null, 0, 0, 0, log, reason)
        }

        val report = CourseDataValidator.validate(raw, maxWeek, maxPeriods)
        log.add(
            "原始课程 " + raw.size + " 条，去重后 " + report.courses.size +
                " 条（重复 " + report.duplicates + " 条）"
        )
        report.anomalies.forEach { log.add("异常：" + it) }
        report.conflicts.forEach { log.add("冲突：" + it) }
        if (report.hiddenNotes > 0) {
            log.add("另有 " + report.hiddenNotes + " 条同类提示未逐条列出")
        }
        if (!report.ok) {
            return Result(emptyList(), null, raw.size, 0, report.abnormal, log, "没有通过校验的课程数据")
        }

        val json = CourseDataValidator.toTimetableJson(report.courses, analysis.title)
        log.add("已生成标准课程 JSON：" + report.courses.size + " 条课程")
        return Result(
            courses = report.courses,
            json = json,
            found = report.found,
            success = report.courses.size,
            abnormal = report.abnormal,
            log = log,
            failure = null
        )
    }
}
