package com.mju.campus.platform.web

import com.mju.campus.data.TermSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 唯一学期来自页面选择。空课表与权限错误由原生查询统一判断。 */
internal fun timetableScript(term: TermSpec): String = """
    (function () {
      try {
        var body = 'xnm=${term.xnm}&xqm=${term.jwglXqm}&kzlx=ck&xsdm=&kclbdm=&kclxdm=' +
          '&_search=false&nd=' + Date.now() +
          '&queryModel.showCount=300&queryModel.currentPage=1' +
          '&queryModel.sortName=&queryModel.sortOrder=asc&time=0';
        var x = new XMLHttpRequest();
        x.open('POST', '/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151', false);
        x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded;charset=UTF-8');
        x.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
        x.send(body);
        if (x.status !== 200) return '';
        var data = JSON.parse(x.responseText);
        if (!data || (!Array.isArray(data.kbList) && !Array.isArray(data.sjkList))) return '';
        data.__xnm = '${term.xnm}';
        data.__xqm = '${term.jwglXqm}';
        return JSON.stringify(data);
      } catch (e) { return ''; }
    })()
""".trimIndent()

internal fun decodeWebString(raw: String): String = runCatching {
    (Json.parseToJsonElement(raw) as? JsonPrimitive)?.contentOrNull.orEmpty()
}.getOrDefault("")
