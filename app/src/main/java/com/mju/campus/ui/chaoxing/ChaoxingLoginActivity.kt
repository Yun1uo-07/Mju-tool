package com.mju.campus.ui.chaoxing

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mju.campus.platform.web.StudyLoginPage
import com.mju.campus.studyForActivity
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.MjuCampusTheme

/** 只回传是否完成官方登录，登录信息始终留在会话层。 */
class ChaoxingLoginActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        val learning = studyForActivity()
        setContent {
            MjuCampusTheme {
                LiquidBackground {
                    StudyLoginPage(learning) { success ->
                        setResult(if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED)
                        finish()
                    }
                }
            }
        }
    }
}
