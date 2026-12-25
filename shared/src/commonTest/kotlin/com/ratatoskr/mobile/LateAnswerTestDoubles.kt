package com.ratatoskr.mobile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext

/**
 * Runs each coroutine at once, inside of the call that woke it. A test can so let one coroutine answer while
 * another one is in the middle of its work, as it happens on two threads.
 */
internal object ImmediateDispatcher : CoroutineDispatcher() {
    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) = block.run()
}

/** Runs [question] once, when somebody compares the elements. */
internal class InterruptingSet<T>(
    private val elements: Set<T>,
    var question: (() -> Unit)? = null,
) : AbstractSet<T>() {
    override val size get() = elements.size

    override fun iterator() = elements.iterator()

    override fun containsAll(elements: Collection<T>): Boolean {
        question?.also { question = null }?.invoke()
        return this.elements.containsAll(elements)
    }
}
