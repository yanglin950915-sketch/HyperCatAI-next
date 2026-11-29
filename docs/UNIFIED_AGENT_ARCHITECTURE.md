# Unified Agent Orchestrator — implementation plan

> Scope: Android Agent core only. Rear-screen projection, avatar rendering, rear-screen event transport and MAML deployment are explicitly frozen for this workstream.

## Goals

Build one lifecycle owner for conversational reasoning, memory, knowledge retrieval, Skills, model-native tool calls, approval gates, resumable plans and recovery. Existing local-first storage and approval checks remain the security boundary; orchestration must call them rather than bypass them.

## Target architecture

`AgentOrchestrator` is the single entry point for a user turn. It coordinates narrowly scoped ports:

- `ConversationContextProvider`: current conversation, model configuration and user-approved context-sharing policy.
- `MemoryService`: candidate extraction, user confirmation, encrypted persistence, retrieval, update, supersession and deletion.
- `KnowledgeService`: source-aware local search, document/chunk citations and retrieval freshness.
- `SkillRegistry`: discoverable Skill metadata, capability declarations and prompt/tool contributions. A Skill describes a workflow; it does not grant permissions.
- `ToolRegistry`: typed tool schemas, risk classification, executor and postcondition verifier.
- `ApprovalCoordinator`: one-time, atomic, action-bound approvals. Approval is invalidated if the arguments or target change.
- `PlanStore`: durable plan and step state, idempotency keys, execution receipts and recovery checkpoints.
- `ModelGateway`: provider-neutral request/response and tool-call normalization.

The orchestrator owns turn IDs, plan IDs, cancellation, event ordering and user-visible status. Adapters own Android APIs and persistence details.

## Turn pipeline

1. Create a turn and load the active conversation.
2. Resolve privacy policy before adding local context to a model request. Never transmit local memory or knowledge by default when the user has disabled context sharing.
3. Retrieve a small, relevance-ranked memory set and source-aware knowledge snippets. Preserve source IDs and provenance through the entire turn.
4. Select applicable Skills based on declared triggers and capabilities; Skills may suggest plans but cannot execute tools directly.
5. Ask the model for a response or a structured plan using only registered tool schemas.
6. Validate every proposed tool name, arguments, risk class and required capability locally.
7. Execute read-only tools under policy. Pause mutating or sensitive tools at an explicit approval checkpoint.
8. Bind approval to the exact pending step, normalized arguments, target and plan revision; consume it atomically once.
9. Execute with bounded retries only for safe/idempotent operations. Verify postconditions for mutations and persist receipts.
10. Feed verified results back to the model, continue the plan, and return a concise answer with knowledge provenance where applicable.
11. Extract memory candidates from the interaction, but save durable memories only after explicit user confirmation.
12. Persist terminal state and emit a structured audit event without logging secrets or raw credentials.

## State model

A turn has one of: `RECEIVED`, `CONTEXT_LOADING`, `PLANNING`, `WAITING_APPROVAL`, `EXECUTING`, `VERIFYING`, `RECOVERABLE`, `COMPLETED`, `FAILED`, `CANCELLED`.

A plan step has one of: `PENDING`, `RUNNING`, `WAITING_APPROVAL`, `SUCCEEDED`, `FAILED`, `INTERRUPTED`, `NEEDS_USER_RECONCILIATION`, `SKIPPED`.

State transitions must be explicit and validated. Process restart must not silently repeat a side effect. If the app cannot determine whether an interrupted mutation happened, ask the user to reconcile the real-world state before retrying.

## Memory correctness requirements

- Distinguish confirmed facts/preferences from inferred candidates and temporary conversation context.
- Store provenance, confirmation state, creation/update time, confidence, sensitivity classification and optional expiry.
- Resolve conflicts by asking the user when two confirmed memories cannot safely coexist; do not silently overwrite.
- Support precise edit, supersede, pin and delete operations. Deletion must invalidate retrieval and derived caches.
- Retrieve by semantic relevance plus lexical matching, recency and explicit user priority; deduplicate near-identical results.
- Keep the local encrypted store authoritative. Model-generated summaries are proposals, not trusted writes.

## Knowledge correctness requirements

- Keep document/source identity, title, MIME type, import time, content hash, page/section and chunk offsets.
- Return source-aware snippets and stable citations to the Agent, not untraceable text fragments.
- Indexing and embedding failures must degrade to lexical retrieval rather than make the library unusable.
- Re-index only changed content; invalidate vectors when the embedding model or chunking strategy changes.
- Knowledge search is read-only. A retrieved document never grants permission to perform an action.

## Tool and approval safety

- Default-deny unknown tools and malformed arguments.
- Keep read-only and side-effecting capabilities distinct.
- Bind approvals to a canonical argument digest, target, plan revision and expiry; one approval authorizes one execution only.
- Never auto-retry non-idempotent operations. Require a verifier/receipt for mutating actions.
- Redact API keys, tokens, private document content and sensitive arguments from diagnostics.
- Cancellation prevents future steps; it cannot claim to undo an already completed external side effect.

## Delivery phases

### Phase A — orchestration foundation
- Introduce typed turn/plan/step states and a single orchestration entry point.
- Wrap existing memory, knowledge, Skill and tool implementations behind interfaces.
- Preserve existing chat behavior while routing through the new coordinator.
- Add deterministic unit tests for transitions, cancellation, malformed tool calls and policy enforcement.

### Phase B — memory lifecycle
- Add confirm/edit/reject flows for extracted candidates.
- Add conflict handling, supersession, deletion propagation and retrieval evaluation fixtures.
- Verify that user privacy settings gate all memory context sent to model providers.

### Phase C — knowledge in daily work
- Inject relevant, bounded, source-cited snippets into ordinary chat and plan creation.
- Add retrieval tests for Chinese queries, mixed PDF OCR, Office documents, semantic-only matches and stale indexes.
- Ensure model answers can distinguish sourced facts from unsupported claims.

### Phase D — robust execution and recovery
- Consolidate tool schemas, risk metadata, approval and verification under the orchestrator.
- Add restart/recovery tests for every plan state, duplicate-side-effect tests and user reconciliation.
- Add bounded model/tool loop limits and useful failure explanations.

### Phase E — Skills and unified scheduling
- Add Skill matching, ordering, conflict resolution and explicit capability declarations.
- Let the orchestrator schedule retrieval, Skills and tools from one plan graph.
- Add trace views for users: what context was used, which Skill matched, which tools ran and what is awaiting approval.

## Acceptance criteria

- Every user turn enters through the same orchestrator.
- Memory/knowledge retrieval can be independently disabled and is subject to the existing local-context sharing setting.
- Knowledge-derived claims retain source provenance.
- No Skill can bypass tool registration or approval policy.
- Mutating tools cannot run without a matching one-time approval where policy requires it.
- Interrupted side effects are never blindly replayed.
- Plan state survives process death and can be resumed or reconciled safely.
- Unit tests cover state transitions, privacy gates, memory confirmation/deletion, source provenance, approval binding and duplicate execution.
- Rear-screen code and behavior remain unchanged in this workstream.

## Non-goals

- No rear-screen projection or avatar interaction changes.
- No automatic saving of inferred personal facts.
- No unrestricted autonomous Android control.
- No claim that CI success substitutes for real-device validation.

## Implementation checkpoint (2026-11-30)

The first implementation slice is now committed on `feature/unified-agent-orchestrator`:

- `AgentOrchestrator.kt` defines the turn state machine, encrypted turn journal, memory/knowledge/Skill ports, local adapters, Skill matching, plan submission and safe resume.
- `AgentMemoryEngine.update` supports editing an existing confirmed record without changing its identity or creation timestamp. The MainActivity confirmation flow now checks likely conflicts and asks the user to replace the old entry or keep both.
- Main chat loads imported Skill definitions, matches them against the current request, and supplies bounded workflow hints to the model. The existing local-context sharing setting also gates Skill prompt injection.
- Knowledge excerpts sent to chat include stable document IDs and source metadata; the prompt asks the model to cite only IDs actually supplied.
- Live model-proposed tool plans and approval/resume paths are routed through the unified orchestrator. The existing plan runner remains responsible for atomic approval consumption, bounded read-only retries and postcondition verification.
- A JVM test covers normal turn transitions, approval resume, terminal-state rejection and idempotent state updates.

Remaining before release: compile/CI verification, tests for memory conflict and knowledge provenance, end-to-end tests for restart/approval recovery, and review of every chat entry path to ensure it uses the same orchestration boundary. Real-device validation is still required. Rear-screen behavior remains out of scope.
