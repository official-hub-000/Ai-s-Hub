package com.aishub.domain.model

/** Which coding agent owns a conversation. Fixed when the conversation is created. */
enum class AgentKind {
    AGY,
    CLAUDE,
    OPENCODE,
    CODEX;

    companion object {
        /**
         * The agents the app offers. Antigravity, Claude Code and Codex were taken out at the user's request: OpenCode
         * (with its free, keyless and offline models) is the only agent. Their code stays so old chats and settings load,
         * but they never run, are never listed and can not be turned back on.
         */
        val AVAILABLE: Set<AgentKind> = setOf(OPENCODE)
    }
}
