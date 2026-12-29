package com.mju.campus.data.jwglxt

import com.mju.campus.data.TermSpec

/** The same personal, session-bound query forms used by the university's student menus. */
internal enum class StudentQuery(
    private val index: String,
    private val endpoint: String,
    private val menu: String,
    private val filters: String
) {
    EXAMS(
        "kwgl/kscx_cxXsksxxIndex", "kwgl/kscx_cxXsksxxIndex", "N358105",
        "&ksmcdmb_id=&kch=&kc=&ksrq=&kkbm_id="
    ),
    GRADES(
        "cjcx/cjcx_cxDgXscj", "cjcx/cjcx_cxXsgrcj", "N305005",
        "&sfzgcj=&cxbkjgcj=&kcbj=&pkey="
    );

    val queryPath get() = "/jwglxt/$endpoint.html?doType=query&gnmkdm=$menu"
    val indexPath get() = "/jwglxt/$index.html?gnmkdm=$menu&layout=default"

    fun form(term: TermSpec, page: Int, now: Long = System.currentTimeMillis()) =
        "xnm=${term.xnm}&xqm=${term.jwglXqm}$filters" + gridOptions(page, now = now)

    fun open(baseUrl: String, cookie: String): (TermSpec, Int) -> String {
        val (client, _) = JwglSession.client(cookie)
        val home = "$baseUrl/jwglxt/xtgl/index_initMenu.html"
        val entry = baseUrl + indexPath
        if (JwglSession.isLoginHtml(JwglSession.getPage(client, home)) ||
            JwglSession.isLoginHtml(JwglSession.getPage(client, entry, home))) {
            throw AcademicQueryException.SignedOut()
        }
        return { term, page ->
            JwglSession.postForm(client, baseUrl + queryPath, entry, form(term, page), baseUrl, strict = true)
        }
    }
}
