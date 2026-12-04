package com.oforomar.radiorecorder

import android.app.Application
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.record.Notifier
import com.oforomar.radiorecorder.sync.SyncScheduler

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        Notifier.createChannels(this)
        SyncScheduler.schedulePeriodic(this)
        // Drop folder permissions left over from a folder picked but never saved.
        Folders.releaseUnusedAsync(this)
    }
}
