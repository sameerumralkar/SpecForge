package dev.specbuilder.api.dto;

import dev.specbuilder.domain.*;

import java.util.List;
import java.util.UUID;

/**
 * Create or replace an endpoint. REST endpoints use httpMethod, path, requestPayloadId, responses
 * and security; async endpoints use channel, operation, protocol and messagePayloadId. Fields for
 * the other kind are ignored. {@code application} and {@code repository} are codes from the admin lists: left out
 * (null) on a change, they stay as they are; an empty string clears them.
 */
public record EndpointRequest(
        EndpointKind kind,
        String name,
        String summary,
        String description,
        List<String> tags,
        ImplementationStyle implementationStyle,
        List<ParameterDto> parameters,
        HttpMethod httpMethod,
        String path,
        UUID requestPayloadId,
        List<ResponseDto> responses,
        List<SecurityScheme> security,
        String channel,
        AsyncOperation operation,
        MessagingProtocol protocol,
        UUID messagePayloadId,
        String application,
        String repository) {

    /** Without application and repository (kept as they are on a change). */
    public EndpointRequest(EndpointKind kind, String name, String summary, String description, List<String> tags,
                           ImplementationStyle implementationStyle, List<ParameterDto> parameters, HttpMethod httpMethod, String path,
                           UUID requestPayloadId, List<ResponseDto> responses, List<SecurityScheme> security, String channel,
                           AsyncOperation operation, MessagingProtocol protocol, UUID messagePayloadId) {
        this(kind, name, summary, description, tags, implementationStyle, parameters, httpMethod, path, requestPayloadId, responses,
                security, channel, operation, protocol, messagePayloadId, null, null);
    }
}
