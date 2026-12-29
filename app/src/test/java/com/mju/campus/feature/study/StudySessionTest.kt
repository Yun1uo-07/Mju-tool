package com.mju.campus.feature.study

import com.mju.campus.platform.web.StudyOrigin
import org.junit.Assert.*
import org.junit.Test

class StudySessionTest {
    @Test fun onlyTheSignedInProfilePageCompletesLogin() {
        assertTrue(StudySession.loginComplete("https://i.chaoxing.com/", "_uid=sample"))
        assertFalse(StudySession.loginComplete("https://i.chaoxing.com/", "_uid="))
        assertFalse(StudySession.loginComplete("https://i.chaoxing.com/", "fake_uid=sample"))
        assertFalse(StudySession.loginComplete("https://notice.chaoxing.com/?next=i.chaoxing.com", "uf=demo"))
        assertFalse(StudySession.loginComplete("http://i.chaoxing.com/", "uf=demo"))
        assertFalse(StudySession.loginComplete("https://i.chaoxing.com/passport", "uf=demo"))
    }

    @Test fun mainSessionWinsDuplicatesAndInvalidPartsAreDropped() {
        assertEquals("_uid=second; notice=a=b; uf=demo", StudySession.merge(
            "bad; _uid=first; notice=a=b", "_uid=second; uf=demo; bad=a\nb; =blank"
        ))
    }

    @Test fun fileHostingIsSeparateFromDeviceAndActivityPermissions() {
        assertTrue(StudyOrigin.allowsDeviceAccess("https://mobilelearn.chaoxing.com"))
        assertFalse(StudyOrigin.allowsDeviceAccess("https://p.cldisk.com"))
        assertFalse(StudyOrigin.allowsDeviceAccess("https://notchaoxing.com"))
        assertFalse(StudyOrigin.allowsDeviceAccess("http://i.chaoxing.com"))
        assertTrue(StudyOrigin.isActivityPage("https://mobilelearn.chaoxing.com/page/active/list"))
        assertFalse(StudyOrigin.isActivityPage("https://notice.chaoxing.com"))
    }
}
