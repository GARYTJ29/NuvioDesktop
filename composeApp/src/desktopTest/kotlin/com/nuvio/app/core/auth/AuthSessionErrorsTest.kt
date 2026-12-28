package com.nuvio.app.core.auth

import java.io.IOException
import java.security.KeyStoreException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A true result erases the local account data, so only the server may cause one. */
class AuthSessionErrorsTest {
    @Test
    fun errorsWithoutAServerResponseNeverInvalidateTheSession() {
        val request = "HTTP request to https://api.nuvio.tv/auth/v1/user (GET) failed with message:"
        listOf(
            // The one that erased a user's data: "user" from the URL, "not found" from the keystore.
            IOException("$request Windows-ROOT not found", KeyStoreException("Windows-ROOT not found")),
            IOException("$request ", SSLHandshakeException("unable to find valid certification path")),
            IOException("$request host not found"),
            IOException("user not found"),
            IOException("invalid session: user does not exist"),
            IOException("foreign key auth.users"),
        ).forEach { error ->
            assertFalse(error.isInvalidSessionError(), "session: ${error.message}")
            assertFalse(error.isDeletedAccountError(), "account: ${error.message}")
            assertFalse(error.isInvalidRefreshError(), "refresh: ${error.message}")
        }
    }

    @Test
    fun serverFailuresDoNotInvalidateTheSession() {
        assertFalse(isInvalidSessionResponse(500, "user not found"))
        assertFalse(isDeletedAccountResponse(503, "user does not exist"))
        assertFalse(isInvalidSessionResponse(404, "not found"))
        assertFalse(isInvalidSessionResponse(429, "too many requests"))
    }

    @Test
    fun rejectionsFromTheServerStillDo() {
        assertTrue(isInvalidSessionResponse(401, ""))
        assertTrue(isInvalidSessionResponse(403, "session_not_found Session not found"))
        assertTrue(isInvalidSessionResponse(403, "user_not_found User from sub claim in JWT does not exist"))
        assertTrue(isDeletedAccountResponse(409, "violates foreign key constraint, key (user_id) is not present"))
    }
}
