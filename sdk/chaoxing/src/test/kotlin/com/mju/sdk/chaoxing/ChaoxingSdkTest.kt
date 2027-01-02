package com.mju.sdk.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoxingSdkTest {

    @Test
    fun sessionAndLoginHelpersWorkWithoutAndroid() {
        val cookie = "_uid=123456; fid=9876; uf=abcdef"
        assertEquals("123456", ChaoxingSession.uid(cookie))
        assertEquals("9876", ChaoxingSession.fid(cookie))
        assertEquals("&uid=123456&fid=9876", ChaoxingSession.commonQuery(cookie))

        val enc = ChaoxingLoginClient.encryptAes("13800138000")
        assertTrue(enc.isNotBlank())
        assertEquals(enc, ChaoxingLoginClient.encryptAes("13800138000"))

        val client = ChaoxingLoginClient()
        assertNull(client.parseLoginResponse("""{"status":true}"""))
        val fail = client.parseLoginResponse("""{"status":false,"msg2":"触发滑动验证码"}""")
        assertTrue(fail != null && fail.suggestWebFallback)
    }

    @Test
    fun noticeAndSignParsersWork() {
        val noticeJson = """
            {
              "notices": {
                "list": [
                  {
                    "idCode": "N001",
                    "title": "第三次作业发布",
                    "content": "请按时提交实验报告",
                    "createrName": "王老师",
                    "sendTime": "2026-04-01 10:00",
                    "attachment": "{\"examOrWork\": \"work\", \"url\": \"https://mooc1.chaoxing.com/work/1\"}"
                  }
                ]
              }
            }
        """.trimIndent()
        val notices = ChaoxingClient().parseNotices(noticeJson)
        assertEquals(1, notices.size)
        assertEquals("work", notices.first().kind)
        assertEquals("https://mooc1.chaoxing.com/work/1", notices.first().url)

        val signClient = SignClient()
        val tasks = signClient.parseCourseActive(
            """{"data":{"activeList":[{"id":"A1","activeType":"2","nameOne":"课堂签到码签到","nameTwo":"编译原理","status":"1","url":"https://mobilelearn.chaoxing.com/a1"}]}}"""
        )
        assertEquals(1, tasks.size)
        assertEquals("code", tasks.first().signType)
        assertTrue(tasks.first().canDirectSign)
        assertTrue(signClient.qrSignUrl("_uid=42", "SIGNIN:xyz").contains("rcode=xyz&uid=42"))
    }

    @Test
    fun studyHtmlAndExamMergeWork() {
        assertEquals("你好\n世界", CxHtml.text("<script>var x=1;</script><p>你好<br/>世界</p>"))

        val study = ChaoxingStudyClient()
        val courses = study.parseCourses(
            """{"channelList":[{"content":{"id":"9001","cpi":"777","course":{"data":[{"id":"8001","name":"计算机网络"}]}}}]}"""
        )
        assertEquals(1, courses.size)
        assertEquals("计算机网络", courses.first().name)
        assertTrue(study.answersEqual("A, B", "BA"))
        assertFalse(study.answersEqual("A", "C"))

        val notices = listOf(
            ChaoxingNotice(
                id = "E1",
                title = "期末考试通知",
                content = "课程名称：计算机网络\n考试名称：期末机考\n考试时间：06-20 09:00 - 06-20 11:00",
                kind = "exam",
                url = "https://mooc1.chaoxing.com/exam/1"
            )
        )
        val merged = CxExamMerge.merge(emptyList(), notices, now = 1_700_000_000_000L)
        assertEquals(1, merged.size)
        assertEquals("计算机网络", merged.first().courseName)
    }
}
