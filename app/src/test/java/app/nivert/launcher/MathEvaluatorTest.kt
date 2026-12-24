package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathEvaluatorTest {
    @Test
    fun basicArithmeticAndPrecedence() {
        assertEquals("7", MathEvaluator.evaluate("1+2*3"))
        assertEquals("9", MathEvaluator.evaluate("(1+2)*3"))
        assertEquals("2.5", MathEvaluator.evaluate("5/2"))
        assertEquals("-3", MathEvaluator.evaluate("-(1+2)"))
    }

    @Test
    fun polishNotationAndUnicodeOperators() {
        assertEquals("3.5", MathEvaluator.evaluate("1,5 + 2"))
        assertEquals("12", MathEvaluator.evaluate("3 × 4"))
        assertEquals("2", MathEvaluator.evaluate("8 ÷ 4"))
        assertEquals("1", MathEvaluator.evaluate("3 − 2"))
    }

    @Test
    fun smartPercent() {
        assertEquals("123", MathEvaluator.evaluate("100+23%"))
        assertEquals("170", MathEvaluator.evaluate("200-15%"))
        assertEquals("0.5", MathEvaluator.evaluate("50%"))
    }

    @Test
    fun invalidInputReturnsNull() {
        assertNull(MathEvaluator.evaluate("1/0"))
        assertNull(MathEvaluator.evaluate("(1+2"))
        assertNull(MathEvaluator.evaluate("1..2+3"))
        assertNull(MathEvaluator.evaluate(""))
        assertNull(MathEvaluator.evaluate("2+"))
    }

    @Test
    fun looksLikeMathExpression() {
        assertTrue(MathEvaluator.looksLikeMathExpression("12*3"))
        assertFalse(MathEvaluator.looksLikeMathExpression("123"))
        assertFalse(MathEvaluator.looksLikeMathExpression("spotify"))
        assertFalse(MathEvaluator.looksLikeMathExpression("+"))
    }
}
