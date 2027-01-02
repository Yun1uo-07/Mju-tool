package com.mju.campus.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mju.campus.ui.campus.CampusHubScreen
import com.mju.campus.ui.charger.ChargerScreen
import com.mju.campus.ui.chaoxing.ChaoxingScreen
import com.mju.campus.ui.classroom.ClassroomScreen
import com.mju.campus.ui.comprehensive.ComprehensiveScreen
import com.mju.campus.ui.electricity.ElectricityScreen
import com.mju.campus.ui.exams.ExamsScreen
import com.mju.campus.ui.grades.GradesScreen
import com.mju.campus.ui.jiaowu.JiaowuScreen
import com.mju.campus.ui.notes.NotesScreen
import com.mju.campus.ui.onboarding.OnboardingScreen
import com.mju.campus.ui.passcode.PassCodeScreen
import com.mju.campus.ui.pickup.CampusExpressGuideScreen
import com.mju.campus.ui.pickup.PickupScreen
import com.mju.campus.ui.profile.ProfileScreen
import com.mju.campus.ui.reserve.ReserveRecordsScreen
import com.mju.campus.ui.reserve.ReserveScreen
import com.mju.campus.ui.schedule.ScheduleScreen
import com.mju.campus.ui.services.CourseSelectionScreen
import com.mju.campus.ui.services.JwglServicesScreen
import com.mju.campus.ui.services.TextbookScreen
import com.mju.campus.ui.map.MapScreen
import com.mju.campus.ui.map.NavLiveState
import com.mju.campus.ui.map.NavNotificationHelper
import com.mju.campus.ui.map.NavigationIslandPill
import com.mju.design.theme.LiquidBackground
import com.mju.design.theme.LiquidBottomBar
import com.mju.design.theme.LiquidTab
import com.mju.design.theme.LocalMjuBottomBarInset
import com.mju.design.theme.LocalMjuReducedMotion
import com.mju.design.theme.MjuSpacing
import com.mju.campus.ui.water.WaterScreen
import com.mju.campus.ui.washer.WasherScreen
import com.mju.campus.ui.shower.ShowerScreen
import com.mju.campus.ui.widget.WidgetStudioScreen

@Composable
fun AppRoot(
    vm: MainViewModel = viewModel(),
    requestedTab: String? = null,
    onConsumeRequestedTab: () -> Unit = {},
    requestedRoute: String? = null,
    onConsumeRequestedRoute: () -> Unit = {},
    openTodayTrigger: Int = 0
) {
    val navController = rememberNavController()

    LaunchedEffect(requestedTab) {
        val target = requestedTab ?: return@LaunchedEffect
        val current = navController.currentDestination?.route
        if (current != target) {
            navController.navigate(target) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        onConsumeRequestedTab()
    }

    LaunchedEffect(requestedRoute) {
        val target = requestedRoute ?: return@LaunchedEffect
        navController.navigate(target) { launchSingleTop = true }
        onConsumeRequestedRoute()
    }

    // 回到前台时按需静默同步一次课表（TTL 12h，失败不打扰）。
    // 放在 AppRoot 而不是某个页面里：不管用户从哪个 tab 回来，课表都该慢慢变新。
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.academic.autoSyncIfStale()
        }
    }

    val onboardingCompleted by vm.preferences.onboardingCompleted.collectAsState()
    var autoOnboardingTriggered by rememberSaveable { mutableStateOf(false) }

    // 仅针对全新安装（onboardingCompleted == false 且无桌面快捷方式直达）自动进入 5 步初次设置向导；
    // 老用户升级已由 AppRepository 自动标记跳过，不打扰日常使用。
    LaunchedEffect(onboardingCompleted, requestedRoute, requestedTab) {
        if (onboardingCompleted == false &&
            !autoOnboardingTriggered &&
            requestedRoute == null &&
            requestedTab == null
        ) {
            autoOnboardingTriggered = true
            navController.navigate("onboarding") { launchSingleTop = true }
        }
    }

    val tabs = remember {
        listOf(
            LiquidTab("schedule", "课表", Icons.Filled.DateRange),
            LiquidTab("campus", "校园", Icons.Filled.GridView),
            LiquidTab("chaoxing", "通知", Icons.Filled.Notifications),
            LiquidTab("profile", "我的", Icons.Filled.Person)
        )
    }
    val courses by vm.schedule.courses.collectAsState()
    val settings by vm.schedule.settings.collectAsState()
    val selectedTerm by vm.schedule.selectedTerm.collectAsState()
    var pendingMapRoom by remember { mutableStateOf<String?>(null) }
    var navState by remember { mutableStateOf<NavLiveState?>(null) }
    var stopNavTrigger by remember { mutableIntStateOf(0) }
    var openRouteTrigger by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val mainTabs = remember { setOf("schedule", "campus", "chaoxing", "profile") }
    val showBottomBar = currentDestination?.route in mainTabs
    val reducedMotion = LocalMjuReducedMotion.current
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomBarInset = if (showBottomBar) navBarBottomPadding + 74.dp else 0.dp

    LiquidBackground(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalMjuBottomBarInset provides bottomBarInset) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (showBottomBar) Modifier else Modifier.navigationBarsPadding())
            ) {
                NavHost(
                    navController = navController,
                    startDestination = "schedule",
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = {
                        if (reducedMotion) {
                            fadeIn(tween(1))
                        } else {
                            val isTabSwitch = initialState.destination.route in mainTabs &&
                                targetState.destination.route in mainTabs
                            if (isTabSwitch) {
                                fadeIn(tween(100, easing = FastOutSlowInEasing))
                            } else {
                                fadeIn(tween(190, easing = FastOutSlowInEasing)) +
                                    slideInHorizontally(
                                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                                        initialOffsetX = { it / 16 }
                                    )
                            }
                        }
                    },
                    exitTransition = {
                        if (reducedMotion) {
                            fadeOut(tween(1))
                        } else {
                            val isTabSwitch = initialState.destination.route in mainTabs &&
                                targetState.destination.route in mainTabs
                            if (isTabSwitch) {
                                fadeOut(tween(75))
                            } else {
                                fadeOut(tween(140))
                            }
                        }
                    },
                    popEnterTransition = {
                        if (reducedMotion) {
                            fadeIn(tween(1))
                        } else {
                            val isTabSwitch = initialState.destination.route in mainTabs &&
                                targetState.destination.route in mainTabs
                            if (isTabSwitch) {
                                fadeIn(tween(100))
                            } else {
                                fadeIn(tween(170)) +
                                    slideInHorizontally(
                                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                                        initialOffsetX = { -it / 18 }
                                    )
                            }
                        }
                    },
                    popExitTransition = {
                        if (reducedMotion) {
                            fadeOut(tween(1))
                        } else {
                            val isTabSwitch = initialState.destination.route in mainTabs &&
                                targetState.destination.route in mainTabs
                            if (isTabSwitch) {
                                fadeOut(tween(75))
                            } else {
                                fadeOut(tween(140)) +
                                    slideOutHorizontally(
                                        animationSpec = tween(190, easing = FastOutSlowInEasing),
                                        targetOffsetX = { it / 16 }
                                    )
                            }
                        }
                    }
                ) {
                    composable("schedule") {
                        ScheduleScreen(
                            schedule = vm.schedule,
                            openTodayTrigger = openTodayTrigger,
                            onNavigateToRoom = { room ->
                                pendingMapRoom = room
                                navController.navigate("map") { launchSingleTop = true }
                            }
                        )
                    }
                    composable("campus") {
                        CampusHubScreen(
                            overview = vm.overview,
                            onOpenPickup = { navController.navigate("pickup") },
                            onOpenPassCode = { navController.navigate("passcode") },
                            onOpenElectricity = { navController.navigate("electricity") },
                            onOpenShower = { navController.navigate("shower") },
                            onOpenWasher = { navController.navigate("washer") },
                            onOpenWater = { navController.navigate("water") },
                            onOpenCharger = { navController.navigate("charger") },
                            onOpenMap = { navController.navigate("map") },
                            onOpenReserve = { navController.navigate("reserve") },
                            onOpenGrades = { navController.navigate("grades") },
                            onOpenExams = { navController.navigate("exams") },
                            onOpenClassroom = { navController.navigate("classroom") },
                            onOpenNotes = { navController.navigate("notes") },
                            onOpenComprehensive = { navController.navigate("comprehensive") },
                            onOpenServices = { navController.navigate("services") }
                        )
                    }
                    composable("map") {
                        MapScreen(
                            courses = courses,
                            settings = settings,
                            termLabel = selectedTerm.label,
                            pendingRoom = pendingMapRoom,
                            onConsumePendingRoom = { pendingMapRoom = null },
                            onNavStateChanged = { navState = it },
                            stopNavTrigger = stopNavTrigger,
                            openRouteTrigger = openRouteTrigger,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("chaoxing") { ChaoxingScreen(vm.solver, vm.learning, vm.questions) }
                    composable("notes") { NotesScreen(vm.schedule, onBack = { navController.popBackStack() }) }
                    composable("pickup") {
                        PickupScreen(
                            pickupController = vm.pickupController,
                            onBack = { navController.popBackStack() },
                            onOpenExpressGuide = { navController.navigate("pickup_guide") },
                            onNavigateToMap = { target ->
                                pendingMapRoom = target
                                navController.navigate("map") { launchSingleTop = true }
                            }
                        )
                    }
                    composable("pickup_guide") {
                        CampusExpressGuideScreen(
                            pickupController = vm.pickupController,
                            onNavigateToMap = { target ->
                                pendingMapRoom = target
                                navController.navigate("map") { launchSingleTop = true }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("reserve") {
                        ReserveScreen(
                            reserveController = vm.reserveController,
                            onBack = { navController.popBackStack() },
                            onOpenRecords = { navController.navigate("reserve_records") }
                        )
                    }
                    composable("reserve_records") {
                        ReserveRecordsScreen(
                            reserveController = vm.reserveController,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("onboarding") {
                        OnboardingScreen(
                            overview = vm.overview,
                            preferences = vm.preferences,
                            schedule = vm.schedule,
                            learning = vm.learning,
                            onOpenJiaowu = { navController.navigate("jiaowu") },
                            onOpenPickup = { navController.navigate("pickup") },
                            onOpenElectricity = { navController.navigate("electricity") },
                            onOpenShower = { navController.navigate("shower") },
                            onOpenWasher = { navController.navigate("washer") },
                            onOpenWater = { navController.navigate("water") },
                            onOpenWidgetStudio = { navController.navigate("widget_studio") },
                            onFinish = {
                                navController.popBackStack("onboarding", inclusive = true)
                            }
                        )
                    }
                    composable("profile") {
                        ProfileScreen(
                            preferences = vm.preferences,
                            schedule = vm.schedule,
                            results = vm.results,
                            onOpenJiaowu = { navController.navigate("jiaowu") },
                            onOpenWidgetStudio = { navController.navigate("widget_studio") },
                            onOpenOnboarding = { navController.navigate("onboarding") }
                        )
                    }
                    composable("jiaowu_portal") {
                        JiaowuScreen(vm.schedule, vm.academic, onBack = { navController.popBackStack() }, openPortal = true)
                    }
                    composable("jiaowu") { JiaowuScreen(vm.schedule, vm.academic, onBack = { navController.popBackStack() }) }
                    composable("grades") { GradesScreen(vm.results, vm.schedule, onBack = { navController.popBackStack() }) }
                    composable("grades_progress") {
                        GradesScreen(vm.results, vm.schedule, onBack = { navController.popBackStack() }, initialTab = 1)
                    }
                    composable("exams") {
                        ExamsScreen(
                            results = vm.results,
                            onLogin = { navController.navigate("jiaowu") },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("services") {
                        JwglServicesScreen(
                            onBack = { navController.popBackStack() },
                            onOpenExams = { navController.navigate("exams") },
                            onOpenProgress = { navController.navigate("grades_progress") },
                            onOpenSelection = { navController.navigate("course_selection") },
                            onOpenTextbook = { navController.navigate("textbook") }
                        )
                    }
                    composable("course_selection") {
                        CourseSelectionScreen(vm.enrolment, onBack = { navController.popBackStack() })
                    }
                    composable("textbook") {
                        TextbookScreen(vm.enrolment, onBack = { navController.popBackStack() })
                    }
                    composable("comprehensive") { ComprehensiveScreen(vm.results, onBack = { navController.popBackStack() }) }
                    composable("classroom") { ClassroomScreen(vm.classrooms, vm.schedule, onBack = { navController.popBackStack() }) }
                    composable("electricity") { ElectricityScreen(vm.electricity, onBack = { navController.popBackStack() }) }
                    composable("water") { WaterScreen(vm.water, onBack = { navController.popBackStack() }) }
                    composable("washer") { WasherScreen(vm.laundry, onBack = { navController.popBackStack() }) }
                    composable("shower") { ShowerScreen(vm.bathing, onBack = { navController.popBackStack() }) }
                    composable("charger") { ChargerScreen(vm.chargerController, onBack = { navController.popBackStack() }) }
                    composable("passcode") { PassCodeScreen(vm.passCode, onBack = { navController.popBackStack() }) }
                    composable("widget_studio") { WidgetStudioScreen(vm.preferences, onBack = { navController.popBackStack() }) }
                }
            }
        }

        if (showBottomBar) {
            LiquidBottomBar(
                tabs = tabs,
                currentRoute = currentDestination?.route,
                onSelect = { route ->
                    navController.navigate(route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // 顶部灵动岛实时导航胶囊：仅在离开地图页（浏览课表/校园/通知/我的）时显示，
        // 回到地图页自动隐去，彻底避免与地图顶栏或专注导航模式重叠打架。
        NavigationIslandPill(
            state = if (currentDestination?.route == "map") null else navState,
            onOpenRoute = {
                if (currentDestination?.route != "map") {
                    navController.navigate("map") { launchSingleTop = true }
                }
                openRouteTrigger++
            },
            onStop = {
                stopNavTrigger++
                navState = null
                NavNotificationHelper.cancel(context)
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = MjuSpacing.xs)
        )
    }
}
