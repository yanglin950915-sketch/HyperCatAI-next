package com.hypercat.ai.rear

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class RearInteractionEvent(
    val eventId: String,
    val action: String,
    val source: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** In-process low-latency event stream; durable Agent work remains in WorkManager. */
object RearInteractionEventBus {
    private val mutableEvents = MutableSharedFlow<RearInteractionEvent>(
        replay = 0,
        extraBufferCapacity = 32
    )
    val events: SharedFlow<RearInteractionEvent> = mutableEvents.asSharedFlow()

    fun publish(event: RearInteractionEvent): Boolean = mutableEvents.tryEmit(event)
}
