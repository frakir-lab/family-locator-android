package org.owntracks.android.data.repos

import java.io.File
import kotlinx.coroutines.flow.StateFlow
import org.owntracks.android.model.messages.MessageBase

interface AsyncDeQueue {
  val queueSize: StateFlow<Int>

  suspend fun initialize(legacyStoragePath: File)

  suspend fun enqueue(message: MessageBase): Boolean

  /** Puts a message that couldn't be sent back in its original place, and thins out the wait. */
  suspend fun requeue(message: MessageBase): Boolean

  /** Takes the newest message. */
  suspend fun dequeue(): MessageBase?

  /** Drops the oldest message, to make room when the queue is full. */
  suspend fun dropOldest(): Boolean

  suspend fun awaitMessage(): MessageBase

  fun signalMessageAvailable()

  suspend fun size(): Int

  suspend fun clear()

  fun close()
}
