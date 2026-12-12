package com.example.ui.terminal

import android.content.Context
import com.example.PkTermApplication

/** Application-owned [TerminalFontManager] (see PkTermApplication). */
val Context.terminalFonts: TerminalFontManager
    get() = (applicationContext as PkTermApplication).terminalFonts

/** Application-owned [TerminalNotificationManager] (see PkTermApplication). */
val Context.terminalNotifications: TerminalNotificationManager
    get() = (applicationContext as PkTermApplication).terminalNotifications
