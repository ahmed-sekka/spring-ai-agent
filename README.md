# Spring AI Agent

Spring AI Agent is an incubating dedicated agentic abstraction for [Spring AI](https://github.com/spring-projects/spring-ai).
It provides agents that compose other agents, graph-based workflows, execution contexts carrying conversation messages, and cross-cutting features like durability and conversation management.

See [DESIGN.md](DESIGN.md) for an overview of the design.

## Modules

| Module | Content |
| --- | --- |
| `spring-ai-graph` | A generic graph library, without dependency on the rest of Spring AI |
| `spring-ai-agent` | Agents, execution contexts, events, features and streaming, under `org.springframework.ai.agent` |
| `spring-ai-agent-checkpointer` | `CheckpointerFeature`, to resume a run after a crash or an interruption |
| `spring-ai-agent-session` | `SessionFeature`, to keep conversations in a spring-ai-session `SessionService` |
| `spring-ai-chat-model-frame` | `ChatModelFrame`, the typed frames of a streamed chat model response, and `ChatModelFrames`, to create and consume them |
| `spring-ai-stream-source-adapter` | `SourceAdapter`, to consume a Reactor `Flux` as a stream-source `Source` |
| `integration-tests` | The main use cases end to end, see [Integration tests](#integration-tests) |

## Building

The project requires JDK 17.0.19 or later (see `.sdkmanrc`).

It depends on [stream-source](https://github.com/spring-projects-experimental/stream-source/), which is not published yet, so install it in your local Maven repository first.
Its build uses a JDK 25 toolchain, while its jars target Java 17:

```shell
git clone https://github.com/spring-projects-experimental/stream-source.git && cd stream-source && ./gradlew publishToMavenLocal
```

Then build the project with the Maven wrapper:

```shell
./mvnw clean install
```

## Integration tests

The `integration-tests` module shows the main use cases end to end, one test class per use case in `src/test/java/org/springframework/ai/agent/integration`.
The tests run offline with a `ScriptedChatModel`: replace it with a real `ChatModel` to talk to an actual model.

| Use case | Test class |
| --- | --- |
| A `ChatClientAgent`, a `GraphAgent`, and a `ModelGraphAgent` with a custom node driving the model and tools | `HelloAgentsTests`, and `HelloAgentsKotlinTests` for the Kotlin variant |
| Agents built with the type-safe Kotlin `graphAgent { }` and `modelGraphAgent { }` DSLs: a branching graph, a tool call loop with a cycle, a custom node driving the model, a subagent and a subgraph | `GraphDslKotlinTests` |
| Structured output with a node, a `ModelGraphAgent` and a `ChatClientAgent` | `StructuredOutputTests` |
| An agent exposed as a tool with `AgentTools`, running nested in the parent with its attributes, like the authenticated caller the model can not forge | `AgentAsToolTests` |
| An orchestrator running a graph-based researcher, then a `ChatClientAgent` reviewer, and an agent as one step of a deterministic workflow | `MultiAgentCompositionTests` |
| The advisors of a `ChatClient` applied to a graph, and the features of a `ChatClientAgent`, both reading the attributes of the run | `ChatClientAdvisorsAndEventsTests` |
| Streamed runs: frames, messages, custom progress events, a multi-agent run, and the tool loop of a `ChatClientAgent` | `StreamingTests` |
| A trip planner running a researcher and a `ChatClientAgent` packer under their own propagation, resumed inside the researcher after a model failure | `TripPlannerTests` |
| Conversations kept in a session by the `SessionFeature`, for a graph-based agent and a `ChatClientAgent` | `ConversationMemoryTests` |
| Pausing a run for a human to approve a draft of the model, and resuming it with a typed answer, on an agent rebuilt after a restart or while streaming | `HumanInTheLoopTests` |
| The session id continuing the conversation, the run id keying the checkpoints, so a crashed run is re-attempted without repeating its steps | `RunIdentityTests` |

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for the contribution guidelines.

## License

Spring AI Agent is Open Source software released under the [Apache 2.0 license](https://www.apache.org/licenses/LICENSE-2.0.html).
