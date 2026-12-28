package com.nuvio.app.core.auth

import io.github.jan.supabase.exceptions.RestException

private val invalidSessionMarkers = listOf(
    "session not found",
    "session_not_found",
    "invalid session",
    "invalid token",
    "invalid jwt",
    "user not found",
    "user does not exist",
)

private val invalidRefreshMarkers = listOf(
    "invalid refresh token",
    "refresh token is not valid",
    "refresh token not found",
    "refresh_token_not_found",
    "invalid_grant",
    "session not found",
    "session_not_found",
    "invalid session",
)

internal inline fun <reified T : Throwable> Throwable.findCause(): T? {
    var current: Throwable? = this
    while (current != null) {
        if (current is T) return current
        current = current.cause
    }
    return null
}

internal fun Throwable.isJwtExpiredError(): Boolean = "jwt expired" in authMessages()

/**
 * Callers erase the local account data when these are true, so only a rejection from the server
 * counts. An error without a response (no network, a certificate or proxy problem) says nothing
 * about the account, whatever its text happens to contain.
 */
internal fun Throwable.isInvalidSessionError(): Boolean {
    val response = findCause<RestException>() ?: return false
    return isInvalidSessionResponse(response.statusCode, response.serverText())
}

internal fun Throwable.isDeletedAccountError(): Boolean {
    val response = findCause<RestException>() ?: return false
    return isDeletedAccountResponse(response.statusCode, response.serverText())
}

internal fun isInvalidSessionResponse(statusCode: Int, serverText: String): Boolean {
    if (statusCode == 401) return true
    if (statusCode !in 400..499) return false
    val text = serverText.lowercase()
    return invalidSessionMarkers.any(text::contains) || isDeletedAccountResponse(statusCode, text)
}

internal fun isDeletedAccountResponse(statusCode: Int, serverText: String): Boolean {
    if (statusCode !in 400..499) return false
    val text = serverText.lowercase()
    return (
        "user" in text &&
            ("does not exist" in text || "not found" in text || "deleted" in text)
        ) || (
        "foreign key" in text &&
            ("auth.users" in text || "user_id" in text)
        )
}

/** What the server said. Not the exception's message, which also holds the request URL (".../user"). */
private fun RestException.serverText(): String = "$error ${description.orEmpty()}"

internal fun Throwable.isInvalidRefreshError(): Boolean {
    val statusCode = findCause<RestException>()?.statusCode ?: return false
    if (statusCode !in setOf(400, 401, 403)) return false
    val messages = authMessages()
    return invalidRefreshMarkers.any(messages::contains)
}

private fun Throwable.authMessages(): String = buildString {
    var current: Throwable? = this@authMessages
    while (current != null) {
        append(current.message.orEmpty())
        append(' ')
        if (current is RestException) {
            append(current.error)
            append(' ')
            append(current.description.orEmpty())
            append(' ')
        }
        current = current.cause
    }
}.lowercase()
