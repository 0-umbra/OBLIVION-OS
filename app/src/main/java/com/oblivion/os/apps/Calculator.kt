package com.oblivion.os.apps

import java.math.BigDecimal
import java.math.MathContext

/** A deliberately limited two-operand calculator; no expression evaluation. */
data class CalculatorState(
    val display: String = "0", val left: String? = null, val operator: String? = null,
    val enteringRight: Boolean = false, val error: Boolean = false
) {
    fun digit(char: Char): CalculatorState {
        if (char !in '0'..'9' && char != '.') return this
        val current = if (error || enteringRight) "0" else display
        if (char == '.' && current.contains('.')) return this
        if (current.length >= 18) return this
        val next = if (char == '.') "$current." else if (current == "0") char.toString() else "$current$char"
        return copy(display = next, left = if (error) null else left, operator = if (error) null else operator, enteringRight = false, error = false)
    }
    fun backspace(): CalculatorState = if (error) CalculatorState() else if (enteringRight) this else copy(display = display.dropLast(1).let { if (it.isEmpty() || it == "-") "0" else it })
    fun operation(op: String): CalculatorState {
        if (op !in listOf("+", "−", "×", "÷") || error) return this
        val base = if (operator != null && !enteringRight) result() else this
        if (base.error) return base
        return base.copy(left = base.display, operator = op, enteringRight = true)
    }
    fun result(): CalculatorState {
        val op = operator ?: return this
        if (enteringRight || error) return this
        return try {
            val a = BigDecimal(left ?: return this); val b = BigDecimal(display)
            val r = when (op) { "+" -> a.add(b); "−" -> a.subtract(b); "×" -> a.multiply(b); "÷" -> a.divide(b, MathContext.DECIMAL64); else -> return this }
            CalculatorState(display = r.stripTrailingZeros().toPlainString())
        } catch (_: ArithmeticException) { CalculatorState(display = "Error", error = true) }
          catch (_: NumberFormatException) { CalculatorState(display = "Error", error = true) }
    }
}
