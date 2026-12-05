/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.quarkiverse.flow.it;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

import org.jboss.resteasy.reactive.ResponseStatus;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import io.quarkiverse.flow.Flow;
import io.smallrye.common.annotation.Identifier;
import io.smallrye.mutiny.Uni;

@Path("/hello")
@ApplicationScoped
public class HelloResource {

    @Inject
    @Identifier("flow:echo-name:0.1.0")
    WorkflowDefinition workflowDefEcho;

    @Inject
    @Identifier("flow:echo-name:0.1.0")
    Flow flowEcho;

    @Inject
    HelloWorkflow helloWorldWorkflow;

    @Inject
    ProblematicWorkflow problematicWorkflow;

    @ResponseStatus(200)
    @GET
    public Uni<Message> hello() {
        return helloWorldWorkflow.startInstance()
                .onItem()
                .transform(wf -> wf.as(Message.class).orElseThrow());
    }

    @Path("/problem-details")
    @GET
    public Uni<Message> problemDetails() {
        return problematicWorkflow.startInstance()
                .onItem()
                .transform(wf -> wf.as(Message.class).orElseThrow());
    }

    @GET
    @Path("/workflow-def/echo-name")
    public CompletableFuture<Message> workflowDefEchoName(@QueryParam(value = "name") @DefaultValue("John Doe") String name) {
        return workflowDefEcho.instance(Map.of(
                "name", name)).start()
                .thenApply(model -> {
                    return model.as(Message.class).orElseThrow();
                });
    }

    @GET
    @Path("/flow/echo-name")
    public CompletableFuture<Message> flowEchoName(@QueryParam(value = "name") @DefaultValue("John Doe") String name) {
        return flowEcho.instance(Map.of(
                "name", name)).start()
                .thenApply(model -> model.as(Message.class).orElseThrow());
    }
}
