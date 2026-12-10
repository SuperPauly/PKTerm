package com.example.core.contracts

import kotlinx.coroutines.flow.Flow

interface PromptHistoryStore {
    fun history(): Flow<List<String>>

    suspend fun record(prompt: String)
}
