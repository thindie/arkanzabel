package com.thindie.rknzbl.appfeatures.settings.ui

import com.thindie.engine.core.Command

internal sealed interface ScreenCommand : Command {
  data object Back : ScreenCommand

  data object ToggleAutosave : ScreenCommand

  data object ToggleAutoBalance : ScreenCommand

  data object ToggleAutoBalanceSourceFallback : ScreenCommand

  data class SelectLanguage(val languageCode: String) : ScreenCommand

  data object ToggleMux : ScreenCommand

  data object ToggleEvasiveAntiDpi : ScreenCommand

  data object ToggleLocalStorage : ScreenCommand

  data object ToggleSpeed : ScreenCommand

  data object IncrementParallelPing : ScreenCommand

  data object DecrementParallelPing : ScreenCommand

  data object IncrementAsapSeriesSize : ScreenCommand

  data object DecrementAsapSeriesSize : ScreenCommand

  data object ToggleCustomSource : ScreenCommand

  data object OpenWebdav : ScreenCommand

  data object OpenPerAppProxy : ScreenCommand

  data object OpenHelp : ScreenCommand
}
