package app.balancetracker.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.balancetracker.R
import app.balancetracker.ui.AppLanguage
import app.balancetracker.ui.Languages
import app.balancetracker.ui.appViewModel
import app.balancetracker.ui.components.SectionCard

/** Phone language / English / Tiếng Việt. Choosing one redraws the open screens in it. */
@Composable
fun LanguageSection() {
    val vm = appViewModel { SettingsViewModel(it) }
    var current by remember { mutableStateOf(Languages.current()) }
    SectionCard(stringResource(R.string.language_title)) {
        Column(Modifier.selectableGroup()) {
            AppLanguage.entries.forEach { lang ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = lang == current,
                            role = Role.RadioButton,
                            onClick = {
                                current = lang
                                vm.setLanguage(lang)
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = lang == current, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(lang.label))
                }
            }
        }
        Text(stringResource(R.string.language_note), style = MaterialTheme.typography.bodySmall)
    }
}
