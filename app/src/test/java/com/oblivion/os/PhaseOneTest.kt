package com.oblivion.os

import com.oblivion.os.apps.AppRegistry
import com.oblivion.os.apps.CalculatorState
import com.oblivion.os.window.WindowState
import org.junit.Assert.*
import org.junit.Test

class PhaseOneTest {
    @Test fun registryAndSearch() {
        assertEquals("calculator", AppRegistry.search("CALC").single().id)
        assertTrue(AppRegistry.search("browser").isEmpty())
        assertNull(AppRegistry.find("missing"))
    }
    @Test fun windowLifecycle() {
        val open = WindowState().open("calculator")
        assertEquals("calculator", open.activeId)
        val minimized = open.minimize("calculator")
        assertNull(minimized.activeId)
        assertTrue(minimized.windows.single().minimized)
        val restored = minimized.open("calculator")
        assertFalse(restored.windows.single().minimized)
        assertEquals(1, restored.open("calculator").windows.size)
        assertTrue(restored.close("calculator").windows.isEmpty())
        assertEquals(WindowState(), WindowState().open("unknown"))
    }
    @Test fun calculatorOperationsAndErrors() {
        fun calc(a: Char, op: String, b: Char) = CalculatorState().digit(a).operation(op).digit(b).result()
        assertEquals("5", calc('2', "+", '3').display)
        assertEquals("-1", calc('2', "−", '3').display)
        assertEquals("6", calc('2', "×", '3').display)
        assertEquals("0.5", calc('1', "÷", '2').display)
        assertTrue(calc('1', "÷", '0').error)
        assertEquals("1.2", CalculatorState().digit('1').digit('.').digit('.').digit('2').display)
        assertEquals("1", CalculatorState().digit('1').digit('2').backspace().display)
    }
}
