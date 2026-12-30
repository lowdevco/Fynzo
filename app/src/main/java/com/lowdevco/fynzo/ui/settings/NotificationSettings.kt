package com.lowdevco.fynzo.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lowdevco.fynzo.data.AlertType
import com.lowdevco.fynzo.ui.InsetDivider
import com.lowdevco.fynzo.ui.InsetGroup
import com.lowdevco.fynzo.ui.RemindersBlockedNotice
import com.lowdevco.fynzo.ui.SwitchRow
import com.lowdevco.fynzo.ui.rememberAskNotifications
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val AlertType.text get() = when (this) {
    AlertType.BILLS -> "Bills and dues" to "Bills, income, EMIs, card bills, lend & borrow"
    AlertType.SAVINGS -> "Savings" to "FD maturity, jar deadlines and targets reached"
    AlertType.BUDGETS -> "Budgets" to "At 80% used, and when you go over"
    AlertType.AUTO_ADD -> "Automatic entries" to "When Fynzo records an entry for you"
    AlertType.SYNC -> "Sync problems" to "When Google Drive sync stops working"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationSettings(vm: SettingsViewModel) {
    val on by vm.alertsOn.collectAsStateWithLifecycle()
    val minute by vm.reminderMinute.collectAsStateWithLifecycle()
    val ask = rememberAskNotifications()
    var picking by remember { mutableStateOf(false) }
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val small = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    RemindersBlockedNotice()
    InsetGroup("Notifications") {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Change time") { picking = true }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Daily reminder time", style = MaterialTheme.typography.titleSmall)
                Text("For bills, dues, FDs and jar deadlines", style = small, color = muted)
            }
            Text(
                LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a")),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            )
        }
        AlertType.entries.forEach { type ->
            val (title, detail) = type.text
            InsetDivider()
            SwitchRow(title, detail, type in on) { vm.setAlert(type, it); if (it) ask() }
        }
    }

    if (picking) {
        val state = rememberTimePickerState(minute / 60, minute % 60, is24Hour)
        TimePickerDialog(
            onDismissRequest = { picking = false },
            title = { Text("Daily reminder time") },
            confirmButton = { TextButton(onClick = { vm.setReminderMinute(state.hour * 60 + state.minute); picking = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { TimePicker(state) }
    }
}
