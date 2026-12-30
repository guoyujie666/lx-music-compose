package cn.guoyujie666.music.compose.core.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackLoadingStateTest {
    @Test fun resolvingThenBufferingThenReadyAndRebuffering() = runTest {
        val wants = MutableStateFlow(false)
        val resolving = MutableStateFlow(false)
        val buffering = MutableStateFlow(false)
        val loading = observePlaybackLoading(backgroundScope, wants, resolving, buffering)
        runCurrent()
        assertFalse(loading.value)
        wants.value = true
        resolving.value = true
        runCurrent()
        assertTrue(loading.value)
        buffering.value = true
        resolving.value = false
        runCurrent()
        assertTrue(loading.value)
        buffering.value = false
        runCurrent()
        assertFalse(loading.value)
        buffering.value = true
        runCurrent()
        assertTrue(loading.value)
        wants.value = false
        runCurrent()
        assertFalse(loading.value)
        buffering.value = false
        wants.value = true
        runCurrent()
        assertFalse(loading.value)
    }

    @Test fun loadingIsNotShownForPausedPreparationErrorOrStop() = runTest {
        val wants = MutableStateFlow(false)
        val resolving = MutableStateFlow(true)
        val buffering = MutableStateFlow(false)
        val loading = observePlaybackLoading(backgroundScope, wants, resolving, buffering)
        assertFalse(loading.value)
        runCurrent()
        assertFalse(loading.value)
        wants.value = true
        runCurrent()
        assertTrue(loading.value)
        wants.value = false
        runCurrent()
        assertFalse(loading.value)
        resolving.value = false
        buffering.value = false
        runCurrent()
        assertFalse(loading.value)
    }

    @Test fun recreatedScreenObservesAlreadyPendingLoad() = runTest {
        val loading = observePlaybackLoading(
            backgroundScope, MutableStateFlow(true), MutableStateFlow(true), MutableStateFlow(false),
        )
        assertTrue(loading.value)
    }
}
