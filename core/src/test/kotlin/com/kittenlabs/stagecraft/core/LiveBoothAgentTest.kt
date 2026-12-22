package com.kittenlabs.stagecraft.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LiveBoothAgentTest {

    private class FakeTransport(
        private val responses: List<HttpResponse>,
    ) : LlmHttpTransport {
        val requests = mutableListOf<Triple<String, Map<String, String>, String>>()
        private var cursor = 0

        override fun postJson(
            url: String,
            headers: Map<String, String>,
            bodyJson: String,
            timeoutMs: Int,
        ): HttpResponse {
            requests.add(Triple(url, headers, bodyJson))
            check(cursor < responses.size) { "Unexpected extra LLM call #$cursor" }
            return responses[cursor++]
        }
    }

    @Test
    fun miniJsonRoundTripAndEscapes() {
        val original = MiniJson.obj(
            "name" to "KISSA \"CRAFT\"\nLine2",
            "count" to 4,
            "ratio" to 0.9,
            "ok" to true,
            "empty" to null,
            "items" to MiniJson.arr("a", 2, false, MiniJson.obj("nested" to "\u2605")),
        )
        val encoded = MiniJson.stringify(original)
        val decoded = MiniJson.parse(encoded).asObj()
        assertEquals("KISSA \"CRAFT\"\nLine2", decoded.str("name"))
        assertEquals(4, decoded.int("count"))
        assertEquals(0.9, decoded.num("ratio")!!, 1e-6)
        assertEquals(true, decoded.bool("ok"))
        assertTrue(decoded["empty"] is JsonNull)
        assertEquals("★", decoded.arr("items")!![3].asObj().str("nested"))
    }

    @Test
    fun missingApiKeyThrowsWithoutSilentFallback() {
        val agent = LiveBoothAgent(transport = FakeTransport(emptyList()))
        val state = ReplayFixtures.initialStateFor(ReplayFixtures.chipRescueEntry.id)
        try {
            agent.runLiveRescue(state, LiveAgentConfig(provider = LlmProvider.ANTHROPIC, apiKey = "   "))
            fail("Expected LiveAgentException for blank API key")
        } catch (ex: LiveAgentException) {
            assertEquals("MISSING_API_KEY", ex.code)
        }
    }

    @Test
    fun http401SurfacesErrorAndConfigToStringRedactsSecret() {
        val secret = "sk-test-super-secret-value-123"
        val cfg = LiveAgentConfig(provider = LlmProvider.OPENAI, apiKey = secret)
        assertFalse("toString must never leak API key", cfg.toString().contains(secret))
        assertTrue(cfg.toString().contains("***"))

        val transport = FakeTransport(
            listOf(HttpResponse(401, """{"error":{"message":"Invalid API key provided"}}""")),
        )
        val agent = LiveBoothAgent(transport = transport)
        val state = ReplayFixtures.initialStateFor(ReplayFixtures.chipRescueEntry.id)
        try {
            agent.runLiveRescue(state, cfg)
            fail("Expected LiveAgentException for HTTP 401")
        } catch (ex: LiveAgentException) {
            assertEquals("HTTP_401", ex.code)
            assertTrue(ex.message!!.contains("Invalid API key"))
            assertFalse(ex.message!!.contains(secret))
        }
    }

    @Test
    fun anthropicMultiTurnRescueExecutesToolsAndReachesPass() {
        val transport = FakeTransport(
            listOf(
                HttpResponse(
                    200,
                    """{"content":[{"type":"tool_use","id":"tu_1","name":"validate_layout","input":{}}]}""",
                ),
                HttpResponse(
                    200,
                    """{"content":[{"type":"tool_use","id":"tu_2","name":"list_candidate_slots","input":{"fixture_id":"c2"}}]}""",
                ),
                HttpResponse(
                    200,
                    """{"content":[{"type":"tool_use","id":"tu_3","name":"apply_slot_assignment","input":{"fixture_id":"c2","slot_id":"LEFT_FRONT"}}]}""",
                ),
                HttpResponse(
                    200,
                    """{"content":[{"type":"text","text":"Moved c2 to LEFT_FRONT. Layout passes validation."}]}""",
                ),
            ),
        )
        val agent = LiveBoothAgent(transport = transport)
        val initial = ReplayFixtures.initialStateFor(ReplayFixtures.chipRescueEntry.id)
        val cfg = LiveAgentConfig(provider = LlmProvider.ANTHROPIC, apiKey = "sk-ant-mock")

        val result = agent.runLiveRescue(initial, cfg)

        assertEquals(RunMode.LIVE_BYOK, result.mode)
        assertTrue(result.finalValidation.passed)
        assertFalse(result.notFoundUnderConservativeSearch)
        assertEquals("LEFT_FRONT", result.finalState.fixtures.first { it.id == "c2" }.slotId)
        assertEquals(3, result.traceSteps.size)
        assertEquals("validate_layout", result.traceSteps[0].toolName)
        assertEquals("list_candidate_slots", result.traceSteps[1].toolName)
        assertEquals("apply_slot_assignment", result.traceSteps[2].toolName)
        assertEquals("sk-ant-mock", transport.requests[0].second["x-api-key"])
        assertEquals("2023-06-01", transport.requests[0].second["anthropic-version"])
    }

    @Test
    fun openaiMultiTurnRescueSelfCorrectsInvalidSlotAndPasses() {
        val transport = FakeTransport(
            listOf(
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"role":"assistant","tool_calls":[{"id":"c1","type":"function","function":{"name":"apply_slot_assignment","arguments":"{\"fixture_id\":\"c2\",\"slot_id\":\"INVALID_SLOT\"}"}}]}}]}""",
                ),
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"role":"assistant","tool_calls":[{"id":"c2","type":"function","function":{"name":"apply_slot_assignment","arguments":"{\"fixture_id\":\"c2\",\"slot_id\":\"LEFT_FRONT\"}"}}]}}]}""",
                ),
                HttpResponse(
                    200,
                    """{"choices":[{"message":{"role":"assistant","content":"Corrected slot and passed."}}]}""",
                ),
            ),
        )
        val agent = LiveBoothAgent(transport = transport)
        val initial = ReplayFixtures.initialStateFor(ReplayFixtures.chipRescueEntry.id)
        val cfg = LiveAgentConfig(provider = LlmProvider.OPENAI, apiKey = "sk-openai-mock")

        val result = agent.runLiveRescue(initial, cfg)

        assertEquals(RunMode.LIVE_BYOK, result.mode)
        assertTrue(result.finalValidation.passed)
        val c2 = result.finalState.fixtures.first { it.id == "c2" }
        val expectedSlot = SlotCatalog.getSlot("LEFT_FRONT")
        assertEquals(expectedSlot.slotId, c2.slotId)
        assertEquals(expectedSlot.centerX, c2.centerX, 1e-6)
        assertEquals(expectedSlot.centerZ, c2.centerZ, 1e-6)
        assertTrue(transport.requests[1].third.contains("is invalid or occupied"))
        assertEquals("Bearer sk-openai-mock", transport.requests[0].second["Authorization"])
    }

    @Test
    fun overloadScenarioCallsProposeTradeoffsAndSurfacesVerifiedOptions() {
        val transport = FakeTransport(
            listOf(
                HttpResponse(
                    200,
                    """{"content":[{"type":"tool_use","id":"tu_1","name":"validate_layout","input":{}}]}""",
                ),
                HttpResponse(
                    200,
                    """{"content":[{"type":"tool_use","id":"tu_2","name":"propose_tradeoffs","input":{"reason":"all perimeter slots full"}}]}""",
                ),
                HttpResponse(
                    200,
                    """{"content":[{"type":"text","text":"Unable to keep all 8 fixtures at 1.10m; showing verified tradeoffs."}]}""",
                ),
            ),
        )
        val agent = LiveBoothAgent(transport = transport)
        val overload = ReplayFixtures.initialStateFor(ReplayFixtures.chipOverloadTradeoff.id)
        val cfg = LiveAgentConfig(provider = LlmProvider.ANTHROPIC, apiKey = "sk-ant-mock")

        val result = agent.runLiveRescue(overload, cfg)

        assertEquals(RunMode.LIVE_BYOK, result.mode)
        assertFalse(result.finalValidation.passed)
        assertTrue(result.notFoundUnderConservativeSearch)
        assertTrue(result.tradeoffs.isNotEmpty())
        assertTrue(result.tradeoffs.all { it.verifiedResult.passed })
        assertEquals("propose_tradeoffs", result.traceSteps[1].toolName)
    }
}
