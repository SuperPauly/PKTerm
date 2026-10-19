package com.example

import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
  @Test
  fun testHostKeyApi() {
    val jsch = com.jcraft.jsch.JSch()
    val repo = jsch.hostKeyRepository
    assertNotNull(repo)
    // Check constructors
    val constructors = com.jcraft.jsch.HostKey::class.java.constructors
    for (c in constructors) {
      println("Constructor: " + c.toString())
    }
  }
}
