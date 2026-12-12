package io.github.stardomains3.oxproxion

// Servers that list their models through /v1/models and say nothing about them but their ids.

internal object LmStudioServer : LanServer("lm_studio", "LM Studio") {
    override val noModelsAdvice get() = "Make sure LM Studio is running and has models loaded."

    // LM Studio has no request field for thinking.
    override fun reasoningFields(reasoning: ReasoningSettings) = LanReasoningFields()

    override suspend fun listModels(connection: LanConnection) = connection.openAiModels().mapNotNull(::plainModel)
}

internal object MlxLmServer : LanServer("mlx_lm", "MLX LM") {
    override fun reasoningFields(reasoning: ReasoningSettings): LanReasoningFields {
        val choice = ReasoningChoice(reasoning)
        return LanReasoningFields(
            reasoningEffort = choice.concreteEffort?.let(::mapLanEffort),
            chatTemplateKwargs = enableThinkingKwargs(!choice.thinkingOff).takeIf { reasoning.modelCanReason },
        )
    }

    override suspend fun listModels(connection: LanConnection) = connection.openAiModels().mapNotNull(::plainModel)
}

internal object HermesAgentServer : LanServer("hermes_agent", "Hermes Agent") {
    // The agent is the one model.
    override val modelsTitle get() = "Hermes Agent Model"

    override fun reasoningFields(reasoning: ReasoningSettings) = LanReasoningFields()

    override suspend fun listModels(connection: LanConnection) = connection.openAiModels().mapNotNull(::plainModel)
}
