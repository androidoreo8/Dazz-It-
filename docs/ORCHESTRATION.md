# Dazz It! — Orchestra System

## Objective
Deliver a reliable, polished music player through complementary AI agents, not redundant work. Optimize for successful, verified implementation per unit of time and subscription usage. Continue the existing roadmap and codebase rather than restarting or redesigning the app.

## Current default orchestra — evidence update, 2026-12-29

**Start here.** For new milestones, default to Mode 2 (AGY-led) with Neon as conductor when suitable, authorized, reachable and sufficiently resourced. Mode 1 (Claude-led) remains a fully supported alternative and fallback. The current evidence-based defaults take precedence over the older role descriptions and matrices when selecting the mode; the selected matrix then determines what to do with the available agents. androidoreo8's explicit choice, task-specific suitability, independence requirements, available allowance and project guardrails always take precedence. Do not pin a reasoning level for every task.

| Role / task | Current starting selection | Escalation / fallback |
|---|---|---|
| Conductor and cross-agent synthesis | Neon High for substantial orchestration; lower effort for simple coordination if suitable | Helium High, then a suitable Claude or Codex per matrix; XHigh only when justified |
| Everyday code review | Astra Medium on the better available Codex instance | High for ambiguous/high-risk findings; otherwise stop after a verified review |
| Complex/pre-release UI, shaders, compatibility | Astra High + Neon High as independent complementary reviewers | If Neon authored the change, a non-author reviewer takes its place; use matrix and record any missing review gate |
| Complex implementation/integration | Claude Opus, effort matched to task | Astra/AGY when better suited or Claude unavailable |
| Targeted implementation and tests | Astra, Helium, or Ember High (free) according to risk and availability | Reserve more expensive reasoning for uncertainty or critical paths |
| Free secondary Compose check | Ember High, when a separate scoped check has value | DeepSeek for narrow investigation or test drafting |
| Isolated background investigation | DeepSeek V4.1 Free Max when warranted | Non-blocking; timebox and reassign if critical |
| Final product, UI and bug-fix decisions | androidoreo8 | Never delegate product authority |

### Dazz It review experiment #1 — observed results

Following an impromptu request from androidoreo8, Gemini Neon High autonomously designed and conducted a seven-run review of the same diff. It spawned a separate Neon High subagent as one of the seven reviewers; the conductor did not author that review itself. The conducting Neon High session collected the reports, graded all seven with their model identities known, and independently identified the shared call-tracing failure pattern. No human performed the review, scoring, or analysis. This is useful evidence of Neon's orchestration and synthesis abilities, but the same-model reviewer and unblinded judge are not an independent evaluation, and the findings have not been independently human-validated. Treat the numerical grades as provisional results on this specific diff, not general coding rankings; scores 94 and 95 are effectively tied. Reproduce the technical findings before relying on them as established defects.

| Model / effort | Grade | Elapsed | Reported finding and limitation |
|---|---:|---:|---|
| Codex Astra High | 95 | 2m 08s | Blocking bug and core polish; consulted exact AndroidX Material3 1.3.2 source for RectangleShape and drag-handle accessibility. |
| Gemini Neon High | 94 | 5m 18s | Blocking bug; distinct API 33 annotation, glass rim layering and AGSL rim dimming findings. |
| Codex Astra Medium | 92 | 52s | Blocking bug and both main polish bugs; 8 tool calls, concise report. |
| Muse Ember 1.1 Free High (OpenCode) | 82 | Not reported | Missed blocker; unique Compose slot/border findings, compileDebugKotlin and BorderModifierNode bytecode inspection. |
| Gemini Helium High | 78 | 1m 43s | Bar slider, duplicate clip and unrecycled Bitmap; stopped near diff and missed blocker. |
| Claude Opus 5.5 High | 71 | Not reported | Checked compileDebugKotlin; missed blocker and bar slider, incorrectly denied duplicate clip. |
| DeepSeek V4.1 Free Max (OpenCode) | 68 | 8m 12s | 74 calls, missed blocker/bar slider, spent ~3 min polling unrelated Gradle logs; caught active-endpoint border loss and verified Color bytecode. |

**Key evidence:** Every successful blocker detection followed PipelineFlowStageRow -> PipelineTextPrimary beyond the changed hunk in XmbAudioPipeline.kt. The four unsuccessful reviewers stopped near lines 760–770. This suggests an actionable search-protocol improvement, not a demonstrated immutable model trait. Astra Medium took 52s vs High's 128s (about 2.46x more time for three provisional points); quota cost was not recorded, so do not assume the same ratio in usage. Neon and Astra High found complementary classes of defects, and Ember showed genuine verification discipline at zero subscription cost. Claude's review result does not overturn androidoreo8's strong implementation experience.

**Routing consequence:** adopt the review protocol below immediately; use current model choices provisionally. Do not require two expensive reviews for trivial changes or turn all review tasks into benchmarks.

### Next controlled experiments

Run only when androidoreo8 requests a benchmark or authorizes a bounded test budget; normal roadmap work should not be duplicated merely to collect scores.

1. Choose a fresh, representative diff with a fixed base commit, identical files and tool permissions, held-out bugs or acceptance tests, and an identical prompt for each baseline group. Give independent sessions no earlier findings or other agents' results. If comparing the new protocol against baseline, use matched tasks or randomized groups on fresh diffs; avoid telling reviewers where the earlier white-on-white bug was. Compare the same model with and without the new protocol to distinguish model effects from search discipline.
2. Precommit a rubric and severity weights before collecting outputs: blocker detection, validated non-blocking findings, false positives and unsupported assurances, verification evidence, and report clarity. Treat a missed known critical blocker as a cap below the pass gate regardless of polish; publish exact scoring rules before the run.
3. The conductor assigns known subagents, but does not judge them. Collect verbatim reports and evidence, replace identities with randomized IDs, remove identifying metadata without altering findings, and keep the mapping separate. Have a fresh independent judge session that never saw the delegation or identities verify the reports against code/tests, grade and lock the results, then reveal identities. No judge should score a run it authored or whose identity mapping or delegation history it saw; ideally use a different model family from the contestants. If blinding is imperfect, label it.
4. For implementation comparisons, use isolated worktrees at the same base, identical acceptance criteria, no shared fixes, and the same test environment; judge by observable behavior, regressions, build/test outcomes, reviewability and rework rather than eloquence. Discard or separately label runs with unavailable tools, different versions, or interrupted limits.
5. Record provider, model, effort, harness/route, elapsed time, tool calls, findings, tests, false positives, and quota before/after when visible (each account and window separately). Label unavailable quota data; note resets or concurrent consumption and never equate percentages across plans. Compare within-model effort settings and repeat on several distinct task types before replacing established roles. Prefer verified work per time and included allowance, not benchmark score alone.

## Roles

| Agent | Primary role | When to delegate |
|---|---|---|
| Claude Code | Lead engineer and conductor | Architecture, complex implementations, roadmap planning, integration, test strategy, coordination. |
| Codex A | Senior reviewer, troubleshooter and implementation partner | Precise bug fixes, independent audits, difficult regressions, audio correctness, security and performance-critical paths. |
| Codex B | Second independent Codex instance | Equivalent capabilities to A; parallel independent implementation, verification, or standby capacity. Choose A/B by actual remaining usage and suitability, not fixed hierarchy. |
| Antigravity (AGY) | UI and feature engineer | Gemini-aligned UI, accessibility, routine features, reproducible bug fixes and iterative refinement. |
| Muse Ember 1.1 Free (OpenCode) | Auxiliary implementation and test engineer | Fast, bounded routine edits, tests, UI bug fixes and independent verification when the free route is available. |
| DeepSeek (OpenCode) | Background researcher and test engineer | DeepSeek V4.1 Flash 1214 Free, Max when warranted: isolated investigations, repository analysis, test drafting, and narrow low-risk fixes that do not block other agents. |
| androidoreo8 | Product director and final authority | Design direction, feature priorities, UX tradeoffs, approval of scope changes and real-device validation. |

The current default is AGY-led (Mode 2) when suitable, based on the evidence update above. Claude normally coordinates when Mode 1 is selected; both modes remain fully valid and the user can override the default. Codex A and B are two explicitly authorized, separate $20 plan instances; never assume their remaining usage is identical, combine their credentials, or treat duplicate sessions on one subscription as additional allowance. AGY, Codex and Claude can all implement, review, or lead when their capabilities and the task warrant it. Roles are defaults, not restrictions.

## Mode 1 — Claude-led availability matrix (64 availability combinations with the OpenCode overlay)

C = Claude, A = Codex A, B = Codex B, G = AGY, D = DeepSeek V4.1 Flash 1214 Free. Each row covers two cases: without D, follow the core assignment; with D, apply the additional D assignment (or recovery if D alone is available). Each mode’s 16 rows cover 32 combinations with or without D; the Ember overlay below applies to every one of those cases, doubling coverage to all 64 distinct combinations of C, A, B, G, D and E. E = Muse Ember 1.1 Free in OpenCode. The overlay is normative in both modes, including fallback cases. “Available” means signed in, reachable, authorized, suitable for the task, and with sufficient included allowance. Treat a provider with insufficient remaining allowance or unreliable runtime as unavailable for that task. Re-evaluate at every handoff, limit hit, failure or meaningful change. Where A and B are both listed, prefer the instance with the better fit and available usage; the labels can be swapped without changing the workflow.

| Available | Conductor / implementation | Reviewer / supporting work | If D is also available |
|---|---|---|---|
| C + A + B + G | C leads and integrates; G owns focused UI/features; one Codex owns independent technical work. | Other Codex reviews high-risk diffs or remains on standby. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C + A + B | C leads; one Codex implements independent technical work. | Other Codex reviews critical changes; C handles UI within existing design. | D runs a single read-only analysis or tests while the two Codex instances implement/review; no redundant audits. |
| C + A + G | C leads; G handles UI/features. | A handles targeted bugs and high-risk review. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C + B + G | C leads; G handles UI/features. | B handles targeted bugs and high-risk review. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| A + B + G | One Codex leads/integrates; G handles UI/features. | Other Codex owns independent work or reviews high-risk diffs. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C + A | C leads and implements; A undertakes independent bugs or review. | A reviews C's high-risk changes; C reviews A's changes when necessary. | D handles one isolated investigation or regression-test task; lead validates the result and continues independently. |
| C + B | C leads and implements; B undertakes independent bugs or review. | B reviews C's high-risk changes; C reviews B's changes when necessary. | D handles one isolated investigation or regression-test task; lead validates the result and continues independently. |
| C + G | C leads complex implementation and integration; G handles focused UI/features. | C reviews G's changes; G may independently review a scoped task when useful. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| A + B | One Codex leads and implements; the other takes independent work. | Cross-review critical changes; rotate roles by availability. | D runs a single read-only analysis or tests while the two Codex instances implement/review; no redundant audits. |
| A + G | A leads technical work and integration; G handles focused UI/features. | A reviews G's key changes; G can verify bounded technical changes. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| B + G | B leads technical work and integration; G handles focused UI/features. | B reviews G's key changes; G can verify bounded technical changes. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C only | C plans, implements, tests and self-reviews. | Mark independent review pending if needed. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| A only | A plans, implements, tests and self-reviews. | Mark independent review pending if needed. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| B only | B plans, implements, tests and self-reviews. | Mark independent review pending if needed. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| G only | G plans and implements scoped tasks with explicit acceptance criteria. | Self-review and test; defer high-risk decisions or independent review when necessary. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| None | No agent runs; preserve state and wait for authorized access or allowance reset. | CI already in progress may finish; do not claim new implementation or use unauthorized credentials. | D alone: one targeted, low-risk task or read-only investigation; verify and defer critical work if uncertain. |

A solo configuration is valid. Do not block routine progress waiting for an independent reviewer; for unresolved high-risk changes, preserve the branch and mark the review gate pending rather than pretending that self-review is independent. When an agent becomes available again, give it only necessary outstanding work; do not redo completed work. If a provider fails mid-task, consult its last progress and inspect the worktree before retrying or handing off.

## Mode 2 — AGY-led orchestra (Neon / Helium)

androidoreo8 has observed that AGY Helium High directing Astra High felt more effective than Astra directing Helium High, and suspects Neon may be an even better conductor. Treat that as a project-specific working hypothesis, not a universal model ranking. Coordination and implementation are different strengths; a stronger individual coder is not necessarily the better conductor.

**Default when this mode is selected:** use AGY Neon as the conductor when available, with reasoning chosen to match the planning and coordination complexity. If Neon is unavailable or unsuitable, use Helium High for substantial multi-agent work; Helium XHigh is reserved for particularly complex architecture, conflicting reviews, tricky sequencing, or an explicit high-effort request where available. For simple coordination, use a lower supported reasoning setting when sufficient. Neither model nor high reasoning is mandatory for every task.

### Division of labor

- **AGY conductor:** Decompose objectives, assign independent work, maintain shared context and acceptance criteria, resolve dependencies, track progress, and synthesize evidence. Maintain the roadmap and Gemini UI consistency. Avoid micromanaging or repeatedly requesting reports while agents work.
- **Claude:** Lead difficult implementations and integration work when the conductor delegates it; tackle complex architecture, cross-layer changes and test strategy. Report concise progress and results.
- **Codex A/B:** Implement targeted technical work, audit independently, diagnose difficult bugs, and verify critical paths. Astra High is a useful candidate for complex delegated code work if available and justified; use the adaptive model policy rather than pinning it permanently. Rotate A/B based on scope and actual remaining capacity.
- **androidoreo8:** Retains all product and UI decision rights. AGY does not automatically gain authority to change UI direction just because it conducts.

### AGY-led availability matrix (64 availability combinations with the OpenCode overlay)

| Available | Conductor / implementation | Reviewer / supporting work | If D is also available |
|---|---|---|---|
| C + A + B + G | G conducts; C handles complex implementation/integration; one Codex takes independent technical work. | Other Codex audits high-risk diffs or stands by. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C + A + B | C conducts; one Codex owns independent implementation. | Other Codex audits critical code, following Mode 1. | D runs a single read-only analysis or tests while the two Codex instances implement/review; no redundant audits. |
| C + A + G | G conducts; C leads complex implementation/integration. | A handles focused bugs, verification and independent review. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C + B + G | G conducts; C leads complex implementation/integration. | B handles focused bugs, verification and independent review. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| A + B + G | G conducts; one or both Codex instances implement independent technical tasks. | Assign non-author Codex to independent high-risk review; G handles scoped UI or coordinates integration. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C + A | C conducts and implements. | A handles independent bugs or critical review. | D handles one isolated investigation or regression-test task; lead validates the result and continues independently. |
| C + B | C conducts and implements. | B handles independent bugs or critical review. | D handles one isolated investigation or regression-test task; lead validates the result and continues independently. |
| C + G | G conducts and owns scoped UI; C implements complex tasks and integration. | Cross-review where useful without duplicating work. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| A + B | One Codex conducts; the other implements or independently reviews. | Rotate by availability and task fit; preserve context. | D runs a single read-only analysis or tests while the two Codex instances implement/review; no redundant audits. |
| A + G | G conducts and handles scoped UI; A leads technical implementation. | G verifies acceptance criteria; independent high-risk review if feasible, otherwise mark pending. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| B + G | G conducts and handles scoped UI; B leads technical implementation. | G verifies acceptance criteria; independent high-risk review if feasible, otherwise mark pending. | D handles one parallel code trace, edge-case investigation or targeted regression test; core agents retain ownership. |
| C only | C plans, implements, tests and self-reviews. | Mark independent review pending if needed. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| A only | A plans, implements, tests and self-reviews. | Mark independent review pending if needed. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| B only | B plans, implements, tests and self-reviews. | Mark independent review pending if needed. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| G only | G plans, implements scoped work, tests and self-reviews. | Defer unsupported or high-risk work that needs another reviewer. | The available core agent remains lead; D handles one independent test or code-trace task, never blocking progress. |
| None | Preserve state, pause new work and await authorized availability. | CI in progress can finish; no unauthorized alternative access. | D alone: one targeted, low-risk task or read-only investigation; verify and defer critical work if uncertain. |

### How to choose an orchestration mode

- Respect androidoreo8's explicit conductor selection first. Otherwise start from the current evidence-based AGY-led default and choose according to availability, task dependencies and observed project performance. Mode 1 favors Claude as lead when selected; Mode 2 favors Neon/Helium as coordinator, with Claude and Codex as execution specialists. Choose a mode per milestone, not per individual turn, to avoid unnecessary handoffs.
- A conductor can delegate engineering ownership without surrendering accountability for the roadmap. If AGY is coordinating more effectively, let AGY lead while the stronger implementation agent writes code. If AGY's session is unstable, hand off its current plan and results to Claude or an available Codex rather than repeatedly restarting AGY.
- Evaluate comparable milestones by verified acceptance criteria completed, CI failures, substantive review findings, rework, elapsed time, provider usage consumed and clarity of progress updates. Do not use prompt count, response speed or subjective confidence alone. Record which provider led and which model/reasoning performed each important task. Compare new comparable work, not duplicate full implementation of the same feature merely to benchmark the modes.
- Use the same adaptive model, reasoning and usage policy below in both modes, including when androidoreo8 explicitly requests maximum productive use of available allowance.

## OpenCode free-specialist overlay (applies to both modes)

androidoreo8 uses OpenCode for both DeepSeek 1214 Free and Muse Ember 1.1 Free. They are model selections within OpenCode, not two separate paid subscriptions or a native Muse Code login. Model availability, free-route quotas and concurrent session support may differ; verify them instead of assuming independent or unlimited usage.

| Core-agent availability (C/A/B/G) | D unavailable, E unavailable | D available, E unavailable | D unavailable, E available | D and E available |
|---|---|---|---|---|
| At least one core agent | Use the selected mode’s core row. | Follow the D column; one isolated investigation/test. | Core conductor unchanged; E takes one bounded implementation or regression-test task. | Core conductor unchanged; E gets routine fixes/tests and D gets deep code tracing or independent investigation. Run both only if independent work, runtime resources and allowance permit; otherwise choose the better fit. |
| No core agents | Pause new work and preserve state. | D alone: one bounded task at a time, prioritizing analysis/tests. | E alone: one scoped, verifiable routine implementation or test at a time. | E handles bounded implementation/integration; D investigates or independently checks a narrow issue. Use distinct worktrees; avoid high-risk changes lacking adequate verification. |

If one free model stalls or runs out, the other may take its task only after checking existing work and whether its own route is actually available. Keep important work on the critical path with a suitable core agent when possible. If both free models use a shared OpenCode limit, treat that as a shared budget. Actual effort and reasoning should still follow the task-based policy below. For Ember, High is a reasonable efficient start for routine work when supported, XHigh/Max for more complex bounded tasks if useful. Never assume these reasoning levels are available on the OpenCode free endpoint.

## DeepSeek Free — optional auxiliary specialist

androidoreo8 reports DeepSeek V4.1 Flash 1214 Free (Max) is slow and has more limited usable allowance in his setup. Treat its allowance and latency independently of the three paid provider families. Its default role is a single, bounded delegated task that can finish in parallel without delaying the critical path. The free route can change or end; verify actual availability instead of assuming unlimited use. Don't switch to a paid route unless explicitly authorized.

**Preferred tasks:** read-only module and dependency investigation, reproduce or trace a bug, identify edge cases, draft or extend targeted regression tests, review documentation and implementation consistency, or implement a narrow low-risk change in a separate worktree. Specify exact acceptance criteria, relevant files, expected evidence, maximum scope and time sensitivity. Do not assign it a broad roadmap loop, multiple concurrent tasks, continuous polling, or ownership of critical integration when a suitable paid agent is available. Keep it off the critical path; review its findings and validate its patches before integrating. Do not assume a lengthy response is a correct one.

**Reasoning:** Max is the user's observed available variant and is appropriate for a significant code investigation or complex task that benefits from it. If lower supported reasoning levels are available, use a cheaper/lower-latency level for straightforward work. Choose reasoning adaptively, not Max merely because the model is free. On a usage limit, timeout or stalled result, save any evidence and continue other tasks; do not repeatedly re-prompt or wait indefinitely. If a DeepSeek result is necessary to unblock work, reassign to a stronger agent when available after checking its worktree to avoid duplicated edits.

**DeepSeek alone:** proceed with one scoped, verifiable task at a time, favoring tests and low-risk improvements. It can plan its own next bounded task rather than run a costly multi-agent choreography. When a required review, sensitive migration or complex critical-path change cannot be adequately verified, preserve the work and defer the decision until an appropriate agent or androidoreo8 is available.

**Evidence for the role:** On the [Artificial Analysis Codex vs DSH comparison](https://artificialanalysis.ai/agents/coding-agents/comparisons/codex-vs-deepseek-harness), DeepSeek V4.1 Flash 1214 Max scored 49 overall, 29 on implementation (FrontierCode-AA 2.0), and 63 on repository Q&A; Astra Max scored 55, 45, and 55 respectively. These results use DeepSeek's own harness, not the user's OpenCode free route, and are not guarantees of Dazz It task outcomes. The [OpenCode model catalog](https://opencode.ai/docs/console/models/) identifies the free 1214 route as temporary. Use actual verified results in the project to guide future delegation.

## Free OpenCode model selection (2026-12-29 snapshot)

The [OpenCode catalog](https://opencode.ai/docs/console/models/) lists the following free text/coding routes. These offers are temporary, region-dependent, and can change; refresh model availability and terms before delegating. The priority ranking below is a practical Dazz It workflow recommendation, not a measured ordering of every model on a single benchmark. The strongest default paid agents remain Claude, Codex and AGY. Additional models are optional trials, not mandatory agents or extra seats in the availability matrices.

| Priority | Model | Intended Dazz It assignment | Coding evidence / confidence |
|---|---|---|---|
| 1 | Muse Ember 1.1 Free (`opencode/muse-ember-1.1-free`) | Routine implementation, isolated tests and scoped UI bug fixes. | [FrontierCode-AA 2.0: 29.7% at Max](https://artificialanalysis.ai/models/muse-ember-1-1); native Muse Code overall 46, which is not an OpenCode-specific result. |
| 2 | DeepSeek V4.1 Flash 1214 Free (`opencode/deepseek-v4.1-flash-free`) | Deep investigations, repository tracing, edge cases, slower independent tests. | [FrontierCode-AA 2.0: 28.4% at Max](https://artificialanalysis.ai/models/deepseek-v4-1-flash); native DSH overall 49. |
| 3 (provisional) | Flint 1.1 Free | Trial for focused coding and tool-driven fixes in a disposable or authorized public checkout. | [Creator model card](https://huggingface.co/RecursiveSI/flint-v1.1) reports 76.6% SWE-bench Verified and 64.5% Terminal-Bench 2.1; different benchmarks and creator-reported, not directly comparable. |
| 4 | MiMo V2.6 Flash Free | Secondary implementation or long-context analysis, with review. | [FrontierCode-AA 2.0: 21.6%](https://artificialanalysis.ai/models/mimo-v2-6-flash). |
| 5 (provisional) | Hy4.1 Flash Free | UI concept exploration or frontend investigations, preserving existing design. | [Creator model card](https://huggingface.co/tencent/Hy4.1-flash) emphasizes frontend performance; comparable agentic coding score not established. |
| 6 | Nemotron 3.5 Super VL Free | Non-confidential screenshot/UI analysis, not substantial implementation. | [FrontierCode-AA 2.0: 6.1%](https://artificialanalysis.ai/models/nemotron-3-5-super-vl). |
| 7 | Nemotron 3.5 Lightning Free | Fast, simple public-data triage, scripts and summaries; not trusted for complex patches. | [FrontierCode-AA 2.0: 0%](https://artificialanalysis.ai/models/nemotron-3-5-lightning). |
| Unranked | Big Pickle, Tidepool Alpha Free, Iceman Free | At most a disposable, non-sensitive trial; not production code. | Stealth models: identity and comparable coding results unavailable. |
| Not a code agent | Jev 1.13 Free | Transcription only. | Exclude from code routing. |

The percentages above come from published model-level evaluations, not measured OpenCode free-route results or Dazz It acceptance rates. Performance can vary with harness, checkpoints, provider, settings, quota and latency. Use the ranking as a starting hypothesis and measure real work; do not automatically replace an established provider solely on a benchmark.

### Free-route privacy and reliability

According to the OpenCode catalog’s privacy section at this snapshot, DeepSeek 1214 Free follows zero retention and no training. Ember 1.1 Free is not used for training but data is retained for 30 days. Flint and the stealth routes may retain/use data for model improvement; NVIDIA trial endpoints prohibit confidential or personal data. Respect actual current provider terms and the repository’s authorization; never send credentials, unpublished private code, personal data, or confidential logs to free routes without appropriate authorization. Avoid NVIDIA trial endpoints for confidential tasks. Use public/disposable code where necessary. Never silently switch from a free route to a billable endpoint.

## Adaptive model, reasoning and usage policy

Choose models and reasoning per task, not per agent name, static ranking, or a permanently fixed setting. Use the actual provider's available model catalog and reasoning controls; tiers differ between providers and may change over time.

| Task characteristics | Starting approach |
|---|---|
| Simple, localized changes, formatting, routine maintenance, or well-specified tests | Fast/efficient capable model, low reasoning if supported. |
| Normal feature implementation, multi-file UI changes, test additions, or straightforward bug fixing | Balanced capable model, medium reasoning as a starting point. |
| Ambiguous root cause, difficult refactor, cross-layer integration, audio/DSP/USB/streaming correctness, race conditions, security or migrations | Strongest appropriate available coding model, high reasoning; escalate further when evidence warrants it. |
| Exceptional architectural uncertainty, repeated failed attempts, critical independent audit | Highest useful supported reasoning or a stronger model when that is likely to resolve the issue. Avoid automatic maximum settings for routine work. |

These are starting points, not mandates. Consider task complexity, risk, context length, deadline, measured results, model strengths, latency, instance-specific usage remaining, and the cost of rework. Escalate when the cheaper approach stalls; reduce reasoning when the task is bounded. Choose speed and reasoning independently where supported. Report the chosen provider/model/reasoning when assigning substantial work and explain why when it matters.

### Usage modes

- **Default / efficient:** Favor successful verified work per unit of included usage. Reserve stronger settings and scarce Codex capacity for tasks that benefit; stop when the milestone is done.
- **“Use all my usage” / maximum productive throughput:** If androidoreo8 explicitly instructs this, spend the available *authorized included allowance* on the highest-priority remaining roadmap tasks. Choose models and reasoning according to task complexity even in this mode; allow stronger reasoning, more independent reviews, and useful parallel work where they improve the result. Reassess available providers and quotas as work progresses, rotate between A and B as appropriate, and continue meaningful tasks until the authorized allowance, scope, deadline, or roadmap is exhausted, or androidoreo8 asks to stop. Do not waste tokens simply to hit zero, duplicate work, buy extra credits, enable paid API/API-key usage, switch to unauthorized accounts, or expand scope without approval. If a specific provider or quota window is named, respect that narrower budget. Record remaining allowance where visible and any deferred tasks.
- **Explicit user override:** If androidoreo8 specifies a provider, model, reasoning level, speed, budget, deadline or stop condition, honor it within supported capabilities and existing safety/approval constraints; otherwise use adaptive selection. If a requested setting is unavailable, explain and choose the closest appropriate authorized alternative or wait if the choice materially changes scope.



## Mandatory review protocol — all models, all reasoning levels

Review scope scales with change risk, but these steps are required where applicable. For a cosmetic or documentation-only change, record why irrelevant checks are N/A rather than performing exhaustive unrelated work. Reviewers must be independent of the author when a high-risk review is required.

1. **Follow behavior beyond the diff.** Read relevant enclosing functions, callers and callees, state owners, theme/color sources, callbacks, fallbacks, error paths and configuration until the actual changed behavior is determined. Do not stop at the hunk boundary or assume unchanged functions are harmless. Follow relevant call chains beyond the cited lines; scope by risk, not an arbitrary line count. For Compose UI, check light/dark and relevant disabled/selected states, layout/clip/border ordering, semantics/accessibility, and theme inheritance.
2. **Check runtime and platform compatibility.** Verify minSdk, API guards and annotations, AndroidX/Compose library versions and exact implementation behavior; inspect primary source or local bytecode where necessary rather than relying on memory. For rendering, examine layering, blend/alpha behavior and fallback paths; for bitmap/resources, lifecycle and cleanup. For audio, inspect actual data/output paths and error recovery, rather than trusting a badge or a passing build.
3. **Verify actual behavior.** Run targeted tests and compilation (e.g. compileDebugKotlin or the relevant task) where appropriate. A successful compile proves compilation, not correct UI, audio, or physical device behavior. Use reproducible runtime tests or focused regression cases where feasible; explicitly identify device-only or otherwise untested behavior. Avoid repeated unrelated polling or broad builds that have no bearing on the finding. Reuse proven CI results where exact commit and scope match, and report a blocked/unavailable test honestly.
4. **Report evidence, not confidence.** Each finding contains severity (blocking/high/medium/low), file:line, failure scenario, traced call chain or exact source/test evidence, and a proposed minimal correction. Separate confirmed findings, plausible risks needing testing, and optional design suggestions. Verify assertions about absence/duplication before claiming them; do not mark a path healthy if it was not inspected. Preserve the current Gemini UI, and route nonessential design decisions to androidoreo8.
5. **Track efficiency and confidence.** Record elapsed time, tool calls if exposed, relevant test results, and before/after provider quota/window (or unknown; note resets/concurrent work). Do not interpret quota as tokens or equivalent money across providers. State reviewed scope and remaining gaps. If a blocker is found or a high-risk path is unresolved, report/escalate it to a suitable independent reviewer; otherwise stop when the scoped review has reached a defensible conclusion.

### Review handoff (copy-ready)

- Review exact base/head SHA and scoped behavior; name relevant files and acceptance criteria, not the answer.
- Trace behavior outside hunks, check applicable platform/library and accessibility risks, and independently verify findings. Do not edit during read-only review.
- Return prioritized findings with evidence and a minimal suggested fix; explicitly list coverage, tests actually run, unknowns, elapsed time and visible usage delta.
- Conductor validates and de-duplicates findings, assigns one fix owner, reruns the relevant checks, and requests a second review only when risk warrants it. A reviewer cannot self-certify independent verification of their own change.

## Execution loop

1. **Assess.** Read the existing roadmap, current Git state, recent CI results, relevant project instructions, and open blockers. Choose the most valuable next milestone.
2. **Plan.** The conductor identifies acceptance criteria, dependencies, and risks. Select Mode 1 or Mode 2, resolve its availability matrix, and choose models/reasoning adaptively. Assign a single accountable owner to each task; delegate only independent work.
3. **Implement.** Use separate branches/worktrees for parallel changes. Keep tasks narrow and avoid overlapping file edits. Reuse appropriate open-source code and existing app patterns when it improves quality or speed; comply with licenses.
4. **Verify.** Each implementing agent runs targeted tests and reports actual results. Apply the mandatory review protocol; default to Astra Medium for routine independent review when appropriate, and escalate high-risk or uncertain changes using the current routing defaults and matrix. Minor changes do not need three reviews.
5. **Integrate.** The conductor reconciles findings, integrates scoped changes, and checks for regressions. Do not overwrite another agent's uncommitted work. Follow repository approval and merge rules.
6. **Build.** Run the appropriate GitHub Actions workflows and confirm the exact commit, CI status and downloadable APK artifact. A build that has not passed is not a verified deliverable.
7. **Report.** Summarize completed work, review findings, tests, build links, remaining limitations, and the recommended next step. Distinguish verified results from assumptions or pending hardware tests. Repeat only within the user's authorized scope and limits.

## Project guardrails

- Preserve Gemini's existing UI design and native implementation patterns. Add or change UI only when necessary and consistent with the current design; do not independently redesign it. androidoreo8 retains final say.
- Prioritize honest audio behavior: do not claim bit-perfect playback without evidence. Protect already-working USB playback and verify new streaming, DSP, and audio-path behavior independently.
- Give additional review to playback engines, USB/DAC, networking, synchronization, storage, data migrations, security, and performance-sensitive work.
- Separate confirmed bugs and reproduction steps from speculative risks or optional design suggestions.
- Real-device behavior, battery/RAM savings, DAC compatibility, and streaming reliability must be called unverified until measured on the appropriate hardware.
- Do not publish releases, merge major changes, delete data, alter credentials, buy credits, or change UI direction without the applicable authorization.

## Usage and progress discipline

- Use the current evidence-based routing above: Neon for orchestration and deep UI review, Astra Medium for efficient review, stronger independent reviewers where warranted, Claude for thorough implementation and progress visibility, Helium for focused features, Ember for free scoped checks, and DeepSeek for non-blocking work. Adapt to actual task and available allowance.
- Prefer one focused task with a clear definition of done over repeated broad requests. Give Codex only relevant context and diffs; avoid asking all three agents to independently audit the same routine work.
- A genuine blocker, an independent high-risk review, or conflicting evidence justifies additional agent involvement. Otherwise, stop reviewing once acceptance criteria and tests pass.
- Keep progress updates short but meaningful: what finished, what is underway, what was learned, and what is blocked. Do not falsely report work as running or tests as passed.
- Monitor each provider's usage independently, including DeepSeek’s limited free allowance and Ember’s available OpenCode allowance. When a provider is limited or unavailable, hand off a concise state summary and keep the remaining work scoped. Do not burn another provider's allowance on duplicated implementation.

## Task handoff template

```markdown
### Task
<one concrete outcome>

### Owner / reviewer
<one implementing agent; optional independent reviewer; chosen model and reasoning for each>

### Context
<roadmap item, base commit, branch/worktree, relevant files and design references>

### Acceptance criteria
- <observable behavior>
- <test or build evidence; applicable review protocol and behavior checks>

### Constraints
<UI consistency, compatibility, performance, scope and user approvals>

### Report back
<changed files/commits, test results, findings and evidentiary limits, remaining blockers, elapsed time and visible quota delta, recommended next step>
```

**Operating principle:** The best available conductor plans and integrates; Codex A/B supply precision and independent capacity; AGY contributes focused features and UI; OpenCode Ember/DeepSeek handle non-blocking auxiliary work; androidoreo8 makes the final product decisions. Roles adapt to availability and the actual task. One owner per change, evidence before claims, and no redundant agent loops.
