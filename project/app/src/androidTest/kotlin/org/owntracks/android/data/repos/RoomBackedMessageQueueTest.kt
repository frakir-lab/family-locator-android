package org.owntracks.android.data.repos

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.owntracks.android.model.CommandAction
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageCmd
import org.owntracks.android.model.messages.MessageLocation

@RunWith(AndroidJUnit4::class)
class RoomBackedMessageQueueTest {
  private lateinit var queue: RoomBackedMessageQueue
  private val parser = Parser(null)
  private val random = Random(1)

  @Before
  fun setup() {
    InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase("message_queue")
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    queue = RoomBackedMessageQueue(100, context, parser, Dispatchers.IO)
  }

  @After
  fun teardown() {
    runBlocking { queue.clear() }
    queue.close()
  }

  private fun generateRandomMessageLocation(): MessageLocation {
    return MessageLocation().apply {
      longitude = random.nextDouble()
      latitude = random.nextDouble()
      accuracy = random.nextInt()
      timestamp = System.currentTimeMillis() / 1000
      trackerId = "te"
    }
  }

  @Test
  fun givenAnEmptyQueueWhenDequeuingThenNullIsReturned() = runBlocking {
    queue.initialize(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir)
    val result = queue.dequeue()
    assertNull(result)
  }

  @Test
  fun givenAnEmptyQueueWhenAddingAnItemTheQueueSizeIs1() = runBlocking {
    queue.initialize(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir)
    val message = generateRandomMessageLocation()
    val added = queue.enqueue(message)
    assertTrue(added)
    assertEquals(1, queue.size())
  }

  @Test
  fun givenWaitingMessagesWhenDequeuingThenTheNewestComesFirst() = runBlocking {
    queue.initialize(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir)
    val messages = List(3) { generateRandomMessageLocation() }
    messages.forEach { queue.enqueue(it) }
    messages.reversed().forEach {
      assertEquals(it.longitude, (queue.dequeue() as MessageLocation).longitude, 0.0001)
    }
    assertNull(queue.dequeue())
  }

  @Test
  fun givenAFailedMessageWhenRequeuedThenNewerOnesGoFirstAndCloseLocationsAreThinned() =
      runBlocking {
        queue.initialize(
            ApplicationProvider.getApplicationContext<android.content.Context>().filesDir,
        )
        queue.enqueue(MessageCmd().apply { action = CommandAction.REPORT_LOCATION })
        queue.enqueue(generateRandomMessageLocation())
        val failed = queue.dequeue()!!
        val newer = generateRandomMessageLocation()
        queue.enqueue(newer)
        assertTrue(queue.requeue(failed))
        // The failed location was made in the same second as the newer one, so only the newer is kept.
        assertEquals(2, queue.size())
        assertEquals(newer.longitude, (queue.dequeue() as MessageLocation).longitude, 0.0001)
        assertTrue(queue.dequeue() is MessageCmd)
      }

  @Test
  fun givenAFullQueueWhenDroppingThenTheOldestGoes() = runBlocking {
    queue.initialize(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir)
    val messages = List(2) { generateRandomMessageLocation() }
    messages.forEach { queue.enqueue(it) }
    assertTrue(queue.dropOldest())
    assertEquals(1, queue.size())
    assertEquals(messages[1].longitude, (queue.dequeue() as MessageLocation).longitude, 0.0001)
  }

  @Test
  fun givenMessageCmdWithTopicWhenPersistedAndRestoredThenTopicIsSurvived() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    queue.initialize(context.filesDir)

    val cmd =
        MessageCmd().apply {
          topic = "owntracks/friend/phone/cmd"
          action = CommandAction.REPORT_LOCATION
        }
    queue.enqueue(cmd)
    queue.close()

    // Recreate queue to simulate app restart / dequeue from persisted storage
    val queue2 = RoomBackedMessageQueue(100, context, parser, Dispatchers.IO)
    queue2.initialize(context.filesDir)
    val dequeued = queue2.dequeue() as MessageCmd
    assertEquals("owntracks/friend/phone/cmd", dequeued.topic)
    assertEquals(CommandAction.REPORT_LOCATION, dequeued.action)
    queue2.close()
  }

  @Test
  fun givenMessageCmdWithTopicWhenRequeuedAndRestoredThenTopicIsSurvived() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    queue.initialize(context.filesDir)

    val cmd =
        MessageCmd().apply {
          topic = "owntracks/friend/phone/cmd"
          action = CommandAction.REPORT_LOCATION
        }
    queue.requeue(cmd)
    queue.close()

    val queue2 = RoomBackedMessageQueue(100, context, parser, Dispatchers.IO)
    queue2.initialize(context.filesDir)
    val dequeued = queue2.dequeue() as MessageCmd
    assertEquals("owntracks/friend/phone/cmd", dequeued.topic)
    assertEquals(CommandAction.REPORT_LOCATION, dequeued.action)
    queue2.close()
  }
}
