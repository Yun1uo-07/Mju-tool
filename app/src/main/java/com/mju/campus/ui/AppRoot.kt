package com.mju.campus.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.mju.campus.ui.chaoxing.ChaoxingScreen
import com.mju.campus.ui.classroom.ClassroomScreen
import com.mju.campus.ui.comprehensive.ComprehensiveScreen
import com.mju.campus.ui.electricity.ElectricityScreen
import com.mju.campus.ui.exams.ExamsScreen
import com.mju.campus.ui.grades.GradesScreen
import com.mju.campus.ui.jiaowu.JiaowuScreen
import com.mju.campus.ui.notes.NotesScreen
import com.mju.campus.ui.profile.ProfileScreen
import com.mju.campus.ui.schedule.ScheduleScreen
import com.mju.campus.ui.services.CourseSelectionScreen
import com.mju.campus.ui.services.JwglServicesScreen
import com.mju.campus.ui.services.TextbookScreen
import com.mju.campus.ui.map.MapScreen
import com.mju.campus.ui.map.NavLiveState
import com.mju.campus.ui.map.NavNotificationHelper
import com.mju.campus.ui.map.NavigationIslandPill
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidBottomBar
import com.mju.campus.ui.theme.LiquidTab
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
            vm.autoSyncIfStale()
        }
    }

    val tabs = listOf(
        LiquidTab("schedule", "课表", Icons.Filled.DateRange),
        LiquidTab("map", "地图", Icons.Filled.Place),
        LiquidTab("chaoxing", "通知", Icons.Filled.Notifications),
        LiquidTab("notes", "笔记", Icons.Filled.Edit),
        LiquidTab("profile", "我的", Icons.Filled.Person)
    )
    val courses by vm.courses.collectAsState()
    val settings by vm.settings.collectAsState()
    val selectedTerm by vm.selectedTerm.collectAsState()
    var pendingMapRoom by remember { mutableStateOf<String?>(null) }
    var navState by remember { mutableStateOf<NavLiveState?>(null) }
    var stopNavTrigger by remember { mutableIntStateOf(0) }
    var openRouteTrigger by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val mainTabs = remember { setOf("schedule", "map", "chaoxing", "notes", "profile") }
    val showBottomBar = currentDestination?.route in mainTabs

    LiquidBackground(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = if (showBottomBar) WindowInsets(0, 0, 0, 0) else WindowInsets.navigationBars,
            bottomBar = {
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
                        }
                    )
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                NavHost(
                    navController = navController,
                    startDestination = "schedule",
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = {
                        val isTabSwitch = initialState.destination.route in mainTabs &&
                            targetState.destination.route in mainTabs
                        if (isTabSwitch) {
                            fadeIn(tween(130, easing = FastOutSlowInEasing))
                        } else {
                            fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                                slideInHorizontally(
                                    animationSpec = tween(210, easing = FastOutSlowInEasing),
                                    initialOffsetX = { it / 16 }
                                )
                        }
                    },
                    exitTransition = {
                        val isTabSwitch = initialState.destination.route in mainTabs &&
                            targetState.destination.route in mainTabs
                        if (isTabSwitch) {
                            fadeOut(tween(100))
                        } else {
                            fadeOut(tween(140))
                        }
                    },
                    popEnterTransition = {
                        val isTabSwitch = initialState.destination.route in mainTabs &&
                            targetState.destination.route in mainTabs
                        if (isTabSwitch) {
                            fadeIn(tween(130))
                        } else {
                            fadeIn(tween(170)) +
                                slideInHorizontally(
                                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                                    initialOffsetX = { -it / 18 }
                                )
                        }
                    },
                    popExitTransition = {
                        val isTabSwitch = initialState.destination.route in mainTabs &&
                            targetState.destination.route in mainTabs
                        if (isTabSwitch) {
                            fadeOut(tween(100))
                        } else {
                            fadeOut(tween(140)) +
                                slideOutHorizontally(
                                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                                    targetOffsetX = { it / 16 }
                                )
                        }
                    }
                ) {
                    composable("schedule") {
                        ScheduleScreen(
                            vm = vm,
                            openTodayTrigger = openTodayTrigger,
                            onNavigateToRoom = { room ->
                                pendingMapRoom = room
                                navController.navigate("map") {
                                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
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
                            openRouteTrigger = openRouteTrigger
                        )
                    }
                    composable("chaoxing") { ChaoxingScreen(vm) }
                    composable("notes") { NotesScreen(vm) }
                    composable("profile") {
                        ProfileScreen(
                            vm,
                            onOpenJiaowu = { navController.navigate("jiaowu") },
                            onOpenGrades = { navController.navigate("grades") },
                            onOpenExams = { navController.navigate("exams") },
                            onOpenServices = { navController.navigate("services") },
                            onOpenComprehensive = { navController.navigate("comprehensive") },
                            onOpenClassroom = { navController.navigate("classroom") },
                            onOpenElectricity = { navController.navigate("electricity") },
                            onOpenWater = { navController.navigate("water") },
                            onOpenWasher = { navController.navigate("washer") },
                            onOpenShower = { navController.navigate("shower") },
                            onOpenWidgetStudio = { navController.navigate("widget_studio") }
                        )
                    }
                    composable("jiaowu") { JiaowuScreen(vm, onBack = { navController.popBackStack() }) }
                    composable("grades") { GradesScreen(vm, onBack = { navController.popBackStack() }) }
                    composable("grades_progress") {
                        GradesScreen(vm, onBack = { navController.popBackStack() }, initialTab = 1)
                    }
                    composable("exams") { ExamsScreen(vm, onBack = { navController.popBackStack() }) }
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
                        CourseSelectionScreen(vm, onBack = { navController.popBackStack() })
                    }
                    composable("textbook") {
                        TextbookScreen(vm, onBack = { navController.popBackStack() })
                    }
                    composable("comprehensive") { ComprehensiveScreen(vm, onBack = { navController.popBackStack() }) }
                    composable("classroom") { ClassroomScreen(vm, onBack = { navController.popBackStack() }) }
                    composable("electricity") { ElectricityScreen(vm, onBack = { navController.popBackStack() }) }
                    composable("water") { WaterScreen(vm = vm, onBack = { navController.popBackStack() }) }
                    composable("washer") { WasherScreen(vm = vm, onBack = { navController.popBackStack() }) }
                    composable("shower") { ShowerScreen(vm = vm, onBack = { navController.popBackStack() }) }
                    composable("widget_studio") { WidgetStudioScreen(vm, onBack = { navController.popBackStack() }) }
                }
            }
        }

        // 顶部灵动岛实时导航胶囊（与系统状态栏区域对齐，支持全局查看剩余距离与一键结束导航）
        NavigationIslandPill(
            state = navState,
            onOpenRoute = {
                if (currentDestination?.route != "map") {
                    navController.navigate("map") {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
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
                .padding(top = 4.dp)
        )
    }
}
