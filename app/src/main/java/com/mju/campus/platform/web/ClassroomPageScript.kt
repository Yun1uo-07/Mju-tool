package com.mju.campus.platform.web

import com.mju.campus.data.jwglxt.classroomForm
import org.json.JSONObject

internal fun classroomPageScript(
    year: String,
    term: String,
    zcd: Int,
    jcd: Int,
    xqj: Int,
    keyword: String,
    minSeats: Int,
    buildingId: String,
    categoryId: String
): String {
    val form = classroomForm(year, term, zcd, jcd, xqj, keyword, minSeats, buildingId, categoryId)
    return """
        (function () {
          try {
            var request = new XMLHttpRequest();
            request.open('POST', '/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155', true);
            request.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded;charset=UTF-8');
            request.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
            request.timeout = 15000;
            request.onload = function () {
              MjuBridge.onJson(request.status === 200 ? request.responseText : '');
            };
            request.onerror = request.ontimeout = function () { MjuBridge.onJson(''); };
            request.send(${JSONObject.quote(form)});
          } catch (err) { MjuBridge.onJson(''); }
        })()
    """.trimIndent()
}
