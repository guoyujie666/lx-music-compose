package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.ui.common.SettingsBottomSheet
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.ui.i18n.t
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun PlaySettingsSheet(viewModel: PlayerViewModel, onDismiss: () -> Unit) {
    SettingsBottomSheet(title = t("play_settings"), onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            PlaySettingsContent(viewModel)
        }
    }
}

/** Shared by the player gear sheet and Settings > Playback. */
@Composable
internal fun PlaySettingsContent(
    viewModel: PlayerViewModel,
    playbackTitle: String = t("playback"),
) {
    PlaybackGroup(viewModel, playbackTitle)
    LyricDisplayGroup(viewModel)
    LyricControlsGroup(viewModel)
}

@Composable
private fun PlaybackGroup(viewModel: PlayerViewModel, title: String) {
    val volume by viewModel.volume.collectAsStateWithLifecycle()
    val rate by viewModel.playbackRate.collectAsStateWithLifecycle()
    SettingsGroup(title) {
        slider(Strings.get("volume"), volume, "${(volume * 100).roundToInt()}%", 0f..1f, onValueChange = viewModel::setVolume)
        slider(Strings.get("playback_rate"), rate, formatPlaybackRate(rate), 0.5f..2f, onValueChange = viewModel::setPlaybackRate)
    }
}

internal fun formatPlaybackRate(rate: Float, locale: Locale = Locale.getDefault()): String =
    String.format(locale, "%.2f×", rate)

@Composable
private fun LyricDisplayGroup(viewModel: PlayerViewModel) {
    val fontSize by viewModel.lyricFontSize.collectAsStateWithLifecycle()
    val translationSize by viewModel.transFontSize.collectAsStateWithLifecycle()
    val alignment by viewModel.lyricAlign.collectAsStateWithLifecycle()
    val alignments = listOf("left" to t("left"), "center" to t("center"), "right" to t("right"))
    SettingsGroup(t("lyrics_display")) {
        slider(Strings.get("lyric_font_size"), fontSize.toFloat(), "$fontSize sp", 10f..24f, steps = 13) {
            viewModel.setLyricFontSize(it.roundToInt())
        }
        slider(Strings.get("trans_font_size"), translationSize.toFloat(), "$translationSize sp", 8f..20f, steps = 11) {
            viewModel.setTransFontSize(it.roundToInt())
        }
        choice(Strings.get("alignment"), alignments, alignment.takeIf { it == "left" || it == "right" } ?: "center", onSelect = viewModel::setLyricAlign)
    }
}

@Composable
private fun LyricControlsGroup(viewModel: PlayerViewModel) {
    val seek by viewModel.lyricSeekEnabled.collectAsStateWithLifecycle()
    val highlight by viewModel.showWordHighlight.collectAsStateWithLifecycle()
    val style by viewModel.wordHighlightStyle.collectAsStateWithLifecycle()
    val duet by viewModel.showDuetLyric.collectAsStateWithLifecycle()
    val styles = listOf(
        LyricWordHighlightStyles.FADE to t("word_highlight_style_fade"),
        LyricWordHighlightStyles.SWEEP to t("word_highlight_style_sweep"),
    )
    SettingsGroup(t("lyrics_interaction")) {
        toggle(Strings.get("lyric_seek"), Strings.get("lyric_seek_desc"), seek, viewModel::setLyricSeekEnabled)
        toggle(Strings.get("word_highlight"), Strings.get("word_highlight_desc"), highlight, viewModel::setShowWordHighlight)
        choice(Strings.get("word_highlight_style"), styles, style, enabled = highlight, onSelect = viewModel::setWordHighlightStyle)
        toggle(Strings.get("duet_lyric"), Strings.get("duet_lyric_desc"), duet, viewModel::setShowDuetLyric)
    }
}
