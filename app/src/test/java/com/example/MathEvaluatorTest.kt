package com.example

import com.example.agent.tools.MathEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathEvaluatorTest {

  @Test
  fun `evaluates precedence and parentheses accurately`() {
    val res = MathEvaluator.evaluate("(2 + 3) * 4 - 6 / 2").getOrThrow()
    assertEquals(17.0, res, 1e-6)
  }

  @Test
  fun `evaluates exponents, unary negation, and scientific functions`() {
    val powRes = MathEvaluator.evaluate("2 ^ 3 + sqrt(81) - abs(-5)").getOrThrow()
    assertEquals(12.0, powRes, 1e-6)

    val logRes = MathEvaluator.evaluate("log(1000) + ln(e)").getOrThrow()
    assertEquals(4.0, logRes, 1e-6)

    val trigRes = MathEvaluator.evaluate("round(cos(0) + sin(pi / 2))").getOrThrow()
    assertEquals(2.0, trigRes, 1e-6)
  }

  @Test
  fun `rejects division by zero and malformed syntax`() {
    assertTrue(MathEvaluator.evaluate("10 / (5 - 5)").isFailure)
    assertTrue(MathEvaluator.evaluate("sqrt(-9)").isFailure)
    assertTrue(MathEvaluator.evaluate("2 + * 3").isFailure)
    assertTrue(MathEvaluator.evaluate("unknown_fn(4)").isFailure)
    assertTrue(MathEvaluator.evaluate("   ").isFailure)
  }
}
