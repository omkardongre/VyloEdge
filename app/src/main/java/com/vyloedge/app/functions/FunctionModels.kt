package com.vyloedge.app.functions

/**
 * Data models for function calling system
 */

/**
 * Parameter definition for a function
 */
data class FunctionParameter(
    val name: String,
    val type: ParameterType,
    val description: String,
    val required: Boolean = true,
    val defaultValue: String? = null
)

enum class ParameterType {
    STRING,
    INTEGER,
    BOOLEAN,
    TIME,      // Format: HH:mm
    DATE,      // Format: yyyy-MM-dd
    DURATION   // Format: minutes as integer
}

/**
 * Function definition with metadata and executor
 */
data class FunctionDefinition(
    val name: String,
    val description: String,
    val parameters: List<FunctionParameter>,
    val category: FunctionCategory
)

enum class FunctionCategory {
    ALARM,
    COMMUNICATION,
    CALENDAR,
    MEDIA,
    SYSTEM,
    NOTES
}

/**
 * Parsed function call from LLM response
 */
data class FunctionCall(
    val functionName: String,
    val parameters: Map<String, Any>
)

/**
 * Result of function execution
 */
sealed class FunctionResult {
    data class Success(
        val message: String,
        val data: Map<String, Any>? = null
    ) : FunctionResult()
    
    data class Error(
        val message: String,
        val errorCode: ErrorCode
    ) : FunctionResult()
    
    data class PermissionRequired(
        val permission: String,
        val message: String
    ) : FunctionResult()
    
    data class Confirmation(
        val message: String,
        val functionCall: FunctionCall
    ) : FunctionResult()
}

enum class ErrorCode {
    INVALID_PARAMETERS,
    PERMISSION_DENIED,
    FUNCTION_NOT_FOUND,
    EXECUTION_FAILED,
    PARSE_ERROR,
    APP_NOT_INSTALLED
}

/**
 * LLM response containing function call or text
 */
sealed class LLMResponse {
    data class FunctionCallResponse(val functionCall: FunctionCall) : LLMResponse()
    data class TextResponse(val text: String) : LLMResponse()
    data class Error(val message: String) : LLMResponse()
}
