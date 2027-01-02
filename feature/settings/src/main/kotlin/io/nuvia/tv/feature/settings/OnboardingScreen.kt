package io.nuvia.tv.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineText

/**
 * MUSE-DEV-007 — écran d'assistant de configuration initiale,
 * piloté par la machine d'états pure [OnboardingState]
 * (qualification PR45, ADR-003 proposé non arbitré).
 *
 * Périmètre interface uniquement : aucun câblage hôte inventé,
 * aucune écriture plateforme. Le drapeau « configuration
 * terminée » (`initialSetupCompleted`, proposition Noisette
 * ADR-002) et la page de navigation hôte restent à arbitrer et
 * à livrer côté plateforme/hôte ; cet écran émet seulement
 * [OnboardingOutcome] via [onOutcome], une seule fois par geste
 * explicite (Terminer sur la dernière étape, ou Passer).
 *
 * Reprise après interruption : l'index d'étape est en
 * `rememberSaveable`, donc restauré après recréation du
 * processus ; [initialState] permet à l'hôte de reprendre à une
 * étape sauvegardée par [onboardingStateFromSaved].
 *
 * [stepContent] laisse l'hôte injecter le contenu réel d'une
 * étape (choix de favoris, apparence) quand ses contrats
 * existeront ; par défaut, aucun contenu simulé n'est affiché.
 *
 * Retour/Échap : recule d'une étape ; sur la première étape, la
 * touche n'est pas consommée (l'hôte décide), jamais de sortie
 * silencieuse assimilée à un abandon.
 */
@Composable
fun OnboardingScreen(
    initialState: OnboardingState,
    onOutcome: (OnboardingOutcome) -> Unit,
    modifier: Modifier = Modifier,
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    stepContent: @Composable (OnboardingStep) -> Unit = {},
    onStepChanged: (OnboardingStep) -> Unit = {},
) {
    var stepName by rememberSaveable { mutableStateOf(initialState.currentStep.name) }
    val state = onboardingStateFromName(initialState.showLive, stepName)
    fun move(next: OnboardingState) {
        stepName = next.currentStep.name
        onStepChanged(next.currentStep)
    }
    val backGuard = remember { BackKeyGuard() }
    val continueFocus = remember { FocusRequester() }
    LaunchedEffect(state.currentStep) { continueFocus.requestFocus() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onFocusChanged { if (!it.hasFocus) backGuard.reset() }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back || event.key == Key.Escape) {
                    when (event.type) {
                        KeyEventType.KeyDown -> {
                            if (state.isFirstStep) {
                                false
                            } else {
                                if (backGuard.onKeyDown(event.key.toString())) {
                                    move(state.back())
                                }
                                true
                            }
                        }
                        KeyEventType.KeyUp -> {
                            backGuard.onKeyUp(event.key.toString())
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
    ) {
        val margin = when {
            maxWidth < 960.dp -> 32.dp
            maxWidth < 1600.dp -> 48.dp
            else -> 64.dp
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = margin, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            EngineText(
                text = onboardingStepTitle(state.currentStep),
                style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(Modifier.height(12.dp))
            EngineText(
                text = onboardingStepDescription(state.currentStep),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(8.dp))
            EngineText(
                text = "Étape ${state.stepIndex + 1} sur ${state.steps.size}",
                style = MaterialTheme.typography.bodyMedium,
            )
            stepContent(state.currentStep)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!state.isFirstStep) {
                    EngineButton(
                        label = "Retour",
                        onClick = { move(state.back()) },
                        focusTokens = focusTokens,
                    )
                }
                EngineButton(
                    label = if (state.isLastStep) "Terminer" else "Continuer",
                    onClick = {
                        val outcome = state.confirmOutcome()
                        if (outcome != null) {
                            onOutcome(outcome)
                        } else {
                            move(state.next())
                        }
                    },
                    modifier = Modifier.focusRequester(continueFocus),
                    focusTokens = focusTokens,
                )
                if (!state.isLastStep) {
                    EngineButton(
                        label = "Passer",
                        onClick = { state.skipOutcome()?.let(onOutcome) },
                        focusTokens = focusTokens,
                    )
                }
            }
        }
    }
}

/** Titres d'étapes, sans promesse de fonctionnalité non raccordée. */
fun onboardingStepTitle(step: OnboardingStep): String = when (step) {
    OnboardingStep.BIENVENUE -> "Bienvenue sur Nuvia"
    OnboardingStep.FAVORIS -> "Vos favoris"
    OnboardingStep.APPARENCE -> "Apparence"
    OnboardingStep.LIVE -> "Live TV"
    OnboardingStep.TERMINE -> "Configuration terminée"
}

/** Descriptions d'étapes : ce que l'étape fera une fois raccordée. */
fun onboardingStepDescription(step: OnboardingStep): String = when (step) {
    OnboardingStep.BIENVENUE ->
        "Quelques étapes pour préparer votre écran d'accueil."
    OnboardingStep.FAVORIS ->
        "Choisissez les applications à mettre en avant sur l'accueil."
    OnboardingStep.APPARENCE ->
        "Choisissez un thème : Sombre, Clair, Contraste élevé ou Verre."
    OnboardingStep.LIVE ->
        "Votre source Live TV est détectée sur cet appareil."
    OnboardingStep.TERMINE ->
        "Vous pourrez modifier ces choix à tout moment dans les réglages."
}
