package com.jlees.mibudget.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthPkceTest {

    @Test
    fun `code verifier and challenge are URL-safe and deterministic`() {
        val v1 = OAuthPkce.generateCodeVerifier()
        val v2 = OAuthPkce.generateCodeVerifier()
        assertNotEquals(v1, v2)
        assertTrue(v1.length >= 43)

        val c1 = OAuthPkce.codeChallengeS256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        // RFC 7636 Appendix B test vector
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", c1)
    }

    @Test
    fun `buildAuthUrl encodes scopes and PKCE parameters`() {
        val url = OAuthPkce.buildAuthUrl(
            authEndpoint = "https://accounts.google.com/o/oauth2/v2/auth",
            clientId = "abc-123",
            scopes = "scope1 scope2",
            state = "xyz",
            codeVerifier = "verifier123",
        )
        assertTrue(url.contains("client_id=abc-123"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("state=xyz"))
        assertTrue(url.contains("redirect_uri=moneymap%3A%2F%2Foauth2redirect"))
    }

    @Test
    fun `parseQueryParams decodes authorization code and state`() {
        val params = OAuthPkce.parseQueryParams("moneymap://oauth2redirect?code=4%2F0abc&state=st_1#frag")
        assertEquals("4/0abc", params["code"])
        assertEquals("st_1", params["state"])
    }
}
