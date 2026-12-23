package com.pulsarnav.buddy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ObsidianBg = Color(0xFF0D0E12)
private val CardSurface = Color(0xFF16181F)
private val CardBorder = Color(0xFF222530)
private val WineRed = Color(0xFFE52030)
private val EmeraldEco = Color(0xFF10B981)
private val AmberWarn = Color(0xFFF59E0B)
private val MutedText = Color(0xFF9CA3AF)

/**
 * Drop-in Jetpack Compose screen matching PulsarNav's Obsidian Dark design system.
 * Lets you configure TFT Buddy pop-ups, test animations while parked, and inspect ride stats.
 */
@Composable
fun BuddyStatsScreen() {
    val engine = BuddyIntegrationBridge.engine()
    val recorder = BuddyIntegrationBridge.recorder()

    val buddyState by (engine?.state?.collectAsState() ?: remember { mutableStateOf(BuddyDisplayState()) })
    val activeRide by (recorder?.activeSession?.collectAsState() ?: remember { mutableStateOf(null) })
    val history by (recorder?.history?.collectAsState() ?: remember { mutableStateOf(emptyList()) })

    var buddyEnabled by remember { mutableStateOf(engine?.enabled ?: true) }
    var darkDashMode by remember { mutableStateOf(BuddyIntegrationBridge.standaloneDarkMode) }
    var preset by remember { mutableStateOf(engine?.sensitivity ?: SensitivityPreset.BALANCED) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "TFT Ride Buddy & Stats",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Event pop-up overlay for N250 SS 800×480 TFT",
                color = MutedText,
                fontSize = 13.sp
            )
        }

        // Buddy controls card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardSurface, RoundedCornerShape(16.dp))
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Event Pop-Up Buddy", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Pops over map on hard pull / smooth eco", color = MutedText, fontSize = 12.sp)
                    }
                    Switch(
                        checked = buddyEnabled,
                        onCheckedChange = {
                            buddyEnabled = it
                            engine?.enabled = it
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Dark-Dash Mode (No Map)", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Pure black canvas when not navigating", color = MutedText, fontSize = 12.sp)
                    }
                    Switch(
                        checked = darkDashMode,
                        onCheckedChange = {
                            darkDashMode = it
                            BuddyIntegrationBridge.standaloneDarkMode = it
                        }
                    )
                }

                // Sensitivity selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SensitivityPreset.values().forEach { itemPreset ->
                        val selected = preset == itemPreset
                        Button(
                            onClick = {
                                preset = itemPreset
                                engine?.sensitivity = itemPreset
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selected) WineRed else Color(0xFF232634)
                            )
                        ) {
                            Text(itemPreset.name, fontSize = 11.sp)
                        }
                    }
                }

                // Parked TFT test buttons
                Text("Test Animations on TFT (Parked)", color = MutedText, fontSize = 12.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { BuddyIntegrationBridge.triggerTestMood(BuddyMood.ANGRY) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = WineRed)
                    ) { Text("Angry", fontSize = 12.sp) }

                    Button(
                        onClick = { BuddyIntegrationBridge.triggerTestMood(BuddyMood.CALM_ECO) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldEco)
                    ) { Text("Calm Eco", fontSize = 12.sp) }

                    Button(
                        onClick = { BuddyIntegrationBridge.triggerTestMood(BuddyMood.BRACING) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AmberWarn)
                    ) { Text("Brake", fontSize = 12.sp) }
                }
            }
        }

        // Live ride card
        item {
            val s = activeRide
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardSurface, RoundedCornerShape(16.dp))
                    .border(1.dp, CardBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (s != null) "LIVE RIDE TELEMETRY" else "LAST / IDLE TELEMETRY",
                    color = MutedText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatTile("Distance", String.format("%.2f km", s?.distanceKm ?: 0f))
                    StatTile("Top Speed", String.format("%.0f km/h", s?.topSpeedKmh ?: buddyState.currentSpeedKmh))
                    StatTile("Eco Score", "${s?.ecoPercent ?: 0}%")
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatTile("0–60 km/h", s?.bestZeroTo60Sec?.let { String.format("%.2fs", it) } ?: "--")
                    StatTile("Peak G", String.format("%.2f G", s?.peakAccelG ?: 0f))
                    StatTile("Max Lean", String.format("%.0f°", maxOf(s?.maxLeftLeanDeg ?: 0f, s?.maxRightLeanDeg ?: 0f)))
                }
            }
        }

        // Ride history
        if (history.isNotEmpty()) {
            item {
                Text("Recent Rides", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
            items(history.take(10)) { ride ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CardSurface, RoundedCornerShape(12.dp))
                        .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            String.format("%.1f km • Top %.0f km/h", ride.distanceKm, ride.topSpeedKmh),
                            color = Color.White,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Eco ${ride.ecoPercent}% • Angry x${ride.angryCount} • Est ${String.format("%.2fL", ride.estimatedFuelLiters)}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                    }
                    ride.bestZeroTo60Sec?.let {
                        Text(String.format("0-60: %.1fs", it), color = WineRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, color = MutedText, fontSize = 11.sp)
        Spacer(modifier = Modifier.height(2.dp))
        Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
