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

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.Future;

import com.github.dockerjava.api.exception.NotFoundException;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.images.RemoteDockerImage;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;

import org.springframework.core.io.ClassPathResource;

/**
 * The Docker image of the tests running the Python A2A SDK: Python with the SDK and its
 * HTTP server installed, so that the containers do not install them on every start.
 * <p>
 * The image is named after a hash of the {@code Dockerfile} of this module. If Docker
 * already has it, it is used as is, without even contacting a registry. Otherwise the
 * tests build it themselves, which requires access to the Python package index, and
 * Docker keeps it. Changing the {@code Dockerfile} changes the name, so a stale image is
 * never used, and the old ones can be removed with {@code docker image prune}.
 * <p>
 * Behind a network that blocks the Python package index, set the {@code PIP_INDEX_URL}
 * environment variable to the URL of a mirror it allows.
 *
 * @author Ilayaperumal Gopinathan
 */
public final class PythonA2AImage {

	private static final String DOCKERFILE = "python/Dockerfile";

	private static final Future<String> IMAGE = image();

	private PythonA2AImage() {
	}

	/**
	 * The image, to create a container with, as in
	 * {@code new GenericContainer<>(PythonA2AImage.get())}.
	 */
	public static Future<String> get() {
		return IMAGE;
	}

	private static Future<String> image() {
		String name = "spring-ai-agent-a2a-python:" + hashOfDockerfile();
		if (existsLocally(name)) {
			return new RemoteDockerImage(DockerImageName.parse(name));
		}
		ImageFromDockerfile image = new ImageFromDockerfile(name, false).withFileFromClasspath("Dockerfile",
				DOCKERFILE);
		String index = System.getenv("PIP_INDEX_URL");
		if (index != null && !index.isBlank()) {
			image.withBuildArg("PIP_INDEX_URL", index);
		}
		return image;
	}

	private static boolean existsLocally(String name) {
		try {
			DockerClientFactory.lazyClient().inspectImageCmd(name).exec();
			return true;
		}
		catch (NotFoundException ex) {
			return false;
		}
		catch (RuntimeException ex) {
			// No Docker: the tests are skipped before they need the image
			return false;
		}
	}

	private static String hashOfDockerfile() {
		try (InputStream dockerfile = new ClassPathResource(DOCKERFILE).getInputStream()) {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(dockerfile.readAllBytes()), 0, 6);
		}
		catch (IOException | NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Cannot read " + DOCKERFILE, ex);
		}
	}

}
