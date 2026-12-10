package me.manulcraft.manuldrugs.v2.cartel

import javax.script.ScriptEngineManager
import java.util.regex.Pattern

/**
 * Парсер и вычислитель формул опыта
 */
class ExperienceFormulaParser {
    private val engine = ScriptEngineManager().getEngineByName("JavaScript")
    
    /**
     * Вычисляет формулу с заменой переменных
     * @param formula Формула с переменными в фигурных скобках, например: "{next_level} * 10"
     * @param variables Map переменных: "next_level" -> 2.0
     * @return Результат вычисления формулы
     */
    fun evaluate(formula: String, variables: Map<String, Double>): Double {
        try {
            // Заменяем переменные в фигурных скобках на их значения
            var processedFormula = formula
            for ((key, value) in variables) {
                // Заменяем {key} на value
                processedFormula = processedFormula.replace("{$key}", value.toString())
            }
            
            // Удаляем оставшиеся фигурные скобки (если переменная не найдена, заменяем на 0)
            processedFormula = processedFormula.replace(Regex("\\{[^}]+\\}"), "0")
            
            // Заменяем ^ на ** для JavaScript (степень)
            processedFormula = processedFormula.replace("^", "**")
            
            // Вычисляем выражение
            val result = engine.eval(processedFormula)
            
            return when (result) {
                is Number -> result.toDouble()
                is Double -> result
                is Int -> result.toDouble()
                is Long -> result.toDouble()
                else -> {
                    val str = result.toString()
                    str.toDoubleOrNull() ?: 0.0
                }
            }
        } catch (e: Exception) {
            // В случае ошибки возвращаем 0 или логируем
            return 0.0
        }
    }
    
    /**
     * Проверяет, является ли строка валидной формулой
     */
    fun isValidFormula(formula: String): Boolean {
        return try {
            // Простая проверка: формула должна содержать хотя бы одну операцию или число
            formula.isNotBlank() && (formula.contains(Regex("[+\\-*/()]")) || formula.matches(Regex("\\d+(\\.\\d+)?")))
        } catch (e: Exception) {
            false
        }
    }
}

