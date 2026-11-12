package org.icpclive.resolver.auth

import java.security.SecureRandom
import kotlin.io.encoding.Base64

enum class Role {
    HOST,
    VIEWER,
}

class ResolverAuth(
    private val hostPassword: String? = null,
    private val viewPassword: String? = null,
) {
    private val tokens = Role.entries.associateWith { generateToken() }

    /** Whether a screen in this role has to type a password. */
    fun passwordRequired(role: Role): Boolean = passwordOf(role) != null

    /** The token for [role], or null when [password] does not open it. */
    fun signIn(
        role: Role,
        password: String?,
    ): String? {
        if (!passwordRequired(role)) return tokens.getValue(role)
        if (password == null) return null
        if (accepted(role).none { constantTimeEquals(password, it) }) return null
        return tokens.getValue(role)
    }

    /** What a screen holding [token] may do, or null when it may not even watch. */
    fun roleOf(token: String?): Role? =
        when {
            token != null && constantTimeEquals(token, tokens.getValue(Role.HOST)) -> Role.HOST
            token != null && constantTimeEquals(token, tokens.getValue(Role.VIEWER)) -> Role.VIEWER
            !passwordRequired(Role.VIEWER) -> Role.VIEWER
            else -> null
        }

    private fun passwordOf(role: Role): String? =
        when (role) {
            Role.HOST -> hostPassword
            Role.VIEWER -> viewPassword
        }

    private fun accepted(role: Role): List<String> =
        when (role) {
            Role.HOST -> listOfNotNull(hostPassword)
            Role.VIEWER -> listOfNotNull(viewPassword, hostPassword)
        }

    private companion object {
        @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
        fun generateToken(): String {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return Base64.UrlSafe.encode(bytes).trimEnd('=')
        }

        fun constantTimeEquals(
            a: String,
            b: String,
        ): Boolean {
            var diff = a.length xor b.length
            for (i in 0 until minOf(a.length, b.length)) {
                diff = diff or (a[i].code xor b[i].code)
            }
            return diff == 0
        }
    }
}
