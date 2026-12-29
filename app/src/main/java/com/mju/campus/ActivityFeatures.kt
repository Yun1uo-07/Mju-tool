package com.mju.campus

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.mju.campus.data.AppRepository
import com.mju.campus.feature.study.StudyFeature

/** 独立 Activity 和顶层主题不持有主导航的 ViewModel。 */
internal fun ComponentActivity.studyForActivity(): StudyFeature =
    StudyFeature(AppRepository.get(applicationContext), lifecycleScope)

internal fun appearanceFlow(context: Context) =
    AppRepository.get(context.applicationContext).appearance
