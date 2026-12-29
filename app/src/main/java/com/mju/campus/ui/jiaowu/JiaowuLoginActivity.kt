package com.mju.campus.ui.jiaowu

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mju.campus.data.TermSpec
import com.mju.campus.platform.web.AcademicPortal
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.MjuCampusTheme

/** 承载学校官方登录页。读取的学期由调用者指定。 */
class JiaowuLoginActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        val term = TermSpec.fromJwgl(
            intent.getStringExtra(EXTRA_YEAR).orEmpty(),
            intent.getStringExtra(EXTRA_TERM).orEmpty()
        )
        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    Box(Modifier.fillMaxSize()) {
                        AcademicPortal(
                            term = term,
                            onFinish = { cookie, json ->
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent()
                                        .putExtra(EXTRA_COOKIE, cookie)
                                        .putExtra(EXTRA_COURSE_JSON, json)
                                )
                                finish()
                            },
                            onCancel = { finish() }
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_COOKIE = "cookie"
        const val EXTRA_COURSE_JSON = "course_json"
        const val EXTRA_YEAR = "year"
        const val EXTRA_TERM = "term"
    }
}
