package dev.slicker.sample

import android.app.Application
import dev.slicker.Slicker
import dev.slicker.SlickerConfig

class SampleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Slicker.start(this, SlickerConfig(strictMode = true))
        Thread { SampleFiles.write(this) }.start()
        SampleNotifications.createChannels(this)
        SampleLocation.listen(this)
        SampleSyncJob.schedule(this)
        Slicker.onTestPush { data, title, body -> SampleNotifications.show(this, title, body, data) }
    }
}
