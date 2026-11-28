package com.thindie.rknzbl.appfeatures.settings.ui

import com.thindie.engine.core.ScreenScope
import com.thindie.engine.core.sub
import com.thindie.engine.core.transition
import com.thindie.rknzbl.application.work.GlobalJobManager
import com.thindie.rknzbl.application.work.GlobalJobManager.Companion.PING_KEY
import com.thindie.rknzbl.domain.SettingsRepository

internal fun settingsStateSink(
  screenScope: ScreenScope<ScreenState, ScreenCommand>,
  repository: SettingsRepository,
  globalJobManager: GlobalJobManager,
) {
  screenScope.sub(repository.autosaveEnabled)
    .transition { state, enabled ->
      val newState = state.copy(autosaveEnabled = enabled)
      newState
    }

  screenScope.sub(repository.autoBalanceEnabled)
    .transition { state, enabled ->
      state.copy(autoBalanceEnabled = enabled)
    }

  screenScope.sub(repository.autoBalanceSourceFallbackEnabled)
    .transition { state, enabled ->
      state.copy(autoBalanceSourceFallbackEnabled = enabled)
    }

  screenScope.sub(repository.muxEnabled)
    .transition { state, enabled ->
      state.copy(muxEnabled = enabled)
    }

  screenScope.sub(repository.evasiveAntiDpiEnabled)
    .transition { state, enabled ->
      state.copy(evasiveAntiDpiEnabled = enabled)
    }

  // The re-measure launched on toggle runs under the shared PING key, so this screen shows the
  // same progress the profiles screen would and a second toggle cannot start a parallel sweep.
  screenScope.sub(globalJobManager.isRunning(PING_KEY))
    .transition { state, running ->
      state.copy(remeasureInProgress = running)
    }

  screenScope.sub(repository.language)
    .transition { state, lang ->
      state.copy(language = lang)
    }

  screenScope.sub(repository.isLocalSave)
    .transition { state, enabled ->
      state.copy(isLocalSave = enabled)
    }

  screenScope.sub(repository.speedEnabled)
    .transition { state, enabled ->
      state.copy(speedEnabled = enabled)
    }

  screenScope.sub(repository.customSourceUrl)
    .transition { state, url ->
      val trimmed = url?.trim()
      state.copy(customSourceUrl = if (trimmed.isNullOrBlank()) null else trimmed)
    }

  screenScope.sub(repository.webDavConfig)
    .transition { state, config ->
      state.copy(webDavConfig = config)
    }

  screenScope.sub(repository.webDavUseDefaults)
    .transition { state, useDefaults ->
      state.copy(webDavUseDefaults = useDefaults)
    }

  screenScope.sub(repository.parallelPingCount)
    .transition { state, count ->
      state.copy(parallelPingCount = count)
    }

  screenScope.sub(repository.asapSeriesSize)
    .transition { state, size ->
      state.copy(asapSeriesSize = size)
    }
}
