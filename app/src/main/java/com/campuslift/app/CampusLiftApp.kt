package com.campuslift.app

import android.app.Application
import com.campuslift.app.ui.ThemeMode

/** Applies the student's saved light/dark choice before any screen is drawn. */
class CampusLiftApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeMode.apply(this)
    }
}
