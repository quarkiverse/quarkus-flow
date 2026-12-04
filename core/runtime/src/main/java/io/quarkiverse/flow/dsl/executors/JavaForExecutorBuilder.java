package io.quarkiverse.flow.dsl.executors;

import static io.quarkiverse.flow.dsl.executors.JavaFuncUtils.safeObject;

import java.util.Collection;
import java.util.Optional;

import cloud.openworkflow.sdk.api.types.ForTask;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.WorkflowValueResolver;
import cloud.openworkflow.sdk.impl.executors.ForExecutor.ForExecutorBuilder;
import cloud.openworkflow.sdk.impl.expressions.ExpressionDescriptor;
import io.quarkiverse.flow.dsl.types.LoopPredicate;
import io.quarkiverse.flow.dsl.types.LoopPredicateIndex;
import io.quarkiverse.flow.dsl.types.LoopPredicateIndexContext;
import io.quarkiverse.flow.dsl.types.LoopPredicateIndexFilter;
import io.quarkiverse.flow.dsl.types.TypedFunction;
import io.quarkiverse.flow.dsl.types.utils.ForTaskFunction;

public class JavaForExecutorBuilder extends ForExecutorBuilder {

    protected JavaForExecutorBuilder(
            WorkflowMutablePosition position, ForTask task, WorkflowDefinition definition) {
        super(position, task, definition);
    }

    @Override
    protected Optional<WorkflowPredicate> buildWhileFilter() {
        final Object whilePred = ForTaskFunction.getWhilePredicate(task);
        Optional<Class<?>> whileClass = ForTaskFunction.getWhileClass(task);
        String varName = task.getFor().getEach();
        String indexName = task.getFor().getAt();
        if (whilePred instanceof LoopPredicateIndexFilter pred) {
            return Optional.of(
                    (w, t, n) -> {
                        Object item = safeObject(t.variables().get(varName));
                        return pred.test(
                                JavaFuncUtils.convert(n, whileClass),
                                item,
                                (Integer) safeObject(t.variables().get(indexName)),
                                w,
                                t);
                    });
        } else if (whilePred instanceof LoopPredicate pred) {
            return Optional.of(
                    (w, t, n) -> {
                        Object item = safeObject(t.variables().get(varName));
                        return pred.test(JavaFuncUtils.convert(n, whileClass), item);
                    });
        } else if (whilePred instanceof LoopPredicateIndexContext pred) {
            return Optional.of(
                    (w, t, n) -> {
                        Object item = safeObject(t.variables().get(varName));
                        return pred.test(
                                JavaFuncUtils.convert(n, whileClass),
                                item,
                                (Integer) safeObject(t.variables().get(indexName)),
                                w);
                    });
        } else if (whilePred instanceof LoopPredicateIndex pred) {
            return Optional.of(
                    (w, t, n) -> {
                        Object item = safeObject(t.variables().get(varName));
                        return pred.test(
                                JavaFuncUtils.convert(n, whileClass),
                                item,
                                (Integer) safeObject(t.variables().get(indexName)));
                    });
        }
        return super.buildWhileFilter();
    }

    protected WorkflowValueResolver<Collection<?>> buildCollectionFilter() {
        Object inCollection = collectionFilterObject();
        return inCollection != null
                ? application
                        .expressionFactory()
                        .resolveCollection(ExpressionDescriptor.object(inCollection))
                : super.buildCollectionFilter();
    }

    private Object collectionFilterObject() {
        return ForTaskFunction.getForClass(task)
                .<Object> map(forClass -> typedCollectionFunction(forClass))
                .orElse(ForTaskFunction.getInCollection(task));
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private Object typedCollectionFunction(Class<?> forClass) {
        return new TypedFunction(ForTaskFunction.getInCollection(task), forClass);
    }
}
