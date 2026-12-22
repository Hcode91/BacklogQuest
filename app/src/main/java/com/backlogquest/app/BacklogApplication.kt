package com.backlogquest.app

import android.app.Application
import android.content.Context
import com.backlogquest.app.data.AppBackup

class BacklogApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // An imported backup goes in here, before the screens, services or background checks open anything.
        AppBackup.applyPending(this)
    }
}
