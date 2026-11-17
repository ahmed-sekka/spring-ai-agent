# Spring AI Agent

Spring AI Agent is an incubating dedicated agentic abstraction for [Spring AI](https://github.com/spring-projects/spring-ai).
It provides agents that compose other agents, graph-based workflows, execution contexts carrying conversation messages, and cross-cutting features like durability and conversation management.

See [DESIGN.md](DESIGN.md) for an overview of the design and of the features supported.

## Getting started

To get started, add the `spring-ai-agent` dependency to your Spring AI 2.1 project.
Spring AI Agent snapshots are published to the Spring snapshot repository.

With Maven, in `pom.xml`:

```xml
<dependencies>
	<dependency>
		<groupId>org.springframework.experimental.ai</groupId>
		<artifactId>spring-ai-agent</artifactId>
		<version>0.8.0-SNAPSHOT</version>
	</dependency>
</dependencies>

<repositories>
	<repository>
		<id>spring-snapshots</id>
		<url>https://repo.spring.io/snapshot</url>
		<releases>
			<enabled>false</enabled>
		</releases>
	</repository>
</repositories>
```

With Gradle, in `build.gradle.kts`:

```kotlin
repositories {
	mavenCentral()
	maven("https://repo.spring.io/snapshot")
}

dependencies {
	implementation("org.springframework.experimental.ai:spring-ai-agent:0.8.0-SNAPSHOT")
}
```

See [GETTING-STARTED.md](GETTING-STARTED.md) for a step-by-step guide creating a first agent, and the [integration tests](#integration-tests) for more use cases.

## Dependencies

All the dependencies use the `org.springframework.experimental.ai` group id.

| Artifact | Content |
| --- | --- |
| `spring-ai-agent` | Agents, graph-based workflows, synchronous and asynchronous runs, execution contexts, events, features and model streaming, under `org.springframework.ai.agent` |
| `spring-ai-agent-checkpointer` | `CheckpointerFeature`, to resume a run after a crash or an interruption |
| `spring-ai-agent-session` | `SessionFeature`, to keep conversations in a spring-ai-session `SessionService` |
| `spring-ai-agent-a2a-client` | `A2ARemoteAgent` and `A2ANativeRemoteAgent`, to call a remote A2A (Agent2Agent) agent as a Spring AI agent, under `org.springframework.ai.agent.a2a.client` |
| `spring-ai-agent-a2a-server` | `AgentExecutorAdapter` and `ConvertingAgent`, to expose a Spring AI agent as a remote-callable A2A agent, under `org.springframework.ai.agent.a2a.server` |

## Building

The project requires JDK 17.0.19 or later (see `.sdkmanrc`).

Build the project with the Maven wrapper:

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
| Running steps at once, then joining them: research subagents, and model calls whose streamed deltas are told apart by path | `ParallelTests` |
| The advisors of a `ChatClient` applied to a graph, and the features of a `ChatClientAgent`, both reading the attributes of the run | `ChatClientAdvisorsAndEventsTests` |
| Asynchronous runs: frames with model streaming, messages, custom progress events, a multi-agent run, and the tool loop of a `ChatClientAgent` | `AsynchronousRunTests` |
| A trip planner running a researcher and a `ChatClientAgent` packer under their own propagation, resumed inside the researcher after a model failure | `TripPlannerTests` |
| Conversations kept in a session by the `SessionFeature`, for a graph-based agent and a `ChatClientAgent` | `ConversationMemoryTests` |
| Pausing a run for a human to approve a draft of the model, and resuming it with a typed answer, on an agent rebuilt after a restart or in an asynchronous run | `HumanInTheLoopTests` |
| The session id continuing the conversation, the run id keying the checkpoints, so a crashed run is re-attempted without repeating its steps | `RunIdentityTests` |

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for the contribution guidelines.

## License

Spring AI Agent is Open Source software released under the [Apache 2.0 license](https://www.apache.org/licenses/LICENSE-2.0.html).
