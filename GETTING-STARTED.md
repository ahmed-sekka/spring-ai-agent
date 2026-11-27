# Getting started

This guide creates a first Spring AI Agent application, running a model locally with Ollama.

## Create a Spring AI application

Generate a Spring Boot 4.2 project, which uses Spring AI 2.1, on [start.spring.io](https://start.spring.io/#!type=maven-project&language=java&bootVersion=4.2.0&javaVersion=25&dependencies=spring-ai-ollama), with Java 25, Java or Kotlin, and the `Ollama` dependency to run a model locally.
Any other Spring AI chat model starter, like `OpenAI` or `Anthropic`, works the same way.

## Add the dependency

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

## Create a first agent

Install [Ollama](https://ollama.com), pull a model supporting tool calling, and configure it in `application.properties`:

```shell
ollama pull qwen3
```

```properties
spring.ai.ollama.chat.model=qwen3
```

Declare a tool the model can call, in Java:

```java
public class DateTimeTools {

	@Tool(description = "Get the current date and time in the user timezone")
	public String getCurrentDateTime() {
		return ZonedDateTime.now().toString();
	}

}
```

Or in Kotlin:

```kotlin
class DateTimeTools {

	@Tool(description = "Get the current date and time in the user timezone")
	fun getCurrentDateTime(): String = ZonedDateTime.now().toString()

}
```

Create a `ModelGraphAgent` running the built-in `ToolCallLoop` graph, which calls the model and executes the tools it asks for until it answers, with the `ChatModel` auto-configured by Spring Boot, in Java:

```java
@SpringBootApplication
public class DemoApplication {

	public static void main(String[] args) {
		SpringApplication.run(DemoApplication.class, args);
	}

	@Bean
	Agent<String, String> assistant(ChatModel chatModel) {
		return ModelGraphAgent.builder(ToolCallLoop.create(), chatModel)
			.instructions("You are a helpful assistant, answer in one sentence")
			.tools(new DateTimeTools())
			.build();
	}

	@Bean
	ApplicationRunner runner(Agent<String, String> assistant) {
		return args -> System.out.println(assistant.result("What day is tomorrow?").output());
	}

}
```

Or in Kotlin, with the `toolCallLoop<I, O>()` variant of `ToolCallLoop`:

```kotlin
@SpringBootApplication
class DemoApplication {

	@Bean
	fun assistant(chatModel: ChatModel): Agent<String, String> =
		ModelGraphAgent.builder(toolCallLoop<String, String>(), chatModel)
			.instructions("You are a helpful assistant, answer in one sentence")
			.tools(DateTimeTools())
			.build()

	@Bean
	fun runner(assistant: Agent<String, String>) = ApplicationRunner {
		println(assistant.result("What day is tomorrow?").output())
	}

}

fun main(args: Array<String>) {
	runApplication<DemoApplication>(*args)
}
```

Run the application with `./mvnw spring-boot:run` or `./gradlew bootRun`.
The `ToolCallLoop` graph can then be replaced by your own `Graph`, mixing model and tool calls with other steps, or built with the type-safe `modelGraphAgent { }` Kotlin DSL, see the [integration tests](README.md#integration-tests) for more use cases.
