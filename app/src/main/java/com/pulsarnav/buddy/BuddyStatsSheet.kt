package com.pulsarnav.buddy

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.Locale

/**
 * Native Material BottomSheet UI for configuring the N250 SS TFT Event Pop-Up Buddy,
 * triggering parked test animations, and viewing recorded ride telemetry stats.
 *
 * Uses only AppCompat + Material Components (matching PulsarNav's ViewBinding stack).
 */
object BuddyStatsSheet {

    private val obsidianBg = Color.parseColor("#0D0E12")
    private val cardSurface = Color.parseColor("#16181F")
    private val cardBorder = Color.parseColor("#222530")
    private val wineRed = Color.parseColor("#E52030")
    private val emeraldEco = Color.parseColor("#10B981")
    private val amberWarn = Color.parseColor("#F59E0B")
    private val mutedText = Color.parseColor("#9CA3AF")

    fun show(context: Context) {
        BuddyIntegrationBridge.init(context)
        val engine = BuddyIntegrationBridge.engine()
        val recorder = BuddyIntegrationBridge.recorder()

        val dialog = BottomSheetDialog(context)
        val dp = context.resources.displayMetrics.density
        fun Int.dp(): Int = (this * dp).toInt()

        val scroll = ScrollView(context).apply {
            setBackgroundColor(obsidianBg)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 18.dp(), 18.dp(), 28.dp())
        }
        scroll.addView(root)

        // Header
        root.addView(TextView(context).apply {
            text = "TFT Ride Buddy & Stats"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(context).apply {
            text = "Event pop-up overlay for N250 SS 800×480 TFT"
            setTextColor(mutedText)
            textSize = 12f
            setPadding(0, 2.dp(), 0, 14.dp())
        })

        // Controls Card
        val controlsCard = makeCard(context, dp)
        root.addView(controlsCard)

        val switchEnabled = MaterialSwitch(context).apply {
            text = "Enable TFT Ride Buddy"
            setTextColor(Color.WHITE)
            isChecked = engine?.enabled ?: true
            setOnCheckedChangeListener { _, checked -> engine?.enabled = checked }
        }
        controlsCard.addView(switchEnabled)

        val switchAlwaysOn = MaterialSwitch(context).apply {
            text = "Always-On Buddy (Blinking Idle Mode)"
            setTextColor(Color.WHITE)
            isChecked = engine?.alwaysOn ?: true
            setOnCheckedChangeListener { _, checked -> engine?.alwaysOn = checked }
        }
        controlsCard.addView(switchAlwaysOn)

        val switchDark = MaterialSwitch(context).apply {
            text = "Dark-Dash Mode (Pure Black Canvas)"
            setTextColor(Color.WHITE)
            isChecked = BuddyIntegrationBridge.standaloneDarkMode
            setOnCheckedChangeListener { _, checked ->
                BuddyIntegrationBridge.standaloneDarkMode = checked
            }
        }
        controlsCard.addView(switchDark)

        // Sensitivity row
        controlsCard.addView(TextView(context).apply {
            text = "SENSITIVITY PRESET"
            setTextColor(mutedText)
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 10.dp(), 0, 6.dp())
        })
        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val presetButtons = mutableMapOf<SensitivityPreset, MaterialButton>()
        fun refreshPresetColors(selected: SensitivityPreset) {
            presetButtons.forEach { (p, btn) ->
                btn.setBackgroundColor(if (p == selected) wineRed else Color.parseColor("#232634"))
            }
        }
        val currentPreset = engine?.sensitivity ?: SensitivityPreset.BALANCED
        SensitivityPreset.values().forEachIndexed { idx, preset ->
            val btn = MaterialButton(context).apply {
                text = preset.name
                textSize = 11f
                setTextColor(Color.WHITE)
                cornerRadius = 10.dp()
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = 6.dp()
                }
                setOnClickListener {
                    engine?.sensitivity = preset
                    refreshPresetColors(preset)
                }
            }
            presetButtons[preset] = btn
            presetRow.addView(btn)
        }
        refreshPresetColors(currentPreset)
        controlsCard.addView(presetRow)

        // Parked TFT Test Buttons
        controlsCard.addView(TextView(context).apply {
            text = "TEST POP-UP ON TFT (WHILE PARKED)"
            setTextColor(mutedText)
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 12.dp(), 0, 6.dp())
        })
        val testRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun addTestButton(label: String, bg: Int, mood: BuddyMood, first: Boolean) {
            val btn = MaterialButton(context).apply {
                text = label
                textSize = 11f
                setTextColor(Color.WHITE)
                setBackgroundColor(bg)
                cornerRadius = 10.dp()
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (!first) marginStart = 6.dp()
                }
                setOnClickListener {
                    BuddyIntegrationBridge.triggerTestMood(mood)
                    Toast.makeText(context, "Triggered $label on TFT (5s)", Toast.LENGTH_SHORT).show()
                }
            }
            testRow.addView(btn)
        }
        addTestButton("Angry", wineRed, BuddyMood.ANGRY, true)
        addTestButton("Calm Eco", emeraldEco, BuddyMood.CALM_ECO, false)
        addTestButton("Brake", amberWarn, BuddyMood.BRACING, false)
        controlsCard.addView(testRow)

        // Live / Last Ride Telemetry Card
        val active = recorder?.activeSession?.value
        val statsCard = makeCard(context, dp).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = 12.dp()
        }
        root.addView(statsCard)

        statsCard.addView(TextView(context).apply {
            text = if (active != null) "LIVE RIDE TELEMETRY" else "CURRENT / IDLE TELEMETRY"
            setTextColor(mutedText)
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, 8.dp())
        })

        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(makeStatCol(context, "Distance", String.format(Locale.US, "%.2f km", active?.distanceKm ?: 0f)))
        row1.addView(makeStatCol(context, "Top Speed", String.format(Locale.US, "%.0f km/h", active?.topSpeedKmh ?: 0f)))
        row1.addView(makeStatCol(context, "Eco Score", "${active?.ecoPercent ?: 0}%"))
        statsCard.addView(row1)

        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10.dp(), 0, 0)
        }
        val zero60 = active?.bestZeroTo60Sec?.let { String.format(Locale.US, "%.2fs", it) } ?: "--"
        val peakG = String.format(Locale.US, "%.2f G", active?.peakAccelG ?: 0f)
        val maxLean = String.format(Locale.US, "%.0f°", maxOf(active?.maxLeftLeanDeg ?: 0f, active?.maxRightLeanDeg ?: 0f))
        row2.addView(makeStatCol(context, "0–60 km/h", zero60))
        row2.addView(makeStatCol(context, "Peak Accel", peakG))
        row2.addView(makeStatCol(context, "Max Lean", maxLean))
        statsCard.addView(row2)

        // Recent Rides History
        val history = recorder?.history?.value.orEmpty()
        if (history.isNotEmpty()) {
            root.addView(TextView(context).apply {
                text = "RECENT RIDES"
                setTextColor(mutedText)
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, 14.dp(), 0, 6.dp())
            })
            history.take(8).forEach { ride ->
                val itemCard = makeCard(context, dp).apply {
                    (layoutParams as LinearLayout.LayoutParams).topMargin = 6.dp()
                }
                itemCard.addView(TextView(context).apply {
                    text = String.format(
                        Locale.US,
                        "%.1f km  •  Top %.0f km/h  •  Eco %d%%",
                        ride.distanceKm,
                        ride.topSpeedKmh,
                        ride.ecoPercent
                    )
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                })
                val splitTxt = ride.bestZeroTo60Sec?.let { String.format(Locale.US, "0–60: %.1fs  •  ", it) } ?: ""
                itemCard.addView(TextView(context).apply {
                    text = String.format(
                        Locale.US,
                        "%sAngry ×%d  •  Peak %.2fG  •  Est %.2fL",
                        splitTxt,
                        ride.angryCount,
                        ride.peakAccelG,
                        ride.estimatedFuelLiters
                    )
                    setTextColor(mutedText)
                    textSize = 12f
                })
                root.addView(itemCard)
            }
        }

        dialog.setContentView(scroll)
        dialog.show()
    }

    private fun makeCard(context: Context, dp: Float): LinearLayout {
        val bg = GradientDrawable().apply {
            setColor(cardSurface)
            cornerRadius = 16f * dp
            setStroke((1f * dp).toInt(), cardBorder)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            val pad = (14f * dp).toInt()
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun makeStatCol(context: Context, label: String, value: String): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = label
                setTextColor(mutedText)
                textSize = 11f
            })
            addView(TextView(context).apply {
                text = value
                setTextColor(Color.WHITE)
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
            })
        }
    }
}
