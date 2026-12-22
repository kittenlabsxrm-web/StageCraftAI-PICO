package com.kittenlabs.stagecraft.core

// Multi-turn frontier-model tool-calling agent for StageCraft AI (Anthropic Messages API + OpenAI Chat Completions API).
// FORBIDDEN: LLM writes final coordinates. All spatial mutations execute via BoothTools + SlotCatalog.
class LiveBoothAgent(
    private val tools: BoothTools = BoothTools(),
    private val transport: LlmHttpTransport = JdkHttpTransport(),
) {

    companion object {
        private const val ANTHROPIC_VERSION = "2023-06-01"

        private val SYSTEM_PROMPT = """
            You are StageCraft AI, a spatial booth-layout repair assistant operating on a 4.0m x 3.2m specialty coffee pop-up booth ("KISSA CRAFT").
            CRITICAL RULES:
            - You NEVER output or invent raw (x, z) coordinates.
            - You may ONLY inspect and modify the booth by calling the provided deterministic tools:
              1. validate_layout: Check bounds, overlaps, entrance clearance, and conservative 10cm inflated-grid BFS corridor path.
              2. list_candidate_slots: Find open valid named slot IDs for a given fixture_id.
              3. apply_slot_assignment: Move fixture_id to a valid named slot_id and immediately re-validate.
              4. propose_tradeoffs: When no valid layout exists under conservative search, compute pre-verified tradeoff options.
            - Always call validate_layout first. Fix blocking fixtures by moving them to open slots returned by list_candidate_slots.
            - Stop as soon as validate_layout reports passed=true, or call propose_tradeoffs if no single-fixture moves can clear the path.
            - Respond briefly with a plain summary of what you moved and whether the check passed.
        """.trimIndent()
    }

    private data class ToolCallSpec(val id: String, val name: String, val input: JsonObj)

    private class RunContext(
        var currentState: LayoutState,
        val trace: MutableList<AgentTraceStep> = mutableListOf(),
        var stepCounter: Int = 1,
        var proposedTradeoffs: List<TradeoffOption> = emptyList(),
        val onStep: (AgentTraceStep, LayoutState) -> Unit,
    ) {
        fun record(step: AgentTraceStep) {
            trace.add(step)
            onStep(step, currentState)
        }
    }

    fun runLiveRescue(
        initialState: LayoutState,
        config: LiveAgentConfig,
        onStep: (AgentTraceStep, LayoutState) -> Unit = { _, _ -> },
    ): AgentRunResult {
        val key = config.apiKey.trim()
        if (key.isEmpty()) {
            throw LiveAgentException(
                code = "MISSING_API_KEY",
                message = "No API key provided. Open Settings to add a key for ${config.provider.shortName} or switch to REPLAY.",
            )
        }
        val endpoint = config.endpointUrl.trim().ifEmpty { config.provider.defaultEndpoint }
        val model = config.model.trim().ifEmpty { config.provider.defaultModel }
        val initialValidation = tools.validateLayout(initialState)
        val ctx = RunContext(currentState = initialState, onStep = onStep)
        val userPrompt = buildUserPrompt(initialState, initialValidation, config.customPrompt)

        val finalSummary = when (config.provider) {
            LlmProvider.ANTHROPIC -> runAnthropicLoop(endpoint, key, model, userPrompt, config, ctx)
            LlmProvider.OPENAI -> runOpenAiLoop(endpoint, key, model, userPrompt, config, ctx)
        }

        // Single source of truth: always re-verify final state locally with :core GeometryEngine.
        val finalValidation = tools.validateLayout(ctx.currentState)
        if (ctx.trace.none { it.toolName == "validate_layout" }) {
            ctx.record(
                AgentTraceStep(
                    stepIndex = ctx.stepCounter++,
                    toolName = "validate_layout",
                    argsSummary = "v${ctx.currentState.version}, final check",
                    resultSummary = formatValidation(finalValidation),
                    resultingLayoutVersion = ctx.currentState.version,
                    validationPassed = finalValidation.passed,
                ),
            )
        }

        val tradeoffs = if (finalValidation.passed) {
            emptyList()
        } else if (ctx.proposedTradeoffs.isNotEmpty()) {
            ctx.proposedTradeoffs
        } else {
            tools.buildVerifiedTradeoffs(ctx.currentState)
        }

        return AgentRunResult(
            mode = RunMode.LIVE_BYOK,
            modelLabel = "${config.provider.shortName} · $model",
            chipId = initialState.constraint.id,
            initialState = initialState,
            initialValidation = initialValidation,
            traceSteps = ctx.trace.toList(),
            finalState = ctx.currentState,
            finalValidation = finalValidation,
            notFoundUnderConservativeSearch = !finalValidation.passed,
            tradeoffs = tradeoffs,
            notice = finalSummary.takeIf { it.isNotBlank() }
                ?: if (!finalValidation.passed) {
                    "Not found under conservative grid search. Choose a verified tradeoff below."
                } else {
                    null
                },
        )
    }

    private fun runAnthropicLoop(
        endpoint: String,
        apiKey: String,
        model: String,
        userPrompt: String,
        config: LiveAgentConfig,
        ctx: RunContext,
    ): String {
        val messages = mutableListOf<JsonValue>(
            MiniJson.obj("role" to "user", "content" to userPrompt),
        )
        val headers = mapOf(
            "x-api-key" to apiKey,
            "anthropic-version" to ANTHROPIC_VERSION,
            "content-type" to "application/json",
        )
        val toolDefs = buildAnthropicTools()

        repeat(config.maxTurns) {
            val reqBody = MiniJson.stringify(
                MiniJson.obj(
                    "model" to model,
                    "max_tokens" to 1024,
                    "system" to SYSTEM_PROMPT,
                    "tools" to toolDefs,
                    "messages" to JsonArr(messages),
                ),
            )
            val resp = transport.postJson(endpoint, headers, reqBody, config.timeoutMs)
            ensureOk(resp, config.provider)

            val root = parseJsonObj(resp.body, "Anthropic response")
            val content = root.arr("content")?.items.orEmpty()
            messages.add(MiniJson.obj("role" to "assistant", "content" to JsonArr(content)))

            val toolCalls = mutableListOf<ToolCallSpec>()
            val texts = mutableListOf<String>()
            for (block in content) {
                val obj = block as? JsonObj ?: continue
                when (obj.str("type")) {
                    "tool_use" -> {
                        val id = obj.str("id") ?: "call_${ctx.stepCounter}"
                        val name = obj.str("name") ?: continue
                        val input = obj.obj("input") ?: JsonObj(emptyMap())
                        toolCalls.add(ToolCallSpec(id, name, input))
                    }
                    "text" -> obj.str("text")?.trim()?.takeIf { it.isNotEmpty() }?.let { texts.add(it) }
                }
            }

            if (toolCalls.isEmpty()) {
                return texts.joinToString(" ").trim()
            }

            val resultBlocks = toolCalls.map { call ->
                val resultJson = executeTool(call.name, call.input, ctx)
                MiniJson.obj(
                    "type" to "tool_result",
                    "tool_use_id" to call.id,
                    "content" to resultJson,
                )
            }
            messages.add(MiniJson.obj("role" to "user", "content" to JsonArr(resultBlocks)))
        }

        throw LiveAgentException(
            code = "MAX_TURNS_EXCEEDED",
            message = "Agent exceeded ${config.maxTurns} tool-calling turns without finishing.",
        )
    }

    private fun runOpenAiLoop(
        endpoint: String,
        apiKey: String,
        model: String,
        userPrompt: String,
        config: LiveAgentConfig,
        ctx: RunContext,
    ): String {
        val messages = mutableListOf<JsonValue>(
            MiniJson.obj("role" to "system", "content" to SYSTEM_PROMPT),
            MiniJson.obj("role" to "user", "content" to userPrompt),
        )
        val headers = mapOf(
            "Authorization" to "Bearer $apiKey",
            "content-type" to "application/json",
        )
        val toolDefs = buildOpenAiTools()

        repeat(config.maxTurns) {
            val reqBody = MiniJson.stringify(
                MiniJson.obj(
                    "model" to model,
                    "messages" to JsonArr(messages),
                    "tools" to toolDefs,
                    "tool_choice" to "auto",
                ),
            )
            val resp = transport.postJson(endpoint, headers, reqBody, config.timeoutMs)
            ensureOk(resp, config.provider)

            val root = parseJsonObj(resp.body, "OpenAI response")
            val msg = root.arr("choices")?.items?.firstOrNull()?.asObj()?.obj("message")
                ?: throw LiveAgentException("PARSE_ERROR", "Missing choices[0].message in OpenAI response.")
            messages.add(msg)

            val rawCalls = msg.arr("tool_calls")?.items.orEmpty()
            if (rawCalls.isEmpty()) {
                return msg.str("content")?.trim().orEmpty()
            }

            for (raw in rawCalls) {
                val obj = raw as? JsonObj ?: continue
                val id = obj.str("id") ?: "call_${ctx.stepCounter}"
                val fn = obj.obj("function") ?: continue
                val name = fn.str("name") ?: continue
                val argsText = fn.str("arguments") ?: "{}"
                val inputObj = runCatching { MiniJson.parse(argsText).asObj() }.getOrElse { JsonObj(emptyMap()) }
                val resultJson = executeTool(name, inputObj, ctx)
                messages.add(
                    MiniJson.obj(
                        "role" to "tool",
                        "tool_call_id" to id,
                        "content" to resultJson,
                    ),
                )
            }
        }

        throw LiveAgentException(
            code = "MAX_TURNS_EXCEEDED",
            message = "Agent exceeded ${config.maxTurns} tool-calling turns without finishing.",
        )
    }

    private fun executeTool(name: String, input: JsonObj, ctx: RunContext): String = when (name) {
        "validate_layout" -> {
            val v = tools.validateLayout(ctx.currentState)
            ctx.record(
                AgentTraceStep(
                    stepIndex = ctx.stepCounter++,
                    toolName = "validate_layout",
                    argsSummary = "v${ctx.currentState.version}, minCorridor=${fmt(ctx.currentState.constraint.minCorridorWidthM)}m",
                    resultSummary = formatValidation(v),
                    resultingLayoutVersion = ctx.currentState.version,
                    validationPassed = v.passed,
                ),
            )
            MiniJson.stringify(
                MiniJson.obj(
                    "layoutVersion" to v.layoutVersion,
                    "passed" to v.passed,
                    "summaryCode" to v.summaryCode.name,
                    "minCorridorWidthM" to v.minCorridorWidthM,
                    "fixturesPlaced" to v.fixturesPlaced,
                    "blockingFixtureIds" to v.blockingFixtureIds,
                    "entranceBlocked" to v.entranceBlocked,
                    "pathCells" to v.pathCells.size,
                ),
            )
        }

        "list_candidate_slots" -> {
            val fixtureId = input.str("fixture_id")?.trim().orEmpty()
            val fixture = ctx.currentState.fixtures.find { it.id == fixtureId }
            if (fixture == null) {
                val validIds = ctx.currentState.fixtures.map { it.id }
                MiniJson.stringify(
                    MiniJson.obj(
                        "ok" to false,
                        "error" to "Unknown fixture_id '$fixtureId'. Valid IDs: $validIds",
                    ),
                )
            } else {
                val candidates = tools.listCandidateSlots(ctx.currentState, fixtureId)
                val v = tools.validateLayout(ctx.currentState)
                ctx.record(
                    AgentTraceStep(
                        stepIndex = ctx.stepCounter++,
                        toolName = "list_candidate_slots",
                        argsSummary = "fixture=$fixtureId",
                        resultSummary = "${candidates.size} open slots: ${candidates.take(4).joinToString(",") { it.slotId }}",
                        resultingLayoutVersion = ctx.currentState.version,
                        validationPassed = v.passed,
                    ),
                )
                MiniJson.stringify(
                    MiniJson.obj(
                        "ok" to true,
                        "fixtureId" to fixtureId,
                        "currentSlotId" to fixture.slotId,
                        "candidates" to MiniJson.arrOf(
                            candidates.map { slot ->
                                MiniJson.obj(
                                    "slotId" to slot.slotId,
                                    "label" to slot.label,
                                    "zone" to slot.zone.name,
                                )
                            },
                        ),
                    ),
                )
            }
        }

        "apply_slot_assignment" -> {
            val fixtureId = input.str("fixture_id")?.trim().orEmpty()
            val slotId = input.str("slot_id")?.trim().orEmpty()
            val fixture = ctx.currentState.fixtures.find { it.id == fixtureId }
            val candidates = if (fixture != null) tools.listCandidateSlots(ctx.currentState, fixtureId) else emptyList()
            when {
                fixture == null -> MiniJson.stringify(
                    MiniJson.obj("ok" to false, "error" to "Unknown fixture_id '$fixtureId'."),
                )
                candidates.none { it.slotId == slotId } -> {
                    val allowed = candidates.map { it.slotId }
                    MiniJson.stringify(
                        MiniJson.obj(
                            "ok" to false,
                            "error" to "Slot '$slotId' is invalid or occupied for $fixtureId. Open slots: $allowed",
                        ),
                    )
                }
                else -> {
                    val fromSlot = fixture.slotId
                    ctx.currentState = tools.applySlotAssignment(ctx.currentState, fixtureId, slotId)
                    val v = tools.validateLayout(ctx.currentState)
                    ctx.record(
                        AgentTraceStep(
                            stepIndex = ctx.stepCounter++,
                            toolName = "apply_slot_assignment",
                            argsSummary = "fixture=$fixtureId, slot=$slotId",
                            resultSummary = formatValidation(v),
                            movedFixtureId = fixtureId,
                            fromSlotId = fromSlot,
                            toSlotId = slotId,
                            resultingLayoutVersion = ctx.currentState.version,
                            validationPassed = v.passed,
                        ),
                    )
                    MiniJson.stringify(
                        MiniJson.obj(
                            "ok" to true,
                            "movedFixtureId" to fixtureId,
                            "fromSlotId" to fromSlot,
                            "toSlotId" to slotId,
                            "layoutVersion" to v.layoutVersion,
                            "passed" to v.passed,
                            "summaryCode" to v.summaryCode.name,
                            "blockingFixtureIds" to v.blockingFixtureIds,
                        ),
                    )
                }
            }
        }

        "propose_tradeoffs" -> {
            val reason = input.str("reason")?.trim().orEmpty().ifEmpty { "conservative search exhausted" }
            val options = tools.buildVerifiedTradeoffs(ctx.currentState)
            ctx.proposedTradeoffs = options
            ctx.record(
                AgentTraceStep(
                    stepIndex = ctx.stepCounter++,
                    toolName = "propose_tradeoffs",
                    argsSummary = reason.take(40),
                    resultSummary = "${options.size} verified options",
                    resultingLayoutVersion = ctx.currentState.version,
                    validationPassed = false,
                ),
            )
            MiniJson.stringify(
                MiniJson.obj(
                    "ok" to true,
                    "options" to MiniJson.arrOf(
                        options.map { opt ->
                            MiniJson.obj(
                                "id" to opt.id,
                                "label" to opt.label,
                                "rationale" to opt.rationale,
                                "verifiedPassed" to opt.verifiedResult.passed,
                            )
                        },
                    ),
                ),
            )
        }

        else -> MiniJson.stringify(
            MiniJson.obj("ok" to false, "error" to "Unknown tool '$name'."),
        )
    }

    private fun buildUserPrompt(
        state: LayoutState,
        validation: ValidationResult,
        customPrompt: String,
    ): String {
        val fixturesSummary = state.fixtures.joinToString("\n") {
            "- id=${it.id}, kind=${it.kind.name}, label=${it.label}, slot=${it.slotId}"
        }
        val extra = customPrompt.trim().takeIf { it.isNotEmpty() }?.let { "\nUser request: $it\n" }.orEmpty()
        return """
            Scenario: ${state.constraint.chipLabel}
            Goal: ${state.constraint.description}
            Required minimum corridor width: ${fmt(state.constraint.minCorridorWidthM)}m
            Current status: ${validation.summaryCode} (blocking=${validation.blockingFixtureIds})
            Fixtures:
            $fixturesSummary
            $extra
            Call validate_layout, inspect candidate slots, move blocking fixtures using apply_slot_assignment, and verify PASS (or call propose_tradeoffs if impossible).
        """.trimIndent()
    }

    private fun buildAnthropicTools(): JsonArr = MiniJson.arr(
        toolDefAnthropic(
            "validate_layout",
            "Run deterministic AABB and conservative 10cm grid corridor validation on the current layout.",
            MiniJson.obj("type" to "object", "properties" to MiniJson.obj()),
        ),
        toolDefAnthropic(
            "list_candidate_slots",
            "List open valid named slots for a specific fixture_id (never returns raw coordinates).",
            MiniJson.obj(
                "type" to "object",
                "properties" to MiniJson.obj(
                    "fixture_id" to MiniJson.obj("type" to "string", "description" to "ID of the fixture to inspect"),
                ),
                "required" to MiniJson.arr("fixture_id"),
            ),
        ),
        toolDefAnthropic(
            "apply_slot_assignment",
            "Move a fixture to an open named slot_id and re-validate the booth.",
            MiniJson.obj(
                "type" to "object",
                "properties" to MiniJson.obj(
                    "fixture_id" to MiniJson.obj("type" to "string"),
                    "slot_id" to MiniJson.obj("type" to "string"),
                ),
                "required" to MiniJson.arr("fixture_id", "slot_id"),
            ),
        ),
        toolDefAnthropic(
            "propose_tradeoffs",
            "Generate pre-verified tradeoff options when no valid layout exists under conservative search.",
            MiniJson.obj(
                "type" to "object",
                "properties" to MiniJson.obj(
                    "reason" to MiniJson.obj("type" to "string"),
                ),
            ),
        ),
    )

    private fun toolDefAnthropic(name: String, desc: String, schema: JsonObj): JsonObj = MiniJson.obj(
        "name" to name,
        "description" to desc,
        "input_schema" to schema,
    )

    private fun buildOpenAiTools(): JsonArr = JsonArr(
        buildAnthropicTools().items.map { item ->
            val obj = item.asObj()
            MiniJson.obj(
                "type" to "function",
                "function" to MiniJson.obj(
                    "name" to obj.str("name"),
                    "description" to obj.str("description"),
                    "parameters" to obj.obj("input_schema"),
                ),
            )
        },
    )

    private fun ensureOk(resp: HttpResponse, provider: LlmProvider) {
        if (resp.statusCode in 200..299) return
        val extracted = runCatching {
            val root = MiniJson.parse(resp.body).asObj()
            root.obj("error")?.str("message") ?: root.str("message")
        }.getOrNull()
        val detail = extracted?.take(140)?.takeIf { it.isNotBlank() }
            ?: "HTTP ${resp.statusCode}"
        throw LiveAgentException(
            code = "HTTP_${resp.statusCode}",
            message = "${provider.shortName} error (${resp.statusCode}): $detail",
        )
    }

    private fun parseJsonObj(body: String, label: String): JsonObj =
        runCatching { MiniJson.parse(body).asObj() }.getOrElse { t ->
            throw LiveAgentException("PARSE_ERROR", "Failed to parse $label: ${t.message}", t)
        }

    private fun formatValidation(result: ValidationResult): String =
        if (result.passed) {
            "PASS (v${result.layoutVersion}, ${result.fixturesPlaced} fixtures, path=${result.pathCells.size} cells)"
        } else {
            "FAIL:${result.summaryCode} (v${result.layoutVersion}, blockers=${result.blockingFixtureIds.joinToString(",")})"
        }

    private fun fmt(v: Double): String = "%.2f".format(v)
}
