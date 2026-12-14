package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.domain.engine.TimeSuggestion
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.util.TimeFormatters

/** A smart schedule suggestion with its evidence, Apply and Not now. */
@Composable
fun ScheduleSuggestionCard(
    suggestion: TimeSuggestion,
    use24Hour: Boolean,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val to = TimeFormatters.formatMinuteOfDay(suggestion.toMinutes, use24Hour)
    val from = TimeFormatters.formatMinuteOfDay(suggestion.fromMinutes, use24Hour)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = LocalCadenceColors.current.cardSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp).padding(top = 2.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        buildAnnotatedString {
                            append("You've logged this around ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(to) }
                            append(" on ${suggestion.around} of the last ${suggestion.matched} times. Move the $from time to $to?")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Based on ${suggestion.matched} logs over ${suggestion.spanDays} days. The missed tally starts again from the change.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Not Now") }
                Button(onClick = onApply) { Text("Move to $to") }
            }
        }
    }
}
