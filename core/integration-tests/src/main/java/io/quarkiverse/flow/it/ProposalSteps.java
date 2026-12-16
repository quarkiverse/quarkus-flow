package io.quarkiverse.flow.it;

import io.quarkiverse.flow.dsl.types.SerializableFunction;

final class ProposalSteps {

    private ProposalSteps() {
    }

    // declaringClass outside Flowable implementors
    static SerializableFunction<Long, Long> proposalId() {
        return (Long id) -> id;
    }
}
