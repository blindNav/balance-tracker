package app.balancetracker.ui.settings

import androidx.core.net.toUri
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.ui.UpdateViewModel
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.update.ReleaseInfo
import app.balancetracker.update.UpdateChecker
import app.balancetracker.update.UpdateResult

/** Opens a link in the browser (the browser downloads the APK; this app never installs anything). */
fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser found", Toast.LENGTH_LONG).show()
    }
}

/** Settings card: installed version, "Check for updates", auto-check switch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateSection() {
    val vm = appViewModel { UpdateViewModel(it) }
    val result by vm.result.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()
    val auto by vm.autoCheck.collectAsStateWithLifecycle()
    val context = LocalContext.current

    SectionCard("App updates") {
        Text("Installed version: ${vm.installedVersion}")
        Button(enabled = !checking, onClick = vm::checkNow) { Text("Check for updates") }
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        when (val r = result) {
            null -> Unit
            is UpdateResult.Available -> ReleaseDetails(r.release, context)
            is UpdateResult.UpToDate -> Text("✅ Up to date (latest is ${r.latest}).")
            UpdateResult.NoReleases -> Text("No releases published yet.")
            is UpdateResult.Failed -> Text("Could not check: ${r.reason}", color = MaterialTheme.colorScheme.error)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Check automatically")
                Text(
                    "Once a day when the app opens. Sends one request to GitHub with no data of yours.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = auto, onCheckedChange = vm::setAutoCheck)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { openUrl(context, UpdateChecker.RELEASES_PAGE) }) { Text("All releases") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseDetails(release: ReleaseInfo, context: Context) {
    var showNotes by rememberSaveable { mutableStateOf(false) }
    Text("New version ${release.version} is available.", color = MaterialTheme.colorScheme.primary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { openUrl(context, release.apkUrl ?: release.pageUrl) }) { Text("Download APK") }
        if (release.notes.isNotBlank()) {
            OutlinedButton(onClick = { showNotes = !showNotes }) { Text(if (showNotes) "Hide changes" else "What's new") }
        }
    }
    if (showNotes) Text(release.notes.take(2_000), style = MaterialTheme.typography.bodySmall)
    Text(
        "Open the downloaded file to install it over this app. Your data is kept — do not uninstall first.",
        style = MaterialTheme.typography.bodySmall,
    )
}

/** Small banner for Home when a newer version was found. */
@Composable
fun UpdateBanner() {
    val vm = appViewModel { UpdateViewModel(it) }
    val result by vm.result.collectAsStateWithLifecycle()
    var dismissed by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val r = result as? UpdateResult.Available ?: return
    if (dismissed == r.release.version) return
    SectionCard("Update available", container = MaterialTheme.colorScheme.secondaryContainer) {
        Text("Version ${r.release.version} is ready (you have ${vm.installedVersion}).")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openUrl(context, r.release.apkUrl ?: r.release.pageUrl) }) { Text("Download") }
            TextButton(onClick = { dismissed = r.release.version }) { Text("Later") }
        }
    }
}
