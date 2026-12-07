package com.tmplayer.ui.onboarding

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormatFacts
import com.tmplayer.data.PlayerEngine
import com.tmplayer.player.EngineAdvice
import com.tmplayer.player.EngineChoice
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.settings.adviceEngineName
import com.tmplayer.ui.settings.adviceReason
import com.tmplayer.ui.theme.Tone

/**
 * The first run's player step ([com.tmplayer.data.OnboardingSteps.Step.Engine]): ExoPlayer and VLC
 * as the language picker's own rows, the engine [advice] recommends marked with the format badges'
 * outline pill and one line saying why under them, and "Let TMPlayer choose" as the one button
 * (Automatic, which is also what Back does). A row picked ends the step with that engine
 * ([onPick]). Plain names, no logos. The remote lands on the recommended row.
 *
 * Only ExoPlayer and VLC are offered here: the caller shows this step only where VLC can run
 * ([com.tmplayer.player.EngineAvailability.vlcOffered]), and HW and SW stay in the player's own sheet.
 */
@Composable
fun EngineStepScreen(
    advice: EngineAdvice,
    onPick: (EngineChoice) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    position: StepOf? = null,
) {
    val s = LocalStrings.current
    val focus = remember { FocusRequester() }
    val engines = listOf(PlayerEngine.ExoPlayer to EngineChoice.ExoPlayer, PlayerEngine.Vlc to EngineChoice.Vlc)
    val recommended = engines.firstOrNull { it.first == advice.engine } ?: engines.first()
    val badge = listOf(FormatFacts.Tag(FormatFacts.Kind.Codec, s.settingsEngineRecommended))
    OnboardingStepScreen(
        art = StepArt.Player,
        title = s.onboardingEngineTitle,
        body = s.onboardingEngineBody,
        skipLabel = s.onboardingEngineChoose,
        onSkip = onSkip,
        modifier = modifier,
        position = position,
        optionsFocus = focus,
        options = {
            engines.forEach { (engine, choice) ->
                val isRecommended = choice == recommended.second
                ChoiceLine(
                    title = s.adviceEngineName(engine),
                    detail = if (engine == PlayerEngine.Vlc) s.onboardingEngineVlcDetail else s.onboardingEngineExoplayerDetail,
                    tags = if (isRecommended) badge else emptyList(),
                    modifier = if (isRecommended) Modifier.focusRequester(focus) else Modifier,
                ) { onPick(choice) }
            }
            Text(
                s.adviceReason(advice.reason),
                style = MaterialTheme.typography.bodySmall,
                color = Tone.muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        },
    )
}
