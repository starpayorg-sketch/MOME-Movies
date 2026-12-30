package dev.mome.nativeapp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val settingsCard: Color
    get() = MomeSurface
internal val menuSurface: Color
    get() = if (isMomeLightMode) Color(0xFFFFFFFF) else Color(0xFF17181D)

@Composable
internal fun MomeMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        containerColor = menuSurface,
        shape = MomeCardShape,
        tonalElevation = 0.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(0.5.dp, if (isMomeLightMode) MomeChromeTokens.LightOutlineColor else Color.White.copy(alpha = 0.08f)),
    ) {
        val column = this
        ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp)) { column.content() }
    }
}

@Composable
internal fun MomeAlert(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(22.dp),
        containerColor = menuSurface,
        titleContentColor = MomeOnSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = {
            ProvideTextStyle(
                MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                title,
            )
        },
        text = { ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), text) },
        confirmButton = confirmButton,
        dismissButton = dismissButton,
    )
}
