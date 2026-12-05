package com.example.agent.tools

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure Kotlin recursive-descent arithmetic evaluator with zero script-engine or eval dependencies.
 * Supports +, -, *, /, %, ^, parentheses, pi, e, and sqrt/abs/round/sin/cos/tan/ln/log.
 */
object MathEvaluator {

  fun evaluate(expression: String): Result<Double> = runCatching {
    val clean = expression.trim()
    require(clean.isNotEmpty()) { "Expression cannot be empty." }
    require(clean.length <= 256) { "Expression is too long." }
    val parser = Parser(clean)
    val value = parser.parseExpression()
    parser.skipWhitespace()
    require(parser.isAtEnd()) { "Unexpected token at position ${parser.pos}: '${clean.substring(parser.pos)}'" }
    require(!value.isNaN() && !value.isInfinite()) { "Calculation resulted in undefined or infinite value." }
    value
  }

  fun formatResult(value: Double): String {
    val asLong = value.toLong()
    return if (value == asLong.toDouble() && abs(value) < 1e15) {
      asLong.toString()
    } else {
      val rounded = round(value * 1_000_000_000.0) / 1_000_000_000.0
      rounded.toBigDecimal().stripTrailingZeros().toPlainString()
    }
  }

  private class Parser(private val input: String) {
    var pos: Int = 0

    fun isAtEnd(): Boolean = pos >= input.length

    fun skipWhitespace() {
      while (pos < input.length && input[pos].isWhitespace()) pos++
    }

    fun parseExpression(): Double {
      var x = parseTerm()
      while (true) {
        skipWhitespace()
        x =
          when {
            match('+') -> x + parseTerm()
            match('-') -> x - parseTerm()
            else -> return x
          }
      }
    }

    private fun parseTerm(): Double {
      var x = parsePower()
      while (true) {
        skipWhitespace()
        x =
          when {
            match('*') -> x * parsePower()
            match('/') -> {
              val divisor = parsePower()
              require(divisor != 0.0) { "Division by zero." }
              x / divisor
            }
            match('%') -> {
              val divisor = parsePower()
              require(divisor != 0.0) { "Modulo by zero." }
              x % divisor
            }
            else -> return x
          }
      }
    }

    private fun parsePower(): Double {
      val base = parseUnary()
      skipWhitespace()
      return if (match('^')) base.pow(parsePower()) else base
    }

    private fun parseUnary(): Double {
      skipWhitespace()
      if (match('+')) return parseUnary()
      if (match('-')) return -parseUnary()
      return parsePrimary()
    }

    private fun parsePrimary(): Double {
      skipWhitespace()
      if (match('(')) {
        val x = parseExpression()
        skipWhitespace()
        require(match(')')) { "Missing closing parenthesis ')'." }
        return x
      }

      if (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) {
        val start = pos
        while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
        val token = input.substring(start, pos)
        return token.toDoubleOrNull() ?: error("Invalid number '$token'.")
      }

      if (pos < input.length && input[pos].isLetter()) {
        val start = pos
        while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '_')) pos++
        val ident = input.substring(start, pos).lowercase()
        return when (ident) {
          "pi" -> Math.PI
          "e" -> Math.E
          else -> {
            skipWhitespace()
            require(match('(')) { "Unknown identifier '$ident' or missing '(' for function call." }
            val arg = parseExpression()
            skipWhitespace()
            require(match(')')) { "Missing ')' after function '$ident'." }
            when (ident) {
              "sqrt" -> {
                require(arg >= 0.0) { "Square root of negative number is undefined in reals." }
                sqrt(arg)
              }
              "abs" -> abs(arg)
              "round" -> round(arg)
              "sin" -> sin(arg)
              "cos" -> cos(arg)
              "tan" -> tan(arg)
              "ln" -> {
                require(arg > 0.0) { "Logarithm argument must be positive." }
                ln(arg)
              }
              "log" -> {
                require(arg > 0.0) { "Logarithm argument must be positive." }
                log10(arg)
              }
              else -> error("Unsupported math function '$ident'.")
            }
          }
        }
      }

      val ch = if (pos < input.length) input[pos].toString() else "end of input"
      error("Unexpected character '$ch' at position $pos.")
    }

    private fun match(expected: Char): Boolean {
      if (pos < input.length && input[pos] == expected) {
        pos++
        return true
      }
      return false
    }
  }
}
