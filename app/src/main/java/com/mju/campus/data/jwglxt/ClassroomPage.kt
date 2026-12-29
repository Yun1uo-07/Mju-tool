package com.mju.campus.data.jwglxt

import com.mju.campus.data.Classroom
import com.mju.campus.data.TermSpec

data class ClassroomPage(
    val rooms: List<Classroom>,
    val number: Int = 1,
    val received: Int = rooms.size,
    val total: Int? = null,
    val pages: Int? = null
)

/** Native and WebView transports must send exactly the same timetable filters. */
internal fun classroomForm(
    year: String,
    semester: String,
    weekMask: Int,
    periodMask: Int,
    day: Int,
    keyword: String,
    minSeats: Int,
    buildingId: String,
    categoryId: String = "",
    campusId: String = "1",
    pageSize: Int = 200,
    page: Int = 1,
    now: Long = System.currentTimeMillis()
): String {
    require(page >= 1 && pageSize in 1..200)
    val term = TermSpec.fromJwgl(year, semester)
    return buildString {
        append("xqh_id=").append(JwglSession.enc(campusId))
        append("&xnm=").append(term.xnm)
        append("&xqm=").append(term.jwglXqm)
        append("&cdlb_id=").append(JwglSession.enc(categoryId))
        append("&cdejlb_id=&qszws=").append(if (minSeats > 0) minSeats else "")
        append("&jszws=&cdmc=").append(JwglSession.enc(keyword))
        append("&lh=").append(JwglSession.enc(buildingId))
        append("&jyfs=0&cdjylx=&sfbhkc=&zcd=").append(weekMask)
        append("&xqj=").append(day)
        append("&jcd=").append(periodMask)
        append("&_search=false&nd=").append(now)
        append("&queryModel.showCount=").append(pageSize)
        append("&queryModel.currentPage=").append(page)
        append("&queryModel.sortName=cdbh+&queryModel.sortOrder=asc&time=").append(page)
    }
}
