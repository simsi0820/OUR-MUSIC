package com.ourmusic.foundation

import org.junit.Assert.*
import org.junit.Test

class TidalOAuthPolicyTest {
    @Test fun registeredPublicClientFormat() {
        assertTrue(TidalOAuthPolicy.validClient("example-client_123"))
        assertFalse(TidalOAuthPolicy.validClient(""))
        assertFalse(TidalOAuthPolicy.validClient("https://example.com"))
        assertFalse(TidalOAuthPolicy.validClient("client secret"))
    }
    @Test fun pendingStateMustMatchClientAndTime() {
        val now=1_000_000L
        assertTrue(TidalOAuthPolicy.validPending("client","client","state","state",now-1,now))
        assertFalse(TidalOAuthPolicy.validPending("client","other","state","state",now-1,now))
        assertFalse(TidalOAuthPolicy.validPending("client","client","state","different",now-1,now))
        assertFalse(TidalOAuthPolicy.validPending("client","client",null,null,now-1,now))
        assertFalse(TidalOAuthPolicy.validPending("client","client","state","state",now-TidalOAuthPolicy.MAX_PENDING_MS-1,now))
        assertFalse(TidalOAuthPolicy.validPending("client","client","state","state",now+1,now))
    }
    @Test fun exactRedirectOnly() {
        assertTrue(TidalOAuthPolicy.validRedirect(TidalOAuthPolicy.REDIRECT+"?code=example&state=state"))
        assertFalse(TidalOAuthPolicy.validRedirect("https://oauth/callback"))
        assertFalse(TidalOAuthPolicy.validRedirect("com.ourmusic.foundation.tidal://other/callback"))
        assertFalse(TidalOAuthPolicy.validRedirect(TidalOAuthPolicy.REDIRECT+"/other"))
        assertFalse(TidalOAuthPolicy.validRedirect(TidalOAuthPolicy.REDIRECT+"#fragment"))
        assertFalse(TidalOAuthPolicy.validRedirect("com.ourmusic.foundation.tidal://user@oauth/callback"))
    }
}
