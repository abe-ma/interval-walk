package com.masaki.intervalwalk

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.masaki.intervalwalk.ui.theme.IntervalWalkTheme

class MainActivity : ComponentActivity() {

    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

        setContent {
            IntervalWalkTheme {
                Surface {
                    IntervalWalkScreen(
                        initialNormalMinutes = prefs.getInt(KEY_NORMAL_MINUTES, 3),
                        initialFastMinutes = prefs.getInt(KEY_FAST_MINUTES, 3),
                        initialTotalEnabled = prefs.getBoolean(KEY_TOTAL_ENABLED, false),
                        initialTotalMinutes = prefs.getInt(KEY_TOTAL_MINUTES, 30),
                        onSavePrefs = { normal, fast, totalEnabled, totalMinutes ->
                            prefs.edit()
                                .putInt(KEY_NORMAL_MINUTES, normal)
                                .putInt(KEY_FAST_MINUTES, fast)
                                .putBoolean(KEY_TOTAL_ENABLED, totalEnabled)
                                .putInt(KEY_TOTAL_MINUTES, totalMinutes)
                                .apply()
                        },
                        onStart = { normal, fast, total -> startWorkout(normal, fast, total) },
                        onStop = { stopWorkout() },
                    )
                }
            }
        }
    }

    private fun startWorkout(normalMinutes: Int, fastMinutes: Int, totalMinutes: Int?) {
        val intent = Intent(this, IntervalWalkForegroundService::class.java).apply {
            action = IntervalWalkForegroundService.ACTION_START
            putExtra(IntervalWalkForegroundService.EXTRA_NORMAL_MINUTES, normalMinutes)
            putExtra(IntervalWalkForegroundService.EXTRA_FAST_MINUTES, fastMinutes)
            if (totalMinutes != null) {
                putExtra(IntervalWalkForegroundService.EXTRA_TOTAL_MINUTES, totalMinutes)
            }
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopWorkout() {
        val intent = Intent(this, IntervalWalkForegroundService::class.java).apply {
            action = IntervalWalkForegroundService.ACTION_STOP
        }
        startService(intent)
    }

    companion object {
        private const val PREFS_NAME = "interval_walk_prefs"
        private const val KEY_NORMAL_MINUTES = "normal_minutes"
        private const val KEY_FAST_MINUTES = "fast_minutes"
        private const val KEY_TOTAL_ENABLED = "total_enabled"
        private const val KEY_TOTAL_MINUTES = "total_minutes"
    }
}

@Composable
private fun IntervalWalkScreen(
    initialNormalMinutes: Int,
    initialFastMinutes: Int,
    initialTotalEnabled: Boolean,
    initialTotalMinutes: Int,
    onSavePrefs: (normal: Int, fast: Int, totalEnabled: Boolean, totalMinutes: Int) -> Unit,
    onStart: (normal: Int, fast: Int, totalMinutes: Int?) -> Unit,
    onStop: () -> Unit,
) {
    var normalMinutes by remember { mutableIntStateOf(initialNormalMinutes) }
    var fastMinutes by remember { mutableIntStateOf(initialFastMinutes) }
    var totalEnabled by remember { mutableStateOf(initialTotalEnabled) }
    var totalMinutes by remember { mutableIntStateOf(initialTotalMinutes) }

    fun save() = onSavePrefs(normalMinutes, fastMinutes, totalEnabled, totalMinutes)

    val running by IntervalWalkState.running.collectAsStateWithLifecycle()
    val isRunning = running != null

    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no-op: the service runs either way, this only affects notification visibility */ }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text(
            text = "インターバル速歩",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
        )

        running?.let { RunningDisplay(it) }

        MinutesStepper(
            label = "普通歩き",
            minutes = normalMinutes,
            enabled = !isRunning,
            onChange = {
                normalMinutes = it
                save()
            },
        )
        MinutesStepper(
            label = "早歩き",
            minutes = fastMinutes,
            enabled = !isRunning,
            onChange = {
                fastMinutes = it
                save()
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "合計時間で自動終了", fontSize = 18.sp)
            Switch(
                checked = totalEnabled,
                enabled = !isRunning,
                onCheckedChange = {
                    totalEnabled = it
                    save()
                },
            )
        }
        if (totalEnabled) {
            MinutesStepper(
                label = "合計時間",
                minutes = totalMinutes,
                enabled = !isRunning,
                step = 5,
                onChange = {
                    totalMinutes = it
                    save()
                },
            )
        }

        Button(
            onClick = {
                if (isRunning) {
                    onStop()
                } else {
                    val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                    if (!hasPermission) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    onStart(normalMinutes, fastMinutes, totalMinutes.takeIf { totalEnabled })
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        ) {
            Text(if (isRunning) "停止" else "開始", fontSize = 18.sp)
        }
    }
}

@Composable
private fun RunningDisplay(state: RunningState) {
    val phaseLabel = if (state.phase == WalkPhase.FAST) "早歩き" else "普通歩き"

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = phaseLabel,
            fontSize = 40.sp,
            fontWeight = FontWeight.Bold,
            color = if (state.phase == WalkPhase.FAST) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
        )
        Text(text = "残り ${formatMmSs(state.remainingMillisInPhase)}", fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))
        Text(text = "経過 ${formatMmSs(state.elapsedMillisTotal)}", fontSize = 14.sp)
        val total = state.totalDurationMillis
        if (total != null) {
            val remainingTotal = (total - state.elapsedMillisTotal).coerceAtLeast(0)
            Text(text = "全体残り ${formatMmSs(remainingTotal)}", fontSize = 14.sp)
        }
    }
}

@Composable
private fun MinutesStepper(
    label: String,
    minutes: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
    step: Int = 1,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, fontSize = 18.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { onChange((minutes - step).coerceAtLeast(step)) },
                enabled = enabled && minutes > step,
            ) {
                Text("-")
            }
            Text(
                text = "$minutes 分",
                fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            OutlinedButton(onClick = { onChange(minutes + step) }, enabled = enabled) {
                Text("+")
            }
        }
    }
}

private fun formatMmSs(millis: Long): String {
    val totalSeconds = millis / 1000
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return "%d:%02d".format(m, s)
}
