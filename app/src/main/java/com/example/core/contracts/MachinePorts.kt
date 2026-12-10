package com.example.core.contracts

fun interface MachinePorts {
    suspend fun exec(request: ExecRequest): Outcome<ExecResult, TransportError>
}
