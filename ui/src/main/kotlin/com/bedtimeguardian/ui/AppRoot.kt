package com.bedtimeguardian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.ui.addapps.AddManagedAppsScreen
import com.bedtimeguardian.ui.addapps.AddManagedAppsViewModel
import com.bedtimeguardian.ui.create.CreatePlanScreen
import com.bedtimeguardian.ui.create.CreatePlanViewModel
import com.bedtimeguardian.ui.health.HealthViewModel
import com.bedtimeguardian.ui.health.PermissionHealthScreen
import com.bedtimeguardian.ui.home.HomeScreen
import com.bedtimeguardian.ui.home.HomeViewModel
import com.bedtimeguardian.ui.onboarding.OnboardingScreen
import com.bedtimeguardian.ui.onboarding.OnboardingViewModel
import com.bedtimeguardian.ui.records.RecordsScreen
import com.bedtimeguardian.ui.records.RecordsViewModel
import com.bedtimeguardian.ui.settings.PrivacyScreen
import com.bedtimeguardian.ui.settings.SettingsScreen
import com.bedtimeguardian.ui.settings.SettingsViewModel
import com.bedtimeguardian.ui.theme.NightBackground
import kotlinx.coroutines.flow.first

@Composable
fun AppRoot() {
    var onboardingDone by remember { mutableStateOf<Boolean?>(null) }
    var showPrivacyFromGate by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onboardingDone = AppGraph.settingsRepository.settings.first().onboardingDone
    }

    when (onboardingDone) {
        null -> Box(modifier = Modifier.fillMaxSize().background(NightBackground))
        false -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                if (showPrivacyFromGate) {
                    PrivacyScreen(onBack = { showPrivacyFromGate = false })
                } else {
                    OnboardingRoute(
                        onComplete = { onboardingDone = true },
                        onOpenPrivacy = { showPrivacyFromGate = true },
                    )
                }
            }
        }
        true -> MainNavigation()
    }
}

@Composable
private fun MainNavigation() {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        composable(Routes.HOME) { HomeRoute(navController) }
        composable(Routes.CREATE) { CreateRoute(editing = false, navController = navController) }
        composable(Routes.EDIT) { CreateRoute(editing = true, navController = navController) }
        composable(Routes.HEALTH) { HealthRoute(navController) }
        composable(Routes.RECORDS) { RecordsRoute(navController) }
        composable(Routes.SETTINGS) { SettingsRoute(navController) }
        composable(Routes.PRIVACY) {
            PrivacyScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.ADD_APPS) { AddManagedAppsRoute(navController) }
        composable(Routes.ONBOARDING) {
            OnboardingRoute(
                onComplete = { navController.popBackStack() },
                onOpenPrivacy = { navController.navigate(Routes.PRIVACY) },
            )
        }
    }
}

@Composable
private fun HomeRoute(navController: NavHostController) {
    val viewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory())
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    HomeScreen(
        state = state,
        onCreatePlan = { navController.navigate(Routes.CREATE) },
        onEditPlan = { navController.navigate(Routes.EDIT) },
        onOpenHealth = { navController.navigate(Routes.HEALTH) },
        onOpenRecords = { navController.navigate(Routes.RECORDS) },
        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
        onRevokeCooling = viewModel::revokeCooling,
        onConfirmCooling = viewModel::confirmCooling,
        onDeletePlan = viewModel::deletePlan,
        onAddApps = { navController.navigate(Routes.ADD_APPS) },
    )
}

@Composable
private fun CreateRoute(editing: Boolean, navController: NavHostController) {
    val viewModel: CreatePlanViewModel = viewModel(
        key = if (editing) "edit-plan" else "create-plan",
        factory = CreatePlanViewModel.factory(editing),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    CreatePlanScreen(
        state = state,
        onClose = { navController.popBackStack() },
        onNext = viewModel::next,
        onBack = viewModel::back,
        onStartChange = viewModel::setStartMinute,
        onEndChange = viewModel::setEndMinute,
        onTemplate = viewModel::applyTemplate,
        onSearch = viewModel::setSearch,
        onToggleApp = viewModel::togglePackage,
        onRemindLead = viewModel::setRemindLead,
        onGrace = viewModel::setGrace,
        onAgreed = viewModel::setAgreed,
        onSave = viewModel::save,
        onCompleted = {
            navController.popBackStack(Routes.HOME, inclusive = false)
        },
        onQuickPlan = viewModel::applyQuickPlan,
        onRepeatChange = viewModel::setRepeatMode,
    )
}

@Composable
private fun HealthRoute(navController: NavHostController) {
    val runtime = GuardGraph.current
    val viewModel: HealthViewModel = viewModel(
        factory = HealthViewModel.factory(runtime.healthMonitor, runtime.capabilityChecker),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    PermissionHealthScreen(
        state = state,
        onRefresh = { viewModel.refresh(showMessage = true) },
        onOpenSettings = { item -> item.settingsIntent?.let { context.startActivity(it) } },
        onBack = { navController.popBackStack() },
        onMessageShown = viewModel::consumeMessage,
    )
}

@Composable
private fun RecordsRoute(navController: NavHostController) {
    val viewModel: RecordsViewModel = viewModel(factory = RecordsViewModel.factory())
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    RecordsScreen(
        state = state,
        onBack = { navController.popBackStack() },
        onCreatePlan = { navController.navigate(Routes.CREATE) },
    )
}

@Composable
private fun SettingsRoute(navController: NavHostController) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory())
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPlanState() }

    SettingsScreen(
        state = state,
        onBack = { navController.popBackStack() },
        onOpenHealth = { navController.navigate(Routes.HEALTH) },
        onOpenPrivacy = { navController.navigate(Routes.PRIVACY) },
        onReplayOnboarding = { navController.navigate(Routes.ONBOARDING) },
        onSetVibrate = viewModel::setVibrate,
        onSetNightMode = viewModel::setNightMode,
        onClearRecords = viewModel::clearRecords,
    )
}

@Composable
private fun AddManagedAppsRoute(navController: NavHostController) {
    val viewModel: AddManagedAppsViewModel = viewModel(factory = AddManagedAppsViewModel.factory())
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.completed) {
        if (state.completed) navController.popBackStack()
    }

    AddManagedAppsScreen(
        state = state,
        onBack = { navController.popBackStack() },
        onSearch = viewModel::setSearch,
        onToggle = viewModel::toggle,
        onSetWindow = viewModel::setWindow,
        onClearWindow = viewModel::clearWindow,
        onSave = viewModel::save,
    )
}

@Composable
private fun OnboardingRoute(
    onComplete: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    val viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.factory())
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    OnboardingScreen(
        state = state,
        onNext = viewModel::next,
        onSkipValues = viewModel::skipValues,
        onRefresh = viewModel::refreshPermissions,
        onOpenSettings = { item -> item.settingsIntent?.let { context.startActivity(it) } },
        onOpenAppSettings = { viewModel.appDetailsIntent()?.let { context.startActivity(it) } },
        onConfirmBackgroundSurvival = viewModel::confirmBackgroundSurvival,
        onComplete = viewModel::complete,
        onCompleted = onComplete,
        onOpenPrivacy = onOpenPrivacy,
    )
}

private object Routes {
    const val HOME = "home"
    const val CREATE = "create"
    const val EDIT = "edit"
    const val HEALTH = "health"
    const val RECORDS = "records"
    const val SETTINGS = "settings"
    const val PRIVACY = "privacy"
    const val ADD_APPS = "add-apps"
    const val ONBOARDING = "onboarding"
}
