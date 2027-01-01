package dev.wuyx.opentts

import android.app.Application
import android.content.Context
import dev.wuyx.opentts.data.Settings
import dev.wuyx.opentts.data.Store
import dev.wuyx.opentts.engine.RuntimeLoader
import dev.wuyx.opentts.engine.Synthesizer
import dev.wuyx.opentts.systemtts.KeepAlive

class App : Application() {
    lateinit var store: Store
        private set
    lateinit var settings: Settings
        private set
    lateinit var synth: Synthesizer
        private set

    override fun onCreate() {
        super.onCreate()
        store = Store(filesDir)
        settings = Settings(this)
        RuntimeLoader.init(this)
        synth = Synthesizer(this, store, settings)
        KeepAlive.init(this)
        // Warm the engine shortly after launch so the first sentence is not slowed by model loading.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ synth.prewarm() }, 1500)
    }

    companion object {
        fun get(context: Context): App = context.applicationContext as App
    }
}
