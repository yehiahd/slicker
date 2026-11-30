package dev.slicker.core

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/** Knows the resumed Activity, and lets plugins hear about Activity lifecycle events. */
internal object ActivityTracker {
    @Volatile private var resumed: WeakReference<Activity>? = null
    private val listeners = CopyOnWriteArrayList<Application.ActivityLifecycleCallbacks>()
    private var installed = false

    val current: Activity? get() = resumed?.get()

    /** Simple name of the resumed Activity, for "which screen" labels. */
    val screenName: String get() = current?.javaClass?.simpleName ?: "(no screen)"

    @Synchronized
    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) = listeners.forEach { it.onActivityCreated(a, b) }
            override fun onActivityStarted(a: Activity) = listeners.forEach { it.onActivityStarted(a) }
            override fun onActivityResumed(a: Activity) {
                resumed = WeakReference(a)
                listeners.forEach { it.onActivityResumed(a) }
            }
            override fun onActivityPaused(a: Activity) = listeners.forEach { it.onActivityPaused(a) }
            override fun onActivityStopped(a: Activity) = listeners.forEach { it.onActivityStopped(a) }
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) =
                listeners.forEach { it.onActivitySaveInstanceState(a, b) }
            override fun onActivityDestroyed(a: Activity) {
                if (resumed?.get() === a) resumed = null
                listeners.forEach { it.onActivityDestroyed(a) }
            }
        })
    }

    fun addListener(listener: Application.ActivityLifecycleCallbacks) {
        listeners.add(listener)
    }
}

/** Adapter so listeners only override what they need. */
internal open class ActivityCallbacks : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityResumed(a: Activity) = Unit
    override fun onActivityPaused(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit
}
