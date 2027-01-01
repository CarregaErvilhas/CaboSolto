package com.ocarroeletrico.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AnsweringTest {
    @Test fun `counts as the server does, and sends the text as it was written`() {
        assertEquals(3, answerLength(" a\u00e7\ud83d\ude80 \n"))
        assertEquals("""{"text":"Diz \"sim\"\nno ecrã"}""", answerBody(" Diz \"sim\"\nno ecrã "))
    }

    @Test fun `an app that may not answer is not one that was signed out`() {
        assertEquals(Unanswered.Scope, unanswered(403, "missing_scope"))
        assertEquals(Unanswered.SignIn, unanswered(401, "sign_in_required"))
        assertEquals(Unanswered.DailyLimit, unanswered(429, "daily_limit"))
        assertEquals(Unanswered.Gone, unanswered(404, "bad_target"))
        assertEquals(Unanswered.Text, unanswered(400, "bad_text"))
        assertEquals(Unanswered.Unavailable, unanswered(503, "unavailable"))
        assertEquals(Unanswered.Failed, unanswered(500, null))
        assertEquals(Unanswered.Failed, unanswered(405, "method_not_allowed"))
    }
}
