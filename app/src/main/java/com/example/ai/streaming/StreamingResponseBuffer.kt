package com.example.ai.streaming

class StreamingResponseBuffer {
  private val builder = StringBuilder()

  fun append(delta: String): String {
    builder.append(delta)
    return builder.toString()
  }

  fun currentText(): String = builder.toString()

  fun clear() {
    builder.clear()
  }
}
