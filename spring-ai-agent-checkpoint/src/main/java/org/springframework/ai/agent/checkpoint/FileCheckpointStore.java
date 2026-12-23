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

package org.springframework.ai.agent.checkpoint;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ValueNode;

import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.agent.RunIdentification;

/**
 * File-based {@link CheckpointStore} storing the latest {@link ResumeState} snapshot of
 * each run as JSON.
 *
 * <p>
 * File names are derived from hashed session and run identifiers. Saves replace the
 * previous file through a temporary file; concurrent saves for the same run are not
 * supported.
 *
 * <p>
 * Intended for development use. Files for runs that never complete require external
 * cleanup.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @see #save(RunIdentification, ResumeState)
 * @see #delete(RunIdentification)
 */
public class FileCheckpointStore implements CheckpointStore {

	private final Path checkpointDir;

	private final JsonMapper jsonMapper = JsonMapper.builder()
		.enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
		.nodeFactory(new LosslessJsonNodeFactory())
		.build();

	/**
	 * Create a checkpoint store keeping its files in the given directory, created if
	 * needed.
	 * @throws UncheckedIOException if the directory cannot be created
	 */
	public FileCheckpointStore(File checkpointDir) {
		this.checkpointDir = checkpointDir.toPath();
		try {
			Files.createDirectories(this.checkpointDir);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@Override
	public void save(RunIdentification runId, ResumeState snapshot) {
		Path file = fileForRunId(runId);
		byte[] json = this.jsonMapper.writerFor(ResumeState.class).writeValueAsBytes(snapshot);
		try {
			Path temp = Files.createTempFile(this.checkpointDir, file.getFileName().toString(), ".tmp");
			try {
				try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
					channel.write(ByteBuffer.wrap(json));
					channel.force(true);
				}
				move(temp, file);
			}
			finally {
				Files.deleteIfExists(temp);
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@Override
	public @Nullable ResumeState getLatestSnapshot(RunIdentification runId) {
		Path file = fileForRunId(runId);
		if (!Files.exists(file)) {
			return null;
		}
		return this.jsonMapper.readValue(file.toFile(), ResumeState.class);
	}

	@Override
	public void delete(RunIdentification runId) {
		try {
			Files.deleteIfExists(fileForRunId(runId));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private Path fileForRunId(RunIdentification runId) {
		return this.checkpointDir.resolve(sha256(runId.sessionId()) + "-" + sha256(runId.runId()) + ".json");
	}

	private static void move(Path source, Path target) throws IOException {
		try {
			Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		}
		catch (AtomicMoveNotSupportedException ex) {
			Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static String sha256(String value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/**
	 * Keeps a decimal number as a {@code double} when that loses neither its precision
	 * nor its scale, so that a {@code Double} restored without a declared type, like a
	 * map value, does not become a {@link BigDecimal}.
	 */
	private static final class LosslessJsonNodeFactory extends JsonNodeFactory {

		@Override
		public ValueNode numberNode(@Nullable BigDecimal value) {
			if (value != null) {
				double doubleValue = value.doubleValue();
				if (Double.isFinite(doubleValue) && value.equals(BigDecimal.valueOf(doubleValue))) {
					return numberNode(doubleValue);
				}
			}
			return super.numberNode(value);
		}

	}

}
