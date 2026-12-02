package io.quarkiverse.flow.opentelemetry.it;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;

/** OpenAPI document describing {@link HttpEchoResource}, used by the {@code otel-openapi} workflow. */
@Path("openapi-doc")
public class OpenApiDocumentResource {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public String document(@Context UriInfo uriInfo) {
        String server = uriInfo.getBaseUri().toString().replaceAll("/$", "");
        return """
                {
                  "openapi": "3.0.3",
                  "info": { "title": "echo", "version": "1.0.0" },
                  "servers": [ { "url": "%s" } ],
                  "paths": {
                    "/http-echo/{name}": {
                      "get": {
                        "operationId": "echo",
                        "parameters": [
                          { "name": "name", "in": "path", "required": true, "schema": { "type": "string" } }
                        ],
                        "responses": {
                          "200": {
                            "description": "echo",
                            "content": { "application/json": { "schema": { "type": "object" } } }
                          }
                        }
                      }
                    }
                  }
                }
                """.formatted(server);
    }
}
