package com.example.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PromptHistoryStoreTest {
    @Test
    fun `records distinct recent prompts in most recently used order`() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).build()
        try {
            val store = database.promptHistoryStore()
            store.record(" first ")
            store.record("second")
            store.record("first")
            store.record("   ")
            assertEquals(listOf("first", "second"), store.history().first())
        } finally {
            database.close()
        }
    }
}
