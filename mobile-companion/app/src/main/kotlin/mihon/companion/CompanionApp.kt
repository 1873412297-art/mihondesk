package mihon.companion

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import mihon.companion.ui.components.createCoverImageLoader

class CompanionApp : Application(), SingletonImageLoader.Factory {
    /** Assembled once per process; everything else receives its dependencies from here. */
    val runtime: CompanionRuntime by lazy { CompanionRuntime.create(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader = createCoverImageLoader(context)
}
