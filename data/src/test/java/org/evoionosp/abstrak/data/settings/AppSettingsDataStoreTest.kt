package org.evoionosp.abstrak.data.settings
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.settings.AppIcon
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSettingsDataStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = AppSettingsDataStore(context)

    @After
    fun tearDown() =
        runTest {
            store.setThemePreference(AppSettings.DEFAULT_THEME_PREFERENCE)
            store.setDynamicColor(false)
            store.setColorPalette(AppSettings.DEFAULT_COLOR_PALETTE)
            store.setContrastLevel(AppSettings.DEFAULT_CONTRAST_LEVEL)
            store.setMoonlessNight(false)
            store.setSleepTimerMinutes(AppSettings.DEFAULT_SLEEP_TIMER_MINUTES)
            store.setSearchAllLibraries(true)
            store.setDownloadWifiOnly(false)
            store.setAutoDeleteFinishedDownloads(false)
            store.setOfflineMode(false)
            store.setAppIcon(AppIcon.DEFAULT)
            store.setShowNowPlayingBookProgress(false)
            store.setUseWavySeekBar(true)
            store.setSkipBackwardSeconds(AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS)
            store.setSkipForwardSeconds(AppSettings.DEFAULT_SKIP_FORWARD_SECONDS)
            store.updateLibraryView { LibraryView() }
        }

    @Test
    fun `defaults to the system theme and the default palette, without dynamic color`() =
        runTest {
            store.settings.test {
                assertEquals(AppSettings(), awaitItem())
            }
        }

    @Test
    fun `how the library is shown is kept, a change at a time`() =
        runTest {
            store.updateLibraryView { it.copy(asList = true, finishedHiddenIn = "lib-1") }
            store.updateLibraryView { it.copy(groupBySeries = true, sort = LibrarySort(LibrarySort.By.UPDATED, isDescending = true)) }
            val kept = LibraryView(true, "lib-1", true, LibrarySort(LibrarySort.By.UPDATED, isDescending = true))
            assertEquals(kept, AppSettingsDataStore(context).settings.first().libraryView)
            store.updateLibraryView { it.copy(finishedHiddenIn = null) }
            assertEquals(kept.copy(finishedHiddenIn = null), store.settings.first().libraryView)
        }

    @Test
    fun `theme preference updates are emitted`() =
        runTest {
            store.settings.test {
                awaitItem()
                store.setThemePreference("DARK")
                assertEquals("DARK", awaitItem().themePreference)
            }
        }

    @Test
    fun `dynamic color is off by default and the choice round-trips`() =
        runTest {
            store.settings.test {
                assertEquals(false, awaitItem().useDynamicColor)
                store.setDynamicColor(true)
                assertEquals(true, awaitItem().useDynamicColor)
            }
        }

    @Test
    fun `the color palette defaults to hydrangea and the choice round-trips`() =
        runTest {
            store.settings.test {
                assertEquals("HYDRANGEA", awaitItem().colorPalette)
                store.setColorPalette("FERN")
                assertEquals("FERN", awaitItem().colorPalette)
            }
        }

    @Test
    fun `the contrast level defaults to standard and the choice round-trips`() =
        runTest {
            store.settings.test {
                assertEquals("STANDARD", awaitItem().contrastLevel)
                store.setContrastLevel("HIGH")
                assertEquals("HIGH", awaitItem().contrastLevel)
                store.setContrastLevel("MEDIUM")
                assertEquals("MEDIUM", awaitItem().contrastLevel)
            }
        }

    @Test
    fun `now playing hides the book progress bar and waves its seek bar by default, and both choices round-trip`() =
        runTest {
            store.settings.test {
                val defaults = awaitItem()
                assertEquals(false, defaults.showNowPlayingBookProgress)
                assertEquals(true, defaults.useWavySeekBar)
                store.setShowNowPlayingBookProgress(true)
                assertEquals(true, awaitItem().showNowPlayingBookProgress)
                store.setUseWavySeekBar(false)
                assertEquals(false, awaitItem().useWavySeekBar)
            }
        }

    @Test
    fun `skips default to 15 seconds back and 30 forward, and the choices round-trip`() =
        runTest {
            store.settings.test {
                val defaults = awaitItem()
                assertEquals(15, defaults.skipBackwardSeconds)
                assertEquals(30, defaults.skipForwardSeconds)
                store.setSkipBackwardSeconds(5)
                assertEquals(5, awaitItem().skipBackwardSeconds)
                store.setSkipForwardSeconds(10)
                assertEquals(10, awaitItem().skipForwardSeconds)
            }
        }

    @Test
    fun `a stored skip length that is no longer offered reads as the default`() =
        runTest {
            store.setSkipBackwardSeconds(45)
            store.setSkipForwardSeconds(600)
            store.settings.test {
                val settings = awaitItem()
                assertEquals(AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS, settings.skipBackwardSeconds)
                assertEquals(AppSettings.DEFAULT_SKIP_FORWARD_SECONDS, settings.skipForwardSeconds)
            }
        }

    @Test
    fun `the buttons outside the app jump the skip lengths by default, and going by chapters instead round-trips`() =
        runTest {
            store.settings.test {
                assertEquals(false, awaitItem().mediaButtonsSkipChapters)
                store.setMediaButtonsSkipChapters(true)
                assertEquals(true, awaitItem().mediaButtonsSkipChapters)
                store.setMediaButtonsSkipChapters(false)
                assertEquals(false, awaitItem().mediaButtonsSkipChapters)
            }
        }

    @Test
    fun `moonless night defaults off and the choice round-trips`() =
        runTest {
            store.settings.test {
                assertEquals(false, awaitItem().useMoonlessNight)
                store.setMoonlessNight(true)
                assertEquals(true, awaitItem().useMoonlessNight)
                store.setMoonlessNight(false)
                assertEquals(false, awaitItem().useMoonlessNight)
            }
        }

    @Test
    fun `sleep timer minutes round-trip and clamp to the slider range`() =
        runTest {
            store.settings.test {
                assertEquals(AppSettings.DEFAULT_SLEEP_TIMER_MINUTES, awaitItem().sleepTimerMinutes)
                store.setSleepTimerMinutes(45)
                assertEquals(45, awaitItem().sleepTimerMinutes)
                store.setSleepTimerMinutes(180)
                assertEquals(AppSettings.MAX_SLEEP_TIMER_MINUTES, awaitItem().sleepTimerMinutes)
                store.setSleepTimerMinutes(0)
                assertEquals(AppSettings.MIN_SLEEP_TIMER_MINUTES, awaitItem().sleepTimerMinutes)
            }
        }

    @Test
    fun `download toggles default off and the choices round-trip`() =
        runTest {
            store.settings.test {
                val defaults = awaitItem()
                assertEquals(false, defaults.downloadWifiOnly)
                assertEquals(false, defaults.autoDeleteFinishedDownloads)
                store.setDownloadWifiOnly(true)
                assertEquals(true, awaitItem().downloadWifiOnly)
                store.setAutoDeleteFinishedDownloads(true)
                assertEquals(true, awaitItem().autoDeleteFinishedDownloads)
                store.setDownloadWifiOnly(false)
                assertEquals(false, awaitItem().downloadWifiOnly)
                store.setAutoDeleteFinishedDownloads(false)
                assertEquals(false, awaitItem().autoDeleteFinishedDownloads)
            }
        }

    @Test
    fun `offline mode defaults off and the choice round-trips`() =
        runTest {
            store.settings.test {
                assertEquals(false, awaitItem().useOfflineMode)
                store.setOfflineMode(true)
                assertEquals(true, awaitItem().useOfflineMode)
                store.setOfflineMode(false)
                assertEquals(false, awaitItem().useOfflineMode)
            }
        }

    @Test
    fun `search covers all libraries by default and the choice round-trips`() =
        runTest {
            store.settings.test {
                assertEquals(true, awaitItem().searchAllLibraries)
                store.setSearchAllLibraries(false)
                assertEquals(false, awaitItem().searchAllLibraries)
                store.setSearchAllLibraries(true)
                assertEquals(true, awaitItem().searchAllLibraries)
            }
        }

    @Test
    fun `the app icon defaults to island light and the choice round-trips`() =
        runTest {
            store.settings.test {
                assertEquals(AppIcon.ISLAND_LIGHT, awaitItem().appIcon)
                store.setAppIcon(AppIcon.FOREST_DARK)
                assertEquals(AppIcon.FOREST_DARK, awaitItem().appIcon)
                store.setAppIcon(AppIcon.ISLAND_DARK)
                assertEquals(AppIcon.ISLAND_DARK, awaitItem().appIcon)
            }
        }
}
