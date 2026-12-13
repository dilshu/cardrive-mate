package org.mdchub.cardrivemate.feature.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.mdchub.cardrivemate.BuildConfig
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import org.mdchub.cardrivemate.data.preferences.PreferredNavApp
import org.mdchub.cardrivemate.ui.theme.BrandColors

@Composable
fun Phase1ReadyScreen(
    settings: AppSettings,
    onNavAppSelected: (PreferredNavApp) -> Unit,
    onToggleGsmCalls: (Boolean) -> Unit,
    onToggleWhatsappCalls: (Boolean) -> Unit,
    onToggleMockGps: (Boolean) -> Unit,
    onReopenWizard: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CARDRIVE MATE • PHASE 1 READY",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "${settings.role.deviceHint} — ${settings.role.title}",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = BuildConfig.FLAVOR_LABEL,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    OutlinedButton(
                        onClick = onReopenWizard,
                        border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = "Setup Wizard",
                            tint = BrandColors.Mint
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Wizard", color = BrandColors.TextPrimary)
                    }
                }
            }

            if (settings.role == DeviceRole.CAR_DISPLAY) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
                        border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.GpsFixed,
                                    contentDescription = null,
                                    tint = BrandColors.Mint
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Car Navigation Preferences",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "Select which navigation app auto-launches on ZmBIZI Z2 when Honor X7 shares a location:",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PreferredNavApp.entries.forEach { navApp ->
                                    FilterChip(
                                        selected = settings.preferredNavApp == navApp,
                                        onClick = { onNavAppSelected(navApp) },
                                        label = { Text(navApp.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = BrandColors.Mint,
                                            selectedLabelColor = BrandColors.Obsidian
                                        )
                                    )
                                }
                            }
                            if (BuildConfig.MOCK_LOCATION_ENABLED) {
                                ToggleRow(
                                    title = "Mock GPS Bridge (Google Maps / Waze)",
                                    subtitle = "Injects fused Honor X7 + Z2 GPS into system location provider",
                                    checked = settings.mockGpsEnabled,
                                    onCheckedChange = onToggleMockGps
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
                    border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.PhoneInTalk,
                                contentDescription = null,
                                tint = BrandColors.Mint
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Incoming Call Mirroring (GSM + WhatsApp)",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        ToggleRow(
                            title = "GSM SIM Calls",
                            subtitle = "Show caller name & number on ZmBIZI Z2",
                            checked = settings.mirrorGsmCalls,
                            onCheckedChange = onToggleGsmCalls
                        )
                        ToggleRow(
                            title = "WhatsApp / Business Calls",
                            subtitle = "Mirror WhatsApp voice & video incoming caller name",
                            checked = settings.mirrorWhatsappCalls,
                            onCheckedChange = onToggleWhatsappCalls
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BrandColors.SlateElevated),
                    border = BorderStroke(1.dp, BrandColors.Mint)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "NEXT MILESTONE: PHASE 2",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Wi-Fi Hotspot WebSocket + Bluetooth SPP Bridge",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Device role & permissions are configured. Phase 2 connects Honor X7 and ZmBIZI Z2 wirelessly without cables.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BrandColors.Obsidian,
                checkedTrackColor = BrandColors.Mint
            )
        )
    }
}
