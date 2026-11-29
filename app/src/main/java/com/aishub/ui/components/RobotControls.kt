package com.aishub.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButtonColors
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.aishub.ui.anim.iosPress

/**
 * The robot's control kit. These are the plain Material components — same semantics, same behaviour,
 * same tests — wearing the app's face: crimson when on with the mascot's pink thumb, theme-aware calm
 * off-states with a visible border. Every Switch, Checkbox and RadioButton in the app routes through
 * here so the whole UI toggles in one style; call sites that pass their own colors (agent accents)
 * keep them.
 */
private val RobotRed = Color(0xFFFF4B3E) // comic signal red: switches, checks, radios
private val RobotPink = Color(0xFFFFD93D) // comic balloon yellow: the thumb on an active switch

@Composable
fun RobotSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = RobotSwitchColors(),
    interactionSource: MutableInteractionSource? = null,
    thumbContent: (@Composable () -> Unit)? = null,
) {
    androidx.compose.material3.Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.iosPress(0.98f),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
        thumbContent = thumbContent,
    )
}

@Composable
fun RobotSwitchColors(): SwitchColors {
    val scheme = MaterialTheme.colorScheme
    return SwitchDefaults.colors(
        checkedTrackColor = RobotRed,
        checkedThumbColor = RobotPink,
        checkedBorderColor = Color.Transparent,
        uncheckedTrackColor = scheme.surfaceVariant,
        uncheckedThumbColor = scheme.onSurfaceVariant,
        uncheckedBorderColor = scheme.outlineVariant,
    )
}

@Composable
fun RobotCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: CheckboxColors = RobotCheckboxColors(),
    interactionSource: MutableInteractionSource? = null,
) {
    androidx.compose.material3.Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.iosPress(0.92f),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
    )
}

@Composable
fun RobotCheckboxColors(): CheckboxColors {
    val scheme = MaterialTheme.colorScheme
    return CheckboxDefaults.colors(
        checkedColor = RobotRed,
        checkmarkColor = Color.White,
        uncheckedColor = scheme.outlineVariant,
    )
}

@Composable
fun RobotRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: RadioButtonColors = RobotRadioButtonColors(),
    interactionSource: MutableInteractionSource? = null,
) {
    androidx.compose.material3.RadioButton(
        selected = selected,
        onClick = onClick,
        modifier = modifier.iosPress(0.92f),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
    )
}

@Composable
fun RobotRadioButtonColors(): RadioButtonColors {
    val scheme = MaterialTheme.colorScheme
    return RadioButtonDefaults.colors(
        selectedColor = RobotRed,
        unselectedColor = scheme.outline,
    )
}
