package com.scfiles.app

import android.app.Application
import com.scfiles.app.data.AppLog
import com.scfiles.app.data.Prefs
import com.scfiles.app.data.Repo

class SCApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        Repo.init(this)
        Prefs.init(this)
    }
}
