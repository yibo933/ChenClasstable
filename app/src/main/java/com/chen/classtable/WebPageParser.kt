package com.chen.classtable

import android.webkit.WebView
import com.chen.classtable.capture.CapturedDocument
import com.chen.classtable.capture.CaptureResult
import com.chen.classtable.capture.PagePrecheck
import com.chen.classtable.importer.ImportTypeGuesser
import com.chen.classtable.model.Course
import com.chen.classtable.parser.HtmlKit
import com.chen.classtable.parser.ParserFactory
import com.chen.classtable.registry.ImportTypeRegistry
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 网页结构解析。
 *
 * 只读取页面 DOM：不注入样式、不改写节点、不调用站点的任何业务接口。
 * 主文档与同源 iframe 的 outerHTML 通过 evaluateJavascript 取回后，
 * 交给项目已有的解析器（ParserFactory）识别课程；跨域/不可访问的 iframe
 * 会带着真实原因进入诊断，绝不编造采集结果。
 */
class WebPageParser(private val webView: WebView) {

    data class DocReport(
        val level: Int,
        val url: String,
        val title: String,
        val status: String,
        val message: String,
        val accessible: Boolean,
        val typeId: String,
        val typeName: String,
        val tableCount: Int,
        val candidateCells: Int,
        val courses: List<Course>,
        val structure: List<String>
    )

    data class PageAnalysis(
        val title: String,
        val url: String,
        val loginState: String,
        val loginPage: Boolean,
        val domAccessible: Boolean,
        val iframeTotal: Int,
        val iframeReadable: Int,
        val tableCount: Int,
        val candidateCells: Int,
        val parsedCourses: Int,
        val docs: List<DocReport>,
        val structure: List<String>,
        val diagnostics: List<String>
    ) {
        val ok: Boolean get() = parsedCourses > 0
        val readableDocs: Int get() = docs.count { it.accessible }
    }

    /** 读取当前页面（含同源 iframe）的 DOM 快照。 */
    fun capture(requestId: String, callback: (CaptureResult?, String?) -> Unit) {
        val js = CAPTURE_JS.replace(REQUEST_PLACEHOLDER, requestId)
        webView.evaluateJavascript(js) { value ->
            val raw = extractJsonString(value)
            if (raw.isNullOrBlank()) {
                callback(null, "页面脚本没有返回数据（可能尚未加载完成）")
                return@evaluateJavascript
            }
            val result = CaptureResult.fromJson(raw)
            if (result == null) {
                callback(null, "页面数据无法解析")
            } else {
                callback(result, null)
            }
        }
    }

    /** 解析 DOM 快照：结构、登录状态、iframe 可读性与课程候选。 */
    fun analyze(result: CaptureResult, maxWeek: Int): PageAnalysis {
        val docs = result.documents.map { analyzeDoc(it, maxWeek) }
        val mainDoc = result.documents.firstOrNull { it.level == 0 }
        val main = docs.firstOrNull { it.level == 0 }
        val iframes = docs.filter { it.level > 0 }

        val mainHtml = mainDoc?.html.orEmpty()
        val mainUrl = mainDoc?.url.orEmpty().ifBlank { result.mainUrl }
        val hasCourse = mainDoc != null && PagePrecheck.hasCourseData(mainDoc.html)
        val verdict = PagePrecheck.check(mainHtml, mainUrl)

        val loginState = when {
            hasCourse -> "已登录（检测到课表数据）"
            verdict.kind == "login" -> "未登录（停留在登录页）"
            mainDoc == null || mainDoc.status != "OK" -> "无法判断（主文档不可用）"
            verdict.kind == "error" -> "无法判断（错误页或无权限页面）"
            else -> "无法判断（未发现课表数据）"
        }

        val structure = mutableListOf<String>()
        structure.add("主文档：" + (main?.structure?.joinToString("；") ?: "不可访问"))
        structure.add("文档总数 " + docs.size + " 个，其中 iframe " + iframes.size + " 个")
        if (iframes.isNotEmpty()) {
            val readable = iframes.count { it.accessible }
            structure.add("iframe 可读 " + readable + " / " + iframes.size + "（跨域或未加载的无法读取）")
        }
        val tableCount = docs.filter { it.accessible }.sumOf { it.tableCount }
        val candidates = docs.filter { it.accessible }.sumOf { it.candidateCells }
        val parsed = docs.sumOf { it.courses.size }
        structure.add("表格 " + tableCount + " 个，课程候选单元格 " + candidates + " 个")
        structure.add(
            if (parsed > 0) "结论：疑似课表页，可以执行「识别并采集」"
            else "结论：未发现可解析的课程结构（可能不是课表页或页面尚未加载完成）"
        )

        val diagnostics = result.diagnostics.toMutableList()
        docs.filter { !it.accessible }.forEach { d ->
            diagnostics.add("第 " + d.level + " 层文档不可读：" + d.status + " " + d.message)
        }

        return PageAnalysis(
            title = main?.title?.ifBlank { result.documents.firstOrNull()?.title.orEmpty() }.orEmpty(),
            url = mainUrl,
            loginState = loginState,
            loginPage = verdict.kind == "login" && !hasCourse,
            domAccessible = mainDoc?.status == "OK",
            iframeTotal = iframes.size,
            iframeReadable = iframes.count { it.accessible },
            tableCount = tableCount,
            candidateCells = candidates,
            parsedCourses = parsed,
            docs = docs,
            structure = structure,
            diagnostics = diagnostics
        )
    }

    private fun analyzeDoc(doc: CapturedDocument, maxWeek: Int): DocReport {
        val accessible = doc.status == "OK" && doc.html.isNotBlank()
        if (!accessible) {
            return DocReport(
                level = doc.level,
                url = doc.url,
                title = doc.title,
                status = doc.status,
                message = doc.message,
                accessible = false,
                typeId = "",
                typeName = "",
                tableCount = 0,
                candidateCells = 0,
                courses = emptyList(),
                structure = listOf("不可读：" + doc.status + (if (doc.message.isNotBlank()) " · " + doc.message else ""))
            )
        }
        val typeId = ImportTypeGuesser.guess(doc.html, doc.url)
        val typeName = ImportTypeRegistry.DISPLAY_TYPES.firstOrNull { it.second == typeId }?.first
            ?: "通用(自动识别)"
        val tables = HtmlKit.tables(doc.html)
        val candidates = countCandidates(tables)
        val courses = ParserFactory.parse(typeId, doc.html)
        val structure = mutableListOf<String>()
        structure.add("识别类型 " + typeName + "（" + typeId + "）")
        structure.add("表格 " + tables.size + " 个，课程候选 " + candidates + " 个，解析课程 " + courses.size + " 条")
        if (courses.isEmpty() && candidates == 0) {
            structure.add("未匹配到课表结构，可能是登录页、门户首页或动态渲染页面")
        }
        return DocReport(
            level = doc.level,
            url = doc.url,
            title = doc.title,
            status = doc.status,
            message = doc.message,
            accessible = true,
            typeId = typeId,
            typeName = typeName,
            tableCount = tables.size,
            candidateCells = candidates,
            courses = courses,
            structure = structure
        )
    }

    private fun countCandidates(tables: List<HtmlKit.Grid>): Int {
        var count = 0
        for (grid in tables) {
            for (row in grid.rows) {
                for (cell in row) {
                    if (cell == null) continue
                    val text = cell.text
                    if (text.length < 4) continue
                    if (WEEK_HINT.containsMatchIn(text) && HtmlKit.dayOf(text) <= 0) count++
                }
            }
        }
        return count
    }

    companion object {
        private const val REQUEST_PLACEHOLDER = "__REQUEST_ID__"
        private val WEEK_HINT = Regex(
            "[0-9一二三四五六七八九十]+\\s*[-~至]\\s*[0-9一二三四五六七八九十]+\\s*周|单周|双周|单双周|全周|全学期|前\\s*[0-9]+\\s*周|后\\s*[0-9]+\\s*周"
        )

        fun extractJsonString(value: String?): String? {
            if (value == null || value == "null" || value == "\"null\"") return null
            return runCatching {
                when (val inner = JSONTokener(value).nextValue()) {
                    is String -> inner
                    is JSONObject -> inner.toString()
                    else -> null
                }
            }.getOrNull()
        }

        /** 只读 DOM 快照：主文档 + 同源 iframe；跨域/不可访问会带原因写入诊断。 */
        private val CAPTURE_JS = """
(function(req){
  try{
    var out={requestId:req,mainUrl:location.href,capturedAt:Date.now(),documents:[],diagnostics:[]};
    var MAX_DOC=3000000, MAX_TOTAL=8000000, total=0;
    function add(level,url,title,html,status,message){
      out.documents.push({level:level,url:url||'',title:title||'',html:html||'',status:status,message:message||''});
    }
    function isCrossOrigin(src){
      try{
        if(!src) return false;
        var u=new URL(src, location.href);
        return String(u.origin)!==String(location.origin);
      }catch(e){ return false; }
    }
    function walk(win, level){
      var doc;
      try{ doc=win.document; }
      catch(e){
        out.diagnostics.push('LEVEL '+level+' CROSS_ORIGIN: '+String(e).slice(0,160));
        return;
      }
      if(!doc || !doc.documentElement){
        add(level,'','','','EMPTY','documentElement 不可用');
        return;
      }
      var html=doc.documentElement.outerHTML||'';
      if(html.length>MAX_DOC || (total+html.length)>MAX_TOTAL){
        add(level, doc.URL||'', doc.title||'', '', 'TOO_LARGE',
            '文档过大（'+Math.round(html.length/1024)+' KB），已跳过');
        out.diagnostics.push('LEVEL '+level+' TOO_LARGE: '+(doc.URL||''));
        return;
      }
      total+=html.length;
      var text=doc.body?(doc.body.innerText||''):'';
      var blank=html.replace(/\s/g,'').length<300 && text.replace(/\s/g,'').length<20;
      add(level, doc.URL||'', doc.title||'', html, blank?'EMPTY':'OK', blank?'空白文档':'');
      var frames=doc.querySelectorAll('iframe,frame');
      for(var i=0;i<frames.length;i++){
        var f=frames[i];
        var src=f.src||f.getAttribute('data-src')||f.getAttribute('src')||'';
        try{
          if(f.contentDocument){
            walk(f.contentWindow, level+1);
          }else if(isCrossOrigin(src)){
            add(level+1, src, '', '', 'CROSS_ORIGIN', '跨域 iframe，受同源策略限制无法读取');
            out.diagnostics.push('LEVEL '+(level+1)+' CROSS_ORIGIN: '+(src||('#'+i)));
          }else{
            add(level+1, src, '', '', 'INACCESSIBLE', 'iframe 内容不可用（尚未加载或已被阻止）');
            out.diagnostics.push('LEVEL '+(level+1)+' IFRAME_INACCESSIBLE: '+(src||('#'+i)));
          }
        }catch(e){
          add(level+1, src, '', '', 'CROSS_ORIGIN', '跨域无法读取：'+String(e).slice(0,160));
          out.diagnostics.push('LEVEL '+(level+1)+' CROSS_ORIGIN: '+(src||('#'+i)));
        }
      }
    }
    walk(window,0);
    return JSON.stringify(out);
  }catch(e){
    return JSON.stringify({requestId:req,mainUrl:location.href,capturedAt:Date.now(),documents:[],diagnostics:['FATAL: '+String(e)]});
  }
})('__REQUEST_ID__')
""".trimIndent()
    }
}
