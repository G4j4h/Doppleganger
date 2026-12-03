package com.doppelganger.virtualcopies.runtime

import android.app.Activity
import android.app.AppComponentFactory
import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import android.widget.TextView
import dalvik.system.DexClassLoader
import java.lang.reflect.Constructor

open class FixtureApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (getProcessName() != "$packageName:fixture") return
        try {
            FixtureRuntime.prepare(this)
        } catch (exception: Exception) {
            Log.e(FIXTURE_TAG, "Could not initialize the approved fixture", exception)
        } catch (error: LinkageError) {
            Log.e(FIXTURE_TAG, "Could not link the approved fixture", error)
        }
    }
}

class FixtureActivityFactory : AppComponentFactory() {
    override fun instantiateClassLoader(cl: ClassLoader, aInfo: ApplicationInfo): ClassLoader =
        if (BuildConfig.LOAD_GUEST_UI) GuestUiClassLoader(cl) else super.instantiateClassLoader(cl, aInfo)

    override fun instantiateActivity(cl: ClassLoader, className: String, intent: Intent?): Activity {
        if (className == FixtureHostActivity::class.java.name) {
            return FixtureRuntime.createActivity() ?: FixtureHostActivity()
        }
        return super.instantiateActivity(cl, className, intent)
    }
}

class FixtureHostActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            setText(R.string.fixture_launch_failed)
            setPadding(24, 64, 24, 24)
        })
    }
}

private const val FIXTURE_TAG = "VirtualCopiesFixture"

private class GuestUiClassLoader(parent: ClassLoader) : ClassLoader(parent) {
    @Volatile var guest: ClassLoader? = null

    override fun findClass(name: String): Class<*> = guest?.loadClass(name) ?: super.findClass(name)
}

private object FixtureRuntime {
    private var constructor: Constructor<out Activity>? = null
    private var guestTheme = 0

    fun prepare(application: Application) {
        val fixture = FixtureArtifact.file(application)
        val metadata = FixtureArtifact.verifiedEntry(application, fixture)
        val hostLoader = application.classLoader
        val uiLoader = if (BuildConfig.LOAD_GUEST_UI) hostLoader as GuestUiClassLoader else null
        val parent = uiLoader?.parent ?: hostLoader
        val dex = DexClassLoader(fixture.path, application.codeCacheDir.path, null, parent)
        val activity = dex.loadClass(metadata.name).asSubclass(Activity::class.java)
        check(activity.classLoader === dex) { "Fixture Activity was not loaded from the approved APK" }
        val entryPoint = activity.getConstructor()

        val provider = ParcelFileDescriptor.open(fixture, ParcelFileDescriptor.MODE_READ_ONLY).use {
            ResourcesProvider.loadFromApk(it)
        }
        val loader = ResourcesLoader().apply { addProvider(provider) }
        application.resources.addLoaders(loader)
        uiLoader?.guest = dex
        if (BuildConfig.LOAD_GUEST_UI) guestTheme = metadata.themeResource
        constructor = entryPoint
    }

    fun createActivity(): Activity? {
        val entryPoint = constructor ?: return null
        return try {
            entryPoint.newInstance().also {
                if (guestTheme != 0) it.registerActivityLifecycleCallbacks(GuestTheme(guestTheme))
                Log.i(FIXTURE_TAG, "Created ${it.javaClass.name} from the verified APK")
            }
        } catch (exception: ReflectiveOperationException) {
            Log.e(FIXTURE_TAG, "Could not instantiate the fixture Activity", exception)
            null
        }
    }
}

private class GuestTheme(private val theme: Int) : Application.ActivityLifecycleCallbacks {
    override fun onActivityPreCreated(activity: Activity, state: Bundle?) {
        activity.setTheme(theme)
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
