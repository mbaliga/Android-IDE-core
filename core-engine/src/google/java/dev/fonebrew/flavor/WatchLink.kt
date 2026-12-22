package dev.fonebrew.flavor

/** Whether this build can talk to the watch app. That link is Google Play services, so foss has none. */
object WatchLink {
    const val IN_THIS_BUILD: Boolean = true
}
