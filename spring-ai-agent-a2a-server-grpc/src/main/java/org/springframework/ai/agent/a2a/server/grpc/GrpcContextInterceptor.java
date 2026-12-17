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

package org.springframework.ai.agent.a2a.server.grpc;

import java.util.Locale;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import org.a2aproject.sdk.common.A2AHeaders;
import org.a2aproject.sdk.transport.grpc.context.GrpcContextKeys;

/**
 * Puts the A2A request metadata in the gRPC {@link Context}.
 *
 * @author Ilayaperumal Gopinathan
 */
class GrpcContextInterceptor implements ServerInterceptor {

	private static final Metadata.Key<String> VERSION = Metadata.Key.of(A2AHeaders.A2A_VERSION.toLowerCase(Locale.ROOT),
			Metadata.ASCII_STRING_MARSHALLER);

	private static final Metadata.Key<String> EXTENSIONS = Metadata.Key
		.of(A2AHeaders.A2A_EXTENSIONS.toLowerCase(Locale.ROOT), Metadata.ASCII_STRING_MARSHALLER);

	@Override
	public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
			ServerCallHandler<Q, R> next) {
		Context context = Context.current()
			.withValue(GrpcContextKeys.METADATA_KEY, headers)
			.withValue(GrpcContextKeys.GRPC_METHOD_NAME_KEY, call.getMethodDescriptor().getFullMethodName());
		String version = headers.get(VERSION);
		if (version != null) {
			context = context.withValue(GrpcContextKeys.VERSION_HEADER_KEY, version);
		}
		String extensions = headers.get(EXTENSIONS);
		if (extensions != null) {
			context = context.withValue(GrpcContextKeys.EXTENSIONS_HEADER_KEY, extensions);
		}
		return Contexts.interceptCall(context, call, headers, next);
	}

}
