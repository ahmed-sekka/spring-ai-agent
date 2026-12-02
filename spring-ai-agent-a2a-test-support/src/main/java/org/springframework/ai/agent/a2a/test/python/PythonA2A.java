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

package org.springframework.ai.agent.a2a.test.python;

import org.testcontainers.DockerClientFactory;

/**
 * Entry point of the support for tests running the Python A2A SDK in a container.
 *
 * @author Ilayaperumal Gopinathan
 * @see PythonA2AServer
 * @see PythonA2AClient
 */
public final class PythonA2A {

	private PythonA2A() {
	}

	/**
	 * Whether Docker is available to run the Python containers, so that tests can be
	 * skipped without it.
	 */
	public static boolean isDockerAvailable() {
		return DockerClientFactory.instance().isDockerAvailable();
	}

}
