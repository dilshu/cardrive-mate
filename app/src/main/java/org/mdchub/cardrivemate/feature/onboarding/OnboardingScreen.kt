package org.mdchub.cardrivemate.feature.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.mdchub.cardrivemate.BuildConfig
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import org.mdchub.cardrivemate.ui.theme.BrandColors

@Composable
fun OnboardingScreen(
    settings: AppSettings,
    onSelectRole: (DeviceRole) -> Unit,
    onCompleteOnboarding: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionCheckTick by remember { mutableIntStateOf(0) }
    var lastPermissionLaunchMs by remember { mutableLongStateOf(0L) }
    var requestingBackgroundLocation by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionCheckTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val elapsedMs = System.currentTimeMillis() - lastPermissionLaunchMs
        val bgSuppressed = requestingBackgroundLocation &&
            results[Manifest.permission.ACCESS_BACKGROUND_LOCATION] == false &&
            elapsedMs < 450L
        requestingBackgroundLocation = false
        if (bgSuppressed) {
            launchSafely(
                context,
                PermissionChecker.buildAppSettingsIntent(context),
                Intent(Settings.ACTION_SETTINGS)
            )
        }
        permissionCheckTick++
    }

    val requirements = remember(settings.role, settings.mockGpsEnabled, permissionCheckTick) {
        PermissionChecker.requirementsForRole(
            context = context,
            role = settings.role,
            mockGpsEnabled = settings.mockGpsEnabled
        )
    }

    val allRequiredGranted = remember(requirements) {
        requirements.isNotEmpty() && PermissionChecker.hasAllRequired(requirements)
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = BrandColors.Obsidian
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "CARDRIVE MATE",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        text = "Setup Device Role & Permissions",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Build flavor: ${BuildConfig.FLAVOR_LABEL}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RoleCard(
                        role = DeviceRole.HAND_PHONE,
                        icon = Icons.Rounded.Smartphone,
                        selected = settings.role == DeviceRole.HAND_PHONE,
                        onClick = { onSelectRole(DeviceRole.HAND_PHONE) },
                        modifier = Modifier.weight(1f)
                    )
                    RoleCard(
                        role = DeviceRole.CAR_DISPLAY,
                        icon = Icons.Rounded.DirectionsCar,
                        selected = settings.role == DeviceRole.CAR_DISPLAY,
                        onClick = { onSelectRole(DeviceRole.CAR_DISPLAY) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (settings.role == DeviceRole.HAND_PHONE && BuildConfig.MOCK_LOCATION_ENABLED) {
                item {
                    WarningBanner(
                        text = "You installed the mockGpsBridge APK. For your Honor X7 with banking apps, please install the bankingSafe APK instead.",
                        isError = true
                    )
                }
            } else if (settings.role == DeviceRole.CAR_DISPLAY && !BuildConfig.MOCK_LOCATION_ENABLED) {
                item {
                    WarningBanner(
                        text = "Running bankingSafe flavor. To feed Honor X7 GPS directly into Google Maps/Waze on ZmBIZI Z2, install the mockGpsBridge APK.",
                        isError = false
                    )
                }
            }

            if (settings.role != DeviceRole.UNSET) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "REQUIRED PERMISSIONS (${requirements.count { it.isGranted }}/${requirements.size})",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                items(requirements, key = { it.id }) { req ->
                    PermissionCard(
                        requirement = req,
                        onActionClick = {
                            handlePermissionAction(
                                context = context,
                                requirement = req,
                                onLaunchRuntime = { perms, isBgLocation ->
                                    requestingBackgroundLocation = isBgLocation
                                    lastPermissionLaunchMs = System.currentTimeMillis()
                                    runtimePermissionLauncher.launch(perms.toTypedArray())
                                }
                            )
                        }
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onCompleteOnboarding,
                        enabled = allRequiredGranted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandColors.Mint,
                            contentColor = BrandColors.Obsidian,
                            disabledContainerColor = BrandColors.SlateElevated,
                            disabledContentColor = BrandColors.TextMuted
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (allRequiredGranted) {
                                "Continue to ${settings.role.deviceHint} Setup"
                            } else {
                                "Grant Required Permissions Above"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun RoleCard(
    role: DeviceRole,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) BrandColors.SlateElevated else BrandColors.Slate
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) BrandColors.Mint else BrandColors.BorderSubtle
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = role.title,
                tint = if (selected) BrandColors.Mint else BrandColors.TextMuted,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = role.deviceHint,
                style = MaterialTheme.typography.labelMedium
            )
            Text(
                text = role.title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = role.subtitle,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun PermissionCard(
    requirement: PermissionRequirement,
    onActionClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
        border = BorderStroke(1.dp, BrandColors.BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (requirement.isGranted) {
                    Icons.Rounded.CheckCircle
                } else {
                    Icons.Rounded.RadioButtonUnchecked
                },
                contentDescription = null,
                tint = if (requirement.isGranted) BrandColors.Mint else BrandColors.Amber,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = requirement.title,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (!requirement.isRequired) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "OPTIONAL",
                            style = MaterialTheme.typography.labelMedium,
                            color = BrandColors.TextMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = requirement.description,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (!requirement.isGranted || requirement.actionType == PermissionActionType.HONOR_APP_LAUNCH_GUIDE) {
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onActionClick,
                    border = BorderStroke(1.dp, BrandColors.Mint),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (requirement.actionType == PermissionActionType.HONOR_APP_LAUNCH_GUIDE) {
                            "Open"
                        } else {
                            "Grant"
                        },
                        color = BrandColors.Mint
                    )
                }
            }
        }
    }
}

@Composable
private fun WarningBanner(text: String, isError: Boolean) {
    val accent = if (isError) BrandColors.CoralRed else BrandColors.Amber
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
        border = BorderStroke(1.dp, accent)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isError) Icons.Rounded.Security else Icons.Rounded.Warning,
                contentDescription = null,
                tint = accent
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = BrandColors.TextPrimary
            )
        }
    }
}

private fun handlePermissionAction(
    context: Context,
    requirement: PermissionRequirement,
    onLaunchRuntime: (permissions: List<String>, isBackgroundLocation: Boolean) -> Unit
) {
    when (requirement.actionType) {
        PermissionActionType.RUNTIME_PERMISSIONS -> {
            if (requirement.runtimePermissions.isNotEmpty()) {
                onLaunchRuntime(requirement.runtimePermissions, false)
            }
        }
        PermissionActionType.BACKGROUND_LOCATION_SETTINGS -> {
            if (!PermissionChecker.hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
                onLaunchRuntime(
                    listOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ),
                    false
                )
            } else {
                onLaunchRuntime(listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), true)
            }
        }
        PermissionActionType.BATTERY_OPTIMIZATION -> {
            launchSafely(
                context,
                PermissionChecker.buildBatteryOptimizationIntent(context),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            )
        }
        PermissionActionType.NOTIFICATION_LISTENER_SETTINGS -> {
            launchSafely(
                context,
                PermissionChecker.buildNotificationListenerIntent(),
                PermissionChecker.buildAppSettingsIntent(context)
            )
        }
        PermissionActionType.OVERLAY_SETTINGS -> {
            launchSafely(
                context,
                PermissionChecker.buildOverlaySettingsIntent(context),
                PermissionChecker.buildAppSettingsIntent(context)
            )
        }
        PermissionActionType.DEVELOPER_MOCK_LOCATION_SETTINGS -> {
            launchSafely(
                context,
                PermissionChecker.buildDeveloperSettingsIntent(),
                Intent(Settings.ACTION_SETTINGS)
            )
        }
        PermissionActionType.HONOR_APP_LAUNCH_GUIDE -> {
            launchFirstAvailable(
                context,
                PermissionChecker.buildHonorBatteryIntentCandidates()
            )
        }
    }
}

private fun launchFirstAvailable(context: Context, candidates: List<Intent>) {
    for (intent in candidates) {
        val launched = runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
        if (launched) return
    }
}

private fun launchSafely(context: Context, primary: Intent, fallback: Intent) {
    val startedPrimary = runCatching {
        primary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(primary)
    }.isSuccess
    if (!startedPrimary) {
        runCatching {
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        }
    }
}
