/*
 * PodcastLibraryStage.kt
 * What the subscription list shows: the subscriptions, the empty state, or the spinner
 *
 * Plain Kotlin, so the order of those three is settled by a JVM unit test rather than by
 * opening the app and watching the screen. The rule is the one the screen follows: as long as
 * podcasts.json has not been read once, an empty library means "not read yet", not "nothing
 * subscribed" - the empty state is only the answer once the read is over.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.podcasts

/** Which of the three bodies the library screen draws. */
enum class PodcastLibraryStage {
    /** The first read of podcasts.json is still running: a spinner under the header. */
    Loading,

    /** The read is over and nothing is subscribed: the empty state, and the "+" is the way in. */
    Empty,

    /** There are subscriptions to show. */
    Content,
}

/**
 * Picks the body for [podcastCount] subscriptions, [libraryLoaded] saying whether the first
 * read of the library has finished.
 *
 * A subscription on screen wins over the flag: the list is drawn as soon as it is known,
 * whatever else is going on. Otherwise only the first read's outcome can turn the spinner
 * into the empty state.
 */
fun podcastLibraryStage(podcastCount: Int, libraryLoaded: Boolean): PodcastLibraryStage = when {
    podcastCount > 0 -> PodcastLibraryStage.Content
    libraryLoaded -> PodcastLibraryStage.Empty
    else -> PodcastLibraryStage.Loading
}
