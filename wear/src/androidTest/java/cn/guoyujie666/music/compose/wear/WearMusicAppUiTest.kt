package cn.guoyujie666.music.compose.wear

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.google.android.horologist.media.ui.model.R as HorologistR
import org.junit.Rule
import org.junit.Test

class WearMusicAppUiTest {
    @get:Rule val compose = createAndroidComposeRule<WearActivity>()

    @Test fun idlePlayerOpensLocalMusicAndRestoresItAfterRecreation() {
        val nothingPlaying = compose.activity.getString(HorologistR.string.horologist_nothing_playing)
        val play = compose.activity.getString(HorologistR.string.horologist_play_button_content_description)
        val localMusic = compose.activity.getString(R.string.local_music)
        val volume = compose.activity.getString(R.string.volume)
        val moreOptions = compose.activity.getString(R.string.more_options)

        compose.onNodeWithText(nothingPlaying).assertIsDisplayed()
        compose.onNodeWithContentDescription(play).assertIsNotEnabled()

        // Exercise pressing the bottom action pills and opening Volume / More Options.
        compose.onNodeWithContentDescription(volume).performTouchInput { click() }
        compose.onNodeWithText(volume).assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithContentDescription(moreOptions).performTouchInput { click() }
        compose.onNodeWithText(moreOptions).assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithContentDescription(localMusic).performTouchInput { click() }
        compose.onNodeWithTag("wear-local-library").assertIsDisplayed()

        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("wear-local-library").assertIsDisplayed()

        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText(nothingPlaying).assertIsDisplayed()
    }
}
