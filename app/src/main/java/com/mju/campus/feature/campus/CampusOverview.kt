package com.mju.campus.feature.campus

import com.mju.campus.data.pickup.PickupController
import com.mju.campus.feature.academic.AcademicRecords
import com.mju.campus.feature.charger.ChargerController
import com.mju.campus.feature.electricity.ElectricityFeature
import com.mju.campus.feature.passcode.PassCodeFeature
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.feature.shower.ShowerFeature
import com.mju.campus.feature.washer.LaundryFeature
import com.mju.campus.feature.water.WaterFeature

/** Read-only summaries. The dashboard never receives a device or account command. */
class CampusOverview(
    electricity: ElectricityFeature,
    water: WaterFeature,
    bathing: ShowerFeature,
    laundry: LaundryFeature,
    schedule: ScheduleFeature,
    results: AcademicRecords,
    pickupController: PickupController,
    chargerController: ChargerController,
    passCode: PassCodeFeature
) {
    val pickupSummary = pickupController.summary
    val chargerSummary = chargerController.summary
    val passCodeSummary = passCode.summary
    val whqConfig = electricity.whqConfig
    val waterConfig = water.waterConfig
    val showerConfig = bathing.showerConfig
    val washerConfig = laundry.washerConfig
    val leshuangConfig = laundry.leshuangConfig
    val washerPlatform = laundry.washerPlatform
    val notes = schedule.notes
    val settings = schedule.settings
    val exams = results.exams
    val grades = results.grades
}
