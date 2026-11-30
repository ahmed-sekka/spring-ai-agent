/*
 * Copyright 2023-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.ai.agent.a2a.server;

import java.util.List;
import java.util.Map;

import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.DataPart;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunEvent.RunInterruptedEvent;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.checkpointer.CheckpointerFeature;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.serialization.SerializableStorage.Key;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConvertingAgentTests {

	private static <I, O> Agent<I, O> agent(ParameterizedTypeReference<I> in, ParameterizedTypeReference<O> out,
			java.util.function.Function<I, O> fn) {
		return new AbstractAgent<>("name", "description", in, out, Map.of(), ExecutionPipeline.builder().build()) {
			@Override
			protected O execute(I input, ExecutionContext context) {
				return fn.apply(input);
			}
		};
	}

	private static List<Part<?>> parts(Part<?>... parts) {
		return List.of(parts);
	}

	@Test
	void stringRoundTrip() {
		Agent<String, String> delegate = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, String::toUpperCase);

		List<Artifact> result = ConvertingAgent.builder(delegate).build().result(parts(new TextPart("hello"))).output();

		assertThat(result).hasSize(1);
		assertThat(result.get(0).parts()).containsExactly(new TextPart("HELLO"));
	}

	@Test
	void dataPartToPojoAndPojoToDataPart() {
		Agent<Person, Person> delegate = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, p -> new Person(p.name(), p.age() + 1));

		List<Artifact> result = ConvertingAgent.builder(delegate)
			.build()
			.result(parts(new DataPart(Map.of("name", "Ann", "age", 41))))
			.output();

		assertThat(result).hasSize(1);
		assertThat(result.get(0).parts()).containsExactly(new DataPart(Map.of("name", "Ann", "age", 42)));
	}

	@Test
	void listOutputYieldsOneArtifactPerElement() {
		Agent<String, List<String>> delegate = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, s -> List.of(s.split(",")));

		List<Artifact> result = ConvertingAgent.builder(delegate).build().result(parts(new TextPart("a,b,c"))).output();

		assertThat(result).extracting(a -> (Object) a.parts().get(0))
			.containsExactly(new TextPart("a"), new TextPart("b"), new TextPart("c"));
	}

	@Test
	void customConverters() {
		Agent<Integer, List<Integer>> delegate = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, n -> List.of(n, n * 2));

		List<Artifact> result = ConvertingAgent.builder(delegate)
			.inputConverter((parts, ctx) -> Integer.parseInt(((TextPart) parts.get(0)).text()))
			.<Integer>outputElementConverter(
					(n, ctx) -> Artifact.builder().artifactId("id-" + n).parts(new TextPart("n=" + n)).build())
			.build()
			.result(parts(new TextPart("21")))
			.output();

		assertThat(result).extracting(Artifact::artifactId).containsExactly("id-21", "id-42");
		assertThat(result).extracting(a -> (Object) a.parts().get(0))
			.containsExactly(new TextPart("n=21"), new TextPart("n=42"));
	}

	@Test
	void defaultInputConverterRejectsMultipleParts() {
		Agent<String, String> delegate = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, s -> s);
		Agent<List<Part<?>>, List<Artifact>> converting = ConvertingAgent.builder(delegate).build();

		assertThatThrownBy(() -> converting.result(parts(new TextPart("a"), new TextPart("b"))))
			.hasRootCauseInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void defaultInputConverterRejectsTextPartForNonString() {
		Agent<Person, String> delegate = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, Person::name);
		Agent<List<Part<?>>, List<Artifact>> converting = ConvertingAgent.builder(delegate).build();

		assertThatThrownBy(() -> converting.result(parts(new TextPart("a"))))
			.hasRootCauseInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void resumeAnInterruptedDelegate() {
		Agent<List<Part<?>>, List<Artifact>> agent = ConvertingAgent.builder(birthdayAgent())
			.enable(new CheckpointerFeature())
			.build();

		InteractionRequiredException ex = assertThatExceptionOfType(InteractionRequiredException.class)
			.isThrownBy(() -> agent.result(parts(new DataPart(Map.of("name", "Ann", "age", 41)))))
			.actual();
		assertThat(ex.getPayload()).isEqualTo(parts(new TextPart("How old is Ann turning?")));
		assertThat(ex.getPath()).isEqualTo("delegate/age");
		assertThat(ex.getCause()).isInstanceOf(InteractionRequiredException.class);

		List<Artifact> result = agent.resumeResult(ex.getRunId(), parts(new TextPart("42"))).output();

		assertThat(result).hasSize(1);
		assertThat(result.get(0).parts()).containsExactly(new DataPart(Map.of("name", "Ann", "age", 42)));
	}

	@Test
	void resumeAnInterruptedDelegateAsynchronously() throws Exception {
		Agent<List<Part<?>>, List<Artifact>> agent = ConvertingAgent.builder(birthdayAgent())
			.enable(new CheckpointerFeature())
			.build();

		AgentEvent last = null;
		try (AgentRun<List<Artifact>> run = agent.run(parts(new DataPart(Map.of("name", "Ann", "age", 41))))) {
			var events = run.events();
			while (events.receiveNext()) {
				last = events.next();
			}
		}
		assertThat(last).isInstanceOf(RunInterruptedEvent.class);
		RunInterruptedEvent interruption = (RunInterruptedEvent) last;
		assertThat(interruption.payload()).isEqualTo(parts(new TextPart("How old is Ann turning?")));

		try (AgentRun<List<Artifact>> resumed = agent.resumeRun(interruption.runId(), parts(new DataPart(42)), false)) {
			assertThat(resumed.output().get(0).parts()).containsExactly(new DataPart(Map.of("name", "Ann", "age", 42)));
		}
	}

	@Test
	void customResumeValueAndInterruptionPayloadConverters() {
		Agent<List<Part<?>>, List<Artifact>> agent = ConvertingAgent.builder(birthdayAgent())
			.resumeValueConverter((parts, ctx) -> Integer.parseInt(((TextPart) parts.get(0)).text().trim()) + 1)
			.interruptionPayloadConverter((payload, ctx) -> parts(new TextPart("Q: " + payload)))
			.enable(new CheckpointerFeature())
			.build();
		RunIdentification runId = RunIdentification.random();

		InteractionRequiredException ex = assertThatExceptionOfType(InteractionRequiredException.class)
			.isThrownBy(() -> agent.result(parts(new DataPart(Map.of("name", "Ann", "age", 41))), runId))
			.actual();
		assertThat(ex.getPayload()).isEqualTo(parts(new TextPart("Q: How old is Ann turning?")));

		List<Artifact> result = agent.resumeResult(runId, parts(new TextPart(" 41 "))).output();

		assertThat(result.get(0).parts()).containsExactly(new DataPart(Map.of("name", "Ann", "age", 42)));
	}

	@Test
	void resumeWithoutResumabilityFails() {
		Agent<List<Part<?>>, List<Artifact>> agent = ConvertingAgent.builder(birthdayAgent()).build();

		assertThatThrownBy(() -> agent.resumeResult(RunIdentification.random(), parts(new TextPart("42"))))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("resumability");
	}

	/**
	 * A graph agent remembering a person, then asking for its new age to update it:
	 * checkpointing requires a node to complete before the interruption.
	 */
	static Agent<Person, Person> birthdayAgent() {
		Key<Person> person = Key.of("person", Person.class);
		Node<Person, Person> remember = AgentNodes.builder("remember")
			.inputType(Person.class)
			.outputType(Person.class)
			.action((p, ctx) -> {
				ctx.getStorage().set(person, p);
				return p;
			})
			.build();
		Node<Person, Integer> age = AgentNodes.interrupt("age", Person.class, Integer.class,
				p -> "How old is %s turning?".formatted(p.name()));
		Node<Integer, Person> update = AgentNodes.builder("update")
			.inputType(Integer.class)
			.outputType(Person.class)
			.action((a, ctx) -> new Person(ctx.getStorage().get(person).name(), a))
			.build();
		return GraphAgent.builder(Graph.sequence(remember).then(age).then(update).build()).build();
	}

	record Person(String name, int age) {
	}

}
