package com.mju.campus.feature.academic

import com.mju.campus.data.net.MjuLinks
import org.junit.Assert.*
import org.junit.Test

class PortalOriginTest {
    @Test fun classroomQueryRunsOnlyOnTheExpectedMenu() {
        val url = "http://jwgl.mju.edu.cn/jwglxt/cdjy/cdjy_cxKxcdlb.html"
        assertTrue(MjuLinks.isClassroomPage("$url?gnmkdm=N2155&layout=default"))
        assertTrue(MjuLinks.isClassroomPage(url.replace("http:", "https:")))
        assertFalse(MjuLinks.isClassroomPage("https://authserver.mju.edu.cn/login?service=$url"))
        assertFalse(MjuLinks.isClassroomPage(url.replace("jwgl.", "library.")))
        assertFalse(MjuLinks.isClassroomPage(url.replace(".html", ".html/extra")))
        assertFalse(MjuLinks.isClassroomPage(null))
    }

    @Test fun libraryReturnRequiresTheLibraryOrigin() {
        assertTrue(MjuLinks.isReservePage("https://reserve.mju.edu.cn/home"))
        assertTrue(MjuLinks.isReservePage("http://reserve.mju.edu.cn:7090/"))
        assertFalse(MjuLinks.isReservePage("https://authserver.mju.edu.cn/?next=reserve.mju.edu.cn"))
        assertFalse(MjuLinks.isReservePage("https://reserve.mju.edu.cn.example.invalid/"))
        assertFalse(MjuLinks.isReservePage("https://reserve.mju.edu.cn:9999/"))
        assertFalse(MjuLinks.isReservePage("about:blank"))
        assertFalse(MjuLinks.isReservePage(null))
    }
}
