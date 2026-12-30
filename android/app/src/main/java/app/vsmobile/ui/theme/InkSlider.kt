package app.vsmobile.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A dot on a thin line, in the player and the settings alike. Its steps aren't drawn: with 50 of them they were only noise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InkSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)?,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    thumbSize: Dp = 20.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Slider(
        value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange, steps = steps, interactionSource = interaction, modifier = modifier,
        thumb = { Box(Modifier.size(thumbSize).background(MaterialTheme.colorScheme.primary, CircleShape).testTag("seek-thumb")) },
        track = { s ->
            SliderDefaults.Track(sliderState = s, modifier = Modifier.height(4.dp), thumbTrackGapSize = 0.dp, drawStopIndicator = null, drawTick = { _, _ -> })
        },
    )
}
