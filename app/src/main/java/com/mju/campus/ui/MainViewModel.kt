package com.mju.campus.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mju.campus.data.AppRepository
import com.mju.campus.data.charger.LocalChargerStore
import com.mju.campus.data.charger.NetworkChargerRemote
import com.mju.campus.data.pickup.PickupController
import com.mju.campus.data.reserve.ReserveController
import com.mju.campus.feature.academic.AcademicRecords
import com.mju.campus.feature.academic.AcademicSync
import com.mju.campus.feature.academic.EnrolmentFeature
import com.mju.campus.feature.campus.CampusOverview
import com.mju.campus.feature.charger.ChargerController
import com.mju.campus.feature.classroom.ClassroomFeature
import com.mju.campus.feature.electricity.ElectricityFeature
import com.mju.campus.feature.passcode.PassCodeFeature
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.feature.settings.SettingsFeature
import com.mju.campus.feature.shower.ShowerFeature
import com.mju.campus.feature.study.AnswerFeature
import com.mju.campus.feature.study.QuestionBank
import com.mju.campus.feature.study.StudyFeature
import com.mju.campus.feature.washer.LaundryFeature
import com.mju.campus.feature.water.WaterFeature
import kotlinx.coroutines.launch

/** Owns the app-scoped feature instances. Only AppRoot receives this graph. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)

    init {
        com.mju.sdk.water.WaterClient.customBaseUrl = com.mju.campus.BuildConfig.WATER_BASE
        viewModelScope.launch { runCatching { repo.migrateLegacyCredentials() } }
    }

    val schedule by lazy { ScheduleFeature(app, repo, viewModelScope) }
    val preferences by lazy { SettingsFeature(app, repo, viewModelScope) }
    val academic by lazy { AcademicSync(app, repo, viewModelScope) }
    val results by lazy { AcademicRecords(repo, viewModelScope) }
    val enrolment by lazy { EnrolmentFeature(repo, viewModelScope) }
    val learning by lazy { StudyFeature(repo, viewModelScope) }
    val questions by lazy { QuestionBank(app, repo, viewModelScope) }
    val solver by lazy { AnswerFeature(repo, viewModelScope) }
    val electricity by lazy { ElectricityFeature(app, repo, viewModelScope) }
    val water by lazy { WaterFeature(repo, viewModelScope) }
    val laundry by lazy { LaundryFeature(app, repo, viewModelScope) }
    private val bathingDelegate = lazy { ShowerFeature(app, repo, viewModelScope) }
    val bathing: ShowerFeature by bathingDelegate
    val pickupController: PickupController by lazy {
        PickupController(app, repo, viewModelScope)
    }

    val reserveController: ReserveController by lazy {
        ReserveController(repo, viewModelScope)
    }

    val chargerController: ChargerController by lazy {
        ChargerController(LocalChargerStore(app, repo), NetworkChargerRemote(), viewModelScope)
    }
    val passCode by lazy { PassCodeFeature(app, repo, viewModelScope) }

    val overview by lazy {
        CampusOverview(electricity, water, bathing, laundry, schedule, results, pickupController, chargerController, passCode)
    }
    val classrooms by lazy { ClassroomFeature(repo) }

    override fun onCleared() {
        if (bathingDelegate.isInitialized()) {
            bathing.release()
        }
        super.onCleared()
    }
}
