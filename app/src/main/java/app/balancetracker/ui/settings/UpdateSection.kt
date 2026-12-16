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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.balancetracker.R
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard
import app.balancetracker.ui.components.SwitchRow
import app.balancetracker.update.ReleaseInfo
import app.balancetracker.update.UpdateChecker
import app.balancetracker.update.UpdateResult

/** Opens a link in the browser (the browser downloads the APK; this app never installs anything). */
fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.update_no_browser), Toast.LENGTH_LONG).show()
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

    SectionCard(stringResource(R.string.update_title)) {
        Text(stringResource(R.string.update_installed_version, vm.installedVersion))
        Button(enabled = !checking, onClick = vm::checkNow) { Text(stringResource(R.string.update_check_now)) }
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        when (val r = result) {
            null -> Unit
            is UpdateResult.Available -> ReleaseDetails(r.release, context)
            is UpdateResult.UpToDate -> Text(stringResource(R.string.update_up_to_date, r.latest))
            UpdateResult.NoReleases -> Text(stringResource(R.string.update_no_releases))
            // r.reason is a technical detail in English (from UpdateChecker); shown as is inside the sentence.
            is UpdateResult.Failed -> Text(stringResource(R.string.update_check_failed, r.reason), color = MaterialTheme.colorScheme.error)
        }
        SwitchRow(
            title = stringResource(R.string.update_auto_check),
            subtitle = stringResource(R.string.update_auto_check_info),
            checked = auto,
            onCheckedChange = { vm.setAutoCheck(it) },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { openUrl(context, UpdateChecker.RELEASES_PAGE) }) { Text(stringResource(R.string.update_all_releases)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseDetails(release: ReleaseInfo, context: Context) {
    var showNotes by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.update_new_version, release.version), color = MaterialTheme.colorScheme.primary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { openUrl(context, release.apkUrl ?: release.pageUrl) }) { Text(stringResource(R.string.update_download_apk)) }
        if (release.notes.isNotBlank()) {
            OutlinedButton(onClick = { showNotes = !showNotes }) {
                Text(stringResource(if (showNotes) R.string.update_hide_changes else R.string.update_whats_new))
            }
        }
    }
    if (showNotes) Text(release.notes.take(2_000), style = MaterialTheme.typography.bodySmall)
    Text(
        stringResource(R.string.update_install_info),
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
    SectionCard(stringResource(R.string.update_banner_title), container = MaterialTheme.colorScheme.secondaryContainer) {
        Text(stringResource(R.string.update_banner_text, r.release.version, vm.installedVersion))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openUrl(context, r.release.apkUrl ?: r.release.pageUrl) }) { Text(stringResource(R.string.update_download)) }
            TextButton(onClick = { dismissed = r.release.version }) { Text(stringResource(R.string.update_later)) }
        }
    }
}
