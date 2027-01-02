package com.mju.campus.ui.academic

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.TermSpec
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant

/** Only semester names are shown. The numeric wire code is a property of TermSpec. */
@Composable
fun AcademicTermPicker(term: TermSpec, enabled: Boolean = true, onSelect: (TermSpec) -> Unit) {
    val year = TermCalculator.autoTerm().xnm
    val years = ((year + 1 downTo year - 8).toList() + term.xnm).distinct().sortedDescending()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TermDropdown(
            label = term.academicYearLabel,
            enabled = enabled,
            choices = years.map { term.copy(xnm = it).academicYearLabel },
            modifier = Modifier.weight(1.25f)
        ) { onSelect(term.copy(xnm = years[it])) }
        TermDropdown(
            label = term.semesterLabel,
            enabled = enabled,
            choices = (1..3).map { term.copy(term = it).semesterLabel },
            modifier = Modifier.weight(1f)
        ) { onSelect(term.copy(term = it + 1)) }
    }
}

@Composable
private fun TermDropdown(
    label: String,
    enabled: Boolean,
    choices: List<String>,
    modifier: Modifier,
    onPick: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        GlassButton(
            text = label,
            onClick = { expanded = true },
            enabled = enabled,
            variant = GlassButtonVariant.SECONDARY,
            size = GlassButtonSize.COMPACT,
            icon = Icons.Filled.ArrowDropDown,
            modifier = Modifier.fillMaxWidth()
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEachIndexed { index, value ->
                DropdownMenuItem(
                    text = {
                        Text(
                            value,
                            color = if (value == label) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        expanded = false
                        if (label != value) onPick(index)
                    }
                )
            }
        }
    }
}
